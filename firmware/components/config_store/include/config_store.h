#ifndef CONFIG_STORE_H
#define CONFIG_STORE_H

#include "device_config.h"
#include "esp_err.h"

//opens the nvs partition, never erases it on its own
esp_err_t config_store_init(void);

//fields that are missing or no longer valid stay empty
esp_err_t config_store_load(device_config_t *cfg);

esp_err_t config_store_save(const device_config_t *cfg);

//removes every setting, the command history is kept
esp_err_t config_store_clear(void);

#endif
