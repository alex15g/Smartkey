#ifndef DIGITAL_INPUT_H
#define DIGITAL_INPUT_H

#include <stdbool.h>
#include <stdint.h>

#include "debounce.h"
#include "driver/gpio.h"
#include "esp_err.h"

//switch to ground with the internal pull-up, active when the pin is low
typedef struct {
    gpio_num_t pin;
    debounce_t db;
} digital_input_t;

esp_err_t digital_input_init(digital_input_t *input, gpio_num_t pin, uint32_t debounce_ms, uint32_t now_ms);

//returns true when the stable state changed
bool digital_input_poll(digital_input_t *input, uint32_t now_ms);

bool digital_input_active(const digital_input_t *input);

#endif
