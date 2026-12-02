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
#define RFID_POLL_MS 100
//how long a card must be gone before the same card is read again
#define RFID_LEAVE_MS 1000
//pause after which a card left on the reader is read again, 0 means never
#define RFID_REPEAT_MS 0
//the backend accepts 10 scans a minute for a cabin, the rest is left for the codes
#define RFID_MAX_SCANS 5
#define RFID_SCAN_WINDOW_MS 60000
#define RFID_MIN_GAP_MS 2000

//pbkdf2 implementation of the offline check, all three give the same bytes (see offline_crypto.h)
#define OFFLINE_VARIANT_MBEDTLS 0
#define OFFLINE_VARIANT_CLONED 1
#define OFFLINE_VARIANT_WORDS 2
#define OFFLINE_PBKDF2_VARIANT OFFLINE_VARIANT_WORDS
//above the idle priority the derivation pauses one tick every OFFLINE_PBKDF2_STEP iterations for the idle task
//only the cloned and words variants can pause, the mbedtls one needs priority 0
#define OFFLINE_TASK_PRIORITY 1
//the core without the wifi task
#define OFFLINE_TASK_CORE 1
//the check stops this long before the state machine gives up on it, so its answer still arrives
#define OFFLINE_CHECK_MARGIN_MS 5000
//dev only: above 0 the offline task first runs the pbkdf2 benchmark with this many iterations per run
#define OFFLINE_BENCH_ITERATIONS 0

#define APP_TICK_MS 50
#define APP_QUEUE_LEN 16
#define APP_TASK_STACK 6144
#define INPUT_TASK_STACK 4096

#endif
