#include <string.h>
#include <unity.h>

#include "iso14443a.h"

#define TAG 0x88

//made up uids
static const uint8_t uid4[] = {0x01, 0x02, 0x03, 0x04};
static const uint8_t uid7[] = {0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17};
static const uint8_t uid10[] = {0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x29, 0x2A};

//a card in the field that answers like a real one
static struct {
    const uint8_t *uid;
    size_t len;
    bool halted;
    bool bad_bcc;
    bool bad_sak_crc;
    //the answer number where the card is lost or two cards answer, 0 means never
    int lost_at;
    int collision_at;
    int calls;
} fake;

static rfid_uid_t uid;

static size_t levels(void) {
    return fake.len == 4 ? 1 : fake.len == 7 ? 2 : 3;
}

static void level_bytes(size_t level, uint8_t cl[ISO14443A_CL_LEN]) {
    if (level + 1 < levels()) {
        cl[0] = TAG;
        memcpy(&cl[1], &fake.uid[3 * level], 3);
    } else {
        memcpy(cl, &fake.uid[3 * level], 4);
    }
    cl[4] = cl[0] ^ cl[1] ^ cl[2] ^ cl[3];
}

static rfid_status_t answer(const uint8_t *data, size_t len, uint8_t *rx, size_t rx_size, size_t *rx_len) {
    TEST_ASSERT_TRUE(len <= rx_size);
    memcpy(rx, data, len);
    *rx_len = len;
    return RFID_OK;
}

static rfid_status_t fake_transceive(const uint8_t *tx, size_t tx_len, uint8_t last_bits,
                                     uint8_t *rx, size_t rx_size, size_t *rx_len) {
    fake.calls++;
    *rx_len = 0;
    if (fake.uid == NULL || fake.calls == fake.lost_at) {
        return RFID_NO_CARD;
    }
    if (fake.calls == fake.collision_at) {
        return RFID_COLLISION;
    }
    if (tx_len == 1) {
        static const uint8_t atqa[] = {0x44, 0x00};
        TEST_ASSERT_EQUAL_HEX8(0x52, tx[0]);
        TEST_ASSERT_EQUAL_UINT8(7, last_bits);
        return answer(atqa, sizeof(atqa), rx, rx_size, rx_len);
    }
    TEST_ASSERT_EQUAL_UINT8(0, last_bits);
    if (tx[0] == 0x50) {
        static const uint8_t halt[] = {0x50, 0x00, 0x57, 0xCD};
        TEST_ASSERT_EQUAL_UINT(sizeof(halt), tx_len);
        TEST_ASSERT_EQUAL_HEX8_ARRAY(halt, tx, sizeof(halt));
        fake.halted = true;
        return RFID_NO_CARD;
    }
    size_t level = (size_t)(tx[0] - 0x93) / 2;
    TEST_ASSERT_TRUE(level < levels());
    uint8_t cl[ISO14443A_CL_LEN];
    level_bytes(level, cl);
    if (tx[1] == 0x20) {
        TEST_ASSERT_EQUAL_UINT(2, tx_len);
        cl[4] ^= fake.bad_bcc ? 0x01 : 0x00;
        return answer(cl, sizeof(cl), rx, rx_size, rx_len);
    }
    TEST_ASSERT_EQUAL_UINT(ISO14443A_SELECT_LEN, tx_len);
    TEST_ASSERT_EQUAL_HEX8_ARRAY(cl, &tx[2], sizeof(cl));
    uint8_t sak[3] = {level + 1 < levels() ? 0x04 : 0x08};
    uint16_t crc = iso14443a_crc(sak, 1);
    sak[1] = (uint8_t)(crc & 0xFF);
    sak[2] = (uint8_t)(crc >> 8);
    sak[2] ^= fake.bad_sak_crc ? 0x80 : 0x00;
    return answer(sak, sizeof(sak), rx, rx_size, rx_len);
}

static void use_card(const uint8_t *bytes, size_t len) {
    memset(&fake, 0, sizeof(fake));
    fake.uid = bytes;
    fake.len = len;
}

void setUp(void) {
    use_card(NULL, 0);
    memset(&uid, 0, sizeof(uid));
}

void tearDown(void) {
}

static void expect_uid(const uint8_t *bytes, size_t len) {
    TEST_ASSERT_EQUAL(RFID_OK, iso14443a_read_uid(fake_transceive, &uid));
    TEST_ASSERT_EQUAL_UINT8(len, uid.len);
    TEST_ASSERT_EQUAL_HEX8_ARRAY(bytes, uid.bytes, len);
    TEST_ASSERT_TRUE(fake.halted);
}

