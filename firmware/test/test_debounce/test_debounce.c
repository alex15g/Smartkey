#include <unity.h>

#include "debounce.h"

static debounce_t db;

void setUp(void) {
    debounce_init(&db, false, 50, 0);
}

void tearDown(void) {
}

static void test_bounces_are_ignored(void) {
    TEST_ASSERT_FALSE(debounce_update(&db, true, 10));
    TEST_ASSERT_FALSE(debounce_update(&db, false, 20));
    TEST_ASSERT_FALSE(debounce_update(&db, true, 30));
    TEST_ASSERT_FALSE(debounce_update(&db, true, 79));
    TEST_ASSERT_FALSE(db.stable);
}

static void test_stable_change_is_reported_once(void) {
    debounce_update(&db, true, 10);
    TEST_ASSERT_TRUE(debounce_update(&db, true, 60));
    TEST_ASSERT_TRUE(db.stable);
    TEST_ASSERT_FALSE(debounce_update(&db, true, 200));
}

static void test_works_across_counter_wrap(void) {
    debounce_init(&db, false, 50, UINT32_MAX - 20);
    debounce_update(&db, true, UINT32_MAX - 10);
    TEST_ASSERT_TRUE(debounce_update(&db, true, 40));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_bounces_are_ignored);
    RUN_TEST(test_stable_change_is_reported_once);
    RUN_TEST(test_works_across_counter_wrap);
    return UNITY_END();
}
