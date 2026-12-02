#include <stdio.h>
#include <string.h>
#include <unity.h>

#include "offline_crypto.h"

//test inputs only, not real codes
#define CONTRACT_ITERATIONS 120000

typedef bool (*fast_fn)(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                        uint32_t iterations, offline_step_fn step, void *arg, uint8_t out[OFFLINE_HASH_LEN]);

static const fast_fn FAST[] = {offline_pbkdf2_sha256_cloned, offline_pbkdf2_sha256_words};
static const char *const FAST_NAMES[] = {"cloned", "words"};
#define FAST_COUNT 2

static int step_calls;
static int stop_at;

static bool counting_step(void *arg) {
    TEST_ASSERT_EQUAL_PTR(&step_calls, arg);
    step_calls++;
    return stop_at == 0 || step_calls < stop_at;
}

void setUp(void) {
    step_calls = 0;
    stop_at = 0;
}

void tearDown(void) {
}

static void fill(uint8_t *data, size_t len, uint8_t seed) {
    for (size_t i = 0; i < len; i++) {
        data[i] = (uint8_t)(i * 31 + seed);
    }
}

static void test_rfc7914_vectors_for_every_variant(void) {
    static const uint8_t one[OFFLINE_HASH_LEN] = {
        0x55, 0xac, 0x04, 0x6e, 0x56, 0xe3, 0x08, 0x9f, 0xec, 0x16, 0x91, 0xc2, 0x25, 0x44, 0xb6, 0x05,
        0xf9, 0x41, 0x85, 0x21, 0x6d, 0xde, 0x04, 0x65, 0xe6, 0x8b, 0x9d, 0x57, 0xc2, 0x0d, 0xac, 0xbc};
    static const uint8_t many[OFFLINE_HASH_LEN] = {
        0x4d, 0xdc, 0xd8, 0xf6, 0x0b, 0x98, 0xbe, 0x21, 0x83, 0x0c, 0xee, 0x5e, 0xf2, 0x27, 0x01, 0xf9,
        0x64, 0x1a, 0x44, 0x18, 0xd0, 0x4c, 0x04, 0x14, 0xae, 0xff, 0x08, 0x87, 0x6b, 0x34, 0xab, 0x56};
    uint8_t out[OFFLINE_HASH_LEN];
    for (int v = 0; v < FAST_COUNT; v++) {
        TEST_ASSERT_TRUE_MESSAGE(FAST[v]((const uint8_t *)"passwd", 6, (const uint8_t *)"salt", 4, 1, NULL, NULL, out),
                                 FAST_NAMES[v]);
        TEST_ASSERT_EQUAL_HEX8_ARRAY_MESSAGE(one, out, OFFLINE_HASH_LEN, FAST_NAMES[v]);
        TEST_ASSERT_TRUE_MESSAGE(
            FAST[v]((const uint8_t *)"Password", 8, (const uint8_t *)"NaCl", 4, 80000, NULL, NULL, out),
            FAST_NAMES[v]);
        TEST_ASSERT_EQUAL_HEX8_ARRAY_MESSAGE(many, out, OFFLINE_HASH_LEN, FAST_NAMES[v]);
    }
}

//passwords around the 64 byte hmac block (longer ones are hashed first), salts up to the stored maximum,
//iteration counts around the step size
static void test_variants_match_the_reference(void) {
    static const size_t passwords[] = {0, 1, 8, 31, 32, 55, 56, 63, 64, 65, 84, 100, 150};
    static const size_t salts[] = {1, 4, 16, 31, OFFLINE_SALT_MAX};
    static const uint32_t counts[] = {1, 2, 1001};
    uint8_t password[150];
    uint8_t salt[OFFLINE_SALT_MAX];
    uint8_t expected[OFFLINE_HASH_LEN];
    uint8_t out[OFFLINE_HASH_LEN];
    char what[96];
    fill(password, sizeof(password), 7);
    fill(salt, sizeof(salt), 101);
    for (size_t p = 0; p < sizeof(passwords) / sizeof(passwords[0]); p++) {
        for (size_t s = 0; s < sizeof(salts) / sizeof(salts[0]); s++) {
            for (size_t c = 0; c < sizeof(counts) / sizeof(counts[0]); c++) {
                TEST_ASSERT_TRUE(offline_pbkdf2_sha256(password, passwords[p], salt, salts[s], counts[c], expected));
                for (int v = 0; v < FAST_COUNT; v++) {
                    snprintf(what, sizeof(what), "%s password %u salt %u iterations %u", FAST_NAMES[v],
                             (unsigned)passwords[p], (unsigned)salts[s], (unsigned)counts[c]);
                    TEST_ASSERT_TRUE_MESSAGE(
                        FAST[v](password, passwords[p], salt, salts[s], counts[c], NULL, NULL, out), what);
                    TEST_ASSERT_EQUAL_HEX8_ARRAY_MESSAGE(expected, out, OFFLINE_HASH_LEN, what);
                }
            }
        }
    }
}

