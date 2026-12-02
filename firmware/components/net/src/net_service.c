#include "net_service.h"

#include <stdlib.h>

#include "clock_sync.h"
#include "esp_log.h"
#include "esp_random.h"
#include "event_drain.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "mqtt_link.h"
#include "secure_wipe.h"
#include "wifi_link.h"

#define SNTP_SERVER "pool.ntp.org"
//switch on together with the ca of the production broker
#define MQTT_USE_TLS false
#define MQTT_CA_PEM NULL

#define QUEUE_LEN 32
#define LOOP_MS 100
#define HEARTBEAT_MS 30000
#define SNAPSHOT_RETRY_MS 1000
//the fsm stops waiting for an answer after 15 s
#define OUTGOING_MAX_AGE_MS 10000
#define NET_TASK_STACK 6144
#define NET_TASK_PRIORITY 3

static const char *TAG = "net";

typedef enum {
    MSG_EVENT,
    MSG_OUTGOING,
    MSG_PUBLISHED
} msg_kind_t;

//a ready payload on the heap, wiped after it was sent or dropped
typedef struct {
    channel_t channel;
    char *payload;
    size_t len;
    int64_t created_ms;
} outgoing_t;

typedef struct {
    msg_kind_t kind;
    union {
        device_event_t event;
        outgoing_t outgoing;
        int msg_id;
    };
} net_msg_t;

static QueueHandle_t queue;
static net_service_config_t service;
static device_config_t device;

//everything below is used only in the net task
static event_outbox_t outbox;
static event_drain_t drain;
static bool door_open;
static bool key_present;
static bool clock_started;
static bool mqtt_started;
static bool session_up;
static uint32_t session_seen;
static bool online_reported;
static bool snapshot_due;
static int64_t next_snapshot_ms;
static int64_t last_status_ms;

static void new_message_id(char out[UUID_LEN + 1]) {
    uint8_t bytes[16];
    esp_fill_random(bytes, sizeof(bytes));
    uuid_v4_format(bytes, out);
}

static device_event_t make_event(device_event_type_t type) {
    device_event_t event = {.type = type, .slot = device.slot, .mono_ms = clock_mono_ms()};
    new_message_id(event.message_id);
    return event;
}

static void release(outgoing_t *out) {
    secure_wipe(out->payload, MESSAGE_MAX);
    free(out->payload);
    out->payload = NULL;
}

static void store_event(const device_event_t *event) {
    switch (event->type) {
    case DEVICE_EVENT_DOOR_OPENED:
        door_open = true;
        break;
    case DEVICE_EVENT_DOOR_CLOSED:
        door_open = false;
        break;
    case DEVICE_EVENT_KEY_REMOVED:
        key_present = false;
        break;
    case DEVICE_EVENT_KEY_RETURNED:
        key_present = true;
        break;
    default:
        break;
    }
    if (!event_outbox_push(&outbox, event)) {
        ESP_LOGW(TAG, "event outbox full, %lu dropped so far", (unsigned long)outbox.dropped);
    }
}

static void send_outgoing(outgoing_t *out) {
    bool fresh = clock_mono_ms() - out->created_ms < OUTGOING_MAX_AGE_MS;
    if (!session_up || !fresh || mqtt_link_publish(out->channel, out->payload, out->len, false) < 0) {
        ESP_LOGW(TAG, "%s not sent", out->channel == CHANNEL_SCAN ? "scan" : "ack");
    }
    release(out);
}


static void handle(net_msg_t *msg) {
    switch (msg->kind) {
    case MSG_EVENT:
        store_event(&msg->event);
        break;
    case MSG_OUTGOING:
        send_outgoing(&msg->outgoing);
        break;
    case MSG_PUBLISHED:
        event_drain_confirm(&drain, &outbox, msg->msg_id);
        break;
    }
}

static bool send_status(const status_message_t *status) {
    char payload[MESSAGE_MAX];
    size_t len = message_build_status(payload, sizeof(payload), service.firmware, status);
    if (len == 0 || mqtt_link_publish(CHANNEL_STATUS, payload, len, true) < 0) {
        return false;
    }
    last_status_ms = clock_mono_ms();
    return true;
}

static status_message_t current_status(void) {
    const status_message_t status = {
        .online_mode = online_reported,
        .has_time = clock_synced(),
        .at_s = clock_now_ms() / 1000,
    };
    return status;
}

