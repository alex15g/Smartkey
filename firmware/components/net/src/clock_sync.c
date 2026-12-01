#include "clock_sync.h"

#include <stdatomic.h>
#include <sys/time.h>

#include "esp_log.h"
#include "esp_netif_sntp.h"
#include "esp_timer.h"

//an answer from before this firmware was written is not a real time, 2026-01-01
#define MIN_VALID_EPOCH_S 1767225600

static const char *TAG = "clock";

static atomic_bool synced;

static void on_sync(struct timeval *tv) {
    bool valid = tv->tv_sec >= MIN_VALID_EPOCH_S;
    if (valid != atomic_exchange(&synced, valid)) {
        ESP_LOGI(TAG, "clock %s", valid ? "synced" : "not valid");
    }
}

esp_err_t clock_sync_start(const char *server) {
    esp_sntp_config_t cfg = ESP_NETIF_SNTP_DEFAULT_CONFIG(server);
    cfg.sync_cb = on_sync;
    return esp_netif_sntp_init(&cfg);
}

bool clock_synced(void) {
    return atomic_load(&synced);
}

int64_t clock_now_ms(void) {
    struct timeval tv;
    gettimeofday(&tv, NULL);
    return (int64_t)tv.tv_sec * 1000 + tv.tv_usec / 1000;
}

int64_t clock_mono_ms(void) {
    return esp_timer_get_time() / 1000;
}
