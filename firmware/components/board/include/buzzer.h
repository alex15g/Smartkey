#ifndef BUZZER_H
#define BUZZER_H

#include <stdint.h>

#include "driver/gpio.h"
#include "esp_err.h"

//active buzzer driven on and off, a passive one would need a pwm tone
esp_err_t buzzer_init(gpio_num_t pin);

//restarts the beep if one is already running, never blocks
esp_err_t buzzer_beep(uint32_t ms);

#endif
