#include "offline_codes.h"

#include <stdio.h>
#include <string.h>

#include "secure_wipe.h"

void offline_list_init(offline_list_t *list) {
    secure_wipe(list, sizeof(*list));
}

static bool has_terminator(const char *text, size_t size) {
    return memchr(text, '\0', size) != NULL;
}

static bool code_valid(const offline_code_t *code) {
    return has_terminator(code->code_ref, sizeof(code->code_ref)) && code->code_ref[0] != '\0' && code->slot >= 1 &&
           code->iterations >= 1 && code->iterations <= OFFLINE_ITERATIONS_MAX && code->salt_len >= 1 &&
           code->salt_len <= OFFLINE_SALT_MAX && code->valid_from_s < code->valid_until_s;
}

bool offline_list_valid(const offline_list_t *list) {
    if (list->version < 0 || list->count > OFFLINE_CODES_MAX) {
        return false;
    }
    for (uint32_t i = 0; i < list->count; i++) {
        if (!code_valid(&list->codes[i])) {
            return false;
        }
    }
    return true;
}

int offline_list_find(const offline_list_t *list, const char *code_ref) {
    for (uint32_t i = 0; code_ref != NULL && i < list->count && i < OFFLINE_CODES_MAX; i++) {
        if (strcmp(list->codes[i].code_ref, code_ref) == 0) {
            return (int)i;
        }
    }
    return -1;
}

bool offline_list_prepare(const offline_list_t *current, offline_list_t *incoming) {
    if (incoming->version <= current->version) {
        return false;
    }
    for (uint32_t i = 0; i < incoming->count; i++) {
        offline_code_t *code = &incoming->codes[i];
        int old = offline_list_find(current, code->code_ref);
        code->consumed = old >= 0 && current->codes[old].consumed;
    }
    return true;
}

bool offline_code_usable(const offline_code_t *code, int32_t slot, int64_t now_s) {
    return !code->consumed && code->slot == slot && now_s >= code->valid_from_s && now_s < code->valid_until_s;
}

bool offline_ct_equal(const uint8_t *a, const uint8_t *b, size_t len) {
    volatile uint8_t diff = 0;
    for (size_t i = 0; i < len; i++) {
        diff |= (uint8_t)(a[i] ^ b[i]);
    }
    return diff == 0;
}

static bool pin_valid(const char *pin) {
    size_t len = 0;
    for (; pin[len] != '\0'; len++) {
        if (len >= OFFLINE_PIN_MAX || pin[len] < '0' || pin[len] > '9') {
            return false;
        }
    }
    return len > 0;
}

size_t offline_password(char *out, size_t size, const char *device_id, int32_t slot, const char *pin) {
    if (out == NULL || device_id == NULL || device_id[0] == '\0' || pin == NULL || slot < 1 || !pin_valid(pin)) {
        return 0;
    }
    int len = snprintf(out, size, "%s:%ld:%s", device_id, (long)slot, pin);
    if (len < 0 || (size_t)len >= size) {
        secure_wipe(out, size);
        return 0;
    }
    return (size_t)len;
}

uint64_t offline_list_work(const offline_list_t *list, int32_t slot, int64_t now_s, uint32_t *codes) {
    uint64_t iterations = 0;
    uint32_t count = 0;
    for (uint32_t i = 0; i < list->count && i < OFFLINE_CODES_MAX; i++) {
        if (offline_code_usable(&list->codes[i], slot, now_s)) {
            iterations += list->codes[i].iterations;
            count++;
        }
    }
    if (codes != NULL) {
        *codes = count;
    }
    return iterations;
}

uint32_t offline_work_ms(uint64_t iterations, uint32_t us_per_1000) {
    //16 codes of at most 1,000,000 iterations times a 32-bit cost still fit in 64 bits
    uint64_t ms = iterations * us_per_1000 / 1000000;
    return ms > UINT32_MAX ? UINT32_MAX : (uint32_t)ms;
}

offline_verify_result_t offline_list_verify(const offline_list_t *list, const char *device_id, int32_t slot,
                                            const char *pin, int64_t now_s, offline_derive_fn derive) {
    offline_verify_result_t result = {.index = -1};
    char password[OFFLINE_PASSWORD_MAX + 1];
    uint8_t derived[OFFLINE_HASH_LEN];
    size_t len = offline_password(password, sizeof(password), device_id, slot, pin);
    if (len == 0 || derive == NULL) {
        result.error = true;
        return result;
    }
    for (uint32_t i = 0; i < list->count && i < OFFLINE_CODES_MAX; i++) {
        const offline_code_t *code = &list->codes[i];
        if (!offline_code_usable(code, slot, now_s)) {
            continue;
        }
        result.derivations++;
        if (!derive((const uint8_t *)password, len, code->salt, code->salt_len, code->iterations, derived)) {
            result.error = true;
            break;
        }
        if (offline_ct_equal(derived, code->hash, OFFLINE_HASH_LEN)) {
            result.index = (int)i;
            break;
        }
    }
    secure_wipe(password, sizeof(password));
    secure_wipe(derived, sizeof(derived));
    return result;
}