//the time is taken before the queue is emptied, so no event older than the snapshot can be missing
static void send_snapshot(void) {
    status_message_t status = current_status();
    net_msg_t msg;
    while (xQueueReceive(queue, &msg, 0) == pdTRUE) {
        handle(&msg);
    }
    if (event_outbox_count(&outbox) > 0) {
        return;
    }
    status.has_snapshot = true;
    status.slot = device.slot;
    status.door_open = door_open;
    status.key_present = key_present;
    if (send_status(&status)) {
        snapshot_due = false;
    } else {
        next_snapshot_ms = clock_mono_ms() + SNAPSHOT_RETRY_MS;
    }
}

//one event at a time, removed only after the broker confirmed it, so the order is kept
static void send_next_event(void) {
    int64_t now = clock_mono_ms();
    bool unconfirmed;
    const device_event_t *event = event_drain_next(&drain, &outbox, now, &unconfirmed);
    if (unconfirmed) {
        ESP_LOGW(TAG, "event not confirmed, sending it again");
    }
    if (event == NULL) {
        return;
    }
    char payload[MESSAGE_MAX];
    int64_t occurred_ms = clock_now_ms() - (now - event->mono_ms);
    size_t len = message_build_event(payload, sizeof(payload), event, occurred_ms / 1000);
    if (len == 0) {
        ESP_LOGE(TAG, "event could not be built, dropped");
        event_outbox_confirm(&outbox, event->message_id);
        return;
    }
    int msg_id = mqtt_link_publish(CHANNEL_EVENTS, payload, len, false);
    //the publish may have waited for the network, the time starts after it
    event_drain_sent(&drain, event, msg_id, clock_mono_ms());
}

//false when there is no memory, the backend then sends the same command again
static bool attach_codes(device_command_t *command, const char *payload, size_t len) {
    command->codes = malloc(sizeof(offline_list_t));
    if (command->codes == NULL) {
        return false;
    }
    if (!command_parse_codes(payload, len, device.slot, command->codes)) {
        //answered with REJECTED invalid, the stored list stays as it is
        command_release(command);
        command->type = COMMAND_INVALID;
    }
    return true;
}

//the payload may hold secrets, only its size is logged
static void on_command_payload(const char *payload, size_t len) {
    device_command_t command;
    if (!command_parse(payload, len, &command)) {
        ESP_LOGW(TAG, "command without a usable id ignored, %u bytes", (unsigned)len);
        return;
    }
    if (command.type == COMMAND_SYNC_CODES && !attach_codes(&command, payload, len)) {
        ESP_LOGW(TAG, "no memory for a code list, command dropped");
        return;
    }
    if (!service.on_command(&command)) {
        ESP_LOGW(TAG, "command dropped, the box is busy");
        command_release(&command);
    }
}

static void on_published(int msg_id) {
    const net_msg_t msg = {.kind = MSG_PUBLISHED, .msg_id = msg_id};
    //a lost confirmation only means the event is sent again with the same id
    xQueueSend(queue, &msg, 0);
}

//without an ip address the first request fails and lwip waits 30 s before the next one
static void start_clock(void) {
    esp_err_t err = clock_sync_start(SNTP_SERVER);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "sntp not started: %s, the box stays in DEGRADED", esp_err_to_name(err));
    }
    clock_started = true;
}

static void start_mqtt(void) {
    const mqtt_link_config_t cfg = {
        .host = device.mqtt_host,
        .port = device.mqtt_port,
        .user = device.mqtt_user,
        .pass = device.mqtt_pass,
        .device_id = device.device_id,
        .tls = MQTT_USE_TLS,
        .ca_pem = MQTT_CA_PEM,
        .on_command = on_command_payload,
        .on_published = on_published,
    };
    esp_err_t err = mqtt_link_start(&cfg);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "mqtt not started: %s", esp_err_to_name(err));
    }
    secure_wipe(device.mqtt_pass, sizeof(device.mqtt_pass));
    mqtt_started = true;
}

static void begin_session(uint32_t session) {
    if (mqtt_link_subscribe_commands() != ESP_OK) {
        return;
    }
    session_up = true;
    session_seen = session;
    event_drain_reset(&drain);
    next_snapshot_ms = 0;
    snapshot_due = true;
    if (!clock_synced()) {
        //the backend learns the box is here, the snapshot waits for the clock
        const status_message_t status = current_status();
        send_status(&status);
    }
}

static void update_link(void) {
    uint32_t session = mqtt_link_session();
    bool up = wifi_link_up() && mqtt_link_up();
    if (!up) {
        session_up = false;
    } else if (!session_up || session != session_seen) {
        begin_session(session);
    }

    bool online = session_up && clock_synced();
    if (online != online_reported && service.on_mode(online)) {
        online_reported = online;
        ESP_LOGI(TAG, "mode %s", online ? "ONLINE" : "DEGRADED");
        const device_event_t event = make_event(online ? DEVICE_EVENT_MODE_ONLINE : DEVICE_EVENT_MODE_DEGRADED);
        store_event(&event);
    }
}

