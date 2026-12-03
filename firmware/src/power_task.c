#include "power_task.h"

#include <stdatomic.h>
#include <stdio.h>

#include "app_config.h"
#include "board_pins.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "power_adc.h"
#include "power_monitor.h"

static const char *TAG = "power";

static const power_calibration_t MAINS_CAL = {
    .top_ohm = POWER_MAINS_DIVIDER_TOP_OHM,
    .bottom_ohm = POWER_MAINS_DIVIDER_BOTTOM_OHM,
    .gain = POWER_MAINS_GAIN,
    .offset_mv = POWER_MAINS_OFFSET_MV,
};
static const power_calibration_t BATTERY_CAL = {
    .top_ohm = POWER_BATTERY_DIVIDER_TOP_OHM,
    .bottom_ohm = POWER_BATTERY_DIVIDER_BOTTOM_OHM,
    .gain = POWER_BATTERY_GAIN,
    .offset_mv = POWER_BATTERY_OFFSET_MV,
};

//one filtered reading with the steps behind it, the steps are only for the calibration log
typedef struct {
    power_reading_t reading;
    uint32_t raw;
    uint32_t pin_mv;
    //divider ratio only, before gain and offset
    uint32_t divided_mv;
} line_sample_t;

static power_report_fn report;
static power_adc_input_t mains_input;
static power_adc_input_t battery_input;
//used only in the power task
static power_monitor_t monitor;
//read by the app task for the screen
static atomic_bool mains_lost;
static atomic_bool battery_low;

static uint32_t now_ms(void) {
    return (uint32_t)(esp_timer_get_time() / 1000);
}

static line_sample_t read_line(const power_adc_input_t *input, const power_calibration_t *cal) {
    uint32_t raw[POWER_SAMPLES];
    uint32_t pin[POWER_SAMPLES];
    line_sample_t sample = {0};
    if (!power_adc_sample(input, raw, pin, POWER_SAMPLES) || !power_filter_mv(raw, POWER_SAMPLES, &sample.raw) ||
        !power_filter_mv(pin, POWER_SAMPLES, &sample.pin_mv)) {
        return sample;
    }
    sample.divided_mv = power_rail_mv(sample.pin_mv, cal->top_ohm, cal->bottom_ohm, 1000);
    sample.reading.mv = power_calibrated_mv(sample.pin_mv, cal);
    sample.reading.valid = true;
    return sample;
}

//"12.04 V"
static void volts(uint32_t mv, char *out, size_t size) {
    snprintf(out, size, "%lu.%02lu V", (unsigned long)(mv / 1000), (unsigned long)(mv % 1000 / 10));
}

//"12.04 V", or "unknown" after a read error
static void reading_volts(power_reading_t reading, char *out, size_t size) {
    if (!reading.valid) {
        snprintf(out, size, "unknown");
        return;
    }
    volts(reading.mv, out, size);
}

static void log_errors(const char *name, const power_line_t *line, bool failing, bool was_failing,
                       power_reading_t reading) {
    if (failing) {
        ESP_LOGE(TAG, "%s reading failed %lu times in a row, the power state stays as it was", name,
                 (unsigned long)line->errors);
    } else if (!reading.valid && line->errors < POWER_ERROR_LIMIT) {
        ESP_LOGW(TAG, "%s reading failed, the power state stays as it was", name);
    } else if (reading.valid && was_failing) {
        ESP_LOGI(TAG, "%s readings are back", name);
    }
}

static void apply(const power_changes_t *changes, power_reading_t mains, power_reading_t battery) {
    char text[16];
    if (changes->sensors_off) {
        ESP_LOGW(TAG, "power sensors look disconnected (mains and battery near 0 V), no power events until they read");
    }
    if (changes->sensors_back) {
        ESP_LOGI(TAG, "power sensors read again");
    }
    if (changes->lost || changes->restored) {
        atomic_store(&mains_lost, changes->lost);
        reading_volts(mains, text, sizeof(text));
        ESP_LOGW(TAG, "mains %s, %s", changes->lost ? "lost" : "restored", text);
        report(changes->lost ? DEVICE_EVENT_POWER_LOST : DEVICE_EVENT_POWER_RESTORED,
               changes->lost ? "POWER_LOST" : "POWER_RESTORED");
    }
    if (changes->battery_low || changes->battery_ok) {
        atomic_store(&battery_low, changes->battery_low);
        reading_volts(battery, text, sizeof(text));
        ESP_LOGW(TAG, "battery %s, %s", changes->battery_low ? "low" : "good again", text);
        if (changes->battery_low) {
            report(DEVICE_EVENT_BATTERY_LOW, "BATTERY_LOW");
        }
    }
}

