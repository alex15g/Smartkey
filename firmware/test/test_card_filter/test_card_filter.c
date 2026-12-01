#include <string.h>
#include <unity.h>

#include "card_filter.h"

static const rfid_uid_t card_a = {.bytes = {1, 2, 3, 4}, .len = 4};
static const rfid_uid_t card_b = {.bytes = {5, 6, 7, 8, 9, 10, 11}, .len = 7};

static card_filter_t filter;
static uint32_t now;

static void start(uint32_t leave_ms, uint32_t repeat_ms) {
    const card_filter_config_t cfg = {.leave_ms = leave_ms, .repeat_ms = repeat_ms};
    card_filter_init(&filter, &cfg);
}

void setUp(void) {
    now = 50;
    start(1000, 0);
}

void tearDown(void) {
}

static bool see(const rfid_uid_t *uid) {
    now += 100;
    return card_filter_update(&filter, RFID_OK, uid, now);
}

static bool poll(rfid_status_t status) {
    static const rfid_uid_t empty;
    now += 100;
    return card_filter_update(&filter, status, &empty, now);
}

static void test_a_card_in_the_field_counts_once(void) {
    TEST_ASSERT_TRUE(see(&card_a));
    for (int i = 0; i < 600; i++) {
        TEST_ASSERT_FALSE(see(&card_a));
    }
}

static void test_counts_again_after_it_left(void) {
    see(&card_a);
    for (int i = 0; i < 10; i++) {
        TEST_ASSERT_FALSE(poll(RFID_NO_CARD));
    }
    TEST_ASSERT_TRUE(see(&card_a));
}

static void test_a_few_missed_polls_do_not_rearm(void) {
    see(&card_a);
    for (int i = 0; i < 8; i++) {
        TEST_ASSERT_FALSE(poll(RFID_NO_CARD));
    }
    TEST_ASSERT_FALSE(see(&card_a));
}

static void test_the_uid_is_wiped_after_the_card_left(void) {
    static const rfid_uid_t empty;
    see(&card_a);
    for (int i = 0; i < 10; i++) {
        poll(RFID_NO_CARD);
    }
    TEST_ASSERT_EQUAL_MEMORY(&empty, &filter.last, sizeof(empty));
}

static void test_another_card_counts_at_once(void) {
    TEST_ASSERT_TRUE(see(&card_a));
    TEST_ASSERT_TRUE(see(&card_b));
    TEST_ASSERT_FALSE(see(&card_b));
}

static void test_read_errors_keep_the_card_blocked(void) {
    see(&card_a);
    for (int i = 0; i < 20; i++) {
        TEST_ASSERT_FALSE(poll(RFID_ERROR));
        TEST_ASSERT_FALSE(poll(RFID_COLLISION));
    }
    TEST_ASSERT_FALSE(see(&card_a));
}

static void test_an_unreadable_card_is_never_reported(void) {
    TEST_ASSERT_FALSE(poll(RFID_ERROR));
    TEST_ASSERT_FALSE(poll(RFID_COLLISION));
    TEST_ASSERT_TRUE(see(&card_a));
}

static void test_a_gap_between_polls_rearms(void) {
    see(&card_a);
    now += 1000;
    TEST_ASSERT_TRUE(see(&card_a));
}

static void test_repeat_pause(void) {
    start(1000, 5000);
    TEST_ASSERT_TRUE(see(&card_a));
    for (int i = 0; i < 49; i++) {
        TEST_ASSERT_FALSE(see(&card_a));
    }
    TEST_ASSERT_TRUE(see(&card_a));
    TEST_ASSERT_FALSE(see(&card_a));
}

static void test_works_across_counter_wrap(void) {
    now = UINT32_MAX - 150;
    TEST_ASSERT_TRUE(see(&card_a));
    TEST_ASSERT_FALSE(see(&card_a));
    TEST_ASSERT_FALSE(see(&card_a));
    for (int i = 0; i < 10; i++) {
        poll(RFID_NO_CARD);
    }
    TEST_ASSERT_TRUE(see(&card_a));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_a_card_in_the_field_counts_once);
    RUN_TEST(test_counts_again_after_it_left);
    RUN_TEST(test_a_few_missed_polls_do_not_rearm);
    RUN_TEST(test_the_uid_is_wiped_after_the_card_left);
    RUN_TEST(test_another_card_counts_at_once);
    RUN_TEST(test_read_errors_keep_the_card_blocked);
    RUN_TEST(test_an_unreadable_card_is_never_reported);
    RUN_TEST(test_a_gap_between_polls_rearms);
    RUN_TEST(test_repeat_pause);
    RUN_TEST(test_works_across_counter_wrap);
    return UNITY_END();
}
