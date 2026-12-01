#include "buzzer.h"

#include <stddef.h>

#include "esp_timer.h"

static gpio_num_t buzzer_pin;
static esp_timer_handle_t off_timer;

static void switch_off(void *arg) {
    (void)arg;
    gpio_set_level(buzzer_pin, 0);
}

esp_err_t buzzer_init(gpio_num_t pin) {
    buzzer_pin = pin;
    gpio_set_level(pin, 0);
    gpio_config_t io = {
        .pin_bit_mask = 1ULL << pin,
        .mode = GPIO_MODE_OUTPUT,
        .pull_up_en = GPIO_PULLUP_DISABLE,
        .pull_down_en = GPIO_PULLDOWN_DISABLE,
        .intr_type = GPIO_INTR_DISABLE,
    };
    esp_err_t err = gpio_config(&io);
    if (err != ESP_OK) {
        return err;
    }
    const esp_timer_create_args_t args = {
        .callback = switch_off,
        .name = "buzzer_off",
    };
    return esp_timer_create(&args, &off_timer);
}

esp_err_t buzzer_beep(uint32_t ms) {
    if (off_timer == NULL) {
        return ESP_ERR_INVALID_STATE;
    }
    //stop fails harmlessly when no beep is running
    esp_timer_stop(off_timer);
    gpio_set_level(buzzer_pin, 1);
    esp_err_t err = esp_timer_start_once(off_timer, (uint64_t)ms * 1000);
    if (err != ESP_OK) {
        switch_off(NULL);
    }
    return err;
}
