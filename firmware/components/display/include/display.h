#ifndef DISPLAY_H
#define DISPLAY_H

#include "driver/gpio.h"
#include "esp_err.h"
#include "screen_view.h"

typedef struct {
    gpio_num_t sda;
    gpio_num_t scl;
} display_config_t;

//the panel is set up in its own task, a missing or stuck oled never blocks the caller
esp_err_t display_start(const display_config_t *cfg);

//keeps only the newest view, never blocks
void display_show(const screen_view_t *view);

#endif
