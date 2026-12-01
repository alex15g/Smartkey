#include "wifi_link.h"

#include <stdatomic.h>
#include <string.h>

#include "backoff.h"
#include "clock_sync.h"
#include "esp_event.h"
#include "esp_log.h"
#include "esp_netif.h"
#include "esp_wifi.h"
#include "secure_wipe.h"

#define RECONNECT_MIN_MS 1000
#define RECONNECT_MAX_MS 60000

static const char *TAG = "wifi";

static atomic_bool up;
static backoff_t backoff;
static atomic_bool retry_pending;
static atomic_uint retry_at_ms;

static void connect_after(uint32_t delay_ms) {
    atomic_store(&retry_at_ms, (unsigned)clock_mono_ms() + delay_ms);
    atomic_store(&retry_pending, true);
}

static void schedule_reconnect(int reason) {
    uint32_t delay_ms = backoff_next(&backoff);
    ESP_LOGW(TAG, "disconnected (reason %d), retry in %lu ms", reason, (unsigned long)delay_ms);
    connect_after(delay_ms);
}

//not in an esp_timer callback, that task also switches the lock coil off
void wifi_link_service(void) {
    //signed difference keeps working when the ms counter wraps
    if (atomic_load(&retry_pending) && (int32_t)((unsigned)clock_mono_ms() - atomic_load(&retry_at_ms)) >= 0) {
        atomic_store(&retry_pending, false);
        if (esp_wifi_connect() != ESP_OK) {
            //a refused call sends no disconnect event
            connect_after(RECONNECT_MIN_MS);
        }
    }
}

static void on_wifi(void *arg, esp_event_base_t base, int32_t id, void *data) {
    (void)arg;
    (void)base;
    if (id == WIFI_EVENT_STA_START) {
        connect_after(0);
    } else if (id == WIFI_EVENT_STA_DISCONNECTED) {
        const wifi_event_sta_disconnected_t *event = data;
        atomic_store(&up, false);
        schedule_reconnect(event->reason);
    }
}

static void on_ip(void *arg, esp_event_base_t base, int32_t id, void *data) {
    (void)arg;
    (void)base;
    (void)data;
    if (id == IP_EVENT_STA_GOT_IP) {
        backoff_reset(&backoff);
        atomic_store(&up, true);
        ESP_LOGI(TAG, "connected");
    } else if (id == IP_EVENT_STA_LOST_IP) {
        atomic_store(&up, false);
    }
}

static esp_err_t station_start(const char *ssid, const char *pass) {
    wifi_config_t cfg = {0};
    //both fields are fixed size and need no terminator when full
    memcpy(cfg.sta.ssid, ssid, strnlen(ssid, sizeof(cfg.sta.ssid)));
    memcpy(cfg.sta.password, pass, strnlen(pass, sizeof(cfg.sta.password)));
    cfg.sta.threshold.authmode = pass[0] == '\0' ? WIFI_AUTH_OPEN : WIFI_AUTH_WPA2_PSK;
    cfg.sta.sae_pwe_h2e = WPA3_SAE_PWE_BOTH;

    esp_err_t err = esp_wifi_set_mode(WIFI_MODE_STA);
    if (err == ESP_OK) {
        err = esp_wifi_set_config(WIFI_IF_STA, &cfg);
    }
    secure_wipe(&cfg, sizeof(cfg));
    if (err == ESP_OK) {
        err = esp_wifi_start();
    }
    return err;
}

esp_err_t wifi_link_start(const char *ssid, const char *pass) {
    backoff_init(&backoff, RECONNECT_MIN_MS, RECONNECT_MAX_MS);
    esp_err_t err = esp_netif_init();

    if (err == ESP_OK) {
        err = esp_event_loop_create_default();
    }
    if (err != ESP_OK) {
        return err;
    }
    if (esp_netif_create_default_wifi_sta() == NULL) {
        return ESP_ERR_NO_MEM;
    }
    const wifi_init_config_t init = WIFI_INIT_CONFIG_DEFAULT();
    err = esp_wifi_init(&init);
    if (err == ESP_OK) {
        //the credentials live only in our own nvs namespace
        err = esp_wifi_set_storage(WIFI_STORAGE_RAM);
    }
    if (err == ESP_OK) {
        err = esp_event_handler_register(WIFI_EVENT, ESP_EVENT_ANY_ID, on_wifi, NULL);
    }
    if (err == ESP_OK) {
        err = esp_event_handler_register(IP_EVENT, ESP_EVENT_ANY_ID, on_ip, NULL);
    }
    if (err == ESP_OK) {
        err = station_start(ssid, pass);
    }
    return err;
}

bool wifi_link_up(void) {
    return atomic_load(&up);
}
