#include "keypad.h"

#include "esp_rom_sys.h"

#define KEYPAD_DEBOUNCE_MS 30

static const char keymap[KEYPAD_ROWS][KEYPAD_COLS] = {
    {'1', '2', '3'},
    {'4', '5', '6'},
    {'7', '8', '9'},
    {'*', '0', '#'},
};

static keypad_pins_t pins;
static char candidate;
static char stable;
static uint32_t since_ms;

esp_err_t keypad_init(const keypad_pins_t *p) {
    pins = *p;
    //rows are open drain, two pressed keys can never short two driven pins
    for (int r = 0; r < KEYPAD_ROWS; r++) {
        gpio_set_level(pins.rows[r], 1);
        gpio_config_t io = {
            .pin_bit_mask = 1ULL << pins.rows[r],
            .mode = GPIO_MODE_OUTPUT_OD,
            .pull_up_en = GPIO_PULLUP_DISABLE,
            .pull_down_en = GPIO_PULLDOWN_DISABLE,
            .intr_type = GPIO_INTR_DISABLE,
        };
        esp_err_t err = gpio_config(&io);
        if (err != ESP_OK) {
            return err;
        }
    }
    for (int c = 0; c < KEYPAD_COLS; c++) {
        gpio_config_t io = {
            .pin_bit_mask = 1ULL << pins.cols[c],
            .mode = GPIO_MODE_INPUT,
            .pull_up_en = GPIO_PULLUP_ENABLE,
            .pull_down_en = GPIO_PULLDOWN_DISABLE,
            .intr_type = GPIO_INTR_DISABLE,
        };
        esp_err_t err = gpio_config(&io);
        if (err != ESP_OK) {
            return err;
        }
    }
    return ESP_OK;
}

static char scan(void) {
    char found = 0;
    for (int r = 0; r < KEYPAD_ROWS && found == 0; r++) {
        gpio_set_level(pins.rows[r], 0);
        esp_rom_delay_us(10);
        for (int c = 0; c < KEYPAD_COLS; c++) {
            if (gpio_get_level(pins.cols[c]) == 0) {
                found = keymap[r][c];
                break;
            }
        }
        gpio_set_level(pins.rows[r], 1);
    }
    return found;
}

char keypad_poll(uint32_t now_ms) {
    char raw = scan();
    if (raw != candidate) {
        candidate = raw;
        since_ms = now_ms;
        return 0;
    }
    if (raw != stable && now_ms - since_ms >= KEYPAD_DEBOUNCE_MS) {
        stable = raw;
        //a release makes stable 0, so only presses are returned
        return stable;
    }
    return 0;
}
