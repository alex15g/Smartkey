#include "event_outbox.h"

#include <string.h>

void event_outbox_init(event_outbox_t *outbox) {
    memset(outbox, 0, sizeof(*outbox));
}

static bool is_report(const device_event_t *event) {
    return event->type == DEVICE_EVENT_OFFLINE_CODE_USED;
}

//-1 when every event is a code report
static int oldest_droppable(const event_outbox_t *outbox) {
    for (uint32_t i = 0; i < outbox->count; i++) {
        if (!is_report(&outbox->items[i])) {
            return (int)i;
        }
    }
    return -1;
}

static void remove_at(event_outbox_t *outbox, uint32_t index) {
    memmove(&outbox->items[index], &outbox->items[index + 1],
            (outbox->count - index - 1) * sizeof(outbox->items[0]));
    outbox->count--;
}

static void append(event_outbox_t *outbox, const device_event_t *event) {
    outbox->items[outbox->count] = *event;
    outbox->items[outbox->count].seq = outbox->next_seq++;
    outbox->count++;
}

bool event_outbox_push(event_outbox_t *outbox, const device_event_t *event) {
    if (outbox->count < EVENT_OUTBOX_SIZE) {
        append(outbox, event);
        return true;
    }
    //newer events describe the state better, the snapshot at connect covers the gap
    outbox->dropped++;
    int index = oldest_droppable(outbox);
    if (index >= 0) {
        remove_at(outbox, (uint32_t)index);
        append(outbox, event);
    }
    return false;
}

bool event_outbox_has_room_for_report(const event_outbox_t *outbox) {
    return outbox->count < EVENT_OUTBOX_SIZE || oldest_droppable(outbox) >= 0;
}

bool event_outbox_push_report(event_outbox_t *outbox, const device_event_t *event) {
    if (!event_outbox_has_room_for_report(outbox)) {
        return false;
    }
    if (outbox->count == EVENT_OUTBOX_SIZE) {
        remove_at(outbox, (uint32_t)oldest_droppable(outbox));
        outbox->dropped++;
    }
    append(outbox, event);
    return true;
}

const device_event_t *event_outbox_peek(const event_outbox_t *outbox) {
    return outbox->count == 0 ? NULL : &outbox->items[0];
}

bool event_outbox_confirm(event_outbox_t *outbox, const char *message_id) {
    const device_event_t *oldest = event_outbox_peek(outbox);
    if (oldest == NULL || message_id == NULL || strcmp(oldest->message_id, message_id) != 0) {
        return false;
    }
    remove_at(outbox, 0);
    return true;
}

size_t event_outbox_count(const event_outbox_t *outbox) {
    return outbox->count;
}

bool event_outbox_has_type(const event_outbox_t *outbox, device_event_type_t type) {
    for (uint32_t i = 0; i < outbox->count; i++) {
        if (outbox->items[i].type == type) {
            return true;
        }
    }
    return false;
}

bool event_outbox_has_report(const event_outbox_t *outbox, const char *code_ref) {
    for (uint32_t i = 0; code_ref != NULL && i < outbox->count; i++) {
        if (is_report(&outbox->items[i]) && strcmp(outbox->items[i].code_ref, code_ref) == 0) {
            return true;
        }
    }
    return false;
}

size_t event_outbox_set_times(event_outbox_t *outbox, int64_t now_ms, int64_t now_mono_ms) {
    size_t changed = 0;
    for (uint32_t i = 0; i < outbox->count; i++) {
        device_event_t *event = &outbox->items[i];
        if (!event->has_time) {
            event->occurred_s = (now_ms - (now_mono_ms - event->mono_ms)) / 1000;
            event->has_time = true;
            changed++;
        }
    }
    return changed;
}

size_t event_outbox_drop_untimed(event_outbox_t *outbox) {
    size_t dropped = 0;
    uint32_t i = 0;
    while (i < outbox->count) {
        if (outbox->items[i].has_time) {
            i++;
        } else {
            remove_at(outbox, i);
            dropped++;
        }
    }
    return dropped;
}

static bool terminated(const char *text, size_t size) {
    return memchr(text, '\0', size) != NULL;
}

static bool event_valid(const device_event_t *event) {
    if ((unsigned)event->type > DEVICE_EVENT_OFFLINE_CODE_USED || event->message_id[0] == '\0' ||
        !terminated(event->message_id, sizeof(event->message_id)) ||
        !terminated(event->code_ref, sizeof(event->code_ref))) {
        return false;
    }
    //a code report is created only with a real time
    return !is_report(event) || (event->has_time && event->code_ref[0] != '\0');
}

bool event_outbox_valid(const event_outbox_t *outbox) {
    if (outbox->count > EVENT_OUTBOX_SIZE) {
        return false;
    }
    for (uint32_t i = 0; i < outbox->count; i++) {
        if (!event_valid(&outbox->items[i])) {
            return false;
        }
    }
    return true;
}
