#include "event_outbox.h"

#include <string.h>

void event_outbox_init(event_outbox_t *outbox) {
    memset(outbox, 0, sizeof(*outbox));
}

static void remove_oldest(event_outbox_t *outbox) {
    outbox->head = (outbox->head + 1) % EVENT_OUTBOX_SIZE;
    outbox->count--;
}

bool event_outbox_push(event_outbox_t *outbox, const device_event_t *event) {
    bool kept_all = outbox->count < EVENT_OUTBOX_SIZE;
    if (!kept_all) {
        //newer events describe the state better, the snapshot at connect covers the gap
        remove_oldest(outbox);
        outbox->dropped++;
    }
    outbox->items[(outbox->head + outbox->count) % EVENT_OUTBOX_SIZE] = *event;
    outbox->count++;
    return kept_all;
}

const device_event_t *event_outbox_peek(const event_outbox_t *outbox) {
    return outbox->count == 0 ? NULL : &outbox->items[outbox->head];
}

bool event_outbox_confirm(event_outbox_t *outbox, const char *message_id) {
    const device_event_t *oldest = event_outbox_peek(outbox);
    if (oldest == NULL || message_id == NULL || strcmp(oldest->message_id, message_id) != 0) {
        return false;
    }
    remove_oldest(outbox);
    return true;
}

size_t event_outbox_count(const event_outbox_t *outbox) {
    return outbox->count;
}
