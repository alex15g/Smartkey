#include <stdio.h>
#include <unity.h>

#include "cmd_guard.h"

static cmd_guard_t guard;

void setUp(void) {
    cmd_guard_init(&guard);
}

void tearDown(void) {
}

static void test_fresh_command_is_executed(void) {
    cmd_reason_t reason;
    TEST_ASSERT_EQUAL(CMD_EXECUTE, cmd_guard_check(&guard, "a", 100, 50, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, reason);
}

static void test_expired_command_is_rejected(void) {
    cmd_reason_t reason;
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check(&guard, "a", 100, 100, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_EXPIRED, reason);
    TEST_ASSERT_EQUAL_STRING("expired", cmd_reason_text(reason));
}

static void test_unsynced_clock_is_rejected(void) {
    cmd_reason_t reason;
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check(&guard, "a", 100, 50, false, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_NO_CLOCK, reason);
}

static void test_invalid_ids_are_rejected(void) {
    char long_id[CMD_ID_MAX + 2];
    for (int i = 0; i < CMD_ID_MAX + 1; i++) {
        long_id[i] = 'x';
    }
    long_id[CMD_ID_MAX + 1] = '\0';
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check(&guard, "", 100, 50, true, NULL));
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check(&guard, NULL, 100, 50, true, NULL));
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check(&guard, long_id, 100, 50, true, NULL));
}

static void test_duplicate_replays_the_stored_outcome(void) {
    cmd_guard_record(&guard, "ok-cmd", CMD_REASON_NONE);
    cmd_guard_record(&guard, "busy-cmd", CMD_REASON_BUSY);

    cmd_reason_t reason;
    //a replay wins even after expiry, the ack must be resent
    TEST_ASSERT_EQUAL(CMD_REPLAY, cmd_guard_check(&guard, "ok-cmd", 100, 500, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, reason);
    TEST_ASSERT_NULL(cmd_reason_text(reason));
    TEST_ASSERT_EQUAL(CMD_REPLAY, cmd_guard_check(&guard, "busy-cmd", 100, 50, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_BUSY, reason);
}

static void test_recording_twice_keeps_the_first_outcome(void) {
    cmd_guard_record(&guard, "a", CMD_REASON_NONE);
    cmd_guard_record(&guard, "a", CMD_REASON_EXPIRED);
    cmd_reason_t reason;
    cmd_guard_check(&guard, "a", 100, 50, true, &reason);
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, reason);
}

static void test_ring_forgets_the_oldest(void) {
    char id[16];
    for (int i = 0; i <= CMD_GUARD_SIZE; i++) {
        snprintf(id, sizeof(id), "cmd-%d", i);
        cmd_guard_record(&guard, id, CMD_REASON_NONE);
    }
    TEST_ASSERT_EQUAL(CMD_EXECUTE, cmd_guard_check(&guard, "cmd-0", 100, 50, true, NULL));
    TEST_ASSERT_EQUAL(CMD_REPLAY, cmd_guard_check(&guard, "cmd-1", 100, 50, true, NULL));
    snprintf(id, sizeof(id), "cmd-%d", CMD_GUARD_SIZE);
    TEST_ASSERT_EQUAL(CMD_REPLAY, cmd_guard_check(&guard, id, 100, 50, true, NULL));
}

static void test_wrong_slot_is_rejected(void) {
    cmd_reason_t reason;
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check_slot(&guard, "a", 2, 1, 100, 50, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_WRONG_SLOT, reason);
    TEST_ASSERT_EQUAL_STRING("wrong_slot", cmd_reason_text(reason));
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check_slot(&guard, "a", 2, 1, 100, 50, true, NULL));
}

static void test_own_slot_is_executed(void) {
    cmd_reason_t reason;
    TEST_ASSERT_EQUAL(CMD_EXECUTE, cmd_guard_check_slot(&guard, "a", 1, 1, 100, 50, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, reason);
}

static void test_slot_check_keeps_the_other_verdicts(void) {
    cmd_reason_t reason;
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check_slot(&guard, "a", 1, 1, 100, 100, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_EXPIRED, reason);
    TEST_ASSERT_EQUAL(CMD_REJECT, cmd_guard_check_slot(&guard, "a", 2, 1, 100, 50, false, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_NO_CLOCK, reason);
    cmd_guard_record(&guard, "a", CMD_REASON_NONE);
    TEST_ASSERT_EQUAL(CMD_REPLAY, cmd_guard_check_slot(&guard, "a", 2, 1, 100, 50, true, &reason));
}

static void test_replace_changes_only_the_known_command(void) {
    cmd_reason_t reason;
    cmd_guard_record(&guard, "a", CMD_REASON_NONE);
    cmd_guard_replace(&guard, "a", CMD_REASON_BUSY);
    TEST_ASSERT_EQUAL(CMD_REPLAY, cmd_guard_check(&guard, "a", 100, 50, true, &reason));
    TEST_ASSERT_EQUAL(CMD_REASON_BUSY, reason);
    cmd_guard_replace(&guard, "b", CMD_REASON_BUSY);
    cmd_guard_replace(&guard, NULL, CMD_REASON_BUSY);
    TEST_ASSERT_EQUAL(CMD_EXECUTE, cmd_guard_check(&guard, "b", 100, 50, true, NULL));
}

static void test_every_failure_has_a_text(void) {
    for (int r = CMD_REASON_EXPIRED; r <= CMD_REASON_STORAGE; r++) {
        TEST_ASSERT_NOT_NULL(cmd_reason_text((cmd_reason_t)r));
    }
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_fresh_command_is_executed);
    RUN_TEST(test_expired_command_is_rejected);
    RUN_TEST(test_unsynced_clock_is_rejected);
    RUN_TEST(test_invalid_ids_are_rejected);
    RUN_TEST(test_duplicate_replays_the_stored_outcome);
    RUN_TEST(test_recording_twice_keeps_the_first_outcome);
    RUN_TEST(test_ring_forgets_the_oldest);
    RUN_TEST(test_wrong_slot_is_rejected);
    RUN_TEST(test_own_slot_is_executed);
    RUN_TEST(test_slot_check_keeps_the_other_verdicts);
    RUN_TEST(test_replace_changes_only_the_known_command);
    RUN_TEST(test_every_failure_has_a_text);
    return UNITY_END();
}
