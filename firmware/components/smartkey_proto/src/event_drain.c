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
        drain->in_flight_dropped = 0;
        *unconfirmed = true;
    }
    const device_event_t *event = event_outbox_peek(outbox);
    //a code report is the longest message, the counter waits for the next event
    bool carries = event != NULL && event->type != DEVICE_EVENT_OFFLINE_CODE_USED;
    drain->dropped_to_report = carries ? outbox->dropped : 0;
    return event;
}

void event_drain_sent(event_drain_t *drain, const device_event_t *event, int msg_id, int64_t now_ms) {
    if (msg_id < 0) {
        drain->in_flight = NOT_IN_FLIGHT;
        drain->in_flight_dropped = 0;
        drain->deadline_ms = now_ms + EVENT_RETRY_MS;
        return;
    }
    drain->in_flight = msg_id;
    drain->in_flight_dropped = drain->dropped_to_report;
    memcpy(drain->in_flight_id, event->message_id, sizeof(drain->in_flight_id));
    drain->deadline_ms = now_ms + EVENT_PUBACK_TIMEOUT_MS;
}

bool event_drain_confirm(event_drain_t *drain, event_outbox_t *outbox, int msg_id) {
    if (drain->in_flight == NOT_IN_FLIGHT || msg_id != drain->in_flight) {
        return false;
    }
    //the event may already be gone if a full outbox dropped it
    event_outbox_confirm(outbox, drain->in_flight_id);
    //events lost meanwhile stay counted for the next message
    uint32_t reported = drain->in_flight_dropped < outbox->dropped ? drain->in_flight_dropped : outbox->dropped;
    outbox->dropped -= reported;
    drain->in_flight_dropped = 0;
    drain->in_flight = NOT_IN_FLIGHT;
    //the deadline guarded only this event, the next one must not wait for it
    drain->deadline_ms = 0;
    return true;
}

uint32_t event_drain_dropped_to_report(const event_drain_t *drain) {
    return drain->dropped_to_report;
}
