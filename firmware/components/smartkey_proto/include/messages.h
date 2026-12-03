#ifndef MESSAGES_H
#define MESSAGES_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "offline_codes.h"
#include "uuid.h"

//large enough for any message of the box
#define MESSAGE_MAX 256

#define LAST_WILL_PAYLOAD "{\"online\":false}"

//saved in nvs, new types go at the end
typedef enum {
    DEVICE_EVENT_DOOR_OPENED,
    DEVICE_EVENT_DOOR_CLOSED,
    DEVICE_EVENT_KEY_REMOVED,
    DEVICE_EVENT_KEY_RETURNED,
    DEVICE_EVENT_MODE_ONLINE,
    DEVICE_EVENT_MODE_DEGRADED,
    DEVICE_EVENT_OFFLINE_CODE_USED,
    //power events belong to the whole box, they have no slot
    DEVICE_EVENT_POWER_LOST,
    DEVICE_EVENT_POWER_RESTORED,
    DEVICE_EVENT_BATTERY_LOW
} device_event_type_t;

//the last known type, a saved event with a larger one is damaged
#define DEVICE_EVENT_LAST DEVICE_EVENT_BATTERY_LOW

//an event can happen before the first sntp sync, then only the monotonic time is known
//it gets its real time once the clock is synced, an event without one does not survive a reboot
typedef struct {
    int64_t mono_ms;
    int64_t occurred_s;
    //only OFFLINE_CODE_USED: version of the list the code came from
    int64_t sync_version;
    device_event_type_t type;
    int32_t slot;
    //order of recording, it keeps growing across reboots
    uint32_t seq;
    bool has_time;
    //recorded while the box was not online, so the backend gets it after it happened
    bool late;
    char message_id[UUID_LEN + 1];
    //only OFFLINE_CODE_USED: the id of the code from SYNC_CODES, never the pin
    char code_ref[OFFLINE_REF_MAX + 1];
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

//same event with "droppedEvents" when dropped is not 0: events lost while the journal was full
size_t message_build_event_dropped(char *out, size_t size, const device_event_t *event, int64_t occurred_at_s,
                                   uint32_t dropped);

size_t message_build_status(char *out, size_t size, const char *firmware, const status_message_t *status);

#endif
