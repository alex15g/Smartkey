#include <string.h>
#include <unity.h>

#include "rc522.h"

#define REG_COMMAND 0x01
#define REG_COM_IRQ 0x04
#define REG_ERROR 0x06
#define REG_FIFO_DATA 0x09
#define REG_FIFO_LEVEL 0x0A
#define REG_CONTROL 0x0C
#define REG_BIT_FRAMING 0x0D
#define REG_TX_CONTROL 0x14
#define REG_VERSION 0x37

//registers and fifo of the chip
static struct {
    uint8_t regs[64];
    uint8_t fifo[64];
    size_t fifo_len;
    uint8_t sent[64];
    size_t sent_len;
    uint8_t sent_bits;
    //what happens after a frame is sent
    uint8_t answer[64];
    size_t answer_len;
    uint8_t irq;
    uint8_t error;
    uint8_t rx_bits;
    bool bus_broken;
    bool never_resets;
    bool antenna_broken;
    uint32_t waited_ms;
} chip;

static uint8_t rx[8];
static size_t rx_len;
static const uint8_t frame[] = {0x93, 0x20};

static void on_send(uint8_t framing) {
    memcpy(chip.sent, chip.fifo, chip.fifo_len);
    chip.sent_len = chip.fifo_len;
    chip.sent_bits = framing & 0x07;
    memcpy(chip.fifo, chip.answer, chip.answer_len);
    chip.fifo_len = chip.answer_len;
    chip.regs[REG_COM_IRQ] = chip.irq;
    chip.regs[REG_ERROR] = chip.error;
    chip.regs[REG_CONTROL] = chip.rx_bits;
}

static bool fake_write(uint8_t address, uint8_t value) {
    if (chip.bus_broken) {
        return false;
    }
    //the read bit and the lowest bit are never set
    TEST_ASSERT_EQUAL_HEX8(0, address & 0x81);
    uint8_t reg = address >> 1;
    if (reg == REG_FIFO_DATA) {
        chip.fifo[chip.fifo_len++] = value;
    } else if (reg == REG_FIFO_LEVEL && (value & 0x80) != 0) {
        chip.fifo_len = 0;
    } else if (reg == REG_COM_IRQ) {
        chip.regs[reg] = 0;
    } else if (reg == REG_COMMAND && value == 0x0F) {
        memset(chip.regs, 0, REG_VERSION);
        chip.regs[reg] = chip.never_resets ? 0x1F : 0x00;
        chip.regs[REG_TX_CONTROL] = 0x80;
    } else if (reg == REG_TX_CONTROL && chip.antenna_broken) {
        chip.regs[reg] = value & 0xFC;
    } else {
        chip.regs[reg] = value;
    }
    if (reg == REG_BIT_FRAMING && (value & 0x80) != 0 && chip.regs[REG_COMMAND] == 0x0C) {
        on_send(value);
    }
    return true;
}

static bool fake_read(uint8_t address, uint8_t *value) {
    if (chip.bus_broken) {
        return false;
    }
    TEST_ASSERT_EQUAL_HEX8(0x80, address & 0x81);
    uint8_t reg = (address >> 1) & 0x3F;
    if (reg == REG_FIFO_DATA) {
        TEST_ASSERT_TRUE(chip.fifo_len > 0);
        *value = chip.fifo[0];
        chip.fifo_len--;
        memmove(&chip.fifo[0], &chip.fifo[1], chip.fifo_len);
    } else if (reg == REG_FIFO_LEVEL) {
        *value = (uint8_t)chip.fifo_len;
    } else {
        *value = chip.regs[reg];
    }
    return true;
}

static void fake_delay(uint32_t ms) {
    chip.waited_ms += ms;
}

static const rc522_bus_t fake_bus = {.write = fake_write, .read = fake_read, .delay_ms = fake_delay};

static bool init(void) {
    uint8_t version;
    bool ok = rc522_init(&fake_bus, &version);
    TEST_ASSERT_EQUAL_HEX8(chip.bus_broken ? 0 : chip.regs[REG_VERSION], version);
    return ok;
}

static rfid_status_t transceive(void) {
    return rc522_transceive(frame, sizeof(frame), 0, rx, 5, &rx_len);
}

void setUp(void) {
    memset(&chip, 0, sizeof(chip));
    memset(rx, 0, sizeof(rx));
    chip.regs[REG_VERSION] = 0x92;
    chip.irq = 0x20;
    chip.answer_len = 5;
    memcpy(chip.answer, (const uint8_t[]){1, 2, 3, 4, 4}, 5);
    TEST_ASSERT_TRUE(init());
    chip.waited_ms = 0;
}

void tearDown(void) {
}

static void test_version_check(void) {
    TEST_ASSERT_FALSE(rc522_version_ok(0x00));
    TEST_ASSERT_FALSE(rc522_version_ok(0xFF));
    TEST_ASSERT_TRUE(rc522_version_ok(0x91));
    TEST_ASSERT_TRUE(rc522_version_ok(0x92));
    TEST_ASSERT_TRUE(rc522_version_ok(0x88));
}

