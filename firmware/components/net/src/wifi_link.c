#include "wifi_link.h"

#include <stdatomic.h>
#include <string.h>

#include "backoff.h"
#include "clock_sync.h"
#include "esp_event.h"
#include "esp_log.h"
#include "esp_netif.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "lwip/dns.h"
#include "lwip/tcpip.h"
#include "secure_wipe.h"

#define RECONNECT_MIN_MS 1000
#define RECONNECT_MAX_MS 60000

static const char *TAG = "wifi";

static atomic_bool up;
static backoff_t backoff;
static atomic_bool retry_pending;
static atomic_uint retry_at_ms;

//the passwords stay in ram so the box can change the network without a reboot
static wifi_config_t networks[2];
//changed by the wifi events, the net task and the console request, the critical sections are short
static portMUX_TYPE lock = portMUX_INITIALIZER_UNLOCKED;
static wifi_select_t select_state;
//the network whose config the driver has, written only by the net task
static atomic_int applied_net;
//the network of the current link, valid while up is true
static atomic_int connected_net;

static const char *net_name(wifi_net_t net) {
    return net == WIFI_NET_PRIMARY ? "primary" : "backup";
}

static void connect_after(uint32_t delay_ms) {
    atomic_store(&retry_at_ms, (unsigned)clock_mono_ms() + delay_ms);
    atomic_store(&retry_pending, true);
}

static void schedule_reconnect(int reason) {
    taskENTER_CRITICAL(&lock);
    bool switched = wifi_select_failed(&select_state);
    wifi_net_t next = wifi_select_current(&select_state);
    taskEXIT_CRITICAL(&lock);
    //the first attempt on the other network is not delayed by the failures of the previous one
    uint32_t delay_ms = switched ? RECONNECT_MIN_MS : backoff_next(&backoff);
    if (switched) {
        ESP_LOGW(TAG, "disconnected (reason %d), %d failed attempts, trying the %s network in %lu ms", reason,
                 WIFI_SELECT_ATTEMPTS, net_name(next), (unsigned long)delay_ms);
    } else {
        ESP_LOGW(TAG, "disconnected (reason %d), retry in %lu ms", reason, (unsigned long)delay_ms);
    }
    connect_after(delay_ms);
}

static wifi_net_t wanted_net(void) {
    taskENTER_CRITICAL(&lock);
    wifi_net_t net = wifi_select_current(&select_state);
    taskEXIT_CRITICAL(&lock);
    return net;
}

//runs in the lwip task, the cache is shared by both networks
static void clear_dns(void *arg) {
    (void)arg;
    dns_clear_cache();
}

static void try_connect(void) {
    wifi_net_t net = wanted_net();
    if (net != (wifi_net_t)atomic_load(&applied_net)) {
        if (esp_wifi_set_config(WIFI_IF_STA, &networks[net]) != ESP_OK) {
            connect_after(RECONNECT_MIN_MS);
            return;
        }
        atomic_store(&applied_net, (int)net);
        //a name such as laptop.local resolves to another address on the other network
        if (tcpip_callback(clear_dns, NULL) != ERR_OK) {
            ESP_LOGW(TAG, "dns cache not cleared");
        }
        ESP_LOGI(TAG, "using the %s network", net_name(net));
    }
    if (esp_wifi_connect() != ESP_OK) {
        //a refused call sends no disconnect event
        connect_after(RECONNECT_MIN_MS);
    }
}

//not in an esp_timer callback, that task also switches the lock coil off
void wifi_link_service(void) {
    //signed difference keeps working when the ms counter wraps
    if (atomic_load(&retry_pending) && (int32_t)((unsigned)clock_mono_ms() - atomic_load(&retry_at_ms)) >= 0) {
        atomic_store(&retry_pending, false);
        try_connect();
    }
}

void wifi_link_broker(bool session_up) {
    taskENTER_CRITICAL(&lock);
    bool leave = wifi_select_broker(&select_state, session_up, clock_mono_ms());
    wifi_net_t next = wifi_select_current(&select_state);
    taskEXIT_CRITICAL(&lock);
    if (leave) {
        ESP_LOGW(TAG, "no broker for %d s, trying the %s network", WIFI_SELECT_BROKER_WAIT_MS / 1000, net_name(next));
        //the disconnect event schedules the attempt on the other network
        esp_wifi_disconnect();
    }
}

bool wifi_link_force(wifi_select_mode_t mode) {
    bool leave;
    taskENTER_CRITICAL(&lock);
    bool accepted = wifi_select_force(&select_state, mode, clock_mono_ms(), &leave);
    taskEXIT_CRITICAL(&lock);
    if (leave) {
        //also stops an attempt on the old network; without a disconnect event the retry below starts the new one
        esp_wifi_disconnect();
        connect_after(RECONNECT_MIN_MS);
    }
    return accepted;
}

wifi_select_mode_t wifi_link_mode(void) {
    taskENTER_CRITICAL(&lock);
    wifi_select_mode_t mode = wifi_select_mode(&select_state);
    taskEXIT_CRITICAL(&lock);
    return mode;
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
        taskENTER_CRITICAL(&lock);
        wifi_select_connected(&select_state, clock_mono_ms());
        taskEXIT_CRITICAL(&lock);
        //the config the driver really used, not the one asked for meanwhile
        wifi_net_t net = (wifi_net_t)atomic_load(&applied_net);
        atomic_store(&connected_net, (int)net);
        atomic_store(&up, true);
        ESP_LOGI(TAG, "connected to the %s network", net_name(net));
    } else if (id == IP_EVENT_STA_LOST_IP) {
        atomic_store(&up, false);
    }
}

static void fill_network(wifi_config_t *cfg, const char *ssid, const char *pass) {
    secure_wipe(cfg, sizeof(*cfg));
    //both fields are fixed size and need no terminator when full
    memcpy(cfg->sta.ssid, ssid, strnlen(ssid, sizeof(cfg->sta.ssid)));
    memcpy(cfg->sta.password, pass, strnlen(pass, sizeof(cfg->sta.password)));
    cfg->sta.threshold.authmode = pass[0] == '\0' ? WIFI_AUTH_OPEN : WIFI_AUTH_WPA2_PSK;
    cfg->sta.sae_pwe_h2e = WPA3_SAE_PWE_BOTH;
}

static esp_err_t station_start(void) {
    esp_err_t err = esp_wifi_set_mode(WIFI_MODE_STA);
    if (err == ESP_OK) {
        err = esp_wifi_set_config(WIFI_IF_STA, &networks[WIFI_NET_PRIMARY]);
    }
    atomic_store(&applied_net, (int)WIFI_NET_PRIMARY);
    if (err == ESP_OK) {
        err = esp_wifi_start();
    }
    return err;
}

esp_err_t wifi_link_start(const wifi_link_config_t *cfg) {
    backoff_init(&backoff, RECONNECT_MIN_MS, RECONNECT_MAX_MS);
    bool has_backup = cfg->backup_ssid != NULL && cfg->backup_ssid[0] != '\0';
    fill_network(&networks[WIFI_NET_PRIMARY], cfg->ssid, cfg->pass);
    if (has_backup) {
        fill_network(&networks[WIFI_NET_BACKUP], cfg->backup_ssid, cfg->backup_pass);
    }
    wifi_select_init(&select_state, has_backup);
    if (has_backup) {
        ESP_LOGI(TAG, "backup network configured");
    }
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
        err = station_start();
    }
    return err;
}

bool wifi_link_up(void) {
    return atomic_load(&up);
}

wifi_net_t wifi_link_network(void) {
    return (wifi_net_t)atomic_load(&connected_net);
}
