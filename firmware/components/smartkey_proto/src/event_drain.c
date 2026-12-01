#include "event_drain.h"

#include <string.h>

#define NOT_IN_FLIGHT (-1)

void event_drain_reset(event_drain_t *drain) {
    memset(drain, 0, sizeof(*drain));
    drain->in_flight = NOT_IN_FLIGHT;
}

const device_event_t *event_drain_next(event_drain_t *drain, const event_outbox_t *outbox, int64_t now_ms,
                                       bool *unconfirmed) {
    *unconfirmed = false;
    if (now_ms < drain->deadline_ms) {
        return NULL;
    }
    if (drain->in_flight != NOT_IN_FLIGHT) {
        drain->in_flight = NOT_IN_FLIGHT;
        *unconfirmed = true;
    }
    return event_outbox_peek(outbox);
}

void event_drain_sent(event_drain_t *drain, const device_event_t *event, int msg_id, int64_t now_ms) {
    if (msg_id < 0) {
        drain->in_flight = NOT_IN_FLIGHT;
        drain->deadline_ms = now_ms + EVENT_RETRY_MS;
        return;
    }
    drain->in_flight = msg_id;
    memcpy(drain->in_flight_id, event->message_id, sizeof(drain->in_flight_id));
    drain->deadline_ms = now_ms + EVENT_PUBACK_TIMEOUT_MS;
}

bool event_drain_confirm(event_drain_t *drain, event_outbox_t *outbox, int msg_id) {
    if (drain->in_flight == NOT_IN_FLIGHT || msg_id != drain->in_flight) {
        return false;
    }
    //the event may already be gone if a full outbox dropped it
    event_outbox_confirm(outbox, drain->in_flight_id);
    drain->in_flight = NOT_IN_FLIGHT;
    //the deadline guarded only this event, the next one must not wait for it
    drain->deadline_ms = 0;
    return true;
}