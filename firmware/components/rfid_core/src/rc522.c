#include "rc522.h"

#define REG_COMMAND 0x01
#define REG_COM_IRQ 0x04
#define REG_ERROR 0x06
#define REG_FIFO_DATA 0x09
#define REG_FIFO_LEVEL 0x0A
#define REG_CONTROL 0x0C
#define REG_BIT_FRAMING 0x0D
#define REG_MODE 0x11
#define REG_TX_CONTROL 0x14
#define REG_TX_ASK 0x15
#define REG_T_MODE 0x2A
#define REG_T_PRESCALER 0x2B
#define REG_T_RELOAD_H 0x2C
#define REG_T_RELOAD_L 0x2D
#define REG_VERSION 0x37

#define CMD_IDLE 0x00
#define CMD_TRANSCEIVE 0x0C
#define CMD_SOFT_RESET 0x0F

#define COMMAND_POWER_DOWN 0x10
#define IRQ_CLEAR_ALL 0x7F
#define IRQ_RX_OR_IDLE 0x30
#define IRQ_TIMER 0x01
#define ERROR_COLLISION 0x08
//fifo overflow, parity and protocol errors
#define ERROR_FATAL 0x13
#define FIFO_FLUSH 0x80
#define START_SEND 0x80
#define RX_LAST_BITS 0x07
#define ANTENNA_ON 0x03

//the timer starts after the last sent bit, 25 us per step
#define T_MODE_AUTO 0x80
#define T_PRESCALER_40KHZ 0xA9
#define T_RELOAD_5MS 200

#define TX_ASK_100 0x40
#define MODE_DEFAULT 0x3D

#define RESET_WAIT_MS 50
#define RESET_TRIES 3
//a little more than the chip timer, in case it never fires
#define WAIT_TRIES 15

static rc522_bus_t bus;
//set by a failed transfer, checked once at the end of an operation
static bool bus_failed;

static void write_reg(uint8_t reg, uint8_t value) {
    if (!bus.write((uint8_t)(reg << 1), value)) {
        bus_failed = true;
    }
}

static uint8_t read_reg(uint8_t reg) {
    uint8_t value = 0;
    if (!bus.read((uint8_t)(0x80 | (reg << 1)), &value)) {
        bus_failed = true;
        return 0;
    }
    return value;
}

bool rc522_version_ok(uint8_t version) {
    return version != 0x00 && version != 0xFF;
}

static bool soft_reset(void) {
    write_reg(REG_COMMAND, CMD_SOFT_RESET);
    for (int i = 0; i < RESET_TRIES; i++) {
        bus.delay_ms(RESET_WAIT_MS);
        if ((read_reg(REG_COMMAND) & COMMAND_POWER_DOWN) == 0) {
            return !bus_failed;
        }
    }
    return false;
}

static bool antenna_is_on(void) {
    return (read_reg(REG_TX_CONTROL) & ANTENNA_ON) == ANTENNA_ON;
}

bool rc522_init(const rc522_bus_t *cfg, uint8_t *version) {
    bus = *cfg;
    bus_failed = false;
    *version = 0;
    bool reset = soft_reset();
    *version = read_reg(REG_VERSION);
    if (!reset || !rc522_version_ok(*version)) {
        return false;
    }
    write_reg(REG_T_MODE, T_MODE_AUTO);
    write_reg(REG_T_PRESCALER, T_PRESCALER_40KHZ);
    write_reg(REG_T_RELOAD_H, 0);
    write_reg(REG_T_RELOAD_L, T_RELOAD_5MS);
    write_reg(REG_TX_ASK, TX_ASK_100);
    write_reg(REG_MODE, MODE_DEFAULT);
    write_reg(REG_TX_CONTROL, (uint8_t)(read_reg(REG_TX_CONTROL) | ANTENNA_ON));
    return antenna_is_on() && !bus_failed;
}

bool rc522_alive(void) {
    bus_failed = false;
    return rc522_version_ok(read_reg(REG_VERSION)) && antenna_is_on() && !bus_failed;
}

static void start(const uint8_t *tx, size_t tx_len, uint8_t last_bits) {
    write_reg(REG_COMMAND, CMD_IDLE);
    write_reg(REG_COM_IRQ, IRQ_CLEAR_ALL);
    write_reg(REG_FIFO_LEVEL, FIFO_FLUSH);
    for (size_t i = 0; i < tx_len; i++) {
        write_reg(REG_FIFO_DATA, tx[i]);
    }
    write_reg(REG_BIT_FRAMING, last_bits);
    write_reg(REG_COMMAND, CMD_TRANSCEIVE);
    write_reg(REG_BIT_FRAMING, (uint8_t)(START_SEND | last_bits));
}

static rfid_status_t wait_answer(void) {
    for (int i = 0; i < WAIT_TRIES && !bus_failed; i++) {
        uint8_t irq = read_reg(REG_COM_IRQ);
        if ((irq & IRQ_RX_OR_IDLE) != 0) {
            return RFID_OK;
        }
        if ((irq & IRQ_TIMER) != 0) {
            return RFID_NO_CARD;
        }
        bus.delay_ms(1);
    }
    return RFID_ERROR;
}

static rfid_status_t read_answer(uint8_t *rx, size_t rx_size, size_t *rx_len) {
    uint8_t error = read_reg(REG_ERROR);
    if ((error & ERROR_COLLISION) != 0) {
        return RFID_COLLISION;
    }
    size_t count = read_reg(REG_FIFO_LEVEL);
    bool whole_bytes = (read_reg(REG_CONTROL) & RX_LAST_BITS) == 0;
    if ((error & ERROR_FATAL) != 0 || count == 0 || count > rx_size || !whole_bytes) {
        return RFID_ERROR;
    }
    for (size_t i = 0; i < count; i++) {
        rx[i] = read_reg(REG_FIFO_DATA);
    }
    *rx_len = count;
    return RFID_OK;
}

rfid_status_t rc522_transceive(const uint8_t *tx, size_t tx_len, uint8_t last_bits,
                               uint8_t *rx, size_t rx_size, size_t *rx_len) {
    bus_failed = false;
    *rx_len = 0;
    start(tx, tx_len, last_bits);
    rfid_status_t status = wait_answer();
    if (status == RFID_OK) {
        status = read_answer(rx, rx_size, rx_len);
    }
    write_reg(REG_BIT_FRAMING, 0);
    write_reg(REG_COMMAND, CMD_IDLE);
    //the fifo may still hold a part of a uid
    write_reg(REG_FIFO_LEVEL, FIFO_FLUSH);
    return bus_failed ? RFID_ERROR : status;
}
