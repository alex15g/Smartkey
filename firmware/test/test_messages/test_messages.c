#include <stdio.h>
#include <string.h>
#include <unity.h>

#include "messages.h"
#include "topics.h"

#define ID "11111111-2222-4333-8444-555555555555"
#define CMD "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
#define AT 1794477600

static char out[MESSAGE_MAX];

void setUp(void) {
    memset(out, 0, sizeof(out));
}

void tearDown(void) {
}

static void expect(size_t len, const char *expected) {
    TEST_ASSERT_EQUAL_STRING(expected, out);
    TEST_ASSERT_EQUAL_UINT(strlen(expected), len);
}

static void test_topics(void) {
    char topic[TOPIC_MAX];
    TEST_ASSERT_TRUE(topic_build(topic, sizeof(topic), "box-1", CHANNEL_SCAN));
    TEST_ASSERT_EQUAL_STRING("smartkey/devices/box-1/scan", topic);
    TEST_ASSERT_TRUE(topic_build(topic, sizeof(topic), "box-1", CHANNEL_COMMANDS));
    TEST_ASSERT_EQUAL_STRING("smartkey/devices/box-1/commands", topic);
    TEST_ASSERT_TRUE(topic_build(topic, sizeof(topic), "box-1", CHANNEL_ACKS));
    TEST_ASSERT_EQUAL_STRING("smartkey/devices/box-1/acks", topic);
    TEST_ASSERT_TRUE(topic_build(topic, sizeof(topic), "box-1", CHANNEL_EVENTS));
    TEST_ASSERT_EQUAL_STRING("smartkey/devices/box-1/events", topic);
    TEST_ASSERT_TRUE(topic_build(topic, sizeof(topic), "box-1", CHANNEL_STATUS));
    TEST_ASSERT_EQUAL_STRING("smartkey/devices/box-1/status", topic);
}

static void test_topic_limits(void) {
    char topic[TOPIC_MAX];
    char id[CONFIG_DEVICE_ID_MAX + 1];
    memset(id, 'a', CONFIG_DEVICE_ID_MAX);
    id[CONFIG_DEVICE_ID_MAX] = '\0';
    TEST_ASSERT_TRUE(topic_build(topic, sizeof(topic), id, CHANNEL_COMMANDS));
    TEST_ASSERT_FALSE(topic_build(topic, 10, "box-1", CHANNEL_SCAN));
    TEST_ASSERT_FALSE(topic_build(topic, sizeof(topic), "", CHANNEL_SCAN));
    TEST_ASSERT_FALSE(topic_build(topic, sizeof(topic), "box-1", CHANNEL_COUNT));
}

static void test_uri(void) {
    char uri[MQTT_URI_MAX];
    TEST_ASSERT_TRUE(mqtt_uri_build(uri, sizeof(uri), false, "192.168.1.10", 1883));
    TEST_ASSERT_EQUAL_STRING("mqtt://192.168.1.10:1883", uri);
    TEST_ASSERT_TRUE(mqtt_uri_build(uri, sizeof(uri), true, "broker.example.org", 8883));
    TEST_ASSERT_EQUAL_STRING("mqtts://broker.example.org:8883", uri);
    TEST_ASSERT_FALSE(mqtt_uri_build(uri, sizeof(uri), false, "", 1883));
    TEST_ASSERT_FALSE(mqtt_uri_build(uri, sizeof(uri), false, "host", 0));
    TEST_ASSERT_FALSE(mqtt_uri_build(uri, 8, false, "host", 1883));
}

static void test_scan(void) {
    expect(message_build_scan(out, sizeof(out), ID, 1, "123456", AT),
           "{\"messageId\":\"" ID "\",\"slot\":1,\"code\":\"123456\",\"scannedAt\":\"2026-11-12T10:00:00Z\"}");
}

