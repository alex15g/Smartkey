#include "lock.h"

#include <stddef.h>

#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"

static lock_config_t config;
static esp_timer_handle_t off_timer;
static portMUX_TYPE mux = portMUX_INITIALIZER_UNLOCKED;
static bool energized;
static bool ready;
static int64_t last_off_us;

static void relay_write(bool on) {
    //open drain for active low modules: released pin means off, so 3.3 v logic is enough
    int level = config.active_low ? !on : on;
    gpio_set_level(config.pin, level);
}

static void switch_off(void *arg) {
    (void)arg;
    relay_write(false);
    taskENTER_CRITICAL(&mux);
    energized = false;
    last_off_us = esp_timer_get_time();
    taskEXIT_CRITICAL(&mux);
}

esp_err_t lock_init(const lock_config_t *cfg) {
    if (cfg == NULL || cfg->max_pulse_ms == 0) {
        return ESP_ERR_INVALID_ARG;
    }
    config = *cfg;

    //the off level is written before the pin becomes an output, so no glitch
    relay_write(false);
    gpio_config_t io = {
        .pin_bit_mask = 1ULL << config.pin,
        .mode = config.active_low ? GPIO_MODE_OUTPUT_OD : GPIO_MODE_OUTPUT,
        .pull_up_en = GPIO_PULLUP_DISABLE,
        .pull_down_en = GPIO_PULLDOWN_DISABLE,
        .intr_type = GPIO_INTR_DISABLE,
    };
    esp_err_t err = gpio_config(&io);
    if (err != ESP_OK) {
        return err;
    }
    relay_write(false);

    const esp_timer_create_args_t args = {
        .callback = switch_off,
        .name = "lock_off",
    };
    err = esp_timer_create(&args, &off_timer);
    if (err != ESP_OK) {
        return err;
    }
    last_off_us = esp_timer_get_time() - (int64_t)config.cooldown_ms * 1000;
    ready = true;
    return ESP_OK;
}

//call with the mux taken, the cooldown protects the coil from overheating
static bool is_busy(int64_t now) {
    return energized || now - last_off_us < (int64_t)config.cooldown_ms * 1000;
}

esp_err_t lock_pulse(uint32_t ms) {
    if (!ready) {
        return ESP_ERR_INVALID_STATE;
    }
    if (ms == 0 || ms > config.max_pulse_ms) {
        return ESP_ERR_INVALID_ARG;
    }

    int64_t now = esp_timer_get_time();
    taskENTER_CRITICAL(&mux);
    bool busy = is_busy(now);
    if (!busy) {
        energized = true;
    }
    taskEXIT_CRITICAL(&mux);
    if (busy) {
        return ESP_ERR_INVALID_STATE;
    }

    relay_write(true);
    esp_err_t err = esp_timer_start_once(off_timer, (uint64_t)ms * 1000);
    if (err != ESP_OK) {
        //never leave the coil on without a timer to stop it
        switch_off(NULL);
    }
    return err;
}

bool lock_is_energized(void) {
    taskENTER_CRITICAL(&mux);
    bool value = energized;
    taskEXIT_CRITICAL(&mux);
    return value;
}

bool lock_is_ready(void) {
    int64_t now = esp_timer_get_time();
    taskENTER_CRITICAL(&mux);
    bool value = ready && !is_busy(now);
    taskEXIT_CRITICAL(&mux);
    return value;
}
