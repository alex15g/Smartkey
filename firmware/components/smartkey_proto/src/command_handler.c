#include "command_handler.h"

void command_handler_init(command_handler_t *handler, const command_port_t *port, int32_t own_slot,
                          const cmd_guard_t *guard) {
    handler->port = *port;
    handler->own_slot = own_slot;
    handler->guard = *guard;
    handler->codes = NULL;
    handler->save_codes = NULL;
}

void command_handler_use_codes(command_handler_t *handler, offline_list_t *codes, codes_save_fn save) {
    handler->codes = codes;
    handler->save_codes = save;
}

static cmd_reason_t execute_unlock(command_handler_t *handler, const char *id) {
    const command_port_t *port = &handler->port;
    if (!port->lock_ready()) {
        cmd_guard_record(&handler->guard, id, CMD_REASON_BUSY);
        port->save(&handler->guard);
        return CMD_REASON_BUSY;
    }
    //remembered before the pulse, a reset during it must not lead to a second one
    cmd_guard_record(&handler->guard, id, CMD_REASON_NONE);
    if (!port->save(&handler->guard)) {
        cmd_guard_replace(&handler->guard, id, CMD_REASON_STORAGE);
        return CMD_REASON_STORAGE;
    }
    if (!port->unlock()) {
        cmd_guard_replace(&handler->guard, id, CMD_REASON_BUSY);
        port->save(&handler->guard);
        return CMD_REASON_BUSY;
    }
    return CMD_REASON_NONE;
}

//an older or equal version changes nothing but is still ok, the contract asks for that
static cmd_reason_t execute_sync(command_handler_t *handler, const device_command_t *command) {
    cmd_reason_t reason = CMD_REASON_NONE;
    if (offline_list_prepare(handler->codes, command->codes)) {
        //the ack ok goes out only after the list is in the flash, a failed save keeps the old list
        if (handler->save_codes(command->codes)) {
            *handler->codes = *command->codes;
        } else {
            reason = CMD_REASON_STORAGE;
        }
    }
    cmd_guard_record(&handler->guard, command->command_id, reason);
    handler->port.save(&handler->guard);
    return reason;
}

static cmd_reason_t execute(command_handler_t *handler, const device_command_t *command) {
    if (command->type == COMMAND_UNLOCK) {
        return execute_unlock(handler, command->command_id);
    }
    if (command->type == COMMAND_SYNC_CODES) {
        return execute_sync(handler, command);
    }
    handler->port.deny(command->locked_out);
    cmd_guard_record(&handler->guard, command->command_id, CMD_REASON_NONE);
    return CMD_REASON_NONE;
}

//a refusal is remembered too, the same command must not be accepted later
static void remember_refusal(command_handler_t *handler, const device_command_t *command, cmd_reason_t reason) {
    cmd_guard_record(&handler->guard, command->command_id, reason);
    if (command->type == COMMAND_UNLOCK) {
        handler->port.save(&handler->guard);
    }
}

static cmd_verdict_t check(const command_handler_t *handler, const device_command_t *command, cmd_reason_t *reason) {
    int64_t now = handler->port.now_s();
    bool synced = handler->port.clock_synced();
    if (command->type == COMMAND_SYNC_CODES) {
        //the list is for the whole box, it has no slot
        return cmd_guard_check(&handler->guard, command->command_id, command->expires_at_s, now, synced, reason);
    }
    return cmd_guard_check_slot(&handler->guard, command->command_id, command->slot, handler->own_slot,
                                command->expires_at_s, now, synced, reason);
}

cmd_reason_t command_handler_run(command_handler_t *handler, const device_command_t *command) {
    bool keeps_codes = handler->codes != NULL && handler->save_codes != NULL;
    if (command->type == COMMAND_UNSUPPORTED || (command->type == COMMAND_SYNC_CODES && !keeps_codes)) {
        return CMD_REASON_UNSUPPORTED;
    }
    bool known = command->type == COMMAND_UNLOCK || command->type == COMMAND_DENY ||
                 (command->type == COMMAND_SYNC_CODES && command->codes != NULL);
    if (!known) {
        return CMD_REASON_INVALID;
    }
    cmd_reason_t reason;
    cmd_verdict_t verdict = check(handler, command, &reason);
    if (verdict == CMD_EXECUTE) {
        return execute(handler, command);
    }
    if (verdict == CMD_REJECT) {
        remember_refusal(handler, command, reason);
    }
    return reason;
}
