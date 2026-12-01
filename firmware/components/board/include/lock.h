#ifndef LOCK_H
#define LOCK_H

#include <stdbool.h>
#include <stdint.h>

#include "driver/gpio.h"
#include "esp_err.h"

typedef struct {
    gpio_num_t pin;
    //true for relay modules that switch on with a low input
    bool active_low;
    uint32_t max_pulse_ms;
    uint32_t cooldown_ms;
} lock_config_t;

//call first in app_main, the relay is forced off before anything else runs
esp_err_t lock_init(const lock_config_t *cfg);

//energizes the coil for ms and switches it off from a timer, never blocks
esp_err_t lock_pulse(uint32_t ms);

bool lock_is_energized(void);

//true when a pulse would be accepted now
bool lock_is_ready(void);

#endif
