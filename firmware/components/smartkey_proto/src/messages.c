#include "messages.h"

#include <ctype.h>
#include <stdio.h>
#include <string.h>

#include "iso8601.h"
#include "secure_wipe.h"

#define CARD_UID_HEX_MIN 8
#define CARD_UID_HEX_MAX 20

//every text put in a message comes from a fixed alphabet, so nothing needs json escaping
static bool is_safe(const char *text) {
    if (text == NULL || text[0] == '\0') {
        return false;
    }
    for (; *text != '\0'; text++) {
        unsigned char c = (unsigned char)*text;
        if (c < 0x20 || c > 0x7E || c == '"' || c == '\\') {
            return false;
        }
    }
    return true;
}

static size_t finish(char *out, size_t size, int written) {
    if (written <= 0 || (size_t)written >= size) {
        secure_wipe(out, size);
        return 0;
    }
    return (size_t)written;
}

size_t message_build_scan(char *out, size_t size, const char *message_id, int32_t slot, const char *code,
                          int64_t scanned_at_s) {
    char at[ISO8601_LEN + 1];
    if (!is_safe(message_id) || !is_safe(code) || slot < 1 || !iso8601_format_utc(scanned_at_s, at, sizeof(at))) {
        return 0;
    }
    return finish(out, size, snprintf(out, size,
        "{\"messageId\":\"%s\",\"slot\":%ld,\"code\":\"%s\",\"scannedAt\":\"%s\"}",
        message_id, (long)slot, code, at));
}

static bool is_card_uid(const char *uid) {
    size_t len = uid == NULL ? 0 : strlen(uid);
    if (len < CARD_UID_HEX_MIN || len > CARD_UID_HEX_MAX || len % 2 != 0) {
        return false;
    }
    for (size_t i = 0; i < len; i++) {
        if (!isxdigit((unsigned char)uid[i])) {
            return false;
        }
    }
    return true;
}

size_t message_build_card_scan(char *out, size_t size, const char *message_id, int32_t slot, const char *uid,
                               int64_t scanned_at_s) {
    char at[ISO8601_LEN + 1];
    if (!is_safe(message_id) || !is_card_uid(uid) || slot < 1 ||
        !iso8601_format_utc(scanned_at_s, at, sizeof(at))) {
        return 0;
    }
    return finish(out, size, snprintf(out, size,
        "{\"messageId\":\"%s\",\"type\":\"RFID\",\"slot\":%ld,\"uid\":\"%s\",\"scannedAt\":\"%s\"}",
        message_id, (long)slot, uid, at));
}

//writes ,"at":"..." or nothing when the clock is not known yet
static bool time_field(char *out, size_t size, bool has_time, int64_t at_s) {
    out[0] = '\0';
    if (!has_time) {
        return true;
    }
    char at[ISO8601_LEN + 1];
    return iso8601_format_utc(at_s, at, sizeof(at)) && snprintf(out, size, ",\"at\":\"%s\"", at) < (int)size;
}

size_t message_build_ack(char *out, size_t size, const char *message_id, const char *command_id,
                         const char *reason, bool has_time, int64_t at_s) {
    char at[ISO8601_LEN + 16];
    if (!is_safe(message_id) || !is_safe(command_id) || (reason != NULL && !is_safe(reason)) ||
        !time_field(at, sizeof(at), has_time, at_s)) {
        return 0;
    }
    const char *quote = reason == NULL ? "" : "\"";
    return finish(out, size, snprintf(out, size,
        "{\"messageId\":\"%s\",\"commandId\":\"%s\",\"status\":\"%s\",\"reason\":%s%s%s%s}",
        message_id, command_id, reason == NULL ? "OK" : "REJECTED",
        quote, reason == NULL ? "null" : reason, quote, at));
}

static const char *json_bool(bool value) {
    return value ? "true" : "false";
}

static const char *mode_name(bool online) {
    return online ? "ONLINE" : "DEGRADED";
}

static const char *event_name(device_event_type_t type) {
    switch (type) {
    case DEVICE_EVENT_DOOR_OPENED:
        return "DOOR_OPENED";
    case DEVICE_EVENT_DOOR_CLOSED:
        return "DOOR_CLOSED";
    case DEVICE_EVENT_KEY_REMOVED:
        return "KEY_REMOVED";
    case DEVICE_EVENT_KEY_RETURNED:
        return "KEY_RETURNED";
    case DEVICE_EVENT_MODE_ONLINE:
    case DEVICE_EVENT_MODE_DEGRADED:
        return "MODE_CHANGED";
    case DEVICE_EVENT_OFFLINE_CODE_USED:
        return "OFFLINE_CODE_USED";
    case DEVICE_EVENT_POWER_LOST:
        return "POWER_LOST";
    case DEVICE_EVENT_POWER_RESTORED:
        return "POWER_RESTORED";
    case DEVICE_EVENT_BATTERY_LOW:
        return "BATTERY_LOW";
    }
    return NULL;
}

