#ifndef ISO14443A_H
#define ISO14443A_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define RFID_UID_MAX 10
#define RFID_UID_HEX_MAX (2 * RFID_UID_MAX)

//four uid bytes (or the cascade tag and three) and the check byte
#define ISO14443A_CL_LEN 5
#define ISO14443A_ANTICOLL_LEN 2
#define ISO14443A_SELECT_LEN 9
#define ISO14443A_HALT_LEN 4
#define ISO14443A_LEVELS 3

//the uid is a secret, only its length may be logged
typedef struct {
    uint8_t bytes[RFID_UID_MAX];
    uint8_t len;
} rfid_uid_t;

typedef enum {
    RFID_OK,
    //nothing answered in time
    RFID_NO_CARD,
    RFID_COLLISION,
    RFID_ERROR
} rfid_status_t;

typedef enum {
    UID_DONE,
    UID_MORE,
    UID_INVALID
} uid_step_t;

//sends one frame and waits for the answer, last_bits is the size of the last byte, 0 means all 8
typedef rfid_status_t (*rfid_transceive_t)(const uint8_t *tx, size_t tx_len, uint8_t last_bits,
                                           uint8_t *rx, size_t rx_size, size_t *rx_len);

uint16_t iso14443a_crc(const uint8_t *data, size_t len);

bool iso14443a_bcc_ok(const uint8_t cl[ISO14443A_CL_LEN]);

//level is 0 to 2
void iso14443a_build_anticoll(int level, uint8_t out[ISO14443A_ANTICOLL_LEN]);
void iso14443a_build_select(int level, const uint8_t cl[ISO14443A_CL_LEN], uint8_t out[ISO14443A_SELECT_LEN]);
void iso14443a_build_halt(uint8_t out[ISO14443A_HALT_LEN]);

//adds the part of one cascade level to the uid
uid_step_t iso14443a_uid_append(rfid_uid_t *uid, int level, const uint8_t cl[ISO14443A_CL_LEN], uint8_t sak);

//wakes a card, reads its uid and halts it again, the uid is empty unless the result is ok
//two cards in the field give a collision, none of them is chosen
rfid_status_t iso14443a_read_uid(rfid_transceive_t transceive, rfid_uid_t *uid);

bool rfid_uid_equal(const rfid_uid_t *a, const rfid_uid_t *b);

//upper case hex, false when the uid is empty or the buffer is too small
bool rfid_uid_hex(const rfid_uid_t *uid, char *out, size_t size);

#endif
