#include <string.h>
#include <unity.h>

#include "offline_codes.h"

//test fixtures only, not real codes
#define DEVICE "box-test"
#define SLOT 1
#define NOW 1800000000
#define TEST_PIN "24681357"
#define OTHER_PIN "11111111"

static offline_list_t list;
static int derive_calls;
static bool derive_fails;
static char last_password[OFFLINE_PASSWORD_MAX + 1];

//stands in for pbkdf2: a xor of the password and salt bytes is enough to tell pins apart
static bool fake_derive(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                        uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]) {
    (void)iterations;
    derive_calls++;
    memcpy(last_password, password, password_len);
    last_password[password_len] = '\0';
    if (derive_fails) {
        return false;
    }
    memset(out, 0, OFFLINE_HASH_LEN);
    for (size_t i = 0; i < password_len; i++) {
        out[i % OFFLINE_HASH_LEN] ^= password[i];
    }
    for (size_t i = 0; i < salt_len; i++) {
        out[i % OFFLINE_HASH_LEN] ^= salt[i];
    }
    return true;
}

static offline_code_t make_code(const char *ref, int32_t slot, const char *pin) {
    offline_code_t code = {.slot = slot, .iterations = 1000, .salt_len = 16, .valid_from_s = NOW - 100,
                           .valid_until_s = NOW + 100};
    strcpy(code.code_ref, ref);
    memset(code.salt, ref[0], code.salt_len);
    char password[OFFLINE_PASSWORD_MAX + 1];
    size_t len = offline_password(password, sizeof(password), DEVICE, slot, pin);
    TEST_ASSERT_TRUE(len > 0);
    fake_derive((const uint8_t *)password, len, code.salt, code.salt_len, code.iterations, code.hash);
    derive_calls = 0;
    return code;
}

static void add(offline_list_t *target, offline_code_t code) {
    target->codes[target->count++] = code;
}

void setUp(void) {
    offline_list_init(&list);
    list.version = 3;
    derive_calls = 0;
    derive_fails = false;
}

void tearDown(void) {
}

static offline_verify_result_t verify(const char *pin, int64_t now) {
    return offline_list_verify(&list, DEVICE, SLOT, pin, now, fake_derive);
}

static void test_ct_equal(void) {
    uint8_t a[OFFLINE_HASH_LEN] = {0};
    uint8_t b[OFFLINE_HASH_LEN] = {0};
    TEST_ASSERT_TRUE(offline_ct_equal(a, b, sizeof(a)));
    b[0] = 1;
    TEST_ASSERT_FALSE(offline_ct_equal(a, b, sizeof(a)));
    b[0] = 0;
    b[OFFLINE_HASH_LEN - 1] = 0x80;
    TEST_ASSERT_FALSE(offline_ct_equal(a, b, sizeof(a)));
    TEST_ASSERT_TRUE(offline_ct_equal(a, b, OFFLINE_HASH_LEN - 1));
    TEST_ASSERT_TRUE(offline_ct_equal(a, b, 0));
}

static void test_password_is_device_slot_and_pin(void) {
    char out[OFFLINE_PASSWORD_MAX + 1];
    TEST_ASSERT_EQUAL_UINT(15, offline_password(out, sizeof(out), "box-1", 12, "123456"));
    TEST_ASSERT_EQUAL_STRING("box-1:12:123456", out);
}

static void test_password_refuses_bad_input(void) {
    char out[OFFLINE_PASSWORD_MAX + 1];
    TEST_ASSERT_EQUAL_UINT(0, offline_password(out, sizeof(out), "box-1", 1, ""));
    TEST_ASSERT_EQUAL_UINT(0, offline_password(out, sizeof(out), "box-1", 1, "12a456"));
    TEST_ASSERT_EQUAL_UINT(0, offline_password(out, sizeof(out), "box-1", 1, "123456789"));
    TEST_ASSERT_EQUAL_UINT(0, offline_password(out, sizeof(out), "", 1, "123456"));
    TEST_ASSERT_EQUAL_UINT(0, offline_password(out, sizeof(out), "box-1", 0, "123456"));
    TEST_ASSERT_EQUAL_UINT(0, offline_password(out, 8, "box-1", 1, "123456"));
    //a cut password is wiped, not left half written
    TEST_ASSERT_EQUAL_CHAR('\0', out[0]);
}

static void test_correct_code_is_accepted(void) {
    add(&list, make_code("a", SLOT, OTHER_PIN));
    add(&list, make_code("b", SLOT, TEST_PIN));
    offline_verify_result_t r = verify(TEST_PIN, NOW);
    TEST_ASSERT_EQUAL_INT(1, r.index);
    TEST_ASSERT_FALSE(r.error);
    TEST_ASSERT_EQUAL_UINT(2, r.derivations);
    TEST_ASSERT_EQUAL_STRING(DEVICE ":1:" TEST_PIN, last_password);
}