static void test_scan_refuses_bad_input(void) {
    TEST_ASSERT_EQUAL_UINT(0, message_build_scan(out, sizeof(out), ID, 0, "123456", AT));
    TEST_ASSERT_EQUAL_UINT(0, message_build_scan(out, sizeof(out), ID, 1, "12\"456", AT));
    TEST_ASSERT_EQUAL_UINT(0, message_build_scan(out, sizeof(out), ID, 1, "", AT));
    TEST_ASSERT_EQUAL_UINT(0, message_build_scan(out, sizeof(out), ID, 1, "123456", -1));
}

static void test_scan_that_does_not_fit_leaves_no_code(void) {
    TEST_ASSERT_EQUAL_UINT(0, message_build_scan(out, 80, ID, 1, "123456", AT));
    for (size_t i = 0; i < 80; i++) {
        TEST_ASSERT_EQUAL_INT8(0, out[i]);
    }
}

static void test_card_scan(void) {
    expect(message_build_card_scan(out, sizeof(out), ID, 1, "01020304", AT),
           "{\"messageId\":\"" ID "\",\"type\":\"RFID\",\"slot\":1,\"uid\":\"01020304\","
           "\"scannedAt\":\"2026-11-12T10:00:00Z\"}");
}

static void test_card_scan_sizes(void) {
    TEST_ASSERT_TRUE(message_build_card_scan(out, sizeof(out), ID, 1, "01020304050607", AT) > 0);
    TEST_ASSERT_TRUE(message_build_card_scan(out, sizeof(out), ID, INT32_MAX, "0102030405060708090A", AT) > 0);
}

static void test_card_scan_refuses_bad_input(void) {
    static const char *bad[] = {"", "010203", "010203040", "0102030G", "01:02:03:04", "0102030405060708090A0B"};
    for (size_t i = 0; i < sizeof(bad) / sizeof(bad[0]); i++) {
        TEST_ASSERT_EQUAL_UINT(0, message_build_card_scan(out, sizeof(out), ID, 1, bad[i], AT));
    }
    TEST_ASSERT_EQUAL_UINT(0, message_build_card_scan(out, sizeof(out), ID, 1, NULL, AT));
    TEST_ASSERT_EQUAL_UINT(0, message_build_card_scan(out, sizeof(out), ID, 0, "01020304", AT));
    TEST_ASSERT_EQUAL_UINT(0, message_build_card_scan(out, sizeof(out), ID, 1, "01020304", -1));
}

static void test_card_scan_that_does_not_fit_leaves_no_uid(void) {
    TEST_ASSERT_EQUAL_UINT(0, message_build_card_scan(out, 100, ID, 1, "01020304", AT));
    for (size_t i = 0; i < 100; i++) {
        TEST_ASSERT_EQUAL_INT8(0, out[i]);
    }
}

static void test_ack_ok(void) {
    expect(message_build_ack(out, sizeof(out), ID, CMD, NULL, true, AT),
           "{\"messageId\":\"" ID "\",\"commandId\":\"" CMD
           "\",\"status\":\"OK\",\"reason\":null,\"at\":\"2026-11-12T10:00:00Z\"}");
}

static void test_ack_rejected(void) {
    expect(message_build_ack(out, sizeof(out), ID, CMD, "expired", true, AT),
           "{\"messageId\":\"" ID "\",\"commandId\":\"" CMD
           "\",\"status\":\"REJECTED\",\"reason\":\"expired\",\"at\":\"2026-11-12T10:00:00Z\"}");
}

static void test_ack_without_clock_has_no_time(void) {
    expect(message_build_ack(out, sizeof(out), ID, CMD, "no_clock", false, 0),
           "{\"messageId\":\"" ID "\",\"commandId\":\"" CMD "\",\"status\":\"REJECTED\",\"reason\":\"no_clock\"}");
}

