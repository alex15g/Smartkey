#ifndef TOPICS_H
#define TOPICS_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "device_config.h"

#define TOPIC_MAX (sizeof("smartkey/devices//commands") + CONFIG_DEVICE_ID_MAX)
#define MQTT_URI_MAX (sizeof("mqtts://:65535") + CONFIG_HOST_MAX)

typedef enum {
    CHANNEL_SCAN,
    CHANNEL_COMMANDS,
    CHANNEL_ACKS,
    CHANNEL_EVENTS,
    CHANNEL_STATUS,
    CHANNEL_COUNT
} channel_t;

bool topic_build(char *out, size_t out_size, const char *device_id, channel_t channel);

//mqtt:// now, mqtts:// (the esp-mqtt name of ssl://) when tls is on
bool mqtt_uri_build(char *out, size_t out_size, bool tls, const char *host, uint16_t port);

#endif
