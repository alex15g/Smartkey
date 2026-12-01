#ifndef COMMAND_PARSER_H
#define COMMAND_PARSER_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "cmd_guard.h"

typedef enum {
    COMMAND_UNLOCK,
    COMMAND_DENY,
    //a known id with a type this firmware does not handle
    COMMAND_UNSUPPORTED,
    //a known id with missing or wrong fields
    COMMAND_INVALID
} command_type_t;

typedef struct {
    command_type_t type;
    char command_id[CMD_ID_MAX + 1];
    int32_t slot;
    int64_t expires_at_s;
    //deny with reason LOCKED_OUT
    bool locked_out;
} device_command_t;

//false when there is no usable commandId, such a message cannot be answered
//unknown fields are ignored
bool command_parse(const char *json, size_t len, device_command_t *out);

#endif
