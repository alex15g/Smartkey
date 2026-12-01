#ifndef CMD_GUARD_H
#define CMD_GUARD_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define CMD_ID_MAX 40
#define CMD_GUARD_SIZE 32

//saved in nvs, new reasons go at the end
typedef enum {
    CMD_REASON_NONE,
    CMD_REASON_EXPIRED,
    CMD_REASON_NO_CLOCK,
    CMD_REASON_BUSY,
    CMD_REASON_INVALID,
    CMD_REASON_WRONG_SLOT,
    CMD_REASON_UNSUPPORTED,
    CMD_REASON_STORAGE
} cmd_reason_t;

typedef enum {
    CMD_EXECUTE,
    CMD_REPLAY,
    CMD_REJECT
} cmd_verdict_t;

typedef struct {
    char id[CMD_ID_MAX + 1];
    uint8_t reason;
    bool used;
} cmd_record_t;

//recent command ids with their outcome, saved to nvs as one blob
typedef struct {
    cmd_record_t records[CMD_GUARD_SIZE];
    uint32_t next;
} cmd_guard_t;

void cmd_guard_init(cmd_guard_t *guard);

//replay: already handled, resend the stored ack without acting again
cmd_verdict_t cmd_guard_check(const cmd_guard_t *guard, const char *command_id, int64_t expires_at_s,
                              int64_t now_s, bool clock_synced, cmd_reason_t *reason);

//same check plus the slot, a command for another compartment is never executed
cmd_verdict_t cmd_guard_check_slot(const cmd_guard_t *guard, const char *command_id, int slot, int own_slot,
                                   int64_t expires_at_s, int64_t now_s, bool clock_synced,
                                   cmd_reason_t *reason);

void cmd_guard_record(cmd_guard_t *guard, const char *command_id, cmd_reason_t reason);

//corrects the outcome of a recorded command, for example when the lock refused the pulse
void cmd_guard_replace(cmd_guard_t *guard, const char *command_id, cmd_reason_t reason);

//text for the ack reason field, null when the command succeeded
const char *cmd_reason_text(cmd_reason_t reason);

#endif
