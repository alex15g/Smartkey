#include "command_handler.h"

void command_handler_init(command_handler_t *handler, const command_port_t *port, int32_t own_slot,
                          const cmd_guard_t *guard) {
    handler->port = *port;
    handler->own_slot = own_slot;
    handler->guard = *guard;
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

static cmd_reason_t execute(command_handler_t *handler, const device_command_t *command) {
    if (command->type == COMMAND_UNLOCK) {
        return execute_unlock(handler, command->command_id);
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

cmd_reason_t command_handler_run(command_handler_t *handler, const device_command_t *command) {
    if (command->type == COMMAND_UNSUPPORTED) {
        return CMD_REASON_UNSUPPORTED;
    }
    if (command->type != COMMAND_UNLOCK && command->type != COMMAND_DENY) {
        return CMD_REASON_INVALID;
    }
    cmd_reason_t reason;
    cmd_verdict_t verdict = cmd_guard_check_slot(&handler->guard, command->command_id, command->slot,
                                                 handler->own_slot, command->expires_at_s, handler->port.now_s(),
                                                 handler->port.clock_synced(), &reason);
    if (verdict == CMD_EXECUTE) {
        return execute(handler, command);
    }
    if (verdict == CMD_REJECT) {
        remember_refusal(handler, command, reason);
    }
    return reason;
}
