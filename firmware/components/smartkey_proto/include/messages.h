#ifndef MESSAGES_H
#define MESSAGES_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "uuid.h"

//large enough for any message of the box
#define MESSAGE_MAX 256

#define LAST_WILL_PAYLOAD "{\"online\":false}"

typedef enum {
    DEVICE_EVENT_DOOR_OPENED,
    DEVICE_EVENT_DOOR_CLOSED,
    DEVICE_EVENT_KEY_REMOVED,
    DEVICE_EVENT_KEY_RETURNED,
    DEVICE_EVENT_MODE_ONLINE,
    DEVICE_EVENT_MODE_DEGRADED
} device_event_type_t;

//time is kept on the monotonic clock because an event can happen before the first sntp sync
typedef struct {
    device_event_type_t type;
    int32_t slot;
    int64_t mono_ms;
    char message_id[UUID_LEN + 1];
} device_event_t;

typedef struct {
    bool online_mode;
    bool has_time;
    int64_t at_s;
    //the snapshot is sent only at connect and only with a time
    bool has_snapshot;
    int32_t slot;
    bool door_open;
    bool key_present;
} status_message_t;

//the builders return the length, 0 when the input is invalid or the buffer is too small
size_t message_build_scan(char *out, size_t size, const char *message_id, int32_t slot, const char *code,
                          int64_t scanned_at_s);

//uid in hex, 4 to 10 bytes, the backend decides about the card
size_t message_build_card_scan(char *out, size_t size, const char *message_id, int32_t slot, const char *uid,
                               int64_t scanned_at_s);

//reason null means ok, a box without a clock leaves the time out
size_t message_build_ack(char *out, size_t size, const char *message_id, const char *command_id,
                         const char *reason, bool has_time, int64_t at_s);

size_t message_build_event(char *out, size_t size, const device_event_t *event, int64_t occurred_at_s);

size_t message_build_status(char *out, size_t size, const char *firmware, const status_message_t *status);

#endif