static void test_ack_refuses_unsafe_text(void) {
    TEST_ASSERT_EQUAL_UINT(0, message_build_ack(out, sizeof(out), ID, "a\"b", NULL, true, AT));
    TEST_ASSERT_EQUAL_UINT(0, message_build_ack(out, sizeof(out), ID, "", NULL, true, AT));
    TEST_ASSERT_EQUAL_UINT(0, message_build_ack(out, sizeof(out), ID, CMD, "a\nb", true, AT));
}

static void test_slot_events(void) {
    static const struct {
        device_event_type_t type;
        const char *name;
    } cases[] = {
        {DEVICE_EVENT_DOOR_OPENED, "DOOR_OPENED"},
        {DEVICE_EVENT_DOOR_CLOSED, "DOOR_CLOSED"},
        {DEVICE_EVENT_KEY_REMOVED, "KEY_REMOVED"},
        {DEVICE_EVENT_KEY_RETURNED, "KEY_RETURNED"},
    };
    for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
        char expected[MESSAGE_MAX];
        snprintf(expected, sizeof(expected),
                 "{\"messageId\":\"" ID "\",\"type\":\"%s\",\"slot\":1,"
                 "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"detail\":null,\"late\":false}", cases[i].name);
        device_event_t event = {.type = cases[i].type, .slot = 1, .message_id = ID};
        expect(message_build_event(out, sizeof(out), &event, AT), expected);
    }
}

//stage 7b: the optional previousMode and late fields were added to the contract
static void test_mode_events_have_no_slot(void) {
    device_event_t event = {.type = DEVICE_EVENT_MODE_ONLINE, .slot = 1, .message_id = ID};
    expect(message_build_event(out, sizeof(out), &event, AT),
           "{\"messageId\":\"" ID "\",\"type\":\"MODE_CHANGED\","
           "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"detail\":\"ONLINE\",\"previousMode\":\"DEGRADED\","
           "\"late\":false}");
    event.type = DEVICE_EVENT_MODE_DEGRADED;
    event.late = true;
    expect(message_build_event(out, sizeof(out), &event, AT),
           "{\"messageId\":\"" ID "\",\"type\":\"MODE_CHANGED\","
           "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"detail\":\"DEGRADED\",\"previousMode\":\"ONLINE\","
           "\"late\":true}");
}

//stage 8: power events belong to the whole box, no slot and no voltage, the contract is unchanged
static void test_power_events_have_no_slot(void) {
    static const struct {
        device_event_type_t type;
        const char *name;
    } cases[] = {
        {DEVICE_EVENT_POWER_LOST, "POWER_LOST"},
        {DEVICE_EVENT_POWER_RESTORED, "POWER_RESTORED"},
        {DEVICE_EVENT_BATTERY_LOW, "BATTERY_LOW"},
    };
    for (size_t i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
        char expected[MESSAGE_MAX];
        snprintf(expected, sizeof(expected),
                 "{\"messageId\":\"" ID "\",\"type\":\"%s\","
                 "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"detail\":null,\"late\":true}", cases[i].name);
        //the slot of the box is ignored, also an invalid one
        device_event_t event = {.type = cases[i].type, .slot = 0, .message_id = ID, .late = true};
        expect(message_build_event(out, sizeof(out), &event, AT), expected);
    }
    device_event_t event = {.type = DEVICE_EVENT_POWER_LOST, .message_id = ID};
    TEST_ASSERT_TRUE(strstr(out, "slot") == NULL);
    event.message_id[0] = '\0';
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
    event = (device_event_t){.type = (device_event_type_t)(DEVICE_EVENT_LAST + 1), .slot = 1, .message_id = ID};
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
}

static void test_late_slot_event(void) {
    device_event_t event = {.type = DEVICE_EVENT_KEY_REMOVED, .slot = 2, .message_id = ID, .late = true};
    expect(message_build_event(out, sizeof(out), &event, AT),
           "{\"messageId\":\"" ID "\",\"type\":\"KEY_REMOVED\",\"slot\":2,"
           "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"detail\":null,\"late\":true}");
}

