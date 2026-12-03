#include <stdio.h>
#include <string.h>
#include <unity.h>

#include "command_parser.h"

#define ID "94d6aaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
#define TIMES "\"issuedAt\":\"2026-11-12T10:00:00Z\",\"expiresAt\":\"2026-11-12T10:01:30Z\""
#define EXPIRES 1794477690

static device_command_t cmd;

void setUp(void) {
}

void tearDown(void) {
}

static bool parse(const char *json) {
    return command_parse(json, strlen(json), &cmd);
}

static void test_guest_unlock(void) {
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1,\"phase\":\"ARRIVAL\"," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_UNLOCK, cmd.type);
    TEST_ASSERT_EQUAL_STRING(ID, cmd.command_id);
    TEST_ASSERT_EQUAL_INT(1, cmd.slot);
    TEST_ASSERT_EQUAL_INT64(EXPIRES, cmd.expires_at_s);
}

static void test_owner_and_staff_unlock(void) {
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":2,\"source\":\"OWNER\"," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_UNLOCK, cmd.type);
    TEST_ASSERT_EQUAL_INT(2, cmd.slot);
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1,\"source\":\"STAFF\"," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_UNLOCK, cmd.type);
}

//etapa 9 pasul 7: the backend time, it has no expiresAt and no slot
static void test_time_from_the_backend(void) {
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"TIME\",\"epochSeconds\":1796292000}"));
    TEST_ASSERT_EQUAL(COMMAND_TIME, cmd.type);
    TEST_ASSERT_EQUAL_INT64(1796292000LL, cmd.epoch_s);
}

static void test_wrong_time_is_zero_and_never_invalid(void) {
    const char *wrong[] = {
        "{\"commandId\":\"" ID "\",\"type\":\"TIME\"}",
        "{\"commandId\":\"" ID "\",\"type\":\"TIME\",\"epochSeconds\":\"1796292000\"}",
        "{\"commandId\":\"" ID "\",\"type\":\"TIME\",\"epochSeconds\":1796292000.5}",
        "{\"commandId\":\"" ID "\",\"type\":\"TIME\",\"epochSeconds\":-5}",
        "{\"commandId\":\"" ID "\",\"type\":\"TIME\",\"epochSeconds\":1e300}",
    };
    for (size_t i = 0; i < sizeof(wrong) / sizeof(wrong[0]); i++) {
        TEST_ASSERT_TRUE_MESSAGE(parse(wrong[i]), wrong[i]);
        //an invalid command would be answered, the time never is
        TEST_ASSERT_EQUAL_MESSAGE(COMMAND_TIME, cmd.type, wrong[i]);
        TEST_ASSERT_EQUAL_INT64_MESSAGE(0, cmd.epoch_s, wrong[i]);
    }
}

static void test_unknown_fields_are_ignored(void) {
    TEST_ASSERT_TRUE(parse("{\"new\":{\"a\":[1,2]},\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_UNLOCK, cmd.type);
}

static void test_instant_with_fraction(void) {
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1,"
                           "\"expiresAt\":\"2026-11-12T10:01:30.123456789Z\"}"));
    TEST_ASSERT_EQUAL(COMMAND_UNLOCK, cmd.type);
    TEST_ASSERT_EQUAL_INT64(EXPIRES, cmd.expires_at_s);
}

static void test_deny_reasons(void) {
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"DENY\",\"slot\":1,\"reason\":\"DENIED\"," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_DENY, cmd.type);
    TEST_ASSERT_FALSE(cmd.locked_out);
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"DENY\",\"slot\":1,\"reason\":\"LOCKED_OUT\"," TIMES "}"));
    TEST_ASSERT_TRUE(cmd.locked_out);
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"DENY\",\"slot\":1," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_DENY, cmd.type);
    TEST_ASSERT_FALSE(cmd.locked_out);
}

//stage 7: SYNC_CODES is no longer unsupported, the list itself is read by command_parse_codes
static void test_sync_codes_keeps_the_id(void) {
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"SYNC_CODES\",\"version\":7,\"codes\":[]," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_SYNC_CODES, cmd.type);
    TEST_ASSERT_EQUAL_STRING(ID, cmd.command_id);
    TEST_ASSERT_EQUAL_INT64(EXPIRES, cmd.expires_at_s);
    TEST_ASSERT_NULL(cmd.codes);
    //without expiresAt it is answered with invalid
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"SYNC_CODES\",\"version\":7,\"codes\":[]}"));
    TEST_ASSERT_EQUAL(COMMAND_INVALID, cmd.type);
}