static void service_link(void) {
    update_link();
    if (!session_up) {
        return;
    }
    if (clock_synced()) {
        send_next_event();
        if (snapshot_due && event_outbox_count(&outbox) == 0 && clock_mono_ms() >= next_snapshot_ms) {
            send_snapshot();
        }
    }
    if (clock_mono_ms() - last_status_ms >= HEARTBEAT_MS) {
        const status_message_t status = current_status();
        if (!send_status(&status)) {
            //try again at the next heartbeat, the keepalive notices a dead link sooner
            last_status_ms = clock_mono_ms();
        }
    }
}

static void net_task(void *arg) {
    (void)arg;
    esp_err_t err = wifi_link_start(device.wifi_ssid, device.wifi_pass);
    secure_wipe(device.wifi_pass, sizeof(device.wifi_pass));
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "network not started: %s, the box stays in DEGRADED", esp_err_to_name(err));
    }
    net_msg_t msg;
    for (;;) {
        if (xQueueReceive(queue, &msg, pdMS_TO_TICKS(LOOP_MS)) == pdTRUE) {
            handle(&msg);
        }
        wifi_link_service();
        if (!clock_started && wifi_link_up()) {
            start_clock();
        }
        if (!mqtt_started && wifi_link_up()) {
            start_mqtt();
        }
        service_link();
    }
}

esp_err_t net_service_start(const net_service_config_t *cfg) {
    if (cfg->on_command == NULL || cfg->on_mode == NULL || !device_config_complete(cfg->device)) {
        return ESP_ERR_INVALID_ARG;
    }
    service = *cfg;
    device = *cfg->device;
    service.device = &device;
    door_open = cfg->door_open;
    key_present = cfg->key_present;
    event_outbox_init(&outbox);
    event_drain_reset(&drain);
    queue = xQueueCreate(QUEUE_LEN, sizeof(net_msg_t));
    if (queue == NULL) {
        return ESP_ERR_NO_MEM;
    }
    if (xTaskCreate(net_task, "net", NET_TASK_STACK, NULL, NET_TASK_PRIORITY, NULL) != pdPASS) {
        return ESP_ERR_NO_MEM;
    }
    return ESP_OK;
}

static bool enqueue_outgoing(channel_t channel, char *payload, size_t len) {
    net_msg_t msg = {
        .kind = MSG_OUTGOING,
        .outgoing = {.channel = channel, .payload = payload, .len = len, .created_ms = clock_mono_ms()},
    };
    if (len == 0 || xQueueSend(queue, &msg, 0) != pdTRUE) {
        release(&msg.outgoing);
        return false;
    }
    return true;
}

//both kinds of scan have the same builder signature
typedef size_t (*scan_builder_t)(char *out, size_t size, const char *message_id, int32_t slot, const char *secret,
                                 int64_t scanned_at_s);

static bool send_scan(scan_builder_t build, const char *secret) {
    char *payload = queue == NULL || !clock_synced() ? NULL : malloc(MESSAGE_MAX);
    if (payload == NULL) {
        return false;
    }
    char id[UUID_LEN + 1];
    new_message_id(id);
    size_t len = build(payload, MESSAGE_MAX, id, device.slot, secret, clock_now_ms() / 1000);
    return enqueue_outgoing(CHANNEL_SCAN, payload, len);
}

bool net_service_send_scan(const char *code) {
    return send_scan(message_build_scan, code);
}

bool net_service_send_card_scan(const char *uid_hex) {
    return send_scan(message_build_card_scan, uid_hex);
}

bool net_service_send_ack(const char *command_id, const char *reason) {
    char *payload = queue == NULL ? NULL : malloc(MESSAGE_MAX);
    if (payload == NULL) {
        return false;
    }
    char id[UUID_LEN + 1];
    new_message_id(id);
    size_t len = message_build_ack(payload, MESSAGE_MAX, id, command_id, reason, clock_synced(),
                                   clock_now_ms() / 1000);
    return enqueue_outgoing(CHANNEL_ACKS, payload, len);
}

bool net_service_report(device_event_type_t type) {
    if (queue == NULL) {
        return false;
    }
    const net_msg_t msg = {.kind = MSG_EVENT, .event = make_event(type)};
    return xQueueSend(queue, &msg, 0) == pdTRUE;
}

bool net_service_wifi_up(void) {
    return wifi_link_up();
}

bool net_service_mqtt_up(void) {
    return mqtt_link_up();
}
