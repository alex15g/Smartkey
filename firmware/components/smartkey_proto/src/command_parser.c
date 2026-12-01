#include "command_parser.h"

#include <limits.h>
#include <string.h>

#include "cJSON.h"
#include "iso8601.h"

//real commands have three levels, deep nesting could exhaust the task stack
#define MAX_DEPTH 8

static bool depth_allowed(const char *json, size_t len) {
    int depth = 0;
    bool in_string = false;
    for (size_t i = 0; i < len; i++) {
        char c = json[i];
        if (in_string) {
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                in_string = false;
            }
        } else if (c == '"') {
            in_string = true;
        } else if (c == '{' || c == '[') {
            if (++depth > MAX_DEPTH) {
                return false;
            }
        } else if (c == '}' || c == ']') {
            depth--;
        }
    }
    return true;
}

static bool only_spaces(const char *text, const char *end) {
    for (; text < end; text++) {
        if (*text != ' ' && *text != '\t' && *text != '\r' && *text != '\n') {
            return false;
        }
    }
    return true;
}

static const char *text_field(const cJSON *root, const char *name) {
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(root, name);
    return cJSON_IsString(item) ? item->valuestring : NULL;
}

//the id goes back in the ack, so only uuid like characters are accepted
static bool read_id(const cJSON *root, char out[CMD_ID_MAX + 1]) {
    const char *id = text_field(root, "commandId");
    if (id == NULL || id[0] == '\0' || strlen(id) > CMD_ID_MAX) {
        return false;
    }
    for (const char *p = id; *p != '\0'; p++) {
        bool ok = (*p >= '0' && *p <= '9') || (*p >= 'a' && *p <= 'z') || (*p >= 'A' && *p <= 'Z') || *p == '-';
        if (!ok) {
            return false;
        }
    }
    strcpy(out, id);
    return true;
}

static bool read_slot(const cJSON *root, int32_t *slot) {
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(root, "slot");
    if (!cJSON_IsNumber(item) || !(item->valuedouble >= 1) || !(item->valuedouble <= INT32_MAX)) {
        return false;
    }
    *slot = (int32_t)item->valuedouble;
    return (double)*slot == item->valuedouble;
}

static command_type_t read_command(const cJSON *root, device_command_t *out) {
    const char *type = text_field(root, "type");
    if (type == NULL) {
        return COMMAND_INVALID;
    }
    bool unlock = strcmp(type, "UNLOCK") == 0;
    if (!unlock && strcmp(type, "DENY") != 0) {
        return COMMAND_UNSUPPORTED;
    }
    if (!read_slot(root, &out->slot) || !iso8601_parse_utc(text_field(root, "expiresAt"), &out->expires_at_s)) {
        return COMMAND_INVALID;
    }
    if (unlock) {
        return COMMAND_UNLOCK;
    }
    const char *reason = text_field(root, "reason");
    out->locked_out = reason != NULL && strcmp(reason, "LOCKED_OUT") == 0;
    return COMMAND_DENY;
}

bool command_parse(const char *json, size_t len, device_command_t *out) {
    memset(out, 0, sizeof(*out));
    out->type = COMMAND_INVALID;
    if (json == NULL || len == 0 || !depth_allowed(json, len)) {
        return false;
    }
    const char *end = NULL;
    cJSON *root = cJSON_ParseWithLengthOpts(json, len, &end, false);
    bool known = cJSON_IsObject(root) && only_spaces(end, json + len) && read_id(root, out->command_id);
    if (known) {
        out->type = read_command(root, out);
    }
    cJSON_Delete(root);
    return known;
}
