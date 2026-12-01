#include "rfid_service.h"

#include <stdatomic.h>

#include "esp_log.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "rc522.h"
#include "secure_wipe.h"

#define RFID_TASK_STACK 4096
//below everything that keeps the box working
#define RFID_TASK_PRIORITY 1
#define HEALTH_CHECK_MS 2000
#define RETRY_DELAY_MS 10000

static const char *TAG = "rfid";

static rfid_service_config_t config;
static atomic_bool missing;
//used only in the rfid task, kept over a reset of the chip so a card left on it is not reported again
static card_filter_t filter;
static portMUX_TYPE mux = portMUX_INITIALIZER_UNLOCKED;
//the uid waits here and not in a queue, so no copy of it is left behind
static rfid_uid_t waiting;

static uint32_t now_ms(void) {
    return (uint32_t)(esp_timer_get_time() / 1000);
}

static void set_waiting(const rfid_uid_t *uid) {
    taskENTER_CRITICAL(&mux);
    waiting = *uid;
    taskEXIT_CRITICAL(&mux);
}

bool rfid_service_take(rfid_uid_t *out) {
    taskENTER_CRITICAL(&mux);
    *out = waiting;
    secure_wipe(&waiting, sizeof(waiting));
    taskEXIT_CRITICAL(&mux);
    return out->len > 0;
}

bool rfid_service_missing(void) {
    return atomic_load(&missing);
}

//the uid is never logged, only its length
static void deliver(const rfid_uid_t *uid) {
    ESP_LOGI(TAG, "card read, uid of %u bytes", (unsigned)uid->len);
    set_waiting(uid);
    if (!config.on_card()) {
        rfid_uid_t dropped;
        rfid_service_take(&dropped);
        secure_wipe(&dropped, sizeof(dropped));
    }
}

//returns when the reader stopped answering
static void poll_cards(void) {
    uint32_t checked_ms = now_ms();
    for (;;) {
        rfid_uid_t uid;
        rfid_status_t status = iso14443a_read_uid(rc522_transceive, &uid);
        if (card_filter_update(&filter, status, &uid, now_ms())) {
            deliver(&uid);
        }
        secure_wipe(&uid, sizeof(uid));
        if (now_ms() - checked_ms >= HEALTH_CHECK_MS) {
            if (!rc522_alive()) {
                break;
            }
            checked_ms = now_ms();
        }
        vTaskDelay(pdMS_TO_TICKS(config.poll_ms));
    }
}

static bool connect(uint8_t *version) {
    rc522_spi_hard_reset();
    return rc522_init(rc522_spi_bus(), version);
}

static void report_missing(uint8_t version) {
    //one line for each loss, the retries are silent
    if (!atomic_exchange(&missing, true)) {
        ESP_LOGW(TAG, "rc522 does not answer (version 0x%02X), running with the keypad only", version);
    }
}

static void rfid_task(void *arg) {
    (void)arg;
    esp_err_t err = rc522_spi_start(&config.pins);
    if (err != ESP_OK) {
        atomic_store(&missing, true);
        ESP_LOGW(TAG, "spi not started (%s), running with the keypad only", esp_err_to_name(err));
        vTaskDelete(NULL);
        return;
    }
    card_filter_init(&filter, &config.filter);
    bool announced = false;
    for (;;) {
        uint8_t version;
        if (!connect(&version)) {
            report_missing(version);
            announced = false;
            vTaskDelay(pdMS_TO_TICKS(RETRY_DELAY_MS));
            continue;
        }
        atomic_store(&missing, false);
        if (!announced) {
            ESP_LOGI(TAG, "rc522 ready, version 0x%02X", version);
            announced = true;
        }
        poll_cards();
    }
}

esp_err_t rfid_service_start(const rfid_service_config_t *cfg) {
    if (cfg == NULL || cfg->on_card == NULL || cfg->poll_ms == 0) {
        return ESP_ERR_INVALID_ARG;
    }
    config = *cfg;
    if (xTaskCreate(rfid_task, "rfid", RFID_TASK_STACK, NULL, RFID_TASK_PRIORITY, NULL) != pdPASS) {
        atomic_store(&missing, true);
        return ESP_ERR_NO_MEM;
    }
    return ESP_OK;
}
