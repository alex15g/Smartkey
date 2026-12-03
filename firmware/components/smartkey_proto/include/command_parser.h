#ifndef COMMAND_PARSER_H
#define COMMAND_PARSER_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "cmd_guard.h"
#include "offline_codes.h"

typedef enum {
    COMMAND_UNLOCK,
    COMMAND_DENY,
    //a known id with a type this firmware does not handle
    COMMAND_UNSUPPORTED,
    //a known id with missing or wrong fields
    COMMAND_INVALID,
    COMMAND_SYNC_CODES,
    //the backend time, handled by the net task and never answered
    COMMAND_TIME
} command_type_t;

typedef struct {
    command_type_t type;
    char command_id[CMD_ID_MAX + 1];
    int32_t slot;
    int64_t expires_at_s;
    //deny with reason LOCKED_OUT
    bool locked_out;
    //TIME only: seconds since 1970, 0 when the field is missing or wrong
    int64_t epoch_s;
    //SYNC_CODES only: the parsed list on the heap, owned by whoever holds the command
    offline_list_t *codes;
} device_command_t;

//false when there is no usable commandId, such a message cannot be answered
//unknown fields are ignored, for SYNC_CODES only the id, the type and expiresAt are read here
bool command_parse(const char *json, size_t len, device_command_t *out);

//the code list of a SYNC_CODES command, every entry is checked but only those of own_slot are kept
//false when anything is invalid or there are too many codes, the output is then wiped
//salt and hash are wiped from the parsed json too
bool command_parse_codes(const char *json, size_t len, int32_t own_slot, offline_list_t *out);

//wipes and frees the code list of a command, safe to call for any command
void command_release(device_command_t *command);

#endif
