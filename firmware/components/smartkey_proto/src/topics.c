#include "topics.h"

#include <stdio.h>

static bool fits(int written, size_t size) {
    return written > 0 && (size_t)written < size;
}

bool topic_build(char *out, size_t out_size, const char *device_id, channel_t channel) {
    static const char *names[CHANNEL_COUNT] = {"scan", "commands", "acks", "events", "status"};
    if (device_id == NULL || device_id[0] == '\0' || (unsigned)channel >= CHANNEL_COUNT) {
        return false;
    }
    return fits(snprintf(out, out_size, "smartkey/devices/%s/%s", device_id, names[channel]), out_size);
}

bool mqtt_uri_build(char *out, size_t out_size, bool tls, const char *host, uint16_t port) {
    if (host == NULL || host[0] == '\0' || port == 0) {
        return false;
    }
    return fits(snprintf(out, out_size, "%s://%s:%u", tls ? "mqtts" : "mqtt", host, (unsigned)port), out_size);
}
