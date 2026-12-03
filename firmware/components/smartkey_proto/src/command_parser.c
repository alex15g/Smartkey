#include "command_parser.h"

#include <limits.h>
#include <stdlib.h>
#include <string.h>

#include "cJSON.h"
#include "iso8601.h"
#include "offline_crypto.h"
#include "secure_wipe.h"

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

//json numbers are doubles, larger integers are not exact
#define JSON_INT_MAX 9007199254740992.0

static bool read_integer(const cJSON *root, const char *name, double min, double max, int64_t *out) {
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(root, name);
    if (!cJSON_IsNumber(item) || !(item->valuedouble >= min) || !(item->valuedouble <= max)) {
        return false;
    }
    *out = (int64_t)item->valuedouble;
    return (double)*out == item->valuedouble;
}

static command_type_t read_command(const cJSON *root, device_command_t *out) {
    const char *type = text_field(root, "type");
    if (type == NULL) {
        return COMMAND_INVALID;
    }
    if (strcmp(type, "TIME") == 0) {
        //a wrong value stays 0 and the clock refuses it, the time is never answered
        if (!read_integer(root, "epochSeconds", 0, JSON_INT_MAX, &out->epoch_s)) {
            out->epoch_s = 0;
        }
        return COMMAND_TIME;
    }
    if (strcmp(type, "SYNC_CODES") == 0) {
        //the list itself is read by command_parse_codes
        return iso8601_parse_utc(text_field(root, "expiresAt"), &out->expires_at_s) ? COMMAND_SYNC_CODES
                                                                                     : COMMAND_INVALID;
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

//an object with nothing but spaces after it, null otherwise
static cJSON *parse_object(const char *json, size_t len) {
    if (json == NULL || len == 0 || !depth_allowed(json, len)) {
        return NULL;
    }
    const char *end = NULL;
    cJSON *root = cJSON_ParseWithLengthOpts(json, len, &end, false);
    if (!cJSON_IsObject(root) || !only_spaces(end, json + len)) {
        cJSON_Delete(root);
        return NULL;
    }
    return root;
}

bool command_parse(const char *json, size_t len, device_command_t *out) {
    memset(out, 0, sizeof(*out));
    out->type = COMMAND_INVALID;
    cJSON *root = parse_object(json, len);
    bool known = root != NULL && read_id(root, out->command_id);
    if (known) {
        out->type = read_command(root, out);
    }
    cJSON_Delete(root);
    return known;
}

static bool read_code_ref(const cJSON *entry, char out[OFFLINE_REF_MAX + 1]) {
    const char *ref = text_field(entry, "codeRef");
    if (ref == NULL || ref[0] == '\0' || strlen(ref) > OFFLINE_REF_MAX) {
        return false;
    }
    for (const char *p = ref; *p != '\0'; p++) {
        bool ok = (*p >= '0' && *p <= '9') || (*p >= 'a' && *p <= 'z') || (*p >= 'A' && *p <= 'Z') || *p == '-';
        if (!ok) {
            return false;
        }
    }
    strcpy(out, ref);
    return true;
}

static bool known_kind(const char *kind) {
    return kind != NULL &&
           (strcmp(kind, "BACKUP") == 0 || strcmp(kind, "ARRIVAL") == 0 || strcmp(kind, "DEPARTURE") == 0);
}

//decodes a verifier field and wipes the text, it is treated as a secret
static bool read_secret(cJSON *entry, const char *name, uint8_t *out, size_t size, size_t *len) {
    cJSON *item = cJSON_GetObjectItemCaseSensitive(entry, name);
    if (!cJSON_IsString(item) || item->valuestring == NULL) {
        return false;
    }
    bool ok = offline_base64_decode(item->valuestring, out, size, len);
    secure_wipe(item->valuestring, strlen(item->valuestring));
    return ok;
}

static bool read_code(cJSON *entry, offline_code_t *code) {
    int64_t slot;
    int64_t iterations;
    size_t salt_len = 0;
    size_t hash_len = 0;
    if (!cJSON_IsObject(entry)) {
        return false;
    }
    const char *algorithm = text_field(entry, "algorithm");
    bool ok = read_code_ref(entry, code->code_ref) && read_integer(entry, "slot", 1, INT32_MAX, &slot) &&
              known_kind(text_field(entry, "kind")) && algorithm != NULL &&
              strcmp(algorithm, "PBKDF2-HMAC-SHA256") == 0 &&
              read_integer(entry, "iterations", 1, OFFLINE_ITERATIONS_MAX, &iterations) &&
              iso8601_parse_utc(text_field(entry, "validFrom"), &code->valid_from_s) &&
              iso8601_parse_utc(text_field(entry, "validUntil"), &code->valid_until_s) &&
              code->valid_from_s < code->valid_until_s &&
              read_secret(entry, "salt", code->salt, sizeof(code->salt), &salt_len) && salt_len >= 1 &&
              read_secret(entry, "hash", code->hash, sizeof(code->hash), &hash_len) && hash_len == OFFLINE_HASH_LEN;
    if (!ok) {
        return false;
    }
    code->slot = (int32_t)slot;
    code->iterations = (uint32_t)iterations;
    code->salt_len = (uint8_t)salt_len;
    code->consumed = false;
    return true;
}

static bool read_codes(cJSON *root, int32_t own_slot, offline_list_t *out) {
    cJSON *codes = cJSON_GetObjectItemCaseSensitive(root, "codes");
    if (!read_integer(root, "version", 0, JSON_INT_MAX, &out->version) || !cJSON_IsArray(codes)) {
        return false;
    }
    bool ok = true;
    offline_code_t code;
    cJSON *entry;
    cJSON_ArrayForEach(entry, codes) {
        ok = read_code(entry, &code);
        if (ok && code.slot == own_slot) {
            ok = out->count < OFFLINE_CODES_MAX && offline_list_find(out, code.code_ref) < 0;
            if (ok) {
                out->codes[out->count++] = code;
            }
        }
        secure_wipe(&code, sizeof(code));
        if (!ok) {
            break;
        }
    }
    return ok;
}

//an error stops reading, the texts that were not read yet are wiped here
static void wipe_secrets(cJSON *root) {
    cJSON *entry;
    cJSON_ArrayForEach(entry, cJSON_GetObjectItemCaseSensitive(root, "codes")) {
        const char *names[] = {"salt", "hash"};
        for (size_t i = 0; i < 2; i++) {
            cJSON *item = cJSON_GetObjectItemCaseSensitive(entry, names[i]);
            if (cJSON_IsString(item) && item->valuestring != NULL) {
                secure_wipe(item->valuestring, strlen(item->valuestring));
            }
        }
    }
}

bool command_parse_codes(const char *json, size_t len, int32_t own_slot, offline_list_t *out) {
    offline_list_init(out);
    cJSON *root = parse_object(json, len);
    bool ok = root != NULL && read_codes(root, own_slot, out);
    if (root != NULL) {
        wipe_secrets(root);
    }
    cJSON_Delete(root);
    if (!ok) {
        offline_list_init(out);
    }
    return ok;
}

void command_release(device_command_t *command) {
    if (command->codes != NULL) {
        secure_wipe(command->codes, sizeof(*command->codes));
        free(command->codes);
        command->codes = NULL;
    }
}
