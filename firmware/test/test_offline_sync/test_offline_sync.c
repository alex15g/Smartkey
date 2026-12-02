#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unity.h>

#include "command_handler.h"
#include "command_parser.h"
#include "mbedtls/base64.h"
#include "messages.h"
#include "offline_crypto.h"

//test fixtures only, not real codes; verifiers are derived at run time, no hash is written here
#define DEVICE "box-test"
#define OWN_SLOT 1
#define TEST_PIN "24681357"
#define OTHER_PIN "13572468"
#define ITERATIONS 1000
#define ID "94d6aaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
#define REF_A "11111111-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
#define REF_B "22222222-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
#define FROM "2026-11-20T10:00:00Z"
#define UNTIL "2027-02-18T10:00:00Z"
#define FROM_S 1795168800
#define UNTIL_S 1802944800
#define EXPIRES "2026-11-20T10:01:30Z"
#define NOW 1795168830

//every field is raw json, so a test can put anything in it
typedef struct {
    const char *ref;
    const char *slot;
    const char *kind;
    const char *algorithm;
    const char *iterations;
    const char *salt;
    const char *hash;
    const char *from;
    const char *until;
} entry_t;

static char json[20000];
static char salt_b64[64];
static char hash_b64[64];
static char other_hash_b64[64];
static offline_list_t parsed;

static void encode(const uint8_t *data, size_t len, char *out, size_t size) {
    size_t written = 0;
    TEST_ASSERT_EQUAL_INT(0, mbedtls_base64_encode((unsigned char *)out, size, &written, data, len));
}

static void make_verifier(const char *device, int32_t slot, const char *pin, const uint8_t *salt, char *out) {
    char password[OFFLINE_PASSWORD_MAX + 1];
    uint8_t hash[OFFLINE_HASH_LEN];
    size_t len = offline_password(password, sizeof(password), device, slot, pin);
    TEST_ASSERT_TRUE(offline_pbkdf2_sha256((const uint8_t *)password, len, salt, 16, ITERATIONS, hash));
    encode(hash, sizeof(hash), out, 64);
}

static entry_t valid_entry(void) {
    entry_t e = {"\"" REF_A "\"", "1", "\"BACKUP\"", "\"PBKDF2-HMAC-SHA256\"", "1000",
                 salt_b64, hash_b64, "\"" FROM "\"", "\"" UNTIL "\""};
    return e;
}

static void append_entry(char *out, const entry_t *e, bool first) {
    char part[1024];
    snprintf(part, sizeof(part),
             "%s{\"codeRef\":%s,\"slot\":%s,\"kind\":%s,\"algorithm\":%s,\"iterations\":%s,"
             "\"salt\":%s,\"hash\":%s,\"validFrom\":%s,\"validUntil\":%s}",
             first ? "" : ",", e->ref, e->slot, e->kind, e->algorithm, e->iterations, e->salt, e->hash, e->from,
             e->until);
    strcat(out, part);
}

static const char *sync_json(const char *version, const entry_t *entries, size_t count) {
    snprintf(json, sizeof(json), "{\"commandId\":\"" ID "\",\"type\":\"SYNC_CODES\",\"version\":%s,\"codes\":[",
             version);
    for (size_t i = 0; i < count; i++) {
        append_entry(json, &entries[i], i == 0);
    }
    strcat(json, "],\"issuedAt\":\"" FROM "\",\"expiresAt\":\"" EXPIRES "\"}");
    return json;
}

static bool parse_codes(const char *text) {
    return command_parse_codes(text, strlen(text), OWN_SLOT, &parsed);
}

static bool parse_entry(const entry_t *e) {
    return parse_codes(sync_json("7", e, 1));
}

//handler fakes
static command_handler_t handler;
static offline_list_t stored;
static offline_list_t flash;
static bool save_works;
static int code_saves;
static cmd_guard_t guard_flash;

static bool fake_synced(void) {
    return true;
}

static int64_t fake_now(void) {
    return NOW;
}

static bool fake_save(const cmd_guard_t *guard) {
    guard_flash = *guard;
    return true;
}

static bool fake_ready(void) {
    return true;
}

static bool fake_unlock(void) {
    return true;
}

static void fake_deny(bool locked_out) {
    (void)locked_out;
}

static bool fake_save_codes(const offline_list_t *list) {
    code_saves++;
    if (save_works) {
        flash = *list;
    }
    return save_works;
}