static bool is_power_event(device_event_type_t type) {
    return type == DEVICE_EVENT_POWER_LOST || type == DEVICE_EVENT_POWER_RESTORED ||
           type == DEVICE_EVENT_BATTERY_LOW;
}

//the report carries the code id and the list version, never the pin
static size_t build_code_used(char *out, size_t size, const device_event_t *event, const char *at) {
    if (!is_safe(event->code_ref) || event->sync_version < 0) {
        return 0;
    }
    return finish(out, size, snprintf(out, size,
        "{\"messageId\":\"%s\",\"type\":\"OFFLINE_CODE_USED\",\"slot\":%ld,\"occurredAt\":\"%s\","
        "\"codeRef\":\"%s\",\"outcome\":\"GRANTED\",\"syncVersion\":%lld,\"late\":%s}",
        event->message_id, (long)event->slot, at, event->code_ref, (long long)event->sync_version,
        json_bool(event->late)));
}

size_t message_build_event(char *out, size_t size, const device_event_t *event, int64_t occurred_at_s) {
    char at[ISO8601_LEN + 1];
    const char *name = event_name(event->type);
    if (name == NULL || !is_safe(event->message_id) || !iso8601_format_utc(occurred_at_s, at, sizeof(at))) {
        return 0;
    }
    //the mode belongs to the whole box, so it has no slot; with two modes the previous one is the other one
    if (event->type == DEVICE_EVENT_MODE_ONLINE || event->type == DEVICE_EVENT_MODE_DEGRADED) {
        bool online = event->type == DEVICE_EVENT_MODE_ONLINE;
        return finish(out, size, snprintf(out, size,
            "{\"messageId\":\"%s\",\"type\":\"%s\",\"occurredAt\":\"%s\",\"detail\":\"%s\","
            "\"previousMode\":\"%s\",\"late\":%s}",
            event->message_id, name, at, mode_name(online), mode_name(!online), json_bool(event->late)));
    }
    //the supply belongs to the whole box, no slot and no voltage
    if (is_power_event(event->type)) {
        return finish(out, size, snprintf(out, size,
            "{\"messageId\":\"%s\",\"type\":\"%s\",\"occurredAt\":\"%s\",\"detail\":null,\"late\":%s}",
            event->message_id, name, at, json_bool(event->late)));
    }
    if (event->slot < 1) {
        return 0;
    }
    if (event->type == DEVICE_EVENT_OFFLINE_CODE_USED) {
        return build_code_used(out, size, event, at);
    }
    return finish(out, size, snprintf(out, size,
        "{\"messageId\":\"%s\",\"type\":\"%s\",\"slot\":%ld,\"occurredAt\":\"%s\",\"detail\":null,\"late\":%s}",
        event->message_id, name, (long)event->slot, at, json_bool(event->late)));
}

//the counter goes in before the closing brace of the finished event
size_t message_build_event_dropped(char *out, size_t size, const device_event_t *event, int64_t occurred_at_s,
                                   uint32_t dropped) {
    size_t len = message_build_event(out, size, event, occurred_at_s);
    if (len == 0 || dropped == 0) {
        return len;
    }
    size_t room = size - len + 1;
    int written = snprintf(out + len - 1, room, ",\"droppedEvents\":%lu}", (unsigned long)dropped);
    if (written <= 0 || (size_t)written >= room) {
        secure_wipe(out, size);
        return 0;
    }
    return len - 1 + (size_t)written;
}

size_t message_build_status(char *out, size_t size, const char *firmware, const status_message_t *status) {
    char at[ISO8601_LEN + 16];
    char slots[96] = "";
    if (!is_safe(firmware) || !time_field(at, sizeof(at), status->has_time, status->at_s)) {
        return 0;
    }
    if (status->has_snapshot) {
        //the backend ignores a snapshot without a time
        if (!status->has_time || status->slot < 1) {
            return 0;
        }
        snprintf(slots, sizeof(slots), ",\"slots\":[{\"slot\":%ld,\"doorOpen\":%s,\"keyPresent\":%s}]",
                 (long)status->slot, json_bool(status->door_open), json_bool(status->key_present));
    }
    return finish(out, size, snprintf(out, size, "{\"online\":true,\"firmware\":\"%s\",\"mode\":\"%s\"%s%s}",
        firmware, status->online_mode ? "ONLINE" : "DEGRADED", at, slots));
}
