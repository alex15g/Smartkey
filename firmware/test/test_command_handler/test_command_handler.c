#include <string.h>
#include <unity.h>

#include "command_handler.h"

#define NOW 1000
#define OWN_SLOT 1

static command_handler_t handler;
static command_port_t port;
static bool synced;
static int64_t now;
static bool save_works;
static bool ready;
static bool pulse_works;
static int saves;
static int pulses;
static int denials;
static bool last_locked_out;
//what a reboot would find in the flash
static cmd_guard_t flash;
static bool saved_before_pulse;

static bool fake_synced(void) {
    return synced;
}

static int64_t fake_now(void) {
    return now;
}

static bool fake_save(const cmd_guard_t *guard) {
    saves++;
    if (save_works) {
        flash = *guard;
    }
    return save_works;
}

static bool fake_ready(void) {
    return ready;
}

static bool fake_unlock(void) {
    saved_before_pulse = flash.records[0].used;
    if (pulse_works) {
        pulses++;
    }
    return pulse_works;
}

static void fake_deny(bool locked_out) {
    denials++;
    last_locked_out = locked_out;
}

static void reboot(void) {
    command_handler_init(&handler, &port, OWN_SLOT, &flash);
}

void setUp(void) {
    synced = true;
    now = NOW;
    save_works = true;
    ready = true;
    pulse_works = true;
    saves = 0;
    pulses = 0;
    denials = 0;
    last_locked_out = false;
    saved_before_pulse = false;
    cmd_guard_init(&flash);
    port = (command_port_t){fake_synced, fake_now, fake_save, fake_ready, fake_unlock, fake_deny};
    reboot();
}

void tearDown(void) {
}

static device_command_t make(command_type_t type, const char *id) {
    device_command_t command = {.type = type, .slot = OWN_SLOT, .expires_at_s = NOW + 90};
    strcpy(command.command_id, id);
    return command;
}

static cmd_reason_t run(command_type_t type, const char *id) {
    device_command_t command = make(type, id);
    return command_handler_run(&handler, &command);
}

static void test_valid_unlock_pulses_once(void) {
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(1, pulses);
}

static void test_the_id_is_saved_before_the_pulse(void) {
    run(COMMAND_UNLOCK, "a");
    TEST_ASSERT_TRUE(saved_before_pulse);
}

static void test_repeated_unlock_only_repeats_the_answer(void) {
    run(COMMAND_UNLOCK, "a");
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(1, pulses);
}

static void test_repeated_unlock_after_a_reboot(void) {
    run(COMMAND_UNLOCK, "a");
    reboot();
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(1, pulses);
}

static void test_expired_unlock(void) {
    now = NOW + 90;
    TEST_ASSERT_EQUAL(CMD_REASON_EXPIRED, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_unlock_without_clock(void) {
    synced = false;
    TEST_ASSERT_EQUAL(CMD_REASON_NO_CLOCK, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_refused_unlock_stays_refused(void) {
    synced = false;
    run(COMMAND_UNLOCK, "a");
    synced = true;
    //the backend was told it failed, so it must not open later
    TEST_ASSERT_EQUAL(CMD_REASON_NO_CLOCK, run(COMMAND_UNLOCK, "a"));
    reboot();
    TEST_ASSERT_EQUAL(CMD_REASON_NO_CLOCK, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_unlock_for_another_slot(void) {
    device_command_t command = make(COMMAND_UNLOCK, "a");
    command.slot = OWN_SLOT + 1;
    TEST_ASSERT_EQUAL(CMD_REASON_WRONG_SLOT, command_handler_run(&handler, &command));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_unconfigured_box_never_unlocks(void) {
    command_handler_init(&handler, &port, 0, &flash);
    TEST_ASSERT_EQUAL(CMD_REASON_WRONG_SLOT, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_lock_not_ready(void) {
    ready = false;
    TEST_ASSERT_EQUAL(CMD_REASON_BUSY, run(COMMAND_UNLOCK, "a"));
    ready = true;
    TEST_ASSERT_EQUAL(CMD_REASON_BUSY, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_refused_pulse_is_reported_as_busy(void) {
    pulse_works = false;
    TEST_ASSERT_EQUAL(CMD_REASON_BUSY, run(COMMAND_UNLOCK, "a"));
    pulse_works = true;
    reboot();
    TEST_ASSERT_EQUAL(CMD_REASON_BUSY, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_no_pulse_when_the_id_cannot_be_saved(void) {
    save_works = false;
    TEST_ASSERT_EQUAL(CMD_REASON_STORAGE, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL(CMD_REASON_STORAGE, run(COMMAND_UNLOCK, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_deny_shows_the_reason_and_never_pulses(void) {
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run(COMMAND_DENY, "a"));
    TEST_ASSERT_FALSE(last_locked_out);
    device_command_t command = make(COMMAND_DENY, "b");
    command.locked_out = true;
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, command_handler_run(&handler, &command));
    TEST_ASSERT_TRUE(last_locked_out);
    TEST_ASSERT_EQUAL_INT(2, denials);
    TEST_ASSERT_EQUAL_INT(0, pulses);
}

static void test_repeated_deny_counts_once(void) {
    run(COMMAND_DENY, "a");
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run(COMMAND_DENY, "a"));
    TEST_ASSERT_EQUAL_INT(1, denials);
}

static void test_expired_deny_is_refused(void) {
    now = NOW + 90;
    TEST_ASSERT_EQUAL(CMD_REASON_EXPIRED, run(COMMAND_DENY, "a"));
    TEST_ASSERT_EQUAL_INT(0, denials);
}

static void test_unsupported_and_invalid_do_nothing(void) {
    TEST_ASSERT_EQUAL(CMD_REASON_UNSUPPORTED, run(COMMAND_UNSUPPORTED, "a"));
    TEST_ASSERT_EQUAL(CMD_REASON_INVALID, run(COMMAND_INVALID, "a"));
    TEST_ASSERT_EQUAL(CMD_REASON_INVALID, run((command_type_t)99, "a"));
    TEST_ASSERT_EQUAL_INT(0, pulses + denials + saves);
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_valid_unlock_pulses_once);
    RUN_TEST(test_the_id_is_saved_before_the_pulse);
    RUN_TEST(test_repeated_unlock_only_repeats_the_answer);
    RUN_TEST(test_repeated_unlock_after_a_reboot);
    RUN_TEST(test_expired_unlock);
    RUN_TEST(test_unlock_without_clock);
    RUN_TEST(test_refused_unlock_stays_refused);
    RUN_TEST(test_unlock_for_another_slot);
    RUN_TEST(test_unconfigured_box_never_unlocks);
    RUN_TEST(test_lock_not_ready);
    RUN_TEST(test_refused_pulse_is_reported_as_busy);
    RUN_TEST(test_no_pulse_when_the_id_cannot_be_saved);
    RUN_TEST(test_deny_shows_the_reason_and_never_pulses);
    RUN_TEST(test_repeated_deny_counts_once);
    RUN_TEST(test_expired_deny_is_refused);
    RUN_TEST(test_unsupported_and_invalid_do_nothing);
    return UNITY_END();
}
