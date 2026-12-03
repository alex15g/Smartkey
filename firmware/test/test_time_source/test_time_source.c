#include <unity.h>

#include "time_source.h"

//2026-12-03, the build date used by the tests
#define BUILT 1796256000LL
//2026-12-03T10:00:00Z
#define NOW_S 1796292000LL

static time_source_t ts;

void setUp(void) {
    time_source_init(&ts);
}

void tearDown(void) {
}

static void test_no_time_at_start(void) {
    TEST_ASSERT_EQUAL(TIME_SOURCE_NONE, time_source_kind(&ts));
}

static void test_backend_time_is_used_without_sntp(void) {
    TEST_ASSERT_EQUAL(TIME_BACKEND_ACCEPTED, time_source_set_backend(&ts, NOW_S, BUILT, 5000));
    TEST_ASSERT_EQUAL(TIME_SOURCE_BACKEND, time_source_kind(&ts));
    TEST_ASSERT_EQUAL_INT64(NOW_S * 1000, time_source_now_ms(&ts, 5000, 0));
}

static void test_backend_time_keeps_running_on_the_monotonic_clock(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 5000);
    //90 s later without any new message, the system clock is ignored
    TEST_ASSERT_EQUAL_INT64(NOW_S * 1000 + 90000, time_source_now_ms(&ts, 95000, 123));
}

static void test_sntp_has_priority_over_the_backend(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 5000);
    time_source_set_sntp(&ts, true);
    TEST_ASSERT_EQUAL(TIME_SOURCE_SNTP, time_source_kind(&ts));
    TEST_ASSERT_EQUAL_INT64(777000, time_source_now_ms(&ts, 6000, 777000));
}

static void test_backend_is_ignored_once_sntp_answered(void) {
    time_source_set_sntp(&ts, true);
    TEST_ASSERT_EQUAL(TIME_BACKEND_IGNORED, time_source_set_backend(&ts, NOW_S, BUILT, 5000));
    TEST_ASSERT_EQUAL(TIME_SOURCE_SNTP, time_source_kind(&ts));
    TEST_ASSERT_EQUAL_INT64(42, time_source_now_ms(&ts, 5000, 42));
}

static void test_invalid_sntp_falls_back_to_the_backend(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 5000);
    time_source_set_sntp(&ts, true);
    time_source_set_sntp(&ts, false);
    TEST_ASSERT_EQUAL(TIME_SOURCE_BACKEND, time_source_kind(&ts));
    TEST_ASSERT_EQUAL_INT64(NOW_S * 1000 + 1000, time_source_now_ms(&ts, 6000, 0));
}

static void test_time_before_the_build_date_is_refused(void) {
    TEST_ASSERT_EQUAL(TIME_BACKEND_TOO_OLD, time_source_set_backend(&ts, BUILT - 1, BUILT, 5000));
    TEST_ASSERT_EQUAL(TIME_BACKEND_TOO_OLD, time_source_set_backend(&ts, 0, BUILT, 5000));
    TEST_ASSERT_EQUAL(TIME_SOURCE_NONE, time_source_kind(&ts));
    TEST_ASSERT_EQUAL(TIME_BACKEND_ACCEPTED, time_source_set_backend(&ts, BUILT, BUILT, 5000));
}

static void test_time_after_2100_is_refused(void) {
    TEST_ASSERT_EQUAL(TIME_BACKEND_OUT_OF_RANGE,
                      time_source_set_backend(&ts, TIME_SOURCE_MAX_EPOCH_S + 1, BUILT, 5000));
    TEST_ASSERT_EQUAL(TIME_SOURCE_NONE, time_source_kind(&ts));
}

static void test_large_jump_back_is_refused_and_the_time_kept(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 5000);
    //one hour back, the message arrives 10 s later on the monotonic clock
    TEST_ASSERT_EQUAL(TIME_BACKEND_JUMP_BACK, time_source_set_backend(&ts, NOW_S - 3600, BUILT, 15000));
    TEST_ASSERT_EQUAL_INT64(NOW_S * 1000 + 10000, time_source_now_ms(&ts, 15000, 0));
}

