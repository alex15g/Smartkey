#include <string.h>
#include <unity.h>

#include "device_config.h"

static device_config_t cfg;

void setUp(void) {
    device_config_init(&cfg);
}

void tearDown(void) {
}

static void fill(char *text, char c, size_t len) {
    memset(text, c, len);
    text[len] = '\0';
}

static void test_starts_empty_and_incomplete(void) {
    TEST_ASSERT_EQUAL_STRING("", cfg.wifi_ssid);
    TEST_ASSERT_EQUAL_INT(0, cfg.slot);
    TEST_ASSERT_FALSE(device_config_complete(&cfg));
}

static void test_complete_needs_every_part(void) {
    TEST_ASSERT_TRUE(device_config_set_wifi(&cfg, "home", "test-pass"));
    TEST_ASSERT_FALSE(device_config_complete(&cfg));
    TEST_ASSERT_TRUE(device_config_set_mqtt(&cfg, "192.168.1.10", "1883", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_complete(&cfg));
    TEST_ASSERT_TRUE(device_config_set_device(&cfg, "box-1", "1"));
    TEST_ASSERT_TRUE(device_config_complete(&cfg));
}

static void test_wifi_limits(void) {
    char text[80];
    TEST_ASSERT_FALSE(device_config_set_wifi(&cfg, "", "test-pass"));
    TEST_ASSERT_FALSE(device_config_set_wifi(&cfg, NULL, "test-pass"));
    TEST_ASSERT_FALSE(device_config_set_wifi(&cfg, "home", NULL));
    TEST_ASSERT_FALSE(device_config_set_wifi(&cfg, "home", "short"));
    fill(text, 'a', CONFIG_SSID_MAX + 1);
    TEST_ASSERT_FALSE(device_config_set_wifi(&cfg, text, "test-pass"));
    fill(text, 'a', CONFIG_WIFI_PASS_MAX + 1);
    TEST_ASSERT_FALSE(device_config_set_wifi(&cfg, "home", text));
    fill(text, 'a', CONFIG_WIFI_PASS_MAX);
    TEST_ASSERT_TRUE(device_config_set_wifi(&cfg, "home", text));
    TEST_ASSERT_TRUE(device_config_set_wifi(&cfg, "open network", ""));
}

static void test_mqtt_host_and_port(void) {
    TEST_ASSERT_TRUE(device_config_set_mqtt(&cfg, "broker.example.org", "65535", "user", "test-pass"));
    TEST_ASSERT_EQUAL_UINT16(65535, cfg.mqtt_port);
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "mqtt://broker", "1883", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "user@broker", "1883", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "", "1883", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "broker", "0", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "broker", "65536", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "broker", "-1", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "broker", "18x", NULL, NULL));
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "broker", "", NULL, NULL));
    //the refused values changed nothing
    TEST_ASSERT_EQUAL_STRING("broker.example.org", cfg.mqtt_host);
    TEST_ASSERT_EQUAL_STRING("user", cfg.mqtt_user);
}

static void test_mqtt_password_needs_a_user(void) {
    TEST_ASSERT_FALSE(device_config_set_mqtt(&cfg, "broker", "1883", NULL, "test-pass"));
    TEST_ASSERT_TRUE(device_config_set_mqtt(&cfg, "broker", "1883", "user", NULL));
}

static void test_device_id_characters(void) {
    char text[CONFIG_DEVICE_ID_MAX + 2];
    TEST_ASSERT_TRUE(device_config_set_device(&cfg, "Box_01-a", "3"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box/1", "1"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box+", "1"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box#", "1"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box 1", "1"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "", "1"));
    fill(text, 'a', CONFIG_DEVICE_ID_MAX + 1);
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, text, "1"));
    fill(text, 'a', CONFIG_DEVICE_ID_MAX);
    TEST_ASSERT_TRUE(device_config_set_device(&cfg, text, "1"));
}

static void test_slot_is_a_positive_integer(void) {
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box", "0"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box", "-1"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box", "1.5"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box", "9999999999"));
    TEST_ASSERT_FALSE(device_config_set_device(&cfg, "box", NULL));
    TEST_ASSERT_EQUAL_STRING("", cfg.device_id);
    TEST_ASSERT_TRUE(device_config_set_device(&cfg, "box", "2"));
    TEST_ASSERT_EQUAL_INT(2, cfg.slot);
}

static void test_shorter_password_leaves_no_tail(void) {
    device_config_set_wifi(&cfg, "home", "long-test-password");
    device_config_set_wifi(&cfg, "home", "test-pass");
    for (size_t i = strlen("test-pass"); i < sizeof(cfg.wifi_pass); i++) {
        TEST_ASSERT_EQUAL_INT8(0, cfg.wifi_pass[i]);
    }
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_starts_empty_and_incomplete);
    RUN_TEST(test_complete_needs_every_part);
    RUN_TEST(test_wifi_limits);
    RUN_TEST(test_mqtt_host_and_port);
    RUN_TEST(test_mqtt_password_needs_a_user);
    RUN_TEST(test_device_id_characters);
    RUN_TEST(test_slot_is_a_positive_integer);
    RUN_TEST(test_shorter_password_leaves_no_tail);
    return UNITY_END();
}
