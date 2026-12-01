#ifndef RFID_SERVICE_H
#define RFID_SERVICE_H

#include <stdbool.h>
#include <stdint.h>

#include "card_filter.h"
#include "esp_err.h"
#include "rc522_spi.h"

typedef struct {
    rc522_pins_t pins;
    card_filter_config_t filter;
    uint32_t poll_ms;
    //called from the rfid task when a card waits to be taken, must not block, false drops the card
    bool (*on_card)(void);
} rfid_service_config_t;

//the reader is set up in its own low priority task, a missing module never blocks the caller
esp_err_t rfid_service_start(const rfid_service_config_t *cfg);

//moves the waiting card out and wipes it here, false when there is none
bool rfid_service_take(rfid_uid_t *out);

//true after the reader did not answer, false again when it comes back
bool rfid_service_missing(void);

#endif
