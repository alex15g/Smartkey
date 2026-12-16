#include <stdio.h>
#include <string.h>
#include <unity.h>

#include "cli_line.h"

#define MAX_ARGS 6

static char line[128];
static char *argv[MAX_ARGS];

void setUp(void) {
}

void tearDown(void) {
}

static int split(const char *text) {
    snprintf(line, sizeof(line), "%s", text);
    return cli_split(line, argv, MAX_ARGS);
}

static void test_plain_words(void) {
    TEST_ASSERT_EQUAL_INT(3, split("  wifi  home\ttest-pass "));
    TEST_ASSERT_EQUAL_STRING("wifi", argv[0]);
    TEST_ASSERT_EQUAL_STRING("home", argv[1]);
    TEST_ASSERT_EQUAL_STRING("test-pass", argv[2]);
}

static void test_quotes_keep_spaces(void) {
    TEST_ASSERT_EQUAL_INT(3, split("wifi \"my home\" \"a b c d e\""));
    TEST_ASSERT_EQUAL_STRING("my home", argv[1]);
    TEST_ASSERT_EQUAL_STRING("a b c d e", argv[2]);
}

static void test_empty_quoted_argument(void) {
    TEST_ASSERT_EQUAL_INT(3, split("wifi open \"\""));
    TEST_ASSERT_EQUAL_STRING("", argv[2]);
}

static void test_backslash_escapes(void) {
    TEST_ASSERT_EQUAL_INT(2, split("x a\\\"b\\\\c\\ d"));
    TEST_ASSERT_EQUAL_STRING("a\"b\\c d", argv[1]);
}

static void test_empty_line(void) {
    TEST_ASSERT_EQUAL_INT(0, split(""));
    TEST_ASSERT_EQUAL_INT(0, split("   "));
}

static void test_open_quote_and_too_many(void) {
    TEST_ASSERT_EQUAL_INT(-1, split("wifi \"home"));
    TEST_ASSERT_EQUAL_INT(6, split("1 2 3 4 5 6"));
    TEST_ASSERT_EQUAL_INT(-1, split("1 2 3 4 5 6 7"));
}

static void test_wifi_password_is_secret(void) {
    TEST_ASSERT_FALSE(cli_types_secret("wifi"));
    TEST_ASSERT_FALSE(cli_types_secret("wifi "));
    TEST_ASSERT_FALSE(cli_types_secret("wifi home"));
    TEST_ASSERT_TRUE(cli_types_secret("wifi home "));
    TEST_ASSERT_TRUE(cli_types_secret("  wifi home abc"));
    TEST_ASSERT_FALSE(cli_types_secret("wifi \"my home"));
    TEST_ASSERT_TRUE(cli_types_secret("wifi \"my home\" \"a b"));
}

static void test_mqtt_password_is_secret(void) {
    TEST_ASSERT_FALSE(cli_types_secret("mqtt host 1883 user"));
    TEST_ASSERT_TRUE(cli_types_secret("mqtt host 1883 user "));
    TEST_ASSERT_TRUE(cli_types_secret("mqtt host 1883 user p"));
}

static void test_backup_password_is_secret_and_host_is_not(void) {
    TEST_ASSERT_FALSE(cli_types_secret("wifi2"));
    TEST_ASSERT_FALSE(cli_types_secret("wifi2 phone"));
    TEST_ASSERT_TRUE(cli_types_secret("wifi2 phone "));
    TEST_ASSERT_TRUE(cli_types_secret("wifi2 phone abc"));
    TEST_ASSERT_TRUE(cli_types_secret("wifi2 \"my phone\" \"a b"));
    TEST_ASSERT_FALSE(cli_types_secret("wifi2 phone test-pass "));
    TEST_ASSERT_FALSE(cli_types_secret("wifi2 phone test-pass my-laptop.local"));
    TEST_ASSERT_FALSE(cli_types_secret("wifi2 clear"));
}

static void test_net_command_is_not_secret(void) {
    TEST_ASSERT_FALSE(cli_types_secret("net "));
    TEST_ASSERT_FALSE(cli_types_secret("net backup"));
    TEST_ASSERT_FALSE(cli_types_secret("net primary "));
    TEST_ASSERT_FALSE(cli_types_secret("network a b c"));
}

static void test_other_commands_are_not_secret(void) {
    TEST_ASSERT_FALSE(cli_types_secret("device box-1 1 x "));
    TEST_ASSERT_FALSE(cli_types_secret("show "));
    TEST_ASSERT_FALSE(cli_types_secret("wifix a b c"));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_plain_words);
    RUN_TEST(test_quotes_keep_spaces);
    RUN_TEST(test_empty_quoted_argument);
    RUN_TEST(test_backslash_escapes);
    RUN_TEST(test_empty_line);
    RUN_TEST(test_open_quote_and_too_many);
    RUN_TEST(test_wifi_password_is_secret);
    RUN_TEST(test_mqtt_password_is_secret);
    RUN_TEST(test_backup_password_is_secret_and_host_is_not);
    RUN_TEST(test_net_command_is_not_secret);
    RUN_TEST(test_other_commands_are_not_secret);
    return UNITY_END();
}