static void test_unsupported_types_keep_the_id(void) {
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"CAPTURE\"}"));
    TEST_ASSERT_EQUAL(COMMAND_UNSUPPORTED, cmd.type);
    TEST_ASSERT_EQUAL_STRING(ID, cmd.command_id);
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"unlock\",\"slot\":1," TIMES "}"));
    TEST_ASSERT_EQUAL(COMMAND_UNSUPPORTED, cmd.type);
}

static void expect_invalid(const char *json) {
    TEST_ASSERT_TRUE_MESSAGE(parse(json), json);
    TEST_ASSERT_EQUAL_MESSAGE(COMMAND_INVALID, cmd.type, json);
}

static void test_bad_fields_are_invalid_but_answerable(void) {
    expect_invalid("{\"commandId\":\"" ID "\"}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":7}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\"," TIMES "}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":\"1\"," TIMES "}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":0," TIMES "}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1.5," TIMES "}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1e300," TIMES "}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1,\"expiresAt\":null}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1,\"expiresAt\":1794477690}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1,\"expiresAt\":\"tomorrow\"}");
    expect_invalid("{\"commandId\":\"" ID "\",\"type\":\"DENY\",\"slot\":1}");
}

static void expect_ignored(const char *json) {
    TEST_ASSERT_FALSE_MESSAGE(parse(json), json);
}

static void test_messages_without_a_usable_id_are_ignored(void) {
    expect_ignored("");
    expect_ignored("not json");
    expect_ignored("null");
    expect_ignored("[]");
    expect_ignored("\"text\"");
    expect_ignored("{\"type\":\"UNLOCK\",\"slot\":1," TIMES "}");
    expect_ignored("{\"commandId\":\"\",\"type\":\"UNLOCK\",\"slot\":1," TIMES "}");
    expect_ignored("{\"commandId\":5,\"type\":\"UNLOCK\",\"slot\":1," TIMES "}");
    expect_ignored("{\"commandId\":\"a\\\"b\",\"type\":\"UNLOCK\",\"slot\":1," TIMES "}");
    expect_ignored("{\"commandId\":\"" ID ID "\",\"type\":\"UNLOCK\",\"slot\":1," TIMES "}");
    expect_ignored("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1," TIMES);
    expect_ignored("{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1," TIMES "} trailing");
    TEST_ASSERT_FALSE(command_parse(NULL, 10, &cmd));
}

static void test_payload_without_terminator(void) {
    const char json[] = "{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1," TIMES "}  \n";
    char buffer[sizeof(json) + 8];
    memset(buffer, 'x', sizeof(buffer));
    memcpy(buffer, json, sizeof(json) - 1);
    TEST_ASSERT_TRUE(command_parse(buffer, sizeof(json) - 1, &cmd));
    TEST_ASSERT_EQUAL(COMMAND_UNLOCK, cmd.type);
}

static void test_deep_nesting_is_refused(void) {
    char json[256] = "{\"commandId\":\"" ID "\",\"type\":\"UNLOCK\",\"slot\":1," TIMES ",\"x\":";
    strcat(json, "[[[[[[[[[[]]]]]]]]]]}");
    TEST_ASSERT_FALSE(parse(json));
    //brackets inside a text do not count
    TEST_ASSERT_TRUE(parse("{\"commandId\":\"" ID "\",\"type\":\"DENY\",\"slot\":1," TIMES ",\"x\":\"[[[[[[[[[[\\\"[\"}"));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_guest_unlock);
    RUN_TEST(test_owner_and_staff_unlock);
    RUN_TEST(test_time_from_the_backend);
    RUN_TEST(test_wrong_time_is_zero_and_never_invalid);
    RUN_TEST(test_unknown_fields_are_ignored);
    RUN_TEST(test_instant_with_fraction);
    RUN_TEST(test_deny_reasons);
    RUN_TEST(test_sync_codes_keeps_the_id);
    RUN_TEST(test_unsupported_types_keep_the_id);
    RUN_TEST(test_bad_fields_are_invalid_but_answerable);
    RUN_TEST(test_messages_without_a_usable_id_are_ignored);
    RUN_TEST(test_payload_without_terminator);
    RUN_TEST(test_deep_nesting_is_refused);
    return UNITY_END();
}
