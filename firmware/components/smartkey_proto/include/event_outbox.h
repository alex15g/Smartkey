#ifndef EVENT_OUTBOX_H
#define EVENT_OUTBOX_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "messages.h"

#define EVENT_OUTBOX_SIZE 64

//events waiting for the broker, kept only in ram until the nvs journal of the degraded mode stage
typedef struct {
    device_event_t items[EVENT_OUTBOX_SIZE];
    size_t head;
    size_t count;
    uint32_t dropped;
} event_outbox_t;

void event_outbox_init(event_outbox_t *outbox);

//returns false when the oldest event was dropped to make room
bool event_outbox_push(event_outbox_t *outbox, const device_event_t *event);

//oldest event, null when empty
const device_event_t *event_outbox_peek(const event_outbox_t *outbox);

//removes the oldest event only if it is still the one that was confirmed
bool event_outbox_confirm(event_outbox_t *outbox, const char *message_id);

size_t event_outbox_count(const event_outbox_t *outbox);

#endif
