#include <unity.h>

#include "iso8601.h"

void setUp(void) {
}

void tearDown(void) {
}

static void expect(const char *text, int64_t expected) {
    int64_t value = -1;
    TEST_ASSERT_TRUE_MESSAGE(iso8601_parse_utc(text, &value), text);
    TEST_ASSERT_EQUAL_INT64(expected, value);
}

static void expect_invalid(const char *text) {
    int64_t value = 0;
    TEST_ASSERT_FALSE_MESSAGE(iso8601_parse_utc(text, &value), text);
}

static void test_epoch_start(void) {
    expect("1970-01-01T00:00:00Z", 0);
}

static void test_protocol_example(void) {
    expect("2026-11-12T10:00:00Z", 1794477600);
}

static void test_fraction_is_ignored(void) {
    expect("2026-11-12T10:00:00.123456Z", 1794477600);
}

static void test_leap_day(void) {
    expect("2024-02-29T00:00:00Z", 1709164800);
}

static void test_invalid_texts(void) {
    expect_invalid("2026-11-12T10:00:00");
    expect_invalid("2026-11-12T10:00:00+02:00");
    expect_invalid("2026-11-12 10:00:00Z");
    expect_invalid("2026-02-30T10:00:00Z");
    expect_invalid("2025-02-29T10:00:00Z");
    expect_invalid("2026-13-01T10:00:00Z");
    expect_invalid("2026-11-12T24:00:00Z");
    expect_invalid("2026-11-12T10:00:00.Z");
    expect_invalid("2026-11-12T10:00:00Zx");
    expect_invalid("");
    TEST_ASSERT_FALSE(iso8601_parse_utc(NULL, NULL));
}

static void expect_text(int64_t epoch, const char *expected) {
    char text[ISO8601_LEN + 1];
    TEST_ASSERT_TRUE_MESSAGE(iso8601_format_utc(epoch, text, sizeof(text)), expected);
    TEST_ASSERT_EQUAL_STRING(expected, text);
}

static void test_format_known_moments(void) {
    expect_text(0, "1970-01-01T00:00:00Z");
    expect_text(1794477600, "2026-11-12T10:00:00Z");
    expect_text(1709164800, "2024-02-29T00:00:00Z");
    expect_text(1735689599, "2024-12-31T23:59:59Z");
    expect_text(253402300799, "9999-12-31T23:59:59Z");
}

static void test_format_and_parse_agree(void) {
    char text[ISO8601_LEN + 1];
    //steps of 37 days and some seconds cross every month and leap year
    for (int64_t epoch = 0; epoch < 8000000000; epoch += 37 * 86400 + 12345) {
        int64_t parsed = -1;
        TEST_ASSERT_TRUE(iso8601_format_utc(epoch, text, sizeof(text)));
        TEST_ASSERT_TRUE(iso8601_parse_utc(text, &parsed));
        TEST_ASSERT_EQUAL_INT64(epoch, parsed);
    }
}

static void test_format_refuses_bad_input(void) {
    char text[ISO8601_LEN + 1];
    TEST_ASSERT_FALSE(iso8601_format_utc(-1, text, sizeof(text)));
    TEST_ASSERT_FALSE(iso8601_format_utc(253402300800, text, sizeof(text)));
    TEST_ASSERT_FALSE(iso8601_format_utc(0, text, ISO8601_LEN));
    TEST_ASSERT_FALSE(iso8601_format_utc(0, NULL, 100));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_epoch_start);
    RUN_TEST(test_protocol_example);
    RUN_TEST(test_fraction_is_ignored);
    RUN_TEST(test_leap_day);
    RUN_TEST(test_invalid_texts);
    RUN_TEST(test_format_known_moments);
    RUN_TEST(test_format_and_parse_agree);
    RUN_TEST(test_format_refuses_bad_input);
    return UNITY_END();
}
