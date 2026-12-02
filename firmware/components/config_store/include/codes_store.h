#ifndef CODES_STORE_H
#define CODES_STORE_H

#include "esp_err.h"
#include "offline_codes.h"

//the offline code list survives a reboot, only pbkdf2 verifiers are stored, never a pin

//an empty list when nothing valid is stored
void codes_store_load(offline_list_t *list);

//one blob, nvs keeps the previous value until the new one is written completely
esp_err_t codes_store_save(const offline_list_t *list);

#endif