void setUp(void) {
    uint8_t salt[16];
    for (size_t i = 0; i < sizeof(salt); i++) {
        salt[i] = (uint8_t)(i * 7 + 3);
    }
    encode(salt, sizeof(salt), salt_b64 + 1, sizeof(salt_b64) - 2);
    salt_b64[0] = '"';
    strcat(salt_b64, "\"");
    make_verifier(DEVICE, OWN_SLOT, TEST_PIN, salt, hash_b64 + 1);
    hash_b64[0] = '"';
    strcat(hash_b64, "\"");
    make_verifier(DEVICE, OWN_SLOT, OTHER_PIN, salt, other_hash_b64 + 1);
    other_hash_b64[0] = '"';
    strcat(other_hash_b64, "\"");

    offline_list_init(&parsed);
    offline_list_init(&stored);
    offline_list_init(&flash);
    save_works = true;
    code_saves = 0;
    cmd_guard_t empty;
    cmd_guard_init(&empty);
    const command_port_t port = {fake_synced, fake_now, fake_save, fake_ready, fake_unlock, fake_deny};
    command_handler_init(&handler, &port, OWN_SLOT, &empty);
    command_handler_use_codes(&handler, &stored, fake_save_codes);
}

void tearDown(void) {
}

static void test_pbkdf2_matches_rfc7914(void) {
    static const uint8_t one[OFFLINE_HASH_LEN] = {
        0x55, 0xac, 0x04, 0x6e, 0x56, 0xe3, 0x08, 0x9f, 0xec, 0x16, 0x91, 0xc2, 0x25, 0x44, 0xb6, 0x05,
        0xf9, 0x41, 0x85, 0x21, 0x6d, 0xde, 0x04, 0x65, 0xe6, 0x8b, 0x9d, 0x57, 0xc2, 0x0d, 0xac, 0xbc};
    static const uint8_t many[OFFLINE_HASH_LEN] = {
        0x4d, 0xdc, 0xd8, 0xf6, 0x0b, 0x98, 0xbe, 0x21, 0x83, 0x0c, 0xee, 0x5e, 0xf2, 0x27, 0x01, 0xf9,
        0x64, 0x1a, 0x44, 0x18, 0xd0, 0x4c, 0x04, 0x14, 0xae, 0xff, 0x08, 0x87, 0x6b, 0x34, 0xab, 0x56};
    uint8_t out[OFFLINE_HASH_LEN];
    TEST_ASSERT_TRUE(offline_pbkdf2_sha256((const uint8_t *)"passwd", 6, (const uint8_t *)"salt", 4, 1, out));
    TEST_ASSERT_EQUAL_HEX8_ARRAY(one, out, OFFLINE_HASH_LEN);
    TEST_ASSERT_TRUE(offline_pbkdf2_sha256((const uint8_t *)"Password", 8, (const uint8_t *)"NaCl", 4, 80000, out));
    TEST_ASSERT_EQUAL_HEX8_ARRAY(many, out, OFFLINE_HASH_LEN);
    TEST_ASSERT_FALSE(offline_pbkdf2_sha256((const uint8_t *)"x", 1, (const uint8_t *)"s", 1, 0, out));
}

static void test_base64(void) {
    uint8_t out[4];
    size_t len = 0;
    TEST_ASSERT_TRUE(offline_base64_decode("AAEC", out, sizeof(out), &len));
    TEST_ASSERT_EQUAL_UINT(3, len);
    TEST_ASSERT_EQUAL_UINT8(2, out[2]);
    TEST_ASSERT_FALSE(offline_base64_decode("AA*C", out, sizeof(out), &len));
    TEST_ASSERT_FALSE(offline_base64_decode("AAECAwQF", out, sizeof(out), &len));
}

static void test_valid_list_is_parsed(void) {
    entry_t e = valid_entry();
    TEST_ASSERT_TRUE(parse_entry(&e));
    TEST_ASSERT_EQUAL_INT64(7, parsed.version);
    TEST_ASSERT_EQUAL_UINT(1, parsed.count);
    const offline_code_t *code = &parsed.codes[0];
    TEST_ASSERT_EQUAL_STRING(REF_A, code->code_ref);
    TEST_ASSERT_EQUAL_INT(1, code->slot);
    TEST_ASSERT_EQUAL_UINT(ITERATIONS, code->iterations);
    TEST_ASSERT_EQUAL_UINT(16, code->salt_len);
    TEST_ASSERT_EQUAL_INT64(FROM_S, code->valid_from_s);
    TEST_ASSERT_EQUAL_INT64(UNTIL_S, code->valid_until_s);
    TEST_ASSERT_FALSE(code->consumed);
    TEST_ASSERT_TRUE(offline_list_valid(&parsed));
}

