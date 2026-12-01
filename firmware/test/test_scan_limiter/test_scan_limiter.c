#include <unity.h>

#include "scan_limiter.h"

static const scan_limiter_config_t cfg = {.max_scans = 3, .window_ms = 60000, .min_gap_ms = 2000};
static scan_limiter_t limiter;

void setUp(void) {
    scan_limiter_init(&limiter, &cfg);
}

void tearDown(void) {
}

static void test_first_scan_is_allowed(void) {
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 0));
}

static void test_minimum_gap(void) {
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 1000));
    TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, 2999));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 3000));
}

static void test_window_limit(void) {
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 0));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 10000));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 20000));
    TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, 30000));
    TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, 59999));
    //the first one left the window
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 60000));
    TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, 65000));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 70000));
}

static void test_refused_scans_are_not_counted(void) {
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 0));
    for (uint32_t t = 1; t < 2000; t++) {
        TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, t));
    }
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 2000));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 4000));
}

static void test_flood_stays_under_the_limit(void) {
    int allowed = 0;
    for (uint32_t t = 0; t < 600000; t += 100) {
        allowed += scan_limiter_allow(&limiter, t);
    }
    TEST_ASSERT_EQUAL_INT(30, allowed);
}

static void test_limit_larger_than_the_memory_is_lowered(void) {
    const scan_limiter_config_t big = {.max_scans = 200, .window_ms = 60000, .min_gap_ms = 0};
    scan_limiter_init(&limiter, &big);
    for (int i = 0; i < SCAN_LIMITER_MAX; i++) {
        TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, 0));
    }
    TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, 0));
}

static void test_works_across_counter_wrap(void) {
    uint32_t start = UINT32_MAX - 1000;
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, start));
    TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, start + 1999));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, start + 2000));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, start + 4000));
    TEST_ASSERT_FALSE(scan_limiter_allow(&limiter, start + 59999));
    TEST_ASSERT_TRUE(scan_limiter_allow(&limiter, start + 60000));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_first_scan_is_allowed);
    RUN_TEST(test_minimum_gap);
    RUN_TEST(test_window_limit);
    RUN_TEST(test_refused_scans_are_not_counted);
    RUN_TEST(test_flood_stays_under_the_limit);
    RUN_TEST(test_limit_larger_than_the_memory_is_lowered);
    RUN_TEST(test_works_across_counter_wrap);
    return UNITY_END();
}
