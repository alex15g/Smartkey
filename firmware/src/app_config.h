#ifndef APP_CONFIG_H
#define APP_CONFIG_H

#include <stdbool.h>

#define FIRMWARE_VERSION "0.2.0"

//set from the relay bench test: true when the module switches on with a low input
#define RELAY_ACTIVE_LOW false

#define LOCK_PULSE_MS 1000
#define LOCK_MAX_PULSE_MS 2000
#define LOCK_COOLDOWN_MS 3000

#define BEEP_OK_MS 80
#define BEEP_ERROR_MS 400

#define SENSOR_DEBOUNCE_MS 50
#define INPUT_POLL_MS 10
#define APP_TICK_MS 50
#define APP_QUEUE_LEN 16
#define APP_TASK_STACK 6144
#define INPUT_TASK_STACK 4096

#endif
