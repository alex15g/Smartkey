#ifndef CLOCK_SYNC_H
#define CLOCK_SYNC_H

#include <stdbool.h>
#include <stdint.h>

#include "esp_err.h"

//sntp over the network, start it once the wifi has an ip address
esp_err_t clock_sync_start(const char *server);

//false until the first answer from the server
bool clock_synced(void);

int64_t clock_now_ms(void);

//time since boot, never jumps
int64_t clock_mono_ms(void);

#endif
