#ifndef GUARD_STORE_H
#define GUARD_STORE_H

#include "cmd_guard.h"
#include "esp_err.h"

//handled command ids survive a reboot, so an unlock that reset the board is not executed twice

//an empty guard when nothing valid is stored
void guard_store_load(cmd_guard_t *guard);

esp_err_t guard_store_save(const cmd_guard_t *guard);

#endif