static void test_empty_list_is_valid(void) {
    TEST_ASSERT_TRUE(parse_codes(sync_json("0", NULL, 0)));
    TEST_ASSERT_EQUAL_UINT(0, parsed.count);
}

static void test_only_codes_of_this_slot_are_kept(void) {
    entry_t entries[2] = {valid_entry(), valid_entry()};
    entries[1].ref = "\"" REF_B "\"";
    entries[1].slot = "2";
    TEST_ASSERT_TRUE(parse_codes(sync_json("7", entries, 2)));
    TEST_ASSERT_EQUAL_UINT(1, parsed.count);
    TEST_ASSERT_EQUAL_STRING(REF_A, parsed.codes[0].code_ref);
}

static void expect_refused(const entry_t *e, const char *what) {
    TEST_ASSERT_FALSE_MESSAGE(parse_entry(e), what);
    offline_list_t zero;
    memset(&zero, 0, sizeof(zero));
    TEST_ASSERT_EQUAL_MEMORY_MESSAGE(&zero, &parsed, sizeof(parsed), what);
}

static void test_bad_entries_refuse_the_whole_list(void) {
    entry_t e;
#define REFUSE(field, value)                                                                                         \
    e = valid_entry();                                                                                               \
    e.field = value;                                                                                                 \
    expect_refused(&e, #field " " value)
    REFUSE(ref, "\"\"");
    REFUSE(ref, "\"a b\"");
    REFUSE(ref, "\"11111111-aaaa-4aaa-8aaa-aaaaaaaaaaaa-too-long\"");
    REFUSE(ref, "5");
    REFUSE(slot, "0");
    REFUSE(slot, "1.5");
    REFUSE(slot, "\"1\"");
    REFUSE(kind, "\"OTHER\"");
    REFUSE(kind, "null");
    REFUSE(algorithm, "\"PBKDF2-HMAC-SHA1\"");
    REFUSE(iterations, "0");
    REFUSE(iterations, "1000001");
    REFUSE(iterations, "1000.5");
    REFUSE(salt, "\"\"");
    REFUSE(salt, "\"not base64!\"");
    REFUSE(salt, "\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\"");
    REFUSE(hash, "\"AAEC\"");
    REFUSE(hash, "null");
    REFUSE(from, "\"tomorrow\"");
    REFUSE(until, "\"" FROM "\"");
    REFUSE(until, "\"2026-11-20T09:59:59Z\"");
#undef REFUSE
}

static void test_bad_list_shapes_are_refused(void) {
    entry_t e = valid_entry();
    TEST_ASSERT_FALSE(parse_codes(sync_json("-1", &e, 1)));
    TEST_ASSERT_FALSE(parse_codes(sync_json("7.5", &e, 1)));
    TEST_ASSERT_FALSE(parse_codes(sync_json("\"7\"", &e, 1)));
    const char *no_codes = "{\"commandId\":\"" ID "\",\"type\":\"SYNC_CODES\",\"version\":7,\"expiresAt\":\"" EXPIRES "\"}";
    TEST_ASSERT_FALSE(parse_codes(no_codes));
    const char *not_array = "{\"commandId\":\"" ID "\",\"type\":\"SYNC_CODES\",\"version\":7,\"codes\":{}}";
    TEST_ASSERT_FALSE(parse_codes(not_array));
    const char *not_object = "{\"commandId\":\"" ID "\",\"type\":\"SYNC_CODES\",\"version\":7,\"codes\":[1]}";
    TEST_ASSERT_FALSE(parse_codes(not_object));
    TEST_ASSERT_FALSE(parse_codes("not json"));
}

static void test_duplicate_code_is_refused(void) {
    entry_t entries[2] = {valid_entry(), valid_entry()};
    TEST_ASSERT_FALSE(parse_codes(sync_json("7", entries, 2)));
}

static void test_too_many_codes_for_the_slot(void) {
    static entry_t entries[OFFLINE_CODES_MAX + 1];
    static char refs[OFFLINE_CODES_MAX + 1][48];
    for (int i = 0; i <= OFFLINE_CODES_MAX; i++) {
        entries[i] = valid_entry();
        snprintf(refs[i], sizeof(refs[i]), "\"code-%d\"", i);
        entries[i].ref = refs[i];
    }
    TEST_ASSERT_TRUE(parse_codes(sync_json("7", entries, OFFLINE_CODES_MAX)));
    TEST_ASSERT_EQUAL_UINT(OFFLINE_CODES_MAX, parsed.count);
    TEST_ASSERT_FALSE(parse_codes(sync_json("7", entries, OFFLINE_CODES_MAX + 1)));
    //codes of other slots do not count
    for (int i = 0; i < OFFLINE_CODES_MAX; i++) {
        entries[i].slot = "2";
    }
    TEST_ASSERT_TRUE(parse_codes(sync_json("7", entries, OFFLINE_CODES_MAX + 1)));
    TEST_ASSERT_EQUAL_UINT(1, parsed.count);
}

//the whole message as the net task builds it
static device_command_t receive(const char *text) {
    device_command_t command;
    TEST_ASSERT_TRUE(command_parse(text, strlen(text), &command));
    TEST_ASSERT_EQUAL(COMMAND_SYNC_CODES, command.type);
    command.codes = malloc(sizeof(offline_list_t));
    TEST_ASSERT_NOT_NULL(command.codes);
    TEST_ASSERT_TRUE(command_parse_codes(text, strlen(text), OWN_SLOT, command.codes));
    return command;
}

static cmd_reason_t run_sync(const char *version, const entry_t *entries, size_t count, const char *id) {
    sync_json(version, entries, count);
    char *at = strstr(json, ID);
    memcpy(at, id, strlen(ID));
    device_command_t command = receive(json);
    cmd_reason_t reason = command_handler_run(&handler, &command);
    command_release(&command);
    TEST_ASSERT_NULL(command.codes);
    return reason;
}

#define ID_1 "00000000-0000-4000-8000-000000000001"
#define ID_2 "00000000-0000-4000-8000-000000000002"
#define ID_3 "00000000-0000-4000-8000-000000000003"

static void test_sync_is_saved_before_the_ok(void) {
    entry_t e = valid_entry();
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run_sync("7", &e, 1, ID_1));
    TEST_ASSERT_EQUAL_INT(1, code_saves);
    TEST_ASSERT_EQUAL_INT64(7, flash.version);
    TEST_ASSERT_EQUAL_MEMORY(&flash, &stored, sizeof(stored));
}