static void test_init_switches_the_antenna_on(void) {
    TEST_ASSERT_EQUAL_HEX8(0x83, chip.regs[REG_TX_CONTROL]);
    TEST_ASSERT_TRUE(rc522_alive());
}

static void test_missing_chip(void) {
    chip.regs[REG_VERSION] = 0x00;
    TEST_ASSERT_FALSE(init());
    chip.regs[REG_VERSION] = 0xFF;
    TEST_ASSERT_FALSE(init());
    TEST_ASSERT_FALSE(rc522_alive());
}

static void test_chip_stuck_in_reset_ends_in_time(void) {
    chip.never_resets = true;
    TEST_ASSERT_FALSE(init());
    TEST_ASSERT_TRUE(chip.waited_ms <= 200);
}

static void test_antenna_that_stays_off_fails_the_init(void) {
    chip.antenna_broken = true;
    TEST_ASSERT_FALSE(init());
}

static void test_broken_bus(void) {
    chip.bus_broken = true;
    TEST_ASSERT_FALSE(init());
    TEST_ASSERT_FALSE(rc522_alive());
    TEST_ASSERT_EQUAL(RFID_ERROR, transceive());
}

static void test_silent_reset_is_noticed(void) {
    chip.regs[REG_TX_CONTROL] = 0x80;
    TEST_ASSERT_FALSE(rc522_alive());
}

static void test_exchange(void) {
    TEST_ASSERT_EQUAL(RFID_OK, transceive());
    TEST_ASSERT_EQUAL_UINT(sizeof(frame), chip.sent_len);
    TEST_ASSERT_EQUAL_HEX8_ARRAY(frame, chip.sent, sizeof(frame));
    TEST_ASSERT_EQUAL_UINT8(0, chip.sent_bits);
    TEST_ASSERT_EQUAL_UINT(5, rx_len);
    TEST_ASSERT_EQUAL_HEX8_ARRAY(chip.answer, rx, 5);
    TEST_ASSERT_EQUAL_HEX8(0x00, chip.regs[REG_COMMAND]);
    TEST_ASSERT_EQUAL_HEX8(0x00, chip.regs[REG_BIT_FRAMING]);
}

static void test_short_frame_sends_seven_bits(void) {
    static const uint8_t wake[] = {0x52};
    chip.answer_len = 2;
    TEST_ASSERT_EQUAL(RFID_OK, rc522_transceive(wake, 1, 7, rx, 2, &rx_len));
    TEST_ASSERT_EQUAL_UINT8(7, chip.sent_bits);
}

static void test_timer_means_no_card(void) {
    chip.irq = 0x01;
    TEST_ASSERT_EQUAL(RFID_NO_CARD, transceive());
    TEST_ASSERT_EQUAL_UINT(0, rx_len);
}

static void test_no_interrupt_ends_in_time(void) {
    chip.irq = 0x00;
    TEST_ASSERT_EQUAL(RFID_ERROR, transceive());
    TEST_ASSERT_TRUE(chip.waited_ms <= 20);
}

static void test_errors(void) {
    chip.error = 0x08;
    TEST_ASSERT_EQUAL(RFID_COLLISION, transceive());
    static const uint8_t fatal[] = {0x01, 0x02, 0x10};
    for (size_t i = 0; i < sizeof(fatal); i++) {
        chip.error = fatal[i];
        TEST_ASSERT_EQUAL(RFID_ERROR, transceive());
    }
}

static void test_bad_answer_size(void) {
    chip.answer_len = 0;
    TEST_ASSERT_EQUAL(RFID_ERROR, transceive());
    chip.answer_len = 6;
    TEST_ASSERT_EQUAL(RFID_ERROR, transceive());
    TEST_ASSERT_EQUAL_HEX8(0, rx[0]);
    chip.answer_len = 5;
    chip.rx_bits = 3;
    TEST_ASSERT_EQUAL(RFID_ERROR, transceive());
}

static void test_nothing_is_left_in_the_fifo(void) {
    chip.error = 0x02;
    transceive();
    TEST_ASSERT_EQUAL_UINT(0, chip.fifo_len);
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_version_check);
    RUN_TEST(test_init_switches_the_antenna_on);
    RUN_TEST(test_missing_chip);
    RUN_TEST(test_chip_stuck_in_reset_ends_in_time);
    RUN_TEST(test_antenna_that_stays_off_fails_the_init);
    RUN_TEST(test_broken_bus);
    RUN_TEST(test_silent_reset_is_noticed);
    RUN_TEST(test_exchange);
    RUN_TEST(test_short_frame_sends_seven_bits);
    RUN_TEST(test_timer_means_no_card);
    RUN_TEST(test_no_interrupt_ends_in_time);
    RUN_TEST(test_errors);
    RUN_TEST(test_bad_answer_size);
    RUN_TEST(test_nothing_is_left_in_the_fifo);
    return UNITY_END();
}
