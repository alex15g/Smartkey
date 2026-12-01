#include <string.h>
#include <unity.h>

#include "backoff.h"
#include "uuid.h"

void setUp(void) {
}

void tearDown(void) {
}

static void test_uuid_layout(void) {
    uint8_t bytes[16];
    for (int i = 0; i < 16; i++) {
        bytes[i] = (uint8_t)(i * 0x11);
    }
    char out[UUID_LEN + 1];
    uuid_v4_format(bytes, out);
    TEST_ASSERT_EQUAL_STRING("00112233-4455-4677-8899-aabbccddeeff", out);
}

static void test_uuid_version_and_variant_are_forced(void) {
    uint8_t bytes[16];
    char out[UUID_LEN + 1];
    memset(bytes, 0xFF, sizeof(bytes));
    uuid_v4_format(bytes, out);
    TEST_ASSERT_EQUAL_STRING("ffffffff-ffff-4fff-bfff-ffffffffffff", out);
    memset(bytes, 0, sizeof(bytes));
    uuid_v4_format(bytes, out);
    TEST_ASSERT_EQUAL_STRING("00000000-0000-4000-8000-000000000000", out);
}

static void test_backoff_doubles_to_the_maximum(void) {
    backoff_t b;
    backoff_init(&b, 1000, 60000);
    const uint32_t expected[] = {1000, 2000, 4000, 8000, 16000, 32000, 60000, 60000};
    for (size_t i = 0; i < sizeof(expected) / sizeof(expected[0]); i++) {
        TEST_ASSERT_EQUAL_UINT32(expected[i], backoff_next(&b));
    }
}

static void test_backoff_reset(void) {
    backoff_t b;
    backoff_init(&b, 500, 8000);
    backoff_next(&b);
    backoff_next(&b);
    backoff_reset(&b);
    TEST_ASSERT_EQUAL_UINT32(500, backoff_next(&b));
}

static void test_backoff_does_not_overflow(void) {
    backoff_t b;
    backoff_init(&b, 3000000000u, UINT32_MAX);
    backoff_next(&b);
    TEST_ASSERT_EQUAL_UINT32(UINT32_MAX, backoff_next(&b));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_uuid_layout);
    RUN_TEST(test_uuid_version_and_variant_are_forced);
    RUN_TEST(test_backoff_doubles_to_the_maximum);
    RUN_TEST(test_backoff_reset);
    RUN_TEST(test_backoff_does_not_overflow);
    return UNITY_END();
}
