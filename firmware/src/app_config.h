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

//power monitoring: each line reaches its pin through 220 kohm (top) and 10 kohm (bottom), 12 v gives about 0.52 v
//set true after mounting the 220k/10k divider on gpio34, a floating pin would report a false POWER_LOST
#define POWER_MAINS_ENABLED false
#define POWER_DIVIDER_TOP_OHM 220000
#define POWER_DIVIDER_BOTTOM_OHM 10000
//correction from the multimeter: volts on the rail / volts in the log * 1000, 1000 means none
#define POWER_MAINS_TRIM_PERMILLE 1000
#define POWER_BATTERY_TRIM_PERMILLE 1000
#define POWER_SAMPLE_MS 1000
//one reading is the average of the middle half of these samples
#define POWER_SAMPLES 16
//the xl4015 gives 12 v and about 11.8 v during a lock pulse, so 9 v only happens when the adapter is gone
#define POWER_MAINS_LOST_MV 9000
#define POWER_MAINS_RESTORED_MV 10500
//every reading must stay low this long, a loose plug or a short dip does not count
#define POWER_MAINS_LOST_MS 3000
#define POWER_MAINS_RESTORED_MS 5000
//false until the battery and its divider on PIN_POWER_BATTERY are mounted, needs POWER_MAINS_ENABLED
#define POWER_BATTERY_ENABLED false
//12 v lead acid: about 11 v is nearly empty, it must climb back above 11.8 v (charging) to count as good
#define POWER_BATTERY_LOW_MV 11000
#define POWER_BATTERY_OK_MV 11800
//long waits, the battery sags for a moment during every lock pulse
#define POWER_BATTERY_LOW_MS 30000
#define POWER_BATTERY_OK_MS 30000
//consecutive read errors after which the log says the measurement is failing
#define POWER_ERROR_LIMIT 5
//how often the voltages are written to the log
#define POWER_LOG_MS 30000
#define POWER_TASK_STACK 4096
//below the app and input tasks, above the offline check
#define POWER_TASK_PRIORITY 2

#define APP_TICK_MS 50
#define APP_QUEUE_LEN 16
#define APP_TASK_STACK 6144
#define INPUT_TASK_STACK 4096

#endif