static void test_failed_save_keeps_the_old_list(void) {
    entry_t e = valid_entry();
    run_sync("7", &e, 1, ID_1);
    offline_list_t before = stored;

    save_works = false;
    entry_t other = valid_entry();
    other.ref = "\"" REF_B "\"";
    TEST_ASSERT_EQUAL(CMD_REASON_STORAGE, run_sync("8", &other, 1, ID_2));
    TEST_ASSERT_EQUAL_MEMORY(&before, &stored, sizeof(stored));
    TEST_ASSERT_EQUAL_STRING("storage", cmd_reason_text(CMD_REASON_STORAGE));
    //the same command again gets the same answer and changes nothing
    save_works = true;
    TEST_ASSERT_EQUAL(CMD_REASON_STORAGE, run_sync("8", &other, 1, ID_2));
    TEST_ASSERT_EQUAL_MEMORY(&before, &stored, sizeof(stored));
}

static void test_older_or_equal_version_is_ok_without_change(void) {
    entry_t e = valid_entry();
    run_sync("7", &e, 1, ID_1);
    entry_t other = valid_entry();
    other.ref = "\"" REF_B "\"";
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run_sync("7", &other, 1, ID_2));
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run_sync("6", &other, 1, ID_3));
    TEST_ASSERT_EQUAL_INT(1, code_saves);
    TEST_ASSERT_EQUAL_STRING(REF_A, stored.codes[0].code_ref);
}

static void test_newer_list_replaces_and_keeps_the_used_mark(void) {
    entry_t entries[2] = {valid_entry(), valid_entry()};
    entries[1].ref = "\"" REF_B "\"";
    run_sync("7", entries, 2, ID_1);
    stored.codes[0].consumed = true;

    //REF_A is still listed, REF_B is gone
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run_sync("8", entries, 1, ID_2));
    TEST_ASSERT_EQUAL_INT64(8, stored.version);
    TEST_ASSERT_EQUAL_UINT(1, stored.count);
    TEST_ASSERT_TRUE(stored.codes[0].consumed);
    TEST_ASSERT_TRUE(flash.codes[0].consumed);

    //a list without REF_A forgets the mark
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run_sync("9", &entries[1], 1, ID_3));
    TEST_ASSERT_EQUAL_UINT(1, stored.count);
    TEST_ASSERT_EQUAL_STRING(REF_B, stored.codes[0].code_ref);
    TEST_ASSERT_FALSE(stored.codes[0].consumed);
}

