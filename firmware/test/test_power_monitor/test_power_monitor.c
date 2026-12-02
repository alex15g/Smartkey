#include <string.h>
#include <unity.h>

#include "power_monitor.h"

//same values as app_config.h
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
    return UNITY_END();
}
