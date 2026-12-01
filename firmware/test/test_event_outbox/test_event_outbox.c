#include <stdio.h>
#include <unity.h>

#include "event_outbox.h"

static event_outbox_t outbox;

void setUp(void) {
    event_outbox_init(&outbox);
}

void tearDown(void) {
}

static device_event_t make(int number) {
    device_event_t event = {.type = DEVICE_EVENT_DOOR_OPENED, .slot = 1, .mono_ms = number};
    snprintf(event.message_id, sizeof(event.message_id), "id-%d", number);
    return event;
}

static bool push(int number) {
    device_event_t event = make(number);
    return event_outbox_push(&outbox, &event);
}

static void test_starts_empty(void) {
    TEST_ASSERT_NULL(event_outbox_peek(&outbox));
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&outbox));
    TEST_ASSERT_FALSE(event_outbox_confirm(&outbox, "id-1"));
}

static void test_keeps_the_order(void) {
    push(1);
    push(2);
    push(3);
    for (int i = 1; i <= 3; i++) {
        char id[16];
        snprintf(id, sizeof(id), "id-%d", i);
        TEST_ASSERT_EQUAL_STRING(id, event_outbox_peek(&outbox)->message_id);
        TEST_ASSERT_TRUE(event_outbox_confirm(&outbox, id));
    }
    TEST_ASSERT_NULL(event_outbox_peek(&outbox));
}

static void test_peek_does_not_remove(void) {
    push(1);
    event_outbox_peek(&outbox);
    event_outbox_peek(&outbox);
    TEST_ASSERT_EQUAL_UINT(1, event_outbox_count(&outbox));
}

static void test_only_the_oldest_can_be_confirmed(void) {
    push(1);
    push(2);
    TEST_ASSERT_FALSE(event_outbox_confirm(&outbox, "id-2"));
    TEST_ASSERT_FALSE(event_outbox_confirm(&outbox, NULL));
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_count(&outbox));
}

static void test_full_outbox_drops_the_oldest(void) {
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        TEST_ASSERT_TRUE(push(i));
    }
    TEST_ASSERT_FALSE(push(EVENT_OUTBOX_SIZE));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&outbox));
    TEST_ASSERT_EQUAL_UINT32(1, outbox.dropped);
    TEST_ASSERT_EQUAL_STRING("id-1", event_outbox_peek(&outbox)->message_id);
    //the late confirmation of the dropped event must not remove another one
    TEST_ASSERT_FALSE(event_outbox_confirm(&outbox, "id-0"));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&outbox));
}

static void test_ring_wraps_many_times(void) {
    for (int i = 0; i < EVENT_OUTBOX_SIZE * 3 + 5; i++) {
        char id[16];
        snprintf(id, sizeof(id), "id-%d", i);
        TEST_ASSERT_TRUE(push(i));
        TEST_ASSERT_EQUAL_INT64(i, event_outbox_peek(&outbox)->mono_ms);
        TEST_ASSERT_TRUE(event_outbox_confirm(&outbox, id));
    }
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&outbox));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_starts_empty);
    RUN_TEST(test_keeps_the_order);
    RUN_TEST(test_peek_does_not_remove);
    RUN_TEST(test_only_the_oldest_can_be_confirmed);
    RUN_TEST(test_full_outbox_drops_the_oldest);
    RUN_TEST(test_ring_wraps_many_times);
    return UNITY_END();
}
