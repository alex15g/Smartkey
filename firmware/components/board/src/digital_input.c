#include "digital_input.h"

#include "esp_rom_sys.h"

esp_err_t digital_input_init(digital_input_t *input, gpio_num_t pin, uint32_t debounce_ms, uint32_t now_ms) {
    gpio_config_t io = {
        .pin_bit_mask = 1ULL << pin,
        .mode = GPIO_MODE_INPUT,
        .pull_up_en = GPIO_PULLUP_ENABLE,
        .pull_down_en = GPIO_PULLDOWN_DISABLE,
        .intr_type = GPIO_INTR_DISABLE,
    };
    esp_err_t err = gpio_config(&io);
    if (err != ESP_OK) {
        return err;
    }
    input->pin = pin;
    //let the pull-up settle before the first read
    esp_rom_delay_us(20);
    debounce_init(&input->db, gpio_get_level(pin) == 0, debounce_ms, now_ms);
    return ESP_OK;
}

bool digital_input_poll(digital_input_t *input, uint32_t now_ms) {
    return debounce_update(&input->db, gpio_get_level(input->pin) == 0, now_ms);
}

bool digital_input_active(const digital_input_t *input) {
    return input->db.stable;
}
