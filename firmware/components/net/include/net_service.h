#ifndef NET_SERVICE_H
#define NET_SERVICE_H

#include <stdbool.h>

#include "command_parser.h"
#include "device_config.h"
#include "esp_err.h"
#include "messages.h"

typedef struct {
    const device_config_t *device;
    const char *firmware;
    //sensor state before the first event
    bool door_open;
    bool key_present;
    //called from network tasks, must not block, false means try again later
    bool (*on_command)(const device_command_t *command);
    bool (*on_mode)(bool online);
} net_service_config_t;

//owns wifi, sntp, mqtt and the event outbox in its own task, the config is copied
esp_err_t net_service_start(const net_service_config_t *cfg);

//the calls below only queue work and never wait for the network
//a scan is dropped when it cannot be sent soon, a late unlock would surprise the guest
bool net_service_send_scan(const char *code);
bool net_service_send_card_scan(const char *uid_hex);
//reason null means ok
bool net_service_send_ack(const char *command_id, const char *reason);
bool net_service_report(device_event_type_t type);

bool net_service_wifi_up(void);
bool net_service_mqtt_up(void);

#endif