static void test_replayed_sync_is_not_applied_twice(void) {
    entry_t e = valid_entry();
    run_sync("7", &e, 1, ID_1);
    TEST_ASSERT_EQUAL(CMD_REASON_NONE, run_sync("7", &e, 1, ID_1));
    TEST_ASSERT_EQUAL_INT(1, code_saves);
}

static void test_expired_sync_changes_nothing(void) {
    entry_t e = valid_entry();
    sync_json("7", &e, 1);
    device_command_t command = receive(json);
    command.expires_at_s = NOW;
    TEST_ASSERT_EQUAL(CMD_REASON_EXPIRED, command_handler_run(&handler, &command));
    command_release(&command);
    TEST_ASSERT_EQUAL_INT(0, code_saves);
    TEST_ASSERT_EQUAL_UINT(0, stored.count);
}

static void test_sync_without_list_or_storage(void) {
    entry_t e = valid_entry();
    sync_json("7", &e, 1);
    device_command_t command = receive(json);
    offline_list_t *list = command.codes;
    command.codes = NULL;
    TEST_ASSERT_EQUAL(CMD_REASON_INVALID, command_handler_run(&handler, &command));
    command.codes = list;
    //a handler that keeps no codes answers like the firmware before stage 7
    cmd_guard_t empty;
    cmd_guard_init(&empty);
    const command_port_t port = {fake_synced, fake_now, fake_save, fake_ready, fake_unlock, fake_deny};
    command_handler_init(&handler, &port, OWN_SLOT, &empty);
    TEST_ASSERT_EQUAL(CMD_REASON_UNSUPPORTED, command_handler_run(&handler, &command));
    command_release(&command);
}

static offline_verify_result_t check(const char *device, int32_t slot, const char *pin, int64_t now) {
    return offline_list_verify(&stored, device, slot, pin, now, offline_pbkdf2_sha256);
}

static void test_typed_code_is_checked_with_real_pbkdf2(void) {
    entry_t entries[2] = {valid_entry(), valid_entry()};
    entries[1].ref = "\"" REF_B "\"";
    entries[1].hash = other_hash_b64;
    run_sync("7", entries, 2, ID_1);

    TEST_ASSERT_EQUAL_INT(0, check(DEVICE, OWN_SLOT, TEST_PIN, NOW).index);
    TEST_ASSERT_EQUAL_INT(1, check(DEVICE, OWN_SLOT, OTHER_PIN, NOW).index);
    TEST_ASSERT_EQUAL_INT(-1, check(DEVICE, OWN_SLOT, "24681358", NOW).index);
    TEST_ASSERT_EQUAL_INT(-1, check(DEVICE, OWN_SLOT, "246813", NOW).index);
    //the verifier is bound to the device id
    TEST_ASSERT_EQUAL_INT(-1, check("box-other", OWN_SLOT, TEST_PIN, NOW).index);
}

static bool cloned_derive(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                          uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]) {
    return offline_pbkdf2_sha256_cloned(password, password_len, salt, salt_len, iterations, NULL, NULL, out);
}

static bool words_derive(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                         uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]) {
    return offline_pbkdf2_sha256_words(password, password_len, salt, salt_len, iterations, NULL, NULL, out);
}

//verifiers made with the mbedtls reference are accepted by the faster variants the box uses
static void test_typed_code_is_checked_with_the_faster_variants(void) {
    entry_t entries[2] = {valid_entry(), valid_entry()};
    entries[1].ref = "\"" REF_B "\"";
    entries[1].hash = other_hash_b64;
    run_sync("7", entries, 2, ID_1);
    const offline_derive_fn variants[] = {cloned_derive, words_derive};
    for (size_t v = 0; v < 2; v++) {
        TEST_ASSERT_EQUAL_INT(0, offline_list_verify(&stored, DEVICE, OWN_SLOT, TEST_PIN, NOW, variants[v]).index);
        TEST_ASSERT_EQUAL_INT(1, offline_list_verify(&stored, DEVICE, OWN_SLOT, OTHER_PIN, NOW, variants[v]).index);
        TEST_ASSERT_EQUAL_INT(-1, offline_list_verify(&stored, DEVICE, OWN_SLOT, "24681358", NOW, variants[v]).index);
        TEST_ASSERT_EQUAL_INT(-1, offline_list_verify(&stored, "box-other", OWN_SLOT, TEST_PIN, NOW, variants[v]).index);
    }
}

