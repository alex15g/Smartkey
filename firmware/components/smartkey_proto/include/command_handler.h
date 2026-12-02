#ifndef COMMAND_HANDLER_H
#define COMMAND_HANDLER_H

#include <stdbool.h>
#include <stdint.h>

#include "cmd_guard.h"
#include "command_parser.h"
#include "offline_codes.h"

//what the handler needs from the hardware, the clock and the flash
typedef struct {
    bool (*clock_synced)(void);
    int64_t (*now_s)(void);
    //false when the handled ids could not be saved
    bool (*save)(const cmd_guard_t *guard);
    bool (*lock_ready)(void);
    //returns true only when the lock pulse really started
    bool (*unlock)(void);
    void (*deny)(bool locked_out);
} command_port_t;

//false when the code list could not be saved
typedef bool (*codes_save_fn)(const offline_list_t *list);

typedef struct {
    command_port_t port;
    int32_t own_slot;
    cmd_guard_t guard;
    //the stored offline list, owned by the caller, null until command_handler_use_codes
    offline_list_t *codes;
    codes_save_fn save_codes;
} command_handler_t;

//the guard holds the ids saved before the reboot
void command_handler_init(command_handler_t *handler, const command_port_t *port, int32_t own_slot,
                          const cmd_guard_t *guard);

//the list loaded from the flash, SYNC_CODES replaces it only after save succeeded
//until this is called SYNC_CODES is answered unsupported
void command_handler_use_codes(command_handler_t *handler, offline_list_t *codes, codes_save_fn save);

//acts at most once per command and returns the reason for the ack, none means ok
cmd_reason_t command_handler_run(command_handler_t *handler, const device_command_t *command);

#endif