//the same input as a real check: deviceId:slot:pin, a 16 byte salt and the backend default cost
static void test_contract_iteration_count_matches_the_reference(void) {
    const char *password = "box-test:1:24681357";
    uint8_t salt[16];
    uint8_t expected[OFFLINE_HASH_LEN];
    uint8_t out[OFFLINE_HASH_LEN];
    fill(salt, sizeof(salt), 3);
    TEST_ASSERT_TRUE(offline_pbkdf2_sha256((const uint8_t *)password, strlen(password), salt, sizeof(salt),
                                           CONTRACT_ITERATIONS, expected));
    for (int v = 0; v < FAST_COUNT; v++) {
        TEST_ASSERT_TRUE_MESSAGE(FAST[v]((const uint8_t *)password, strlen(password), salt, sizeof(salt),
                                         CONTRACT_ITERATIONS, counting_step, &step_calls, out),
                                 FAST_NAMES[v]);
        TEST_ASSERT_EQUAL_HEX8_ARRAY_MESSAGE(expected, out, OFFLINE_HASH_LEN, FAST_NAMES[v]);
    }
    //119,999 iterations after the first one, a step after every 1000
    TEST_ASSERT_EQUAL_INT(2 * (CONTRACT_ITERATIONS / OFFLINE_PBKDF2_STEP - 1), step_calls);
}

static void test_step_is_called_every_step(void) {
    uint8_t out[OFFLINE_HASH_LEN];
    const uint8_t salt[4] = {1, 2, 3, 4};
    for (int v = 0; v < FAST_COUNT; v++) {
        step_calls = 0;
        TEST_ASSERT_TRUE(FAST[v]((const uint8_t *)"x", 1, salt, sizeof(salt), OFFLINE_PBKDF2_STEP, counting_step,
                                 &step_calls, out));
        TEST_ASSERT_EQUAL_INT_MESSAGE(0, step_calls, FAST_NAMES[v]);
        TEST_ASSERT_TRUE(FAST[v]((const uint8_t *)"x", 1, salt, sizeof(salt), 2 * OFFLINE_PBKDF2_STEP + 500,
                                 counting_step, &step_calls, out));
        TEST_ASSERT_EQUAL_INT_MESSAGE(2, step_calls, FAST_NAMES[v]);
    }
}

static void test_stopped_derivation_fails_and_wipes_the_output(void) {
    uint8_t out[OFFLINE_HASH_LEN];
    const uint8_t zero[OFFLINE_HASH_LEN] = {0};
    const uint8_t salt[4] = {1, 2, 3, 4};
    for (int v = 0; v < FAST_COUNT; v++) {
        step_calls = 0;
        stop_at = 2;
        memset(out, 0xaa, sizeof(out));
        TEST_ASSERT_FALSE(FAST[v]((const uint8_t *)"x", 1, salt, sizeof(salt), 10 * OFFLINE_PBKDF2_STEP,
                                  counting_step, &step_calls, out));
        TEST_ASSERT_EQUAL_INT_MESSAGE(2, step_calls, FAST_NAMES[v]);
        TEST_ASSERT_EQUAL_HEX8_ARRAY_MESSAGE(zero, out, OFFLINE_HASH_LEN, FAST_NAMES[v]);
    }
}

static void test_bad_input_is_refused(void) {
    uint8_t out[OFFLINE_HASH_LEN];
    uint8_t salt[OFFLINE_SALT_MAX + 1] = {0};
    const uint8_t *pw = (const uint8_t *)"x";
    for (int v = 0; v < FAST_COUNT; v++) {
        TEST_ASSERT_FALSE(FAST[v](pw, 1, salt, 4, 0, NULL, NULL, out));
        TEST_ASSERT_FALSE(FAST[v](NULL, 1, salt, 4, 1, NULL, NULL, out));
        TEST_ASSERT_FALSE(FAST[v](pw, 1, NULL, 4, 1, NULL, NULL, out));
        TEST_ASSERT_FALSE(FAST[v](pw, 1, salt, 4, 1, NULL, NULL, NULL));
    }
    //the word loop builds the first message on the stack
    TEST_ASSERT_FALSE(offline_pbkdf2_sha256_words(pw, 1, salt, OFFLINE_SALT_MAX + 1, 1, NULL, NULL, out));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_rfc7914_vectors_for_every_variant);
    RUN_TEST(test_variants_match_the_reference);
    RUN_TEST(test_contract_iteration_count_matches_the_reference);
    RUN_TEST(test_step_is_called_every_step);
    RUN_TEST(test_stopped_derivation_fails_and_wipes_the_output);
    RUN_TEST(test_bad_input_is_refused);
    return UNITY_END();
}