static void expect_failure(rfid_status_t status) {
    static const rfid_uid_t empty;
    TEST_ASSERT_EQUAL(status, iso14443a_read_uid(fake_transceive, &uid));
    TEST_ASSERT_EQUAL_MEMORY(&empty, &uid, sizeof(uid));
}

static void test_crc_a_known_values(void) {
    //the two examples of the iso 14443-3 annex and the halt frame
    static const uint8_t zeros[] = {0x00, 0x00};
    static const uint8_t mixed[] = {0x12, 0x34};
    static const uint8_t halt[] = {0x50, 0x00};
    TEST_ASSERT_EQUAL_HEX16(0x1EA0, iso14443a_crc(zeros, sizeof(zeros)));
    TEST_ASSERT_EQUAL_HEX16(0xCF26, iso14443a_crc(mixed, sizeof(mixed)));
    TEST_ASSERT_EQUAL_HEX16(0xCD57, iso14443a_crc(halt, sizeof(halt)));
    TEST_ASSERT_EQUAL_HEX16(0x6363, iso14443a_crc(halt, 0));
}

static void test_bcc(void) {
    uint8_t cl[ISO14443A_CL_LEN] = {0x01, 0x02, 0x03, 0x04, 0x04};
    TEST_ASSERT_TRUE(iso14443a_bcc_ok(cl));
    for (size_t i = 0; i < sizeof(cl); i++) {
        cl[i] ^= 0x10;
        TEST_ASSERT_FALSE(iso14443a_bcc_ok(cl));
        cl[i] ^= 0x10;
    }
}

static void test_frames(void) {
    static const uint8_t codes[] = {0x93, 0x95, 0x97};
    static const uint8_t cl[ISO14443A_CL_LEN] = {0x01, 0x02, 0x03, 0x04, 0x04};
    for (int level = 0; level < ISO14443A_LEVELS; level++) {
        uint8_t anticoll[ISO14443A_ANTICOLL_LEN];
        iso14443a_build_anticoll(level, anticoll);
        TEST_ASSERT_EQUAL_HEX8(codes[level], anticoll[0]);
        TEST_ASSERT_EQUAL_HEX8(0x20, anticoll[1]);

        uint8_t select[ISO14443A_SELECT_LEN];
        iso14443a_build_select(level, cl, select);
        TEST_ASSERT_EQUAL_HEX8(codes[level], select[0]);
        TEST_ASSERT_EQUAL_HEX8(0x70, select[1]);
        TEST_ASSERT_EQUAL_HEX8_ARRAY(cl, &select[2], sizeof(cl));
        uint16_t crc = iso14443a_crc(select, 7);
        TEST_ASSERT_EQUAL_HEX8(crc & 0xFF, select[7]);
        TEST_ASSERT_EQUAL_HEX8(crc >> 8, select[8]);
    }
}

static void test_uid_of_4_bytes(void) {
    use_card(uid4, sizeof(uid4));
    expect_uid(uid4, sizeof(uid4));
}

static void test_uid_of_7_bytes(void) {
    use_card(uid7, sizeof(uid7));
    expect_uid(uid7, sizeof(uid7));
}

static void test_uid_of_10_bytes(void) {
    use_card(uid10, sizeof(uid10));
    expect_uid(uid10, sizeof(uid10));
}

static void test_no_card(void) {
    expect_failure(RFID_NO_CARD);
    TEST_ASSERT_EQUAL_INT(1, fake.calls);
}

static void test_bad_bcc_is_refused(void) {
    use_card(uid7, sizeof(uid7));
    fake.bad_bcc = true;
    expect_failure(RFID_ERROR);
    //the wrong bytes are never selected
    TEST_ASSERT_EQUAL_INT(2, fake.calls);
}

static void test_bad_sak_crc_is_refused(void) {
    use_card(uid4, sizeof(uid4));
    fake.bad_sak_crc = true;
    expect_failure(RFID_ERROR);
}

static void test_card_taken_away_leaves_no_uid(void) {
    //wake, then anticollision and select for each of the three levels
    for (int call = 2; call <= 7; call++) {
        use_card(uid10, sizeof(uid10));
        fake.lost_at = call;
        expect_failure(RFID_ERROR);
        TEST_ASSERT_FALSE(fake.halted);
    }
}

static void test_two_cards_give_a_collision(void) {
    for (int call = 1; call <= 3; call++) {
        use_card(uid7, sizeof(uid7));
        fake.collision_at = call;
        expect_failure(RFID_COLLISION);
    }
}

static rfid_status_t zeros_transceive(const uint8_t *tx, size_t tx_len, uint8_t last_bits,
                                      uint8_t *rx, size_t rx_size, size_t *rx_len) {
    (void)tx;
    (void)tx_len;
    (void)last_bits;
    memset(rx, 0, rx_size);
    *rx_len = rx_size;
    return RFID_OK;
}

