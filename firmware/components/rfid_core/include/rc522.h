#ifndef RC522_H
#define RC522_H

#include <stdbool.h>
#include <stdint.h>

#include "iso14443a.h"

//the only access to the hardware, false means the transfer failed
//the address byte already has the read bit and the register number in place
typedef struct {
    bool (*write)(uint8_t address, uint8_t value);
    bool (*read)(uint8_t address, uint8_t *value);
    void (*delay_ms)(uint32_t ms);
} rc522_bus_t;

//0x00 and 0xff mean that nothing drives the bus, clones use other numbers than the original chip
bool rc522_version_ok(uint8_t version);

//soft reset, version check, timer and antenna, false when the chip does not answer
bool rc522_init(const rc522_bus_t *bus, uint8_t *version);

//false also after a silent reset of the chip, which leaves the antenna off
bool rc522_alive(void);

//takes a few milliseconds and never waits without a limit, matches rfid_transceive_t
rfid_status_t rc522_transceive(const uint8_t *tx, size_t tx_len, uint8_t last_bits,
                               uint8_t *rx, size_t rx_size, size_t *rx_len);

#endif
