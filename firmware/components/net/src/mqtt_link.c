#include "mqtt_link.h"

#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#include "esp_log.h"
#include "messages.h"
#include "mqtt_client.h"
#include "secure_wipe.h"

#define QOS 1
#define KEEPALIVE_S 30
#define RX_BUFFER_SIZE 2048
#define TX_BUFFER_SIZE 1024
#define MQTT_TASK_STACK 7168
//a larger command is ignored, the backend lists at most a few kilobytes of codes
#define COMMAND_MAX 16384

static const char *TAG = "mqtt";

static esp_mqtt_client_handle_t client;
static char topics[CHANNEL_COUNT][TOPIC_MAX];
static void (*command_cb)(const char *payload, size_t len);
static void (*published_cb)(int msg_id);
static atomic_bool up;
static atomic_uint session;
//kept to build the uri again when the wifi network and with it the broker host changes
static bool use_tls;
static uint16_t broker_port;

//a long message arrives in several parts, used only in the mqtt task
static char *pending;
static size_t pending_len;

static void drop_pending(void) {
    if (pending != NULL) {
        //code lists carry verifiers that are treated as secrets
        secure_wipe(pending, pending_len);
        free(pending);
        pending = NULL;
    }
}

static bool is_commands_topic(const esp_mqtt_event_t *event) {
    size_t len = strlen(topics[CHANNEL_COMMANDS]);
    return event->topic_len == (int)len && memcmp(event->topic, topics[CHANNEL_COMMANDS], len) == 0;
}

static void on_first_part(const esp_mqtt_event_t *event) {
    drop_pending();
    if (!is_commands_topic(event) || event->total_data_len <= 0) {
        return;
    }
    if (event->total_data_len > COMMAND_MAX) {
        ESP_LOGW(TAG, "command too large, %d bytes ignored", event->total_data_len);
        return;
    }
    pending_len = (size_t)event->total_data_len;
    pending = malloc(pending_len);
    if (pending == NULL) {
        ESP_LOGW(TAG, "no memory for a command");
    }
}

static void on_data(const esp_mqtt_event_t *event) {
    if (event->current_data_offset == 0) {
        on_first_part(event);
    }
    if (pending == NULL) {
        return;
    }
    size_t offset = (size_t)event->current_data_offset;
    size_t len = (size_t)event->data_len;
    if (offset > pending_len || len > pending_len - offset) {
        drop_pending();
        return;
    }
    memcpy(pending + offset, event->data, len);
    if (offset + len == pending_len) {
        command_cb(pending, pending_len);
        drop_pending();
    }
}

static void on_event(void *arg, esp_event_base_t base, int32_t id, void *data) {
    (void)arg;
    (void)base;
    const esp_mqtt_event_t *event = data;
    switch (id) {
    case MQTT_EVENT_CONNECTED:
        atomic_fetch_add(&session, 1);
        atomic_store(&up, true);
        ESP_LOGI(TAG, "connected");
        break;
    case MQTT_EVENT_DISCONNECTED:
        atomic_store(&up, false);
        drop_pending();
        ESP_LOGW(TAG, "disconnected");
        break;
    case MQTT_EVENT_DATA:
        on_data(event);
        break;
    case MQTT_EVENT_PUBLISHED:
        published_cb(event->msg_id);
        break;
    default:
        break;
    }
}

static const char *or_null(const char *text) {
    return text == NULL || text[0] == '\0' ? NULL : text;
}

static esp_err_t client_create(const mqtt_link_config_t *cfg, const char *uri) {
    const esp_mqtt_client_config_t mqtt_cfg = {
        .broker.address.uri = uri,
        .broker.verification.certificate = cfg->tls ? cfg->ca_pem : NULL,
        .credentials.client_id = cfg->device_id,
        .credentials.username = or_null(cfg->user),
        .credentials.authentication.password = or_null(cfg->pass),
        .session.disable_clean_session = true,
        .session.keepalive = KEEPALIVE_S,
        .session.last_will.topic = topics[CHANNEL_STATUS],
        .session.last_will.msg = LAST_WILL_PAYLOAD,
        .session.last_will.qos = QOS,
        .session.last_will.retain = 1,
        .buffer.size = RX_BUFFER_SIZE,
        .buffer.out_size = TX_BUFFER_SIZE,
        .task.stack_size = MQTT_TASK_STACK,
    };
    client = esp_mqtt_client_init(&mqtt_cfg);
    return client == NULL ? ESP_FAIL : ESP_OK;
}

esp_err_t mqtt_link_start(const mqtt_link_config_t *cfg) {
    if (cfg->on_command == NULL || cfg->on_published == NULL || (cfg->tls && cfg->ca_pem == NULL)) {
        return ESP_ERR_INVALID_ARG;
    }
    char uri[MQTT_URI_MAX];
    if (!mqtt_uri_build(uri, sizeof(uri), cfg->tls, cfg->host, cfg->port)) {
        return ESP_ERR_INVALID_ARG;
    }
    for (int c = 0; c < CHANNEL_COUNT; c++) {
        if (!topic_build(topics[c], sizeof(topics[c]), cfg->device_id, (channel_t)c)) {
            return ESP_ERR_INVALID_ARG;
        }
    }
    command_cb = cfg->on_command;
    published_cb = cfg->on_published;
    use_tls = cfg->tls;
    broker_port = cfg->port;

    esp_err_t err = client_create(cfg, uri);
    if (err == ESP_OK) {
        err = esp_mqtt_client_register_event(client, ESP_EVENT_ANY_ID, on_event, NULL);
    }
    if (err == ESP_OK) {
        err = esp_mqtt_client_start(client);
    }
    return err;
}

esp_err_t mqtt_link_set_host(const char *host) {
    char uri[MQTT_URI_MAX];
    if (client == NULL || !mqtt_uri_build(uri, sizeof(uri), use_tls, host, broker_port)) {
        return ESP_ERR_INVALID_ARG;
    }
    //waits while esp-mqtt holds its lock during a connect attempt
    esp_err_t err = esp_mqtt_client_set_uri(client, uri);
    if (err != ESP_OK) {
        return err;
    }
    if (mqtt_link_up()) {
        //a session to the old host is dropped, the automatic reconnect uses the new uri
        return esp_mqtt_client_disconnect(client);
    }
    //only acts when the client waits for its next attempt, otherwise that attempt already uses the new uri
    esp_mqtt_client_reconnect(client);
    return ESP_OK;
}

bool mqtt_link_up(void) {
    return atomic_load(&up);
}

uint32_t mqtt_link_session(void) {
    return atomic_load(&session);
}

esp_err_t mqtt_link_subscribe_commands(void) {
    return esp_mqtt_client_subscribe_single(client, topics[CHANNEL_COMMANDS], QOS) < 0 ? ESP_FAIL : ESP_OK;
}

int mqtt_link_publish(channel_t channel, const char *payload, size_t len, bool retain) {
    if (client == NULL || !mqtt_link_up()) {
        return -1;
    }
    return esp_mqtt_client_publish(client, topics[channel], payload, (int)len, QOS, retain);
}
