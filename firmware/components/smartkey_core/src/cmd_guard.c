#include "cmd_guard.h"

#include <string.h>

static bool valid_id(const char *id) {
    if (id == NULL || id[0] == '\0') {
        return false;
    }
    for (size_t i = 0; i <= CMD_ID_MAX; i++) {
        if (id[i] == '\0') {
            return true;
        }
    }
    return false;
}

static const cmd_record_t *find(const cmd_guard_t *guard, const char *id) {
    for (size_t i = 0; i < CMD_GUARD_SIZE; i++) {
        const cmd_record_t *r = &guard->records[i];
        if (r->used && strcmp(r->id, id) == 0) {
            return r;
        }
    }
    return NULL;
}

void cmd_guard_init(cmd_guard_t *guard) {
    memset(guard, 0, sizeof(*guard));
}

cmd_verdict_t cmd_guard_check(const cmd_guard_t *guard, const char *command_id, int64_t expires_at_s,
                              int64_t now_s, bool clock_synced, cmd_reason_t *reason) {
    cmd_reason_t result = CMD_REASON_NONE;
    cmd_verdict_t verdict = CMD_EXECUTE;

    const cmd_record_t *seen = valid_id(command_id) ? find(guard, command_id) : NULL;
    if (!valid_id(command_id)) {
        verdict = CMD_REJECT;
        result = CMD_REASON_INVALID;
    } else if (seen != NULL) {
        verdict = CMD_REPLAY;
        result = (cmd_reason_t)seen->reason;
    } else if (!clock_synced) {
        //without a trusted clock expiry cannot be checked, so stay locked
        verdict = CMD_REJECT;
        result = CMD_REASON_NO_CLOCK;
    } else if (now_s >= expires_at_s) {
        verdict = CMD_REJECT;
        result = CMD_REASON_EXPIRED;
    }

    if (reason != NULL) {
        *reason = result;
    }
    return verdict;
}

cmd_verdict_t cmd_guard_check_slot(const cmd_guard_t *guard, const char *command_id, int slot, int own_slot,
                                   int64_t expires_at_s, int64_t now_s, bool clock_synced,
                                   cmd_reason_t *reason) {
    cmd_verdict_t verdict = cmd_guard_check(guard, command_id, expires_at_s, now_s, clock_synced, reason);
    if (verdict == CMD_EXECUTE && slot != own_slot) {
        verdict = CMD_REJECT;
        if (reason != NULL) {
            *reason = CMD_REASON_WRONG_SLOT;
        }
    }
    return verdict;
}

void cmd_guard_record(cmd_guard_t *guard, const char *command_id, cmd_reason_t reason) {
    if (!valid_id(command_id) || find(guard, command_id) != NULL) {
        return;
    }
    //oldest entry is overwritten when the ring is full
    cmd_record_t *r = &guard->records[guard->next % CMD_GUARD_SIZE];
    strcpy(r->id, command_id);
    r->reason = (uint8_t)reason;
    r->used = true;
    guard->next = (guard->next + 1) % CMD_GUARD_SIZE;
}

void cmd_guard_replace(cmd_guard_t *guard, const char *command_id, cmd_reason_t reason) {
    for (size_t i = 0; valid_id(command_id) && i < CMD_GUARD_SIZE; i++) {
        cmd_record_t *r = &guard->records[i];
        if (r->used && strcmp(r->id, command_id) == 0) {
            r->reason = (uint8_t)reason;
            return;
        }
    }
}

const char *cmd_reason_text(cmd_reason_t reason) {
    switch (reason) {
    case CMD_REASON_EXPIRED:
        return "expired";
    case CMD_REASON_NO_CLOCK:
        return "no_clock";
    case CMD_REASON_BUSY:
        return "busy";
    case CMD_REASON_INVALID:
        return "invalid";
    case CMD_REASON_WRONG_SLOT:
        return "wrong_slot";
    case CMD_REASON_UNSUPPORTED:
        return "unsupported";
    case CMD_REASON_STORAGE:
        return "storage";
    default:
        return NULL;
    }
}
