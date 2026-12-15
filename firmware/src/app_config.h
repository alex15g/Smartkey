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

//power monitoring, steps after building the circuit in POWER_CALIBRATION.md
//true because the 220k/10k divider on gpio34 is mounted, a floating pin would report a false POWER_LOST
#define POWER_MAINS_ENABLED true
//dev only: true writes the measured voltages every POWER_DEBUG_LOG_MS, to compare them with a multimeter
//true during the board calibration, set it back to false afterwards
#define POWER_DEBUG_LOG false
#define POWER_DEBUG_LOG_MS 10000

//calibration, the only place to change after the multimeter check
//volts on the rail = volts from the divider ratio * gain + offset; neutral values are gain 1.0f and offset 0
//mains: 220 kohm from the xl4015 output (before d1) to gpio34, 10 kohm to gnd, ratio 23
#define POWER_MAINS_DIVIDER_TOP_OHM 220000
#define POWER_MAINS_DIVIDER_BOTTOM_OHM 10000
#define POWER_MAINS_GAIN 1.0f
#define POWER_MAINS_OFFSET_MV 0
//battery: 220 kohm from the rail (battery side of d1) to gpio35, 10 kohm to gnd, ratio 23
#define POWER_BATTERY_DIVIDER_TOP_OHM 220000
#define POWER_BATTERY_DIVIDER_BOTTOM_OHM 10000
#define POWER_BATTERY_GAIN 1.0f
#define POWER_BATTERY_OFFSET_MV 0

#define POWER_SAMPLE_MS 1000
//one reading is the average of the middle half of these samples
#define POWER_SAMPLES 16
//both lines below this: the dividers are not wired or the board runs from usb only, no events then
//the adc cannot read below about 0.1 v on the pin, 2.3 v on the rail
#define POWER_SENSORS_OFF_MV 3000
//the xl4015 output sits near 14 v with the adapter, so 9 v only happens when the adapter is gone
#define POWER_MAINS_LOST_MV 9000
#define POWER_MAINS_RESTORED_MV 10500
//every reading must stay low this long, a loose plug or a short dip does not count
#define POWER_MAINS_LOST_MS 3000
#define POWER_MAINS_RESTORED_MS 5000
//true because the battery and its divider on PIN_POWER_BATTERY are mounted, needs POWER_MAINS_ENABLED
//with the adapter connected gpio35 shows the charging voltage of the rail (13.3 to 13.5 v), the real battery
//voltage is only read when the adapter is missing
#define POWER_BATTERY_ENABLED true
//12 v lead acid: below 11.8 v only a quarter is left, it must climb back above 12.6 v (adapter charging) to count as good
#define POWER_BATTERY_LOW_MV 11800
#define POWER_BATTERY_OK_MV 12600
//long waits, the battery sags for a moment during every lock pulse
#define POWER_BATTERY_LOW_MS 30000
#define POWER_BATTERY_OK_MS 30000
//consecutive read errors after which the log says the measurement is failing
#define POWER_ERROR_LIMIT 5
#define POWER_TASK_STACK 4096
//below the app and input tasks, above the offline check
#define POWER_TASK_PRIORITY 2

#define APP_TICK_MS 50
#define APP_QUEUE_LEN 16
#define APP_TASK_STACK 6144
#define INPUT_TASK_STACK 4096

#endif