static void test_wrong_code_is_refused(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    offline_verify_result_t r = verify(OTHER_PIN, NOW);
    TEST_ASSERT_EQUAL_INT(-1, r.index);
    TEST_ASSERT_FALSE(r.error);
    TEST_ASSERT_EQUAL_UINT(1, r.derivations);
}

static void test_first_match_stops_the_search(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    add(&list, make_code("b", SLOT, OTHER_PIN));
    offline_verify_result_t r = verify(TEST_PIN, NOW);
    TEST_ASSERT_EQUAL_INT(0, r.index);
    TEST_ASSERT_EQUAL_UINT(1, r.derivations);
}

static void test_validity_window(void) {
    offline_code_t code = make_code("a", SLOT, TEST_PIN);
    add(&list, code);
    //from is inclusive, until is exclusive
    TEST_ASSERT_EQUAL_INT(0, verify(TEST_PIN, code.valid_from_s).index);
    TEST_ASSERT_EQUAL_INT(0, verify(TEST_PIN, code.valid_until_s - 1).index);
    derive_calls = 0;
    TEST_ASSERT_EQUAL_INT(-1, verify(TEST_PIN, code.valid_from_s - 1).index);
    TEST_ASSERT_EQUAL_INT(-1, verify(TEST_PIN, code.valid_until_s).index);
    //a code outside its window is not even derived
    TEST_ASSERT_EQUAL_INT(0, derive_calls);
}

static void test_other_slot_and_consumed_codes_are_skipped(void) {
    add(&list, make_code("a", SLOT + 1, TEST_PIN));
    offline_code_t used = make_code("b", SLOT, TEST_PIN);
    used.consumed = true;
    add(&list, used);
    offline_verify_result_t r = verify(TEST_PIN, NOW);
    TEST_ASSERT_EQUAL_INT(-1, r.index);
    TEST_ASSERT_EQUAL_UINT(0, r.derivations);
}

static void test_code_is_bound_to_the_device(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    offline_verify_result_t r = offline_list_verify(&list, "box-other", SLOT, TEST_PIN, NOW, fake_derive);
    TEST_ASSERT_EQUAL_INT(-1, r.index);
}

static void test_derive_error_is_a_refusal(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    add(&list, make_code("b", SLOT, TEST_PIN));
    derive_fails = true;
    offline_verify_result_t r = verify(TEST_PIN, NOW);
    TEST_ASSERT_EQUAL_INT(-1, r.index);
    TEST_ASSERT_TRUE(r.error);
    TEST_ASSERT_EQUAL_INT(1, derive_calls);
}

static void test_bad_pin_is_refused_without_derivation(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    offline_verify_result_t r = verify("12ab", NOW);
    TEST_ASSERT_EQUAL_INT(-1, r.index);
    TEST_ASSERT_TRUE(r.error);
    TEST_ASSERT_EQUAL_INT(0, derive_calls);
}

static void test_newer_list_replaces_and_keeps_consumed_marks(void) {
    offline_code_t kept = make_code("a", SLOT, TEST_PIN);
    kept.consumed = true;
    add(&list, kept);
    add(&list, make_code("b", SLOT, OTHER_PIN));

    offline_list_t incoming;
    offline_list_init(&incoming);
    incoming.version = 4;
    add(&incoming, make_code("a", SLOT, TEST_PIN));
    add(&incoming, make_code("c", SLOT, OTHER_PIN));
    TEST_ASSERT_TRUE(offline_list_prepare(&list, &incoming));
    //a code used here stays used while the backend still lists it
    TEST_ASSERT_TRUE(incoming.codes[0].consumed);
    TEST_ASSERT_FALSE(incoming.codes[1].consumed);
}

static void test_mark_is_forgotten_when_the_code_leaves_the_list(void) {
    offline_code_t used = make_code("a", SLOT, TEST_PIN);
    used.consumed = true;
    add(&list, used);

    offline_list_t without;
    offline_list_init(&without);
    without.version = 4;
    TEST_ASSERT_TRUE(offline_list_prepare(&list, &without));

    offline_list_t again;
    offline_list_init(&again);
    again.version = 5;
    add(&again, make_code("a", SLOT, TEST_PIN));
    TEST_ASSERT_TRUE(offline_list_prepare(&without, &again));
    TEST_ASSERT_FALSE(again.codes[0].consumed);
}

static void test_older_or_equal_version_changes_nothing(void) {
    offline_list_t incoming;
    offline_list_init(&incoming);
    add(&incoming, make_code("a", SLOT, TEST_PIN));
    incoming.version = list.version;
    TEST_ASSERT_FALSE(offline_list_prepare(&list, &incoming));
    incoming.version = list.version - 1;
    TEST_ASSERT_FALSE(offline_list_prepare(&list, &incoming));
}