static void test_offline_code_used(void) {
    device_event_t event = {.type = DEVICE_EVENT_OFFLINE_CODE_USED, .slot = 1, .message_id = ID,
                            .code_ref = CMD, .sync_version = 7, .late = true};
    expect(message_build_event(out, sizeof(out), &event, AT),
           "{\"messageId\":\"" ID "\",\"type\":\"OFFLINE_CODE_USED\",\"slot\":1,"
           "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"codeRef\":\"" CMD "\",\"outcome\":\"GRANTED\","
           "\"syncVersion\":7,\"late\":true}");
}

static void test_offline_code_used_refuses_bad_input(void) {
    device_event_t event = {.type = DEVICE_EVENT_OFFLINE_CODE_USED, .slot = 1, .message_id = ID, .sync_version = 7};
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
    strcpy(event.code_ref, "a\"b");
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
    strcpy(event.code_ref, CMD);
    event.sync_version = -1;
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
    event.sync_version = 7;
    event.slot = 0;
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
}

static void test_event_refuses_bad_input(void) {
    device_event_t event = {.type = DEVICE_EVENT_DOOR_OPENED, .slot = 0, .message_id = ID};
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
    event.slot = 1;
    event.message_id[0] = '\0';
    TEST_ASSERT_EQUAL_UINT(0, message_build_event(out, sizeof(out), &event, AT));
}

static void test_heartbeat_has_no_slots(void) {
    status_message_t status = {.online_mode = true, .has_time = true, .at_s = AT};
    expect(message_build_status(out, sizeof(out), "0.2.0", &status),
           "{\"online\":true,\"firmware\":\"0.2.0\",\"mode\":\"ONLINE\",\"at\":\"2026-11-12T10:00:00Z\"}");
}

static void test_status_with_snapshot(void) {
    status_message_t status = {.online_mode = true, .has_time = true, .at_s = AT, .has_snapshot = true,
                               .slot = 1, .door_open = false, .key_present = true};
    expect(message_build_status(out, sizeof(out), "0.2.0", &status),
           "{\"online\":true,\"firmware\":\"0.2.0\",\"mode\":\"ONLINE\",\"at\":\"2026-11-12T10:00:00Z\","
           "\"slots\":[{\"slot\":1,\"doorOpen\":false,\"keyPresent\":true}]}");
}

static void test_status_without_clock(void) {
    status_message_t status = {0};
    expect(message_build_status(out, sizeof(out), "0.2.0", &status),
           "{\"online\":true,\"firmware\":\"0.2.0\",\"mode\":\"DEGRADED\"}");
    //a snapshot needs a time
    status.has_snapshot = true;
    status.slot = 1;
    TEST_ASSERT_EQUAL_UINT(0, message_build_status(out, sizeof(out), "0.2.0", &status));
}

static void test_the_largest_messages_fit(void) {
    device_event_t event = {.type = DEVICE_EVENT_KEY_RETURNED, .slot = INT32_MAX, .message_id = ID};
    TEST_ASSERT_TRUE(message_build_event(out, sizeof(out), &event, AT) > 0);
    //longest code id, largest json integer as version
    device_event_t report = {.type = DEVICE_EVENT_OFFLINE_CODE_USED, .slot = INT32_MAX, .message_id = ID,
                             .sync_version = 9007199254740991LL, .late = true};
    memset(report.code_ref, 'a', OFFLINE_REF_MAX);
    TEST_ASSERT_TRUE(message_build_event(out, sizeof(out), &report, AT) > 0);
    status_message_t status = {.has_time = true, .at_s = AT, .has_snapshot = true, .slot = INT32_MAX};
    TEST_ASSERT_TRUE(message_build_status(out, sizeof(out), "10.20.30", &status) > 0);
    char command[41];
    memset(command, 'a', 40);
    command[40] = '\0';
    TEST_ASSERT_TRUE(message_build_ack(out, sizeof(out), ID, command, "unsupported", true, AT) > 0);
}

