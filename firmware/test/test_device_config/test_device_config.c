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

static void test_backup_is_optional(void) {
    TEST_ASSERT_FALSE(device_config_has_backup(&cfg));
    device_config_set_wifi(&cfg, "home", "test-pass");
    device_config_set_mqtt(&cfg, "192.168.1.10", "1883", NULL, NULL);
    device_config_set_device(&cfg, "box-1", "1");
    TEST_ASSERT_TRUE(device_config_complete(&cfg));
    TEST_ASSERT_FALSE(device_config_has_backup(&cfg));
}

static void test_backup_takes_an_ip_or_a_local_name(void) {
    TEST_ASSERT_TRUE(device_config_set_backup(&cfg, "phone", "test-pass", "172.20.10.2"));
    TEST_ASSERT_TRUE(device_config_has_backup(&cfg));
    TEST_ASSERT_EQUAL_STRING("172.20.10.2", cfg.backup_host);
    TEST_ASSERT_TRUE(device_config_set_backup(&cfg, "phone", "test-pass", "my-laptop.local"));
    TEST_ASSERT_EQUAL_STRING("my-laptop.local", cfg.backup_host);
    TEST_ASSERT_TRUE(device_config_set_backup(&cfg, "open phone", "", "my-laptop.local"));
}

static void test_backup_limits_leave_it_unchanged(void) {
    char text[80];
    device_config_set_backup(&cfg, "phone", "test-pass", "my-laptop.local");
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "", "test-pass", "host"));
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, NULL, "test-pass", "host"));
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "other", "short", "host"));
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "other", NULL, "host"));
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "other", "test-pass", ""));
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "other", "test-pass", NULL));
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "other", "test-pass", "mqtt://host"));
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "other", "test-pass", "host:1883"));
    fill(text, 'a', CONFIG_SSID_MAX + 1);
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, text, "test-pass", "host"));
    fill(text, 'a', CONFIG_HOST_MAX + 1);
    TEST_ASSERT_FALSE(device_config_set_backup(&cfg, "other", "test-pass", text));
    TEST_ASSERT_EQUAL_STRING("phone", cfg.backup_ssid);
    TEST_ASSERT_EQUAL_STRING("test-pass", cfg.backup_pass);
    TEST_ASSERT_EQUAL_STRING("my-laptop.local", cfg.backup_host);
}

static void test_backup_does_not_touch_the_primary(void) {
    device_config_set_wifi(&cfg, "home", "home-pass");
    device_config_set_mqtt(&cfg, "192.168.1.10", "1883", NULL, NULL);
    device_config_set_backup(&cfg, "phone", "test-pass", "my-laptop.local");
    TEST_ASSERT_EQUAL_STRING("home", cfg.wifi_ssid);
    TEST_ASSERT_EQUAL_STRING("home-pass", cfg.wifi_pass);
    TEST_ASSERT_EQUAL_STRING("192.168.1.10", cfg.mqtt_host);
    device_config_clear_backup(&cfg);
    TEST_ASSERT_FALSE(device_config_has_backup(&cfg));
    TEST_ASSERT_EQUAL_STRING("home", cfg.wifi_ssid);
    TEST_ASSERT_EQUAL_STRING("192.168.1.10", cfg.mqtt_host);
}

static void test_clear_backup_wipes_the_password(void) {
    device_config_set_backup(&cfg, "phone", "long-test-password", "host");
    device_config_clear_backup(&cfg);
    for (size_t i = 0; i < sizeof(cfg.backup_pass); i++) {
        TEST_ASSERT_EQUAL_INT8(0, cfg.backup_pass[i]);
    }
    TEST_ASSERT_EQUAL_STRING("", cfg.backup_ssid);
    TEST_ASSERT_EQUAL_STRING("", cfg.backup_host);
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
    RUN_TEST(test_backup_is_optional);
    RUN_TEST(test_backup_takes_an_ip_or_a_local_name);
    RUN_TEST(test_backup_limits_leave_it_unchanged);
    RUN_TEST(test_backup_does_not_touch_the_primary);
    RUN_TEST(test_clear_backup_wipes_the_password);
    return UNITY_END();
}