static void test_a_stuck_bus_is_not_a_card(void) {
    TEST_ASSERT_EQUAL(RFID_ERROR, iso14443a_read_uid(zeros_transceive, &uid));
    TEST_ASSERT_EQUAL_UINT8(0, uid.len);
}

static rfid_status_t short_transceive(const uint8_t *tx, size_t tx_len, uint8_t last_bits,
                                      uint8_t *rx, size_t rx_size, size_t *rx_len) {
    (void)tx;
    (void)tx_len;
    (void)last_bits;
    memset(rx, 0, rx_size);
    *rx_len = 1;
    return RFID_OK;
}

static void test_short_answer_is_refused(void) {
    TEST_ASSERT_EQUAL(RFID_ERROR, iso14443a_read_uid(short_transceive, &uid));
}

static void test_append_needs_tag_and_cascade_to_agree(void) {
    static const uint8_t tagged[ISO14443A_CL_LEN] = {TAG, 1, 2, 3, TAG ^ 1 ^ 2 ^ 3};
    static const uint8_t plain[ISO14443A_CL_LEN] = {1, 2, 3, 4, 1 ^ 2 ^ 3 ^ 4};
    TEST_ASSERT_EQUAL(UID_INVALID, iso14443a_uid_append(&uid, 0, tagged, 0x08));
    TEST_ASSERT_EQUAL(UID_INVALID, iso14443a_uid_append(&uid, 0, plain, 0x04));
    TEST_ASSERT_EQUAL(UID_INVALID, iso14443a_uid_append(&uid, 2, plain, 0x04));
    TEST_ASSERT_EQUAL_UINT8(0, uid.len);
    TEST_ASSERT_EQUAL(UID_MORE, iso14443a_uid_append(&uid, 0, tagged, 0x04));
    TEST_ASSERT_EQUAL_UINT8(3, uid.len);
    TEST_ASSERT_EQUAL(UID_DONE, iso14443a_uid_append(&uid, 1, plain, 0x00));
    TEST_ASSERT_EQUAL_UINT8(7, uid.len);
}

static void test_append_never_overflows(void) {
    static const uint8_t plain[ISO14443A_CL_LEN] = {1, 2, 3, 4, 4};
    uid.len = RFID_UID_MAX - 3;
    TEST_ASSERT_EQUAL(UID_INVALID, iso14443a_uid_append(&uid, 2, plain, 0x00));
    TEST_ASSERT_EQUAL_UINT8(RFID_UID_MAX - 3, uid.len);
}

static void test_hex(void) {
    char out[RFID_UID_HEX_MAX + 1];
    memcpy(uid.bytes, uid10, sizeof(uid10));
    uid.len = sizeof(uid10);
    TEST_ASSERT_TRUE(rfid_uid_hex(&uid, out, sizeof(out)));
    TEST_ASSERT_EQUAL_STRING("2122232425262728292A", out);
    TEST_ASSERT_FALSE(rfid_uid_hex(&uid, out, sizeof(out) - 1));
    uid.len = 0;
    TEST_ASSERT_FALSE(rfid_uid_hex(&uid, out, sizeof(out)));
}

static void test_equal_compares_length_and_bytes(void) {
    rfid_uid_t a = {.bytes = {1, 2, 3, 4}, .len = 4};
    rfid_uid_t b = a;
    TEST_ASSERT_TRUE(rfid_uid_equal(&a, &b));
    b.bytes[3] = 5;
    TEST_ASSERT_FALSE(rfid_uid_equal(&a, &b));
    b = a;
    b.len = 7;
    TEST_ASSERT_FALSE(rfid_uid_equal(&a, &b));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_crc_a_known_values);
    RUN_TEST(test_bcc);
    RUN_TEST(test_frames);
    RUN_TEST(test_uid_of_4_bytes);
    RUN_TEST(test_uid_of_7_bytes);
    RUN_TEST(test_uid_of_10_bytes);
    RUN_TEST(test_no_card);
    RUN_TEST(test_bad_bcc_is_refused);
    RUN_TEST(test_bad_sak_crc_is_refused);
    RUN_TEST(test_card_taken_away_leaves_no_uid);
    RUN_TEST(test_two_cards_give_a_collision);
    RUN_TEST(test_a_stuck_bus_is_not_a_card);
    RUN_TEST(test_short_answer_is_refused);
    RUN_TEST(test_append_needs_tag_and_cascade_to_agree);
    RUN_TEST(test_append_never_overflows);
    RUN_TEST(test_hex);
    RUN_TEST(test_equal_compares_length_and_bytes);
    return UNITY_END();
}
