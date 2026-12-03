#ifndef CLOCK_SYNC_H
#define CLOCK_SYNC_H

#include <stdbool.h>
#include <stdint.h>

#include "esp_err.h"

//sntp over the network, start it once the wifi has an ip address
esp_err_t clock_sync_start(const char *server);

//time from a TIME message of the backend, used only while sntp has not answered
void clock_sync_backend(int64_t epoch_s);

//false until sntp or the backend gave a valid time since the boot
bool clock_synced(void);

//sntp time when it answered, otherwise the backend time kept on the monotonic clock
int64_t clock_now_ms(void);

//time since boot, never jumps
int64_t clock_mono_ms(void);

#endif