static void test_find(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    add(&list, make_code("b", SLOT, TEST_PIN));
    TEST_ASSERT_EQUAL_INT(1, offline_list_find(&list, "b"));
    TEST_ASSERT_EQUAL_INT(-1, offline_list_find(&list, "c"));
    TEST_ASSERT_EQUAL_INT(-1, offline_list_find(&list, NULL));
}

static void test_damaged_list_is_detected(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    TEST_ASSERT_TRUE(offline_list_valid(&list));

    offline_list_t bad = list;
    bad.count = OFFLINE_CODES_MAX + 1;
    TEST_ASSERT_FALSE(offline_list_valid(&bad));
    bad = list;
    bad.version = -1;
    TEST_ASSERT_FALSE(offline_list_valid(&bad));
    bad = list;
    bad.codes[0].iterations = 0;
    TEST_ASSERT_FALSE(offline_list_valid(&bad));
    bad = list;
    bad.codes[0].salt_len = 0;
    TEST_ASSERT_FALSE(offline_list_valid(&bad));
    bad = list;
    bad.codes[0].valid_until_s = bad.codes[0].valid_from_s;
    TEST_ASSERT_FALSE(offline_list_valid(&bad));
    bad = list;
    memset(bad.codes[0].code_ref, 'x', sizeof(bad.codes[0].code_ref));
    TEST_ASSERT_FALSE(offline_list_valid(&bad));
    bad = list;
    bad.codes[0].slot = 0;
    TEST_ASSERT_FALSE(offline_list_valid(&bad));
}

static void test_work_counts_only_usable_codes(void) {
    offline_code_t usable = make_code("a", SLOT, TEST_PIN);
    offline_code_t big = make_code("b", SLOT, OTHER_PIN);
    big.iterations = 120000;
    offline_code_t other_slot = make_code("c", SLOT + 1, TEST_PIN);
    offline_code_t used = make_code("d", SLOT, TEST_PIN);
    used.consumed = true;
    offline_code_t expired = make_code("e", SLOT, TEST_PIN);
    expired.valid_until_s = NOW;
    add(&list, usable);
    add(&list, other_slot);
    add(&list, used);
    add(&list, expired);
    add(&list, big);
    uint32_t codes = 99;
    TEST_ASSERT_EQUAL_UINT64(121000, offline_list_work(&list, SLOT, NOW, &codes));
    TEST_ASSERT_EQUAL_UINT32(2, codes);
    //the count matches what verify derives when nothing matches before the last code
    TEST_ASSERT_EQUAL_UINT32(codes, verify(OTHER_PIN, NOW).derivations);
    TEST_ASSERT_EQUAL_UINT64(0, offline_list_work(&list, SLOT, NOW + 1000, &codes));
    TEST_ASSERT_EQUAL_UINT32(0, codes);
    TEST_ASSERT_EQUAL_UINT64(121000, offline_list_work(&list, SLOT, NOW, NULL));
}

static void test_work_ms(void) {
    TEST_ASSERT_EQUAL_UINT32(4200, offline_work_ms(120000, 35000));
    TEST_ASSERT_EQUAL_UINT32(0, offline_work_ms(0, 35000));
    TEST_ASSERT_EQUAL_UINT32(0, offline_work_ms(120000, 0));
    //16 codes of the largest cost with an absurd measured cost saturate instead of wrapping
    TEST_ASSERT_EQUAL_UINT32(UINT32_MAX, offline_work_ms((uint64_t)OFFLINE_CODES_MAX * OFFLINE_ITERATIONS_MAX,
                                                         UINT32_MAX));
}

static void test_init_wipes_everything(void) {
    add(&list, make_code("a", SLOT, TEST_PIN));
    offline_list_init(&list);
    offline_list_t zero;
    memset(&zero, 0, sizeof(zero));
    TEST_ASSERT_EQUAL_MEMORY(&zero, &list, sizeof(list));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_ct_equal);
    RUN_TEST(test_password_is_device_slot_and_pin);
    RUN_TEST(test_password_refuses_bad_input);
    RUN_TEST(test_correct_code_is_accepted);
    RUN_TEST(test_wrong_code_is_refused);
    RUN_TEST(test_first_match_stops_the_search);
    RUN_TEST(test_validity_window);
    RUN_TEST(test_other_slot_and_consumed_codes_are_skipped);
    RUN_TEST(test_code_is_bound_to_the_device);
    RUN_TEST(test_derive_error_is_a_refusal);
    RUN_TEST(test_bad_pin_is_refused_without_derivation);
    RUN_TEST(test_newer_list_replaces_and_keeps_consumed_marks);
    RUN_TEST(test_mark_is_forgotten_when_the_code_leaves_the_list);
    RUN_TEST(test_older_or_equal_version_changes_nothing);
    RUN_TEST(test_find);
    RUN_TEST(test_damaged_list_is_detected);
    RUN_TEST(test_work_counts_only_usable_codes);
    RUN_TEST(test_work_ms);
    RUN_TEST(test_init_wipes_everything);
    return UNITY_END();
}
