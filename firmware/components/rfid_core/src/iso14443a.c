#include "iso14443a.h"

#include <string.h>

#include "secure_wipe.h"

//wakes halted cards too, so a card that stays in the field is seen at every poll
#define CMD_WUPA 0x52
#define WUPA_BITS 7
#define CMD_HALT 0x50
#define NVB_ANTICOLL 0x20
#define NVB_SELECT 0x70
#define CASCADE_TAG 0x88
#define SAK_CASCADE 0x04
#define ATQA_LEN 2
#define SAK_LEN 3

static const uint8_t level_codes[ISO14443A_LEVELS] = {0x93, 0x95, 0x97};

uint16_t iso14443a_crc(const uint8_t *data, size_t len) {
    uint16_t crc = 0x6363;
    for (size_t i = 0; i < len; i++) {
        uint8_t b = (uint8_t)(data[i] ^ (crc & 0xFF));
        b = (uint8_t)(b ^ (b << 4));
        crc = (uint16_t)((crc >> 8) ^ (b << 8) ^ (b << 3) ^ (b >> 4));
    }
    return crc;
}

//the crc is sent with the low byte first
static void append_crc(uint8_t *frame, size_t len) {
    uint16_t crc = iso14443a_crc(frame, len);
    frame[len] = (uint8_t)(crc & 0xFF);
    frame[len + 1] = (uint8_t)(crc >> 8);
}

static bool crc_ok(const uint8_t *frame, size_t len) {
    uint16_t crc = iso14443a_crc(frame, len - 2);
    return frame[len - 2] == (crc & 0xFF) && frame[len - 1] == (crc >> 8);
}

bool iso14443a_bcc_ok(const uint8_t cl[ISO14443A_CL_LEN]) {
    return (cl[0] ^ cl[1] ^ cl[2] ^ cl[3]) == cl[4];
}

void iso14443a_build_anticoll(int level, uint8_t out[ISO14443A_ANTICOLL_LEN]) {
    out[0] = level_codes[level];
    out[1] = NVB_ANTICOLL;
}

void iso14443a_build_select(int level, const uint8_t cl[ISO14443A_CL_LEN], uint8_t out[ISO14443A_SELECT_LEN]) {
    out[0] = level_codes[level];
    out[1] = NVB_SELECT;
    memcpy(&out[2], cl, ISO14443A_CL_LEN);
    append_crc(out, 2 + ISO14443A_CL_LEN);
}

void iso14443a_build_halt(uint8_t out[ISO14443A_HALT_LEN]) {
    out[0] = CMD_HALT;
    out[1] = 0;
    append_crc(out, 2);
}

uid_step_t iso14443a_uid_append(rfid_uid_t *uid, int level, const uint8_t cl[ISO14443A_CL_LEN], uint8_t sak) {
    bool last_level = level == ISO14443A_LEVELS - 1;
    bool more = (sak & SAK_CASCADE) != 0;
    //the tag and the cascade bit must agree, the last level has neither
    bool tagged = !last_level && cl[0] == CASCADE_TAG;
    if (more != tagged) {
        return UID_INVALID;
    }
    size_t skip = more ? 1 : 0;
    size_t count = 4 - skip;
    if (uid->len + count > RFID_UID_MAX) {
        return UID_INVALID;
    }
    memcpy(&uid->bytes[uid->len], &cl[skip], count);
    uid->len = (uint8_t)(uid->len + count);
    return more ? UID_MORE : UID_DONE;
}

//a card that answered before and is silent now was taken away in the middle
static rfid_status_t exchange(rfid_transceive_t transceive, const uint8_t *tx, size_t tx_len,
                              uint8_t *rx, size_t expected) {
    size_t len = 0;
    rfid_status_t status = transceive(tx, tx_len, 0, rx, expected, &len);
    if (status == RFID_NO_CARD || (status == RFID_OK && len != expected)) {
        return RFID_ERROR;
    }
    return status;
}

static rfid_status_t read_level(rfid_transceive_t transceive, int level, uint8_t cl[ISO14443A_CL_LEN],
                                uint8_t *sak) {
    uint8_t anticoll[ISO14443A_ANTICOLL_LEN];
    iso14443a_build_anticoll(level, anticoll);
    rfid_status_t status = exchange(transceive, anticoll, sizeof(anticoll), cl, ISO14443A_CL_LEN);
    if (status != RFID_OK) {
        return status;
    }
    if (!iso14443a_bcc_ok(cl)) {
        return RFID_ERROR;
    }

    uint8_t select[ISO14443A_SELECT_LEN];
    uint8_t answer[SAK_LEN];
    iso14443a_build_select(level, cl, select);
    status = exchange(transceive, select, sizeof(select), answer, sizeof(answer));
    secure_wipe(select, sizeof(select));
    if (status != RFID_OK) {
        return status;
    }
    if (!crc_ok(answer, sizeof(answer))) {
        return RFID_ERROR;
    }
    *sak = answer[0];
    return RFID_OK;
}

static rfid_status_t read_all_levels(rfid_transceive_t transceive, rfid_uid_t *uid) {
    for (int level = 0; level < ISO14443A_LEVELS; level++) {
        uint8_t cl[ISO14443A_CL_LEN] = {0};
        uint8_t sak = 0;
        rfid_status_t status = read_level(transceive, level, cl, &sak);
        uid_step_t step = status == RFID_OK ? iso14443a_uid_append(uid, level, cl, sak) : UID_INVALID;
        secure_wipe(cl, sizeof(cl));
        if (status != RFID_OK) {
            return status;
        }
        if (step != UID_MORE) {
            return step == UID_DONE ? RFID_OK : RFID_ERROR;
        }
    }
    return RFID_ERROR;
}

static void halt(rfid_transceive_t transceive) {
    uint8_t frame[ISO14443A_HALT_LEN];
    uint8_t answer[1];
    size_t len = 0;
    iso14443a_build_halt(frame);
    //a halted card stays silent, so there is no answer to check
    (void)transceive(frame, sizeof(frame), 0, answer, sizeof(answer), &len);
}

rfid_status_t iso14443a_read_uid(rfid_transceive_t transceive, rfid_uid_t *uid) {
    static const uint8_t wake[] = {CMD_WUPA};
    uint8_t atqa[ATQA_LEN];
    size_t len = 0;
    secure_wipe(uid, sizeof(*uid));
    rfid_status_t status = transceive(wake, sizeof(wake), WUPA_BITS, atqa, sizeof(atqa), &len);
    if (status != RFID_OK) {
        return status;
    }
    if (len != ATQA_LEN) {
        return RFID_ERROR;
    }
    status = read_all_levels(transceive, uid);
    if (status != RFID_OK) {
        secure_wipe(uid, sizeof(*uid));
        return status;
    }
    halt(transceive);
    return RFID_OK;
}

bool rfid_uid_equal(const rfid_uid_t *a, const rfid_uid_t *b) {
    return a->len == b->len && memcmp(a->bytes, b->bytes, a->len) == 0;
}

bool rfid_uid_hex(const rfid_uid_t *uid, char *out, size_t size) {
    static const char digits[] = "0123456789ABCDEF";
    if (uid->len == 0 || uid->len > RFID_UID_MAX || size < 2u * uid->len + 1) {
        return false;
    }
    for (size_t i = 0; i < uid->len; i++) {
        out[2 * i] = digits[uid->bytes[i] >> 4];
        out[2 * i + 1] = digits[uid->bytes[i] & 0x0F];
    }
    out[2u * uid->len] = '\0';
    return true;
}