//etapa 9 pasul 7: optional count of the events lost while the journal was full
static void test_event_with_lost_events(void) {
    device_event_t event = {.type = DEVICE_EVENT_KEY_REMOVED, .slot = 2, .message_id = ID, .late = true};
    expect(message_build_event_dropped(out, sizeof(out), &event, AT, 5),
           "{\"messageId\":\"" ID "\",\"type\":\"KEY_REMOVED\",\"slot\":2,"
           "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"detail\":null,\"late\":true,\"droppedEvents\":5}");
    //without a loss the message is exactly the one of before
    expect(message_build_event_dropped(out, sizeof(out), &event, AT, 0),
           "{\"messageId\":\"" ID "\",\"type\":\"KEY_REMOVED\",\"slot\":2,"
           "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"detail\":null,\"late\":true}");
}

static void test_longest_carrier_with_the_largest_count_fits(void) {
    device_event_t mode = {.type = DEVICE_EVENT_MODE_DEGRADED, .message_id = ID, .late = true};
    TEST_ASSERT_TRUE(message_build_event_dropped(out, sizeof(out), &mode, AT, UINT32_MAX) > 0);
    device_event_t key = {.type = DEVICE_EVENT_KEY_RETURNED, .slot = INT32_MAX, .message_id = ID, .late = true};
    TEST_ASSERT_TRUE(message_build_event_dropped(out, sizeof(out), &key, AT, UINT32_MAX) > 0);
    TEST_ASSERT_NOT_NULL(strstr(out, ",\"droppedEvents\":4294967295}"));
}

static void test_count_that_does_not_fit_leaves_nothing(void) {
    device_event_t event = {.type = DEVICE_EVENT_KEY_REMOVED, .slot = 2, .message_id = ID};
    char small[MESSAGE_MAX];
    size_t plain = message_build_event(small, sizeof(small), &event, AT);
    TEST_ASSERT_TRUE(plain > 0);
    TEST_ASSERT_EQUAL_UINT(0, message_build_event_dropped(small, plain + 5, &event, AT, 5));
    TEST_ASSERT_EQUAL_UINT8(0, small[0]);
}

static void test_last_will(void) {
    TEST_ASSERT_EQUAL_STRING("{\"online\":false}", LAST_WILL_PAYLOAD);
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_event_with_lost_events);
    RUN_TEST(test_longest_carrier_with_the_largest_count_fits);
    RUN_TEST(test_count_that_does_not_fit_leaves_nothing);
    RUN_TEST(test_topics);
    RUN_TEST(test_topic_limits);
    RUN_TEST(test_uri);
    RUN_TEST(test_scan);
    RUN_TEST(test_scan_refuses_bad_input);
    RUN_TEST(test_scan_that_does_not_fit_leaves_no_code);
    RUN_TEST(test_card_scan);
    RUN_TEST(test_card_scan_sizes);
    RUN_TEST(test_card_scan_refuses_bad_input);
    RUN_TEST(test_card_scan_that_does_not_fit_leaves_no_uid);
    RUN_TEST(test_ack_ok);
    RUN_TEST(test_ack_rejected);
    RUN_TEST(test_ack_without_clock_has_no_time);
    RUN_TEST(test_ack_refuses_unsafe_text);
    RUN_TEST(test_slot_events);
    RUN_TEST(test_mode_events_have_no_slot);
    RUN_TEST(test_event_refuses_bad_input);
    RUN_TEST(test_late_slot_event);
    RUN_TEST(test_power_events_have_no_slot);
    RUN_TEST(test_offline_code_used);
    RUN_TEST(test_offline_code_used_refuses_bad_input);
    RUN_TEST(test_heartbeat_has_no_slots);
    RUN_TEST(test_status_with_snapshot);
    RUN_TEST(test_status_without_clock);
    RUN_TEST(test_the_largest_messages_fit);
    RUN_TEST(test_last_will);
    return UNITY_END();
}