static void test_expired_or_future_code_is_refused(void) {
    entry_t e = valid_entry();
    run_sync("7", &e, 1, ID_1);
    TEST_ASSERT_EQUAL_INT(0, check(DEVICE, OWN_SLOT, TEST_PIN, FROM_S).index);
    offline_verify_result_t early = check(DEVICE, OWN_SLOT, TEST_PIN, FROM_S - 1);
    TEST_ASSERT_EQUAL_INT(-1, early.index);
    TEST_ASSERT_EQUAL_UINT(0, early.derivations);
    TEST_ASSERT_EQUAL_INT(0, check(DEVICE, OWN_SLOT, TEST_PIN, UNTIL_S - 1).index);
    TEST_ASSERT_EQUAL_INT(-1, check(DEVICE, OWN_SLOT, TEST_PIN, UNTIL_S).index);
}

static void test_consumed_code_is_refused(void) {
    entry_t e = valid_entry();
    run_sync("7", &e, 1, ID_1);
    stored.codes[0].consumed = true;
    TEST_ASSERT_EQUAL_INT(-1, check(DEVICE, OWN_SLOT, TEST_PIN, NOW).index);
}

static void test_no_secret_in_the_ack(void) {
    entry_t e = valid_entry();
    const cmd_reason_t reasons[] = {CMD_REASON_NONE, CMD_REASON_INVALID, CMD_REASON_STORAGE, CMD_REASON_EXPIRED,
                                    CMD_REASON_NO_CLOCK, CMD_REASON_UNSUPPORTED};
    char ack[MESSAGE_MAX];
    sync_json("7", &e, 1);
    //the base64 text without its quotes
    char salt[64];
    char hash[64];
    snprintf(salt, sizeof(salt), "%.*s", (int)strlen(salt_b64) - 2, salt_b64 + 1);
    snprintf(hash, sizeof(hash), "%.*s", (int)strlen(hash_b64) - 2, hash_b64 + 1);
    for (size_t i = 0; i < sizeof(reasons) / sizeof(reasons[0]); i++) {
        TEST_ASSERT_TRUE(message_build_ack(ack, sizeof(ack), ID_1, ID, cmd_reason_text(reasons[i]), true, NOW) > 0);
        TEST_ASSERT_NULL(strstr(ack, salt));
        TEST_ASSERT_NULL(strstr(ack, hash));
        TEST_ASSERT_NULL(strstr(ack, TEST_PIN));
    }
}

//the mqtt layer wipes the received payload itself, the parser only wipes its own cjson copies
static void test_parser_does_not_change_the_payload(void) {
    entry_t e = valid_entry();
    sync_json("7", &e, 1);
    static char copy[sizeof(json)];
    strcpy(copy, json);
    TEST_ASSERT_TRUE(parse_codes(copy));
    TEST_ASSERT_EQUAL_STRING(json, copy);
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_pbkdf2_matches_rfc7914);
    RUN_TEST(test_base64);
    RUN_TEST(test_valid_list_is_parsed);
    RUN_TEST(test_empty_list_is_valid);
    RUN_TEST(test_only_codes_of_this_slot_are_kept);
    RUN_TEST(test_bad_entries_refuse_the_whole_list);
    RUN_TEST(test_bad_list_shapes_are_refused);
    RUN_TEST(test_duplicate_code_is_refused);
    RUN_TEST(test_too_many_codes_for_the_slot);
    RUN_TEST(test_sync_is_saved_before_the_ok);
    RUN_TEST(test_failed_save_keeps_the_old_list);
    RUN_TEST(test_older_or_equal_version_is_ok_without_change);
    RUN_TEST(test_newer_list_replaces_and_keeps_the_used_mark);
    RUN_TEST(test_replayed_sync_is_not_applied_twice);
    RUN_TEST(test_expired_sync_changes_nothing);
    RUN_TEST(test_sync_without_list_or_storage);
    RUN_TEST(test_typed_code_is_checked_with_real_pbkdf2);
    RUN_TEST(test_typed_code_is_checked_with_the_faster_variants);
    RUN_TEST(test_expired_or_future_code_is_refused);
    RUN_TEST(test_consumed_code_is_refused);
    RUN_TEST(test_no_secret_in_the_ack);
    RUN_TEST(test_parser_does_not_change_the_payload);
    return UNITY_END();
}