//"mains 13.42 V (divider 13.38 V, pin 582 mV, adc 1702)"
static void describe(const char *name, const line_sample_t *sample, char *out, size_t size) {
    if (!sample->reading.valid) {
        snprintf(out, size, "%s unknown", name);
        return;
    }
    char rail[16];
    char divided[16];
    volts(sample->reading.mv, rail, sizeof(rail));
    volts(sample->divided_mv, divided, sizeof(divided));
    snprintf(out, size, "%s %s (divider %s, pin %lu mV, adc %lu)", name, rail, divided,
             (unsigned long)sample->pin_mv, (unsigned long)sample->raw);
}

//only with POWER_DEBUG_LOG, the voltages are not secret
static void log_calibration(const line_sample_t *mains, const line_sample_t *battery) {
    char mains_text[80];
    char battery_text[80];
    describe("mains", mains, mains_text, sizeof(mains_text));
    if (POWER_BATTERY_ENABLED) {
        describe("battery", battery, battery_text, sizeof(battery_text));
    } else {
        snprintf(battery_text, sizeof(battery_text), "battery not configured");
    }
    ESP_LOGI(TAG, "calibration: %s; %s", mains_text, battery_text);
}

static void power_task(void *arg) {
    (void)arg;
    TickType_t wake = xTaskGetTickCount();
    uint32_t logged_ms = now_ms() - POWER_DEBUG_LOG_MS;
    for (;;) {
        uint32_t now = now_ms();
        bool mains_was_failing = monitor.mains.errors >= POWER_ERROR_LIMIT;
        bool battery_was_failing = monitor.battery.errors >= POWER_ERROR_LIMIT;
        line_sample_t mains = read_line(&mains_input, &MAINS_CAL);
        line_sample_t battery = {0};
        if (POWER_BATTERY_ENABLED) {
            battery = read_line(&battery_input, &BATTERY_CAL);
        }
        power_changes_t changes = power_monitor_update(&monitor, mains.reading, battery.reading, now);
        log_errors("mains", &monitor.mains, changes.mains_failing, mains_was_failing, mains.reading);
        if (POWER_BATTERY_ENABLED) {
            log_errors("battery", &monitor.battery, changes.battery_failing, battery_was_failing, battery.reading);
        }
        apply(&changes, mains.reading, battery.reading);
        if (POWER_DEBUG_LOG && now - logged_ms >= POWER_DEBUG_LOG_MS) {
            logged_ms = now;
            log_calibration(&mains, &battery);
        }
        vTaskDelayUntil(&wake, pdMS_TO_TICKS(POWER_SAMPLE_MS));
    }
}

esp_err_t power_task_start(power_report_fn report_fn) {
    if (report_fn == NULL) {
        return ESP_ERR_INVALID_ARG;
    }
    if (!POWER_MAINS_ENABLED) {
        ESP_LOGI(TAG, "power monitoring is off (POWER_MAINS_ENABLED false), no power events");
        return ESP_ERR_NOT_SUPPORTED;
    }
    report = report_fn;
    esp_err_t err = power_adc_init();
    if (err == ESP_OK) {
        err = power_adc_add(PIN_POWER_MAINS, &mains_input);
    }
    if (err == ESP_OK && POWER_BATTERY_ENABLED) {
        err = power_adc_add(PIN_POWER_BATTERY, &battery_input);
    }
    if (err != ESP_OK) {
        return err;
    }
    const power_config_t cfg = {
        .mains = {.low_mv = POWER_MAINS_LOST_MV, .high_mv = POWER_MAINS_RESTORED_MV,
                  .low_ms = POWER_MAINS_LOST_MS, .high_ms = POWER_MAINS_RESTORED_MS},
        .battery = {.low_mv = POWER_BATTERY_LOW_MV, .high_mv = POWER_BATTERY_OK_MV,
                    .low_ms = POWER_BATTERY_LOW_MS, .high_ms = POWER_BATTERY_OK_MS},
        .battery_enabled = POWER_BATTERY_ENABLED,
        .error_limit = POWER_ERROR_LIMIT,
        .sensors_off_mv = POWER_SENSORS_OFF_MV,
    };
    power_monitor_init(&monitor, &cfg, now_ms());
    if (POWER_DEBUG_LOG) {
        ESP_LOGW(TAG, "POWER_DEBUG_LOG is on, set it back to false after the calibration");
    }
    if (xTaskCreate(power_task, "power", POWER_TASK_STACK, NULL, POWER_TASK_PRIORITY, NULL) != pdPASS) {
        return ESP_ERR_NO_MEM;
    }
    return ESP_OK;
}

bool power_task_mains_lost(void) {
    return atomic_load(&mains_lost);
}

bool power_task_battery_low(void) {
    return atomic_load(&battery_low);
}
