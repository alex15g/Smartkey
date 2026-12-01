#ifndef CARD_FILTER_H
#define CARD_FILTER_H

#include <stdbool.h>
#include <stdint.h>

#include "iso14443a.h"

typedef struct {
    //how long the card must be gone before it counts again
    uint32_t leave_ms;
    //a card that never leaves counts again after this pause, 0 means never
    uint32_t repeat_ms;
} card_filter_config_t;

//reports a card once while it stays in the field
typedef struct {
    card_filter_config_t cfg;
    rfid_uid_t last;
    uint32_t seen_ms;
    uint32_t reported_ms;
} card_filter_t;

void card_filter_init(card_filter_t *filter, const card_filter_config_t *cfg);

//call after every poll, the uid is used only when the status is ok
//returns true when this card must be reported
bool card_filter_update(card_filter_t *filter, rfid_status_t status, const rfid_uid_t *uid, uint32_t now_ms);

#endif
