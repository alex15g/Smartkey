#ifndef EVENT_DRAIN_H
#define EVENT_DRAIN_H

#include <stdbool.h>
#include <stdint.h>

#include "event_outbox.h"

//longer than the 10 s after which esp-mqtt forgets a message, so its own retries are over by then
#define EVENT_PUBACK_TIMEOUT_MS 15000
#define EVENT_RETRY_MS 1000

//decides when the oldest event may be published: one in flight, the next right after its puback
typedef struct {
    int in_flight;
    char in_flight_id[UUID_LEN + 1];
    int64_t deadline_ms;
    //lost events to report with the event returned by next, 0 for a code report
    uint32_t dropped_to_report;
    //reported with the event in flight, forgotten by the outbox only after its puback
    uint32_t in_flight_dropped;
} event_drain_t;

//call at start and at every new connection, an unconfirmed event is then sent again
void event_drain_reset(event_drain_t *drain);

//the event to publish now, null when there is none or a wait is running
//unconfirmed is set when the puback of the previous attempt did not arrive in time
const device_event_t *event_drain_next(event_drain_t *drain, const event_outbox_t *outbox, int64_t now_ms,
                                       bool *unconfirmed);

//result of the publish, a negative message id means it was not sent
void event_drain_sent(event_drain_t *drain, const device_event_t *event, int msg_id, int64_t now_ms);

//pubacks of other messages are ignored, returns true when the event in flight was confirmed
//the lost events reported with it are then subtracted from the outbox counter
bool event_drain_confirm(event_drain_t *drain, event_outbox_t *outbox, int msg_id);

//how many lost events the message of the event returned by next must carry, 0 for none
uint32_t event_drain_dropped_to_report(const event_drain_t *drain);

#endif