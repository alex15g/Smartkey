#include <string.h>
#include <unity.h>

#include "power_monitor.h"

//same values as app_config.h, except the battery limits (the older battery tests keep 11.0 and 11.8 v, the
//limits of app_config.h are REAL_LOW_MV and REAL_OK_MV below)
#define TOP 220000
#define BOTTOM 10000
#define LOST_MV 9000
#define RESTORED_MV 10500
#define LOST_MS 3000
#define RESTORED_MS 5000
#define LOW_MV 11000
#define OK_MV 11800
#define BATTERY_MS 30000
#define ERRORS 5
#define STEP_MS 1000
#define SENSORS_OFF_MV 3000
#define SAMPLES 16
//rail with the adapter (xl4015 output before d1) and with the battery alone
#define ADAPTER_MV 14000
#define BATTERY_MV 12600

static const power_calibration_t NEUTRAL = {.top_ohm = TOP, .bottom_ohm = BOTTOM, .gain = 1.0f, .offset_mv = 0};

static power_monitor_t pm;
static power_config_t cfg;
//events seen since the last reset
static int lost;
static int restored;
static int battery_low;
static int battery_ok;
static int failing;

static const power_reading_t NO_READING = {.valid = false};

static power_reading_t at(uint32_t mv) {
    return (power_reading_t){.valid = true, .mv = mv};
}

static void count(power_changes_t c) {
    lost += c.lost;
    restored += c.restored;
    battery_low += c.battery_low;
    battery_ok += c.battery_ok;
    failing += c.mains_failing + c.battery_failing;
}

static void reset_counts(void) {
    lost = restored = battery_low = battery_ok = failing = 0;
}

static void start(bool battery_enabled) {
    cfg = (power_config_t){
        .mains = {.low_mv = LOST_MV, .high_mv = RESTORED_MV, .low_ms = LOST_MS, .high_ms = RESTORED_MS},
        .battery = {.low_mv = LOW_MV, .high_mv = OK_MV, .low_ms = BATTERY_MS, .high_ms = BATTERY_MS},
        .battery_enabled = battery_enabled,
        .error_limit = ERRORS,
    };
    power_monitor_init(&pm, &cfg, 0);
    reset_counts();
}

//one sample a second from from_ms up to and including to_ms
static void hold(power_reading_t mains, power_reading_t battery, uint32_t from_ms, uint32_t to_ms) {
    for (uint32_t t = from_ms; t <= to_ms; t += STEP_MS) {
        count(power_monitor_update(&pm, mains, battery, t));
    }
}

static void hold_mains(uint32_t mv, uint32_t from_ms, uint32_t to_ms) {
    hold(at(mv), NO_READING, from_ms, to_ms);
}

void setUp(void) {
    start(false);
}

void tearDown(void) {
}

static void test_conversion_with_the_divider_ratio(void) {
    //ratio 23: 230 kohm over 10 kohm
    TEST_ASSERT_EQUAL_UINT32(0, power_rail_mv(0, TOP, BOTTOM, 1000));
    TEST_ASSERT_EQUAL_UINT32(12006, power_rail_mv(522, TOP, BOTTOM, 1000));
    TEST_ASSERT_EQUAL_UINT32(8993, power_rail_mv(391, TOP, BOTTOM, 1000));
    TEST_ASSERT_EQUAL_UINT32(10511, power_rail_mv(457, TOP, BOTTOM, 1000));
    TEST_ASSERT_EQUAL_UINT32(19504, power_rail_mv(848, TOP, BOTTOM, 1000));
    TEST_ASSERT_EQUAL_UINT32(23000, power_rail_mv(1000, TOP, BOTTOM, 1000));
    TEST_ASSERT_EQUAL_UINT32(23, power_rail_mv(1, TOP, BOTTOM, 1000));
}

static void test_conversion_trim_and_limits(void) {
    //a multimeter showing 1 percent more than the log
    TEST_ASSERT_EQUAL_UINT32(12126, power_rail_mv(522, TOP, BOTTOM, 1010));
    TEST_ASSERT_EQUAL_UINT32(11886, power_rail_mv(522, TOP, BOTTOM, 990));
    //no bottom resistor would divide by zero
    TEST_ASSERT_EQUAL_UINT32(0, power_rail_mv(522, TOP, 0, 1000));
    //never wraps around
    TEST_ASSERT_EQUAL_UINT32(UINT32_MAX, power_rail_mv(UINT32_MAX, TOP, BOTTOM, 1000));
}

static void test_filter_rejects_spikes(void) {
    //12 v on the pin with four spikes from the lock coil and the wifi radio
    uint32_t samples[16] = {522, 0, 523, 521, 522, 1800, 520, 524, 522, 523, 3000, 521, 522, 5, 523, 522};
    uint32_t mv = 0;
    TEST_ASSERT_TRUE(power_filter_mv(samples, 16, &mv));
    TEST_ASSERT_UINT32_WITHIN(1, 522, mv);
    TEST_ASSERT_UINT32_WITHIN(15, 12006, power_rail_mv(mv, TOP, BOTTOM, 1000));
}

static void test_filter_limits(void) {
    uint32_t samples[POWER_FILTER_MAX + 1] = {0};
    uint32_t mv = 77;
    TEST_ASSERT_FALSE(power_filter_mv(samples, 0, &mv));
    TEST_ASSERT_FALSE(power_filter_mv(samples, POWER_FILTER_MAX + 1, &mv));
    TEST_ASSERT_EQUAL_UINT32(77, mv);
    samples[0] = 400;
    TEST_ASSERT_TRUE(power_filter_mv(samples, 1, &mv));
    TEST_ASSERT_EQUAL_UINT32(400, mv);
    uint32_t two[2] = {400, 402};
    TEST_ASSERT_TRUE(power_filter_mv(two, 2, &mv));
    TEST_ASSERT_EQUAL_UINT32(401, mv);
}

static void test_starts_with_power_ok(void) {
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
    hold_mains(12000, 0, 60000);
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
    TEST_ASSERT_EQUAL_INT(0, lost + restored + battery_low + battery_ok + failing);
}

static void test_loss_needs_the_full_wait(void) {
    hold_mains(12000, 0, 9000);
    hold_mains(0, 10000, 12000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    count(power_monitor_update(&pm, at(0), NO_READING, 12999));
    TEST_ASSERT_EQUAL_INT(0, lost);
    count(power_monitor_update(&pm, at(0), NO_READING, 13000));
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_TRUE(power_monitor_mains_lost(&pm));
}

static void test_short_dip_does_not_fire(void) {
    //a dip of 2 s, then 12 v again, several times
    for (uint32_t t = 0; t < 60000; t += 4000) {
        hold_mains(5000, t, t + 2000);
        hold_mains(12000, t + 3000, t + 3000);
    }
    TEST_ASSERT_EQUAL_INT(0, lost);
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
}

static void test_one_event_per_state_change(void) {
    hold_mains(0, 0, 600000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(0, restored);
}

static void test_restore_after_loss(void) {
    hold_mains(0, 0, 5000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    hold_mains(12000, 6000, 10000);
    TEST_ASSERT_EQUAL_INT(0, restored);
    hold_mains(12000, 11000, 11000);
    TEST_ASSERT_EQUAL_INT(1, restored);
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
    hold_mains(12000, 12000, 300000);
    TEST_ASSERT_EQUAL_INT(1, restored);
    //and lost again
    hold_mains(0, 301000, 304000);
    TEST_ASSERT_EQUAL_INT(2, lost);
}

static void test_hysteresis_band_keeps_the_state(void) {
    //between 9 and 10.5 v nothing changes, whatever the state
    hold_mains(9500, 0, 60000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    hold_mains(0, 61000, 64000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    hold_mains(10400, 65000, 125000);
    TEST_ASSERT_EQUAL_INT(0, restored);
    TEST_ASSERT_TRUE(power_monitor_mains_lost(&pm));
    hold_mains(10600, 126000, 131000);
    TEST_ASSERT_EQUAL_INT(1, restored);
}

static void test_no_flapping_around_the_threshold(void) {
    //a supply sitting on 9 v, every reading on the other side of the threshold
    for (uint32_t t = 0; t < 120000; t += 2 * STEP_MS) {
        count(power_monitor_update(&pm, at(8990), NO_READING, t));
        count(power_monitor_update(&pm, at(9010), NO_READING, t + STEP_MS));
    }
    TEST_ASSERT_EQUAL_INT(0, lost + restored);
    //once lost, noise around the restore threshold does not flap either
    hold_mains(8000, 120000, 124000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    for (uint32_t t = 125000; t < 245000; t += 2 * STEP_MS) {
        count(power_monitor_update(&pm, at(10490), NO_READING, t));
        count(power_monitor_update(&pm, at(10510), NO_READING, t + STEP_MS));
    }
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(0, restored);
}

static void test_noisy_samples_on_a_good_supply(void) {
    //each reading is filtered from samples with spikes down to 0 v
    for (uint32_t t = 0; t <= 60000; t += STEP_MS) {
        uint32_t samples[16];
        for (size_t i = 0; i < 16; i++) {
            samples[i] = 522 + (uint32_t)((t / STEP_MS + i) % 5) - 2;
        }
        samples[t / STEP_MS % 16] = 0;
        samples[(t / STEP_MS + 7) % 16] = 0;
        uint32_t pin_mv;
        TEST_ASSERT_TRUE(power_filter_mv(samples, 16, &pin_mv));
        count(power_monitor_update(&pm, at(power_rail_mv(pin_mv, TOP, BOTTOM, 1000)), NO_READING, t));
    }
    TEST_ASSERT_EQUAL_INT(0, lost);
}

static void test_read_error_keeps_the_last_state(void) {
    //errors on a good supply never look like a loss
    hold(NO_READING, NO_READING, 0, 60000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
    //errors on a lost supply never look like a restore
    hold_mains(0, 61000, 64000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    hold(NO_READING, NO_READING, 65000, 125000);
    TEST_ASSERT_TRUE(power_monitor_mains_lost(&pm));
    TEST_ASSERT_EQUAL_INT(0, restored);
}

static void test_read_error_restarts_a_pending_change(void) {
    hold_mains(0, 0, 2000);
    hold(NO_READING, NO_READING, 3000, 3000);
    //the wait starts again at the next valid low reading
    hold_mains(0, 4000, 6000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    hold_mains(0, 7000, 7000);
    TEST_ASSERT_EQUAL_INT(1, lost);
}

static void test_repeated_errors_are_reported_once(void) {
    hold(NO_READING, NO_READING, 0, (ERRORS - 2) * STEP_MS);
    TEST_ASSERT_EQUAL_INT(0, failing);
    hold(NO_READING, NO_READING, (ERRORS - 1) * STEP_MS, 100000);
    TEST_ASSERT_EQUAL_INT(1, failing);
    //a valid reading clears the count, new errors are reported again
    hold_mains(12000, 101000, 101000);
    hold(NO_READING, NO_READING, 102000, 102000 + (ERRORS - 1) * STEP_MS);
    TEST_ASSERT_EQUAL_INT(2, failing);
}

static void test_battery_low_and_recovery(void) {
    start(true);
    hold(at(12000), at(12600), 0, 60000);
    TEST_ASSERT_EQUAL_INT(0, battery_low);
    //adapter gone: the mains line drops, the battery line keeps the real level
    hold(at(0), at(12400), 61000, 64000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
    //a sag of 10 s during lock pulses is not a low battery
    hold(at(0), at(10500), 65000, 75000);
    hold(at(0), at(12000), 76000, 76000);
    TEST_ASSERT_EQUAL_INT(0, battery_low);
    //discharged for 30 s
    hold(at(0), at(10900), 77000, 107000);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    TEST_ASSERT_TRUE(power_monitor_battery_low(&pm));
    hold(at(0), at(10900), 108000, 600000);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    //resting voltage climbing to 11.5 v without charge is still low
    hold(at(0), at(11500), 601000, 700000);
    TEST_ASSERT_EQUAL_INT(0, battery_ok);
    //adapter back, the battery charges
    hold(at(12000), at(13600), 701000, 740000);
    TEST_ASSERT_EQUAL_INT(1, restored);
    TEST_ASSERT_EQUAL_INT(1, battery_ok);
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
}

static void test_disabled_battery_is_ignored(void) {
    //nothing is connected on the battery pin: no event, no screen line, no error report
    hold(at(12000), at(0), 0, 600000);
    hold(at(12000), NO_READING, 601000, 700000);
    TEST_ASSERT_EQUAL_INT(0, battery_low + battery_ok + failing);
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
}

static void test_battery_errors_keep_its_state(void) {
    start(true);
    hold(at(12000), at(10000), 0, 31000);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    hold(at(12000), NO_READING, 32000, 100000);
    TEST_ASSERT_TRUE(power_monitor_battery_low(&pm));
    TEST_ASSERT_EQUAL_INT(0, battery_ok);
    TEST_ASSERT_EQUAL_INT(1, failing);
    //the mains line is not touched by battery errors
    TEST_ASSERT_EQUAL_INT(0, lost);
}

static void test_works_across_the_ms_wrap(void) {
    power_monitor_init(&pm, &cfg, UINT32_MAX - 5000);
    reset_counts();
    uint32_t t = UINT32_MAX - 1500;
    for (int i = 0; i < 5; i++, t += STEP_MS) {
        count(power_monitor_update(&pm, at(0), NO_READING, t));
    }
    TEST_ASSERT_EQUAL_INT(1, lost);
}

//calibration

static void test_neutral_calibration_is_the_divider_ratio(void) {
    TEST_ASSERT_EQUAL_UINT32(power_rail_mv(522, TOP, BOTTOM, 1000), power_calibrated_mv(522, &NEUTRAL));
    TEST_ASSERT_EQUAL_UINT32(12006, power_calibrated_mv(522, &NEUTRAL));
    TEST_ASSERT_EQUAL_UINT32(0, power_calibrated_mv(0, &NEUTRAL));
}

static void test_calibration_gain_and_offset(void) {
    power_calibration_t cal = NEUTRAL;
    cal.gain = 1.01f;
    TEST_ASSERT_EQUAL_UINT32(12126, power_calibrated_mv(522, &cal));
    cal.gain = 1.0f;
    cal.offset_mv = -150;
    TEST_ASSERT_EQUAL_UINT32(11856, power_calibrated_mv(522, &cal));
    cal.offset_mv = 200;
    TEST_ASSERT_EQUAL_UINT32(12206, power_calibrated_mv(522, &cal));
    //a negative offset never wraps below 0
    cal.offset_mv = -500;
    TEST_ASSERT_EQUAL_UINT32(0, power_calibrated_mv(10, &cal));
    //no bottom resistor gives 0 before the offset
    cal = NEUTRAL;
    cal.bottom_ohm = 0;
    TEST_ASSERT_EQUAL_UINT32(0, power_calibrated_mv(522, &cal));
}

static void test_calibration_examples_of_the_guide(void) {
    //ratio 1, so the numbers are the rail volts of POWER_CALIBRATION.md
    power_calibration_t cal = {.top_ohm = 0, .bottom_ohm = 1, .gain = 1.0f, .offset_mv = 0};
    //one point: log 13.20 v, multimeter 13.45 v, gain 13.45 / 13.20
    cal.gain = 1.0189f;
    TEST_ASSERT_UINT32_WITHIN(1, 13450, power_calibrated_mv(13200, &cal));
    //two points: log 9.85 v and 13.78 v, multimeter 10.00 v and 14.00 v
    cal.gain = 1.0178f;
    cal.offset_mv = -25;
    TEST_ASSERT_UINT32_WITHIN(1, 10000, power_calibrated_mv(9850, &cal));
    TEST_ASSERT_UINT32_WITHIN(1, 14000, power_calibrated_mv(13780, &cal));
}

//sample level sequences: adc samples -> filter -> calibration -> monitor

static uint32_t noise_seed;

//deterministic noise in [-amplitude, amplitude]
static int32_t noise(int32_t amplitude) {
    noise_seed = noise_seed * 1103515245u + 12345u;
    return (int32_t)((noise_seed >> 16) % (uint32_t)(2 * amplitude + 1)) - amplitude;
}

//pin voltage of the 220k/10k divider for a rail voltage
static uint32_t pin_for(uint32_t rail_mv) {
    return (rail_mv * BOTTOM + (TOP + BOTTOM) / 2) / (TOP + BOTTOM);
}

//one reading from SAMPLES adc samples around the rail voltage, spikes are samples forced to 0 v
static power_reading_t sampled(uint32_t rail_mv, int32_t noise_mv, size_t spikes) {
    uint32_t samples[SAMPLES];
    for (size_t i = 0; i < SAMPLES; i++) {
        int32_t pin = (int32_t)pin_for(rail_mv) + noise(noise_mv);
        samples[i] = pin < 0 ? 0 : (uint32_t)pin;
    }
    for (size_t i = 0; i < spikes && i < SAMPLES; i++) {
        samples[(i * 5) % SAMPLES] = 0;
    }
    uint32_t pin_mv;
    TEST_ASSERT_TRUE(power_filter_mv(samples, SAMPLES, &pin_mv));
    return at(power_calibrated_mv(pin_mv, &NEUTRAL));
}

static void test_adc_noise_on_a_good_supply_never_fires(void) {
    //25 mv of noise on the pin is more than half a volt on the rail
    noise_seed = 1;
    for (uint32_t t = 0; t <= 600000; t += STEP_MS) {
        count(power_monitor_update(&pm, sampled(ADAPTER_MV, 25, t % 7 == 0 ? 3 : 0), NO_READING, t));
    }
    TEST_ASSERT_EQUAL_INT(0, lost + restored + failing);
}

static void test_short_glitch_never_fires(void) {
    noise_seed = 2;
    hold_mains(ADAPTER_MV, 0, 10000);
    //six of the sixteen samples at 0 v inside one reading
    count(power_monitor_update(&pm, sampled(ADAPTER_MV, 10, 6), NO_READING, 11000));
    //two whole readings at 0 v: a loose plug for two seconds
    count(power_monitor_update(&pm, sampled(0, 10, 0), NO_READING, 12000));
    count(power_monitor_update(&pm, sampled(0, 10, 0), NO_READING, 13000));
    for (uint32_t t = 14000; t <= 120000; t += STEP_MS) {
        count(power_monitor_update(&pm, sampled(ADAPTER_MV, 10, 0), NO_READING, t));
    }
    TEST_ASSERT_EQUAL_INT(0, lost + restored);
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
}

static void test_slow_drop_fires_once_after_the_wait(void) {
    //the xl4015 capacitors draining through the divider: 14 v to 0 v in 70 s
    noise_seed = 3;
    uint32_t crossed_ms = 0;
    uint32_t lost_ms = 0;
    for (uint32_t t = 0; t <= 200000; t += STEP_MS) {
        uint32_t rail = t >= 70000 ? 0 : ADAPTER_MV - ADAPTER_MV / 70 * (t / 1000);
        if (crossed_ms == 0 && rail < LOST_MV) {
            crossed_ms = t;
        }
        power_changes_t c = power_monitor_update(&pm, sampled(rail, 25, 0), NO_READING, t);
        if (c.lost) {
            lost_ms = t;
        }
        count(c);
    }
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(0, restored);
    //the noise may hold the change back a few readings near 9 v, never longer
    TEST_ASSERT_TRUE(lost_ms >= crossed_ms + LOST_MS - 2 * STEP_MS);
    TEST_ASSERT_TRUE(lost_ms <= crossed_ms + LOST_MS + 5 * STEP_MS);
}

static void test_sudden_drop_fires_after_exactly_the_wait(void) {
    noise_seed = 4;
    for (uint32_t t = 0; t < 10000; t += STEP_MS) {
        count(power_monitor_update(&pm, sampled(ADAPTER_MV, 25, 0), NO_READING, t));
    }
    for (uint32_t t = 10000; t < 13000; t += STEP_MS) {
        count(power_monitor_update(&pm, sampled(0, 25, 0), NO_READING, t));
    }
    TEST_ASSERT_EQUAL_INT(0, lost);
    count(power_monitor_update(&pm, sampled(0, 25, 0), NO_READING, 13000));
    TEST_ASSERT_EQUAL_INT(1, lost);
    //and back after the restore wait
    for (uint32_t t = 14000; t < 19000; t += STEP_MS) {
        count(power_monitor_update(&pm, sampled(ADAPTER_MV, 25, 0), NO_READING, t));
    }
    TEST_ASSERT_EQUAL_INT(0, restored);
    count(power_monitor_update(&pm, sampled(ADAPTER_MV, 25, 0), NO_READING, 19000));
    TEST_ASSERT_EQUAL_INT(1, restored);
}

//sensors not wired

static int sensors_off;
static int sensors_back;

static void start_with_sensor_check(void) {
    start(true);
    cfg.sensors_off_mv = SENSORS_OFF_MV;
    power_monitor_init(&pm, &cfg, 0);
    sensors_off = sensors_back = 0;
}

static void hold_both(uint32_t mains_mv, uint32_t battery_mv, uint32_t from_ms, uint32_t to_ms) {
    for (uint32_t t = from_ms; t <= to_ms; t += STEP_MS) {
        power_changes_t c = power_monitor_update(&pm, at(mains_mv), at(battery_mv), t);
        sensors_off += c.sensors_off;
        sensors_back += c.sensors_back;
        count(c);
    }
}

static void test_both_lines_near_zero_give_no_events(void) {
    start_with_sensor_check();
    //board on usb, dividers not wired: the bottom resistors or the adc floor give about 0 v
    hold_both(0, 0, 0, 600000);
    hold_both(2300, 1800, 601000, 700000);
    TEST_ASSERT_EQUAL_INT(1, sensors_off);
    TEST_ASSERT_EQUAL_INT(0, sensors_back);
    TEST_ASSERT_EQUAL_INT(0, lost + restored + battery_low + battery_ok + failing);
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
}

static void test_sensors_read_again_after_wiring(void) {
    start_with_sensor_check();
    hold_both(0, 0, 0, 60000);
    //circuit connected with the adapter: one log line, no POWER_RESTORED, the state was never lost
    hold_both(ADAPTER_MV, 13400, 61000, 120000);
    TEST_ASSERT_EQUAL_INT(1, sensors_off);
    TEST_ASSERT_EQUAL_INT(1, sensors_back);
    TEST_ASSERT_EQUAL_INT(0, lost + restored + battery_low + battery_ok);
    //the checks work again: the adapter unplugged
    hold_both(0, BATTERY_MV, 121000, 124000);
    TEST_ASSERT_EQUAL_INT(1, lost);
}

static void test_sensors_off_restarts_a_pending_loss(void) {
    start_with_sensor_check();
    hold_both(0, BATTERY_MV, 0, 2000);
    hold_both(0, 0, 3000, 3000);
    hold_both(0, BATTERY_MV, 4000, 6000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    hold_both(0, BATTERY_MV, 7000, 7000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    //a lost mains is kept while the sensors look off, nothing is restored
    hold_both(0, 0, 8000, 60000);
    TEST_ASSERT_TRUE(power_monitor_mains_lost(&pm));
    TEST_ASSERT_EQUAL_INT(0, restored);
    TEST_ASSERT_EQUAL_INT(2, sensors_off);
}

static void test_one_line_near_zero_is_a_real_reading(void) {
    start_with_sensor_check();
    //battery disconnected or blown fuse while the adapter works: battery low, never sensors off
    hold_both(ADAPTER_MV, 0, 0, 31000);
    TEST_ASSERT_EQUAL_INT(0, sensors_off);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    TEST_ASSERT_EQUAL_INT(0, lost);
}

static void test_sensor_check_needs_the_battery_line(void) {
    //without the battery line a mains at 0 v cannot be told from a missing divider: it is a loss
    start(false);
    cfg.sensors_off_mv = SENSORS_OFF_MV;
    power_monitor_init(&pm, &cfg, 0);
    hold_mains(0, 0, 3000);
    TEST_ASSERT_EQUAL_INT(1, lost);
}

//boot

static void test_boot_on_battery_reports_power_lost_after_the_wait(void) {
    //the box starts without the adapter, the battery keeps the rail
    start_with_sensor_check();
    hold_both(0, BATTERY_MV, 0, 2000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    hold_both(0, BATTERY_MV, 3000, 3000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_TRUE(power_monitor_mains_lost(&pm));
    hold_both(0, BATTERY_MV, 4000, 600000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(0, sensors_off + battery_low);
}

static void test_boot_with_the_adapter_reports_nothing(void) {
    start_with_sensor_check();
    hold_both(ADAPTER_MV, 13400, 0, 600000);
    TEST_ASSERT_EQUAL_INT(0, lost + restored + battery_low + battery_ok + sensors_off + sensors_back);
}

static void test_boot_on_a_low_battery_reports_both(void) {
    start_with_sensor_check();
    hold_both(0, 10800, 0, 30000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
}

//values of the mounted board: pin 600 mv at 14.05 v on the mains node, pin 580 mv at 13.47 v on the rail

#define REAL_LOW_MV 11800
#define REAL_OK_MV 12600
//rail of the real board: adapter charging the battery, and the battery alone
#define CHARGING_MV 13300
#define BATTERY_ONLY_MV 12800

static void start_real_limits(void) {
    start(true);
    cfg.battery.low_mv = REAL_LOW_MV;
    cfg.battery.high_mv = REAL_OK_MV;
    power_monitor_init(&pm, &cfg, 0);
}

static void test_measured_pins_convert_to_the_measured_rails(void) {
    //the multimeter pin values give the rail within the 2 percent of resistor and meter tolerance
    TEST_ASSERT_EQUAL_UINT32(13800, power_calibrated_mv(600, &NEUTRAL));
    TEST_ASSERT_UINT32_WITHIN(300, 14050, power_calibrated_mv(600, &NEUTRAL));
    TEST_ASSERT_EQUAL_UINT32(13340, power_calibrated_mv(580, &NEUTRAL));
    TEST_ASSERT_UINT32_WITHIN(150, 13470, power_calibrated_mv(580, &NEUTRAL));
}

static void test_real_rail_range_stays_inside_the_adc_range(void) {
    //the adc reads 100 to 1250 mv on the pin: every threshold and the adapter voltage must be inside
    const uint32_t rails[] = {LOST_MV, RESTORED_MV, REAL_LOW_MV, REAL_OK_MV, BATTERY_ONLY_MV, CHARGING_MV, 14050,
                              19500};
    for (size_t i = 0; i < sizeof(rails) / sizeof(rails[0]); i++) {
        uint32_t pin = pin_for(rails[i]);
        TEST_ASSERT_TRUE(pin >= 100);
        TEST_ASSERT_TRUE(pin <= 1250);
    }
}

static void test_mains_with_real_values_lost_and_restored_once(void) {
    start_real_limits();
    hold_both(14050, CHARGING_MV, 0, 600000);
    TEST_ASSERT_EQUAL_INT(0, lost + restored);
    //adapter unplugged: the mains node falls to 0 v, the rail stays on the battery
    hold_both(0, BATTERY_ONLY_MV, 601000, 603000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    hold_both(0, BATTERY_ONLY_MV, 604000, 604000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    //adapter back: the restore needs 5 s above 10.5 v
    hold_both(14050, CHARGING_MV, 605000, 609000);
    TEST_ASSERT_EQUAL_INT(0, restored);
    hold_both(14050, CHARGING_MV, 610000, 610000);
    TEST_ASSERT_EQUAL_INT(1, restored);
    TEST_ASSERT_EQUAL_INT(0, battery_low);
}

static void test_mains_hysteresis_band_with_real_values(void) {
    start_real_limits();
    //a slowly falling mains node between 10.5 and 9 v does not count as lost
    hold_both(14050, CHARGING_MV, 0, 10000);
    hold_both(10000, BATTERY_ONLY_MV, 11000, 100000);
    TEST_ASSERT_EQUAL_INT(0, lost);
    hold_both(8900, BATTERY_ONLY_MV, 101000, 104000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    //after the loss the band keeps it lost until 10.5 v
    hold_both(10000, BATTERY_ONLY_MV, 105000, 200000);
    TEST_ASSERT_EQUAL_INT(0, restored);
    hold_both(10600, BATTERY_ONLY_MV, 201000, 206000);
    TEST_ASSERT_EQUAL_INT(1, restored);
}

static void test_battery_only_at_12_8_v_is_good(void) {
    start_real_limits();
    //a full battery with the adapter gone, mains reports lost but the battery stays good
    hold_both(0, BATTERY_ONLY_MV, 0, 3600000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(0, battery_low);
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
}

static void test_charging_rail_never_reports_a_low_battery(void) {
    start_real_limits();
    hold_both(14050, CHARGING_MV, 0, 3600000);
    TEST_ASSERT_EQUAL_INT(0, battery_low + battery_ok);
}

static void test_battery_low_at_the_new_limit(void) {
    start_real_limits();
    //11.79 v is below the limit but not for 30 s yet
    hold_both(0, 11790, 0, 29000);
    TEST_ASSERT_EQUAL_INT(0, battery_low);
    hold_both(0, 11790, 30000, 30000);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    TEST_ASSERT_TRUE(power_monitor_battery_low(&pm));
    //still one event while it stays low
    hold_both(0, 11790, 31000, 600000);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
}

static void test_battery_exactly_at_the_low_limit_is_good(void) {
    start_real_limits();
    hold_both(0, REAL_LOW_MV, 0, 600000);
    TEST_ASSERT_EQUAL_INT(0, battery_low);
}

static void test_battery_sag_under_the_lock_pulse_is_not_low(void) {
    start_real_limits();
    //the 2 a coil pulse pulls the rail under 11.8 v for a few seconds, a whole pulse is far below 30 s
    hold_both(0, BATTERY_ONLY_MV, 0, 60000);
    hold_both(0, 11200, 61000, 66000);
    hold_both(0, BATTERY_ONLY_MV, 67000, 200000);
    TEST_ASSERT_EQUAL_INT(0, battery_low);
}

static void test_battery_recovery_needs_12_6_v(void) {
    start_real_limits();
    hold_both(0, 11500, 0, 30000);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    //resting voltage between 11.8 and 12.6 v is still low
    hold_both(0, 12000, 31000, 100000);
    hold_both(0, 12599, 101000, 200000);
    TEST_ASSERT_EQUAL_INT(0, battery_ok);
    TEST_ASSERT_TRUE(power_monitor_battery_low(&pm));
    //12.6 v for 30 s is good again
    hold_both(0, REAL_OK_MV, 201000, 231000);
    TEST_ASSERT_EQUAL_INT(1, battery_ok);
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
}

static void test_battery_recovers_when_the_adapter_charges_it(void) {
    start_real_limits();
    hold_both(0, 11500, 0, 30000);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    //adapter back: the charging rail of 13.3 v is above the recovery limit
    hold_both(14050, CHARGING_MV, 31000, 66000);
    TEST_ASSERT_EQUAL_INT(1, restored);
    TEST_ASSERT_EQUAL_INT(1, battery_ok);
    TEST_ASSERT_FALSE(power_monitor_battery_low(&pm));
}

//audit additions: same update, sensor limit, counter wrap, sensors off during a loss

static void test_lost_and_battery_low_in_the_same_update(void) {
    start_real_limits();
    //the battery has been low for 27 s, the adapter goes away 3 s before the battery wait ends
    hold_both(14050, 11500, 0, 26000);
    hold_both(0, 11500, 27000, 29000);
    TEST_ASSERT_EQUAL_INT(0, lost + battery_low);
    power_changes_t c = power_monitor_update(&pm, at(0), at(11500), 30000);
    count(c);
    TEST_ASSERT_TRUE(c.lost);
    TEST_ASSERT_TRUE(c.battery_low);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    //nothing more while both stay as they are
    hold_both(0, 11500, 31000, 600000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
}

static void test_sensors_off_limit_is_exactly_3_v(void) {
    //2999 mv on both lines: the dividers are not wired
    start_with_sensor_check();
    hold_both(SENSORS_OFF_MV - 1, SENSORS_OFF_MV - 1, 0, 10000);
    TEST_ASSERT_EQUAL_INT(1, sensors_off);
    TEST_ASSERT_EQUAL_INT(0, lost);
    //3000 mv is a real reading: the mains is lost after the wait
    start_with_sensor_check();
    hold_both(SENSORS_OFF_MV, SENSORS_OFF_MV, 0, 10000);
    TEST_ASSERT_EQUAL_INT(0, sensors_off);
    TEST_ASSERT_EQUAL_INT(1, lost);
    //one line at the limit is enough to count as wired
    start_with_sensor_check();
    hold_both(SENSORS_OFF_MV - 1, SENSORS_OFF_MV, 0, 10000);
    TEST_ASSERT_EQUAL_INT(0, sensors_off);
}

static void test_events_across_the_ms_wrap(void) {
    start_real_limits();
    power_monitor_init(&pm, &cfg, UINT32_MAX - 5000);
    reset_counts();
    uint32_t t = UINT32_MAX - 4000;
    //low battery fires 30 s after its first reading, the counter wraps on the way
    for (int i = 0; i <= 30; i++, t += STEP_MS) {
        count(power_monitor_update(&pm, at(ADAPTER_MV), at(11500), t));
    }
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    TEST_ASSERT_TRUE(t < 40000);
    //lost after 3 s
    for (int i = 0; i <= 3; i++, t += STEP_MS) {
        count(power_monitor_update(&pm, at(0), at(11500), t));
    }
    TEST_ASSERT_EQUAL_INT(1, lost);
    //restored after 5 s and the battery good again after 30 s, both counted once
    for (int i = 0; i <= 30; i++, t += STEP_MS) {
        count(power_monitor_update(&pm, at(ADAPTER_MV), at(CHARGING_MV), t));
    }
    TEST_ASSERT_EQUAL_INT(1, restored);
    TEST_ASSERT_EQUAL_INT(1, battery_ok);
    TEST_ASSERT_EQUAL_INT(1, battery_low);
    TEST_ASSERT_EQUAL_INT(1, lost);
}

static void test_sensors_off_during_a_loss_keeps_the_lost_state(void) {
    start_with_sensor_check();
    hold_both(0, BATTERY_MV, 0, 3000);
    TEST_ASSERT_EQUAL_INT(1, lost);
    //both lines near 0 v for a while: no new event and the state is kept
    hold_both(0, 0, 4000, 10000);
    TEST_ASSERT_EQUAL_INT(1, sensors_off);
    TEST_ASSERT_TRUE(power_monitor_mains_lost(&pm));
    TEST_ASSERT_EQUAL_INT(0, restored);
    TEST_ASSERT_EQUAL_INT(1, lost);
    //the lines read again with the adapter back: one restore after the wait
    hold_both(ADAPTER_MV, 13400, 11000, 15000);
    TEST_ASSERT_EQUAL_INT(1, sensors_back);
    TEST_ASSERT_EQUAL_INT(0, restored);
    hold_both(ADAPTER_MV, 13400, 16000, 16000);
    TEST_ASSERT_EQUAL_INT(1, restored);
    TEST_ASSERT_EQUAL_INT(1, lost);
    TEST_ASSERT_FALSE(power_monitor_mains_lost(&pm));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_conversion_with_the_divider_ratio);
    RUN_TEST(test_conversion_trim_and_limits);
    RUN_TEST(test_filter_rejects_spikes);
    RUN_TEST(test_filter_limits);
    RUN_TEST(test_starts_with_power_ok);
    RUN_TEST(test_loss_needs_the_full_wait);
    RUN_TEST(test_short_dip_does_not_fire);
    RUN_TEST(test_one_event_per_state_change);
    RUN_TEST(test_restore_after_loss);
    RUN_TEST(test_hysteresis_band_keeps_the_state);
    RUN_TEST(test_no_flapping_around_the_threshold);
    RUN_TEST(test_noisy_samples_on_a_good_supply);
    RUN_TEST(test_read_error_keeps_the_last_state);
    RUN_TEST(test_read_error_restarts_a_pending_change);
    RUN_TEST(test_repeated_errors_are_reported_once);
    RUN_TEST(test_battery_low_and_recovery);
    RUN_TEST(test_disabled_battery_is_ignored);
    RUN_TEST(test_battery_errors_keep_its_state);
    RUN_TEST(test_works_across_the_ms_wrap);
    RUN_TEST(test_neutral_calibration_is_the_divider_ratio);
    RUN_TEST(test_calibration_gain_and_offset);
    RUN_TEST(test_calibration_examples_of_the_guide);
    RUN_TEST(test_adc_noise_on_a_good_supply_never_fires);
    RUN_TEST(test_short_glitch_never_fires);
    RUN_TEST(test_slow_drop_fires_once_after_the_wait);
    RUN_TEST(test_sudden_drop_fires_after_exactly_the_wait);
    RUN_TEST(test_both_lines_near_zero_give_no_events);
    RUN_TEST(test_sensors_read_again_after_wiring);
    RUN_TEST(test_sensors_off_restarts_a_pending_loss);
    RUN_TEST(test_one_line_near_zero_is_a_real_reading);
    RUN_TEST(test_sensor_check_needs_the_battery_line);
    RUN_TEST(test_boot_on_battery_reports_power_lost_after_the_wait);
    RUN_TEST(test_boot_with_the_adapter_reports_nothing);
    RUN_TEST(test_boot_on_a_low_battery_reports_both);
    RUN_TEST(test_measured_pins_convert_to_the_measured_rails);
    RUN_TEST(test_real_rail_range_stays_inside_the_adc_range);
    RUN_TEST(test_mains_with_real_values_lost_and_restored_once);
    RUN_TEST(test_mains_hysteresis_band_with_real_values);
    RUN_TEST(test_battery_only_at_12_8_v_is_good);
    RUN_TEST(test_charging_rail_never_reports_a_low_battery);
    RUN_TEST(test_battery_low_at_the_new_limit);
    RUN_TEST(test_battery_exactly_at_the_low_limit_is_good);
    RUN_TEST(test_battery_sag_under_the_lock_pulse_is_not_low);
    RUN_TEST(test_battery_recovery_needs_12_6_v);
    RUN_TEST(test_battery_recovers_when_the_adapter_charges_it);
    RUN_TEST(test_lost_and_battery_low_in_the_same_update);
    RUN_TEST(test_sensors_off_limit_is_exactly_3_v);
    RUN_TEST(test_events_across_the_ms_wrap);
    RUN_TEST(test_sensors_off_during_a_loss_keeps_the_lost_state);
    return UNITY_END();
}
