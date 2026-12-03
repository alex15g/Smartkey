#include "clock_sync.h"

#include <stdatomic.h>
#include <sys/time.h>

#include "esp_log.h"
#include "esp_netif_sntp.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "time_source.h"

//an answer from before this firmware was written is not a real time, 2026-01-01
#define MIN_VALID_EPOCH_S 1767225600

static const char *TAG = "clock";

//written by the sntp task and the mqtt task, read by every task
static portMUX_TYPE lock = portMUX_INITIALIZER_UNLOCKED;
static time_source_t source;
static atomic_bool sntp_logged;
static atomic_bool backend_logged;
static atomic_bool refusal_logged[TIME_BACKEND_JUMP_BACK + 1];

//the source is logged once, never the time itself
static void log_source(time_source_kind_t kind) {
    if (kind == TIME_SOURCE_SNTP && !atomic_exchange(&sntp_logged, true)) {
        ESP_LOGI(TAG, "clock source sntp");
    } else if (kind == TIME_SOURCE_BACKEND && !atomic_exchange(&backend_logged, true)) {
        ESP_LOGI(TAG, "clock source backend, sntp has not answered");
    }
}

static void log_refusal(time_backend_result_t result) {
    static const char *why[] = {
        [TIME_BACKEND_TOO_OLD] = "older than the firmware build date",
        [TIME_BACKEND_OUT_OF_RANGE] = "out of range",
        [TIME_BACKEND_JUMP_BACK] = "a large jump back",
    };
    if (result >= TIME_BACKEND_TOO_OLD && !atomic_exchange(&refusal_logged[result], true)) {
        ESP_LOGW(TAG, "backend time refused: %s", why[result]);
    }
}

//the build date of this file, never earlier than the fixed lower bound
static int64_t min_backend_epoch_s(void) {
    int64_t built = time_source_date_epoch(__DATE__);
    return built > MIN_VALID_EPOCH_S ? built : MIN_VALID_EPOCH_S;
}

static void on_sync(struct timeval *tv) {
    bool valid = tv->tv_sec >= MIN_VALID_EPOCH_S;
    taskENTER_CRITICAL(&lock);
    time_source_set_sntp(&source, valid);
    time_source_kind_t kind = time_source_kind(&source);
    taskEXIT_CRITICAL(&lock);
    if (!valid) {
        ESP_LOGW(TAG, "sntp answer is not a valid time, ignored");
    }
    log_source(kind);
}

esp_err_t clock_sync_start(const char *server) {
    esp_sntp_config_t cfg = ESP_NETIF_SNTP_DEFAULT_CONFIG(server);
    cfg.sync_cb = on_sync;
    return esp_netif_sntp_init(&cfg);
}

void clock_sync_backend(int64_t epoch_s) {
    int64_t min_epoch_s = min_backend_epoch_s();
    int64_t mono_ms = clock_mono_ms();
    taskENTER_CRITICAL(&lock);
    time_backend_result_t result = time_source_set_backend(&source, epoch_s, min_epoch_s, mono_ms);
    time_source_kind_t kind = time_source_kind(&source);
    taskEXIT_CRITICAL(&lock);
    if (result == TIME_BACKEND_ACCEPTED) {
        log_source(kind);
    } else {
        log_refusal(result);
    }
}

bool clock_synced(void) {
    taskENTER_CRITICAL(&lock);
    bool synced = time_source_kind(&source) != TIME_SOURCE_NONE;
    taskEXIT_CRITICAL(&lock);
    return synced;
}

int64_t clock_now_ms(void) {
    struct timeval tv;
    gettimeofday(&tv, NULL);
    int64_t system_ms = (int64_t)tv.tv_sec * 1000 + tv.tv_usec / 1000;
    int64_t mono_ms = clock_mono_ms();
    taskENTER_CRITICAL(&lock);
    const time_source_t now = source;
    taskEXIT_CRITICAL(&lock);
    return time_source_now_ms(&now, mono_ms, system_ms);
}

int64_t clock_mono_ms(void) {
    return esp_timer_get_time() / 1000;
}
