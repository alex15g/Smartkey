#ifndef KEYPAD_H
#define KEYPAD_H

#include <stdint.h>

#include "driver/gpio.h"
#include "esp_err.h"

#define KEYPAD_ROWS 4
#define KEYPAD_COLS 3

typedef struct {
    gpio_num_t rows[KEYPAD_ROWS];
    gpio_num_t cols[KEYPAD_COLS];
} keypad_pins_t;

//4x3 matrix keypad, rows are scanned one by one
esp_err_t keypad_init(const keypad_pins_t *pins);

//returns the key once per press, 0 otherwise
char keypad_poll(uint32_t now_ms);

#endif