static void test_small_correction_back_is_accepted(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 5000);
    //the box ran 2 s fast, the backend corrects it
    TEST_ASSERT_EQUAL(TIME_BACKEND_ACCEPTED, time_source_set_backend(&ts, NOW_S + 8, BUILT, 15000));
    TEST_ASSERT_EQUAL_INT64((NOW_S + 8) * 1000, time_source_now_ms(&ts, 15000, 0));
}

static void test_limit_of_the_jump_back(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 0);
    int64_t limit_s = TIME_SOURCE_MAX_BACK_MS / 1000;
    TEST_ASSERT_EQUAL(TIME_BACKEND_ACCEPTED, time_source_set_backend(&ts, NOW_S - limit_s, BUILT, 0));
    TEST_ASSERT_EQUAL(TIME_BACKEND_JUMP_BACK, time_source_set_backend(&ts, NOW_S - limit_s - 1, BUILT, 0));
}

static void test_many_small_steps_back_cannot_add_up(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 0);
    int64_t step_s = TIME_SOURCE_MAX_BACK_MS / 1000 / 2;
    TEST_ASSERT_EQUAL(TIME_BACKEND_ACCEPTED, time_source_set_backend(&ts, NOW_S - step_s, BUILT, 0));
    TEST_ASSERT_EQUAL(TIME_BACKEND_ACCEPTED, time_source_set_backend(&ts, NOW_S - 2 * step_s, BUILT, 0));
    TEST_ASSERT_EQUAL(TIME_BACKEND_JUMP_BACK, time_source_set_backend(&ts, NOW_S - 3 * step_s, BUILT, 0));
}

static void test_jump_forward_is_accepted(void) {
    time_source_set_backend(&ts, NOW_S, BUILT, 0);
    TEST_ASSERT_EQUAL(TIME_BACKEND_ACCEPTED, time_source_set_backend(&ts, NOW_S + 86400, BUILT, 1000));
    TEST_ASSERT_EQUAL_INT64((NOW_S + 86400) * 1000, time_source_now_ms(&ts, 1000, 0));
}

static void test_build_date_text(void) {
    TEST_ASSERT_EQUAL_INT64(BUILT, time_source_date_epoch("Dec  3 2026"));
    TEST_ASSERT_EQUAL_INT64(1767225600LL, time_source_date_epoch("Jan  1 2026"));
    TEST_ASSERT_EQUAL_INT64(1790726400LL, time_source_date_epoch("Sep 30 2026"));
    TEST_ASSERT_EQUAL_INT64(0, time_source_date_epoch(NULL));
    TEST_ASSERT_EQUAL_INT64(0, time_source_date_epoch("Foo  3 2026"));
    TEST_ASSERT_EQUAL_INT64(0, time_source_date_epoch("anF  3 2026"));
    TEST_ASSERT_EQUAL_INT64(0, time_source_date_epoch("Feb 30 2026"));
    TEST_ASSERT_EQUAL_INT64(0, time_source_date_epoch("Dec 3"));
    //the real macro of this build can always be read
    TEST_ASSERT_TRUE(time_source_date_epoch(__DATE__) >= 1767225600LL);
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_no_time_at_start);
    RUN_TEST(test_backend_time_is_used_without_sntp);
    RUN_TEST(test_backend_time_keeps_running_on_the_monotonic_clock);
    RUN_TEST(test_sntp_has_priority_over_the_backend);
    RUN_TEST(test_backend_is_ignored_once_sntp_answered);
    RUN_TEST(test_invalid_sntp_falls_back_to_the_backend);
    RUN_TEST(test_time_before_the_build_date_is_refused);
    RUN_TEST(test_time_after_2100_is_refused);
    RUN_TEST(test_large_jump_back_is_refused_and_the_time_kept);
    RUN_TEST(test_small_correction_back_is_accepted);
    RUN_TEST(test_limit_of_the_jump_back);
    RUN_TEST(test_many_small_steps_back_cannot_add_up);
    RUN_TEST(test_jump_forward_is_accepted);
    RUN_TEST(test_build_date_text);
    return UNITY_END();
}
