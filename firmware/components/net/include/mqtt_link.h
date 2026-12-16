#ifndef MQTT_LINK_H
#define MQTT_LINK_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "esp_err.h"
#include "topics.h"

typedef struct {
    const char *host;
    uint16_t port;
    //empty for a broker without accounts
    const char *user;
    const char *pass;
    const char *device_id;
    //tls needs the pem of the broker ca, an unverified tls connection is never made
    bool tls;
    const char *ca_pem;
    //both run in the mqtt task and must not block
    void (*on_command)(const char *payload, size_t len);
    void (*on_published)(int msg_id);
} mqtt_link_config_t;

//connects and reconnects on its own with a persistent session
esp_err_t mqtt_link_start(const mqtt_link_config_t *cfg);

//points the started client to another broker host, same port, tls and session
esp_err_t mqtt_link_set_host(const char *host);

bool mqtt_link_up(void);

//grows at every connection, so a fast reconnect is noticed too
uint32_t mqtt_link_session(void);

//these may wait for the network, never call them from the lock or input tasks
esp_err_t mqtt_link_subscribe_commands(void);
//qos 1, returns the message id or a negative value
int mqtt_link_publish(channel_t channel, const char *payload, size_t len, bool retain);

#endif
