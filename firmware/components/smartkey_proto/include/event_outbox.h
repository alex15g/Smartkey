#ifndef EVENT_OUTBOX_H
#define EVENT_OUTBOX_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "messages.h"

//kept in nvs together with the used marks of offline codes, so it stays small
//the 24 kb nvs partition must hold the old and the new copy of the journal during a write, 64 do not fit
#define EVENT_OUTBOX_SIZE 32

//events waiting for the broker, oldest first
//door, key and mode events can be dropped when it is full, an offline code report never is
typedef struct {
    device_event_t items[EVENT_OUTBOX_SIZE];
    uint32_t count;
    //events lost while it was full and not yet reported to the backend
    uint32_t dropped;
    uint32_t next_seq;
} event_outbox_t;

void event_outbox_init(event_outbox_t *outbox);

//door, key and mode events; when full the oldest event that is not a code report makes room
//if every event is a code report the new event is the one dropped; false when anything was dropped
bool event_outbox_push(event_outbox_t *outbox, const device_event_t *event);

//OFFLINE_CODE_USED; when full the oldest event that is not a code report makes room
//false and nothing changed when every event is already a code report
bool event_outbox_push_report(event_outbox_t *outbox, const device_event_t *event);

//true when a code report could be added now
bool event_outbox_has_room_for_report(const event_outbox_t *outbox);

//oldest event, null when empty
const device_event_t *event_outbox_peek(const event_outbox_t *outbox);

//removes the oldest event only if it is still the one that was confirmed
bool event_outbox_confirm(event_outbox_t *outbox, const char *message_id);

size_t event_outbox_count(const event_outbox_t *outbox);

bool event_outbox_has_type(const event_outbox_t *outbox, device_event_type_t type);

//true when a code report with this code id waits to be sent
bool event_outbox_has_report(const event_outbox_t *outbox, const char *code_ref);

//gives the real time to events recorded before the clock was known, returns how many changed
size_t event_outbox_set_times(event_outbox_t *outbox, int64_t now_ms, int64_t now_mono_ms);

//at boot: an event without a real time came from the previous boot and its time is lost
size_t event_outbox_drop_untimed(event_outbox_t *outbox);

//false for a damaged outbox, for example one read back from the flash
bool event_outbox_valid(const event_outbox_t *outbox);

#endif
