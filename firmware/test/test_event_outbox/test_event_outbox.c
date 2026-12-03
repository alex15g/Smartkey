#include <stdio.h>
#include <string.h>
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

//etapa 9 pasul 7: 32 events, the oldest door or key event goes, the counter remembers every loss
static void test_overflow_keeps_the_newest_and_counts_the_lost(void) {
    TEST_ASSERT_EQUAL_INT(32, EVENT_OUTBOX_SIZE);
    for (int i = 0; i < EVENT_OUTBOX_SIZE + 10; i++) {
        push(i);
    }
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&outbox));
    TEST_ASSERT_EQUAL_UINT32(10, outbox.dropped);
    //the ten oldest are gone, the rest keep their order
    TEST_ASSERT_EQUAL_STRING("id-10", event_outbox_peek(&outbox)->message_id);
    char newest[16];
    snprintf(newest, sizeof(newest), "id-%d", EVENT_OUTBOX_SIZE + 9);
    TEST_ASSERT_EQUAL_STRING(newest, outbox.items[EVENT_OUTBOX_SIZE - 1].message_id);
    TEST_ASSERT_TRUE(event_outbox_valid(&outbox));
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

static device_event_t make_report(int number) {
    device_event_t event = make(number);
    event.type = DEVICE_EVENT_OFFLINE_CODE_USED;
    event.has_time = true;
    event.occurred_s = 1000 + number;
    snprintf(event.code_ref, sizeof(event.code_ref), "ref-%d", number);
    return event;
}

static bool push_report(int number) {
    device_event_t event = make_report(number);
    return event_outbox_push_report(&outbox, &event);
}

static void test_sequence_numbers_grow(void) {
    push(1);
    push_report(2);
    push(3);
    TEST_ASSERT_EQUAL_UINT32(0, outbox.items[0].seq);
    TEST_ASSERT_EQUAL_UINT32(1, outbox.items[1].seq);
    TEST_ASSERT_EQUAL_UINT32(2, outbox.items[2].seq);
    event_outbox_confirm(&outbox, "id-1");
    push(4);
    TEST_ASSERT_EQUAL_UINT32(3, outbox.items[2].seq);
}

static void test_full_outbox_never_drops_a_report(void) {
    TEST_ASSERT_TRUE(push_report(0));
    for (int i = 1; i < EVENT_OUTBOX_SIZE; i++) {
        push(i);
    }
    //a door event pushes out the oldest door event, not the report in front of it
    TEST_ASSERT_FALSE(push(EVENT_OUTBOX_SIZE));
    TEST_ASSERT_EQUAL_STRING("id-0", event_outbox_peek(&outbox)->message_id);
    TEST_ASSERT_EQUAL_STRING("id-2", outbox.items[1].message_id);
    TEST_ASSERT_TRUE(event_outbox_has_report(&outbox, "ref-0"));
    //a report makes room the same way
    TEST_ASSERT_TRUE(event_outbox_has_room_for_report(&outbox));
    TEST_ASSERT_TRUE(push_report(EVENT_OUTBOX_SIZE + 1));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&outbox));
    TEST_ASSERT_EQUAL_STRING("id-3", outbox.items[1].message_id);
    TEST_ASSERT_EQUAL_UINT32(2, outbox.dropped);
}

static void test_outbox_full_of_reports_refuses_a_report(void) {
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        TEST_ASSERT_TRUE(push_report(i));
    }
    TEST_ASSERT_FALSE(event_outbox_has_room_for_report(&outbox));
    TEST_ASSERT_FALSE(push_report(EVENT_OUTBOX_SIZE));
    //the refused report is the one numbered like the size of the outbox
    char refused[16];
    snprintf(refused, sizeof(refused), "ref-%d", EVENT_OUTBOX_SIZE);
    TEST_ASSERT_FALSE(event_outbox_has_report(&outbox, refused));
    //a door event is the one dropped, every report stays
    TEST_ASSERT_FALSE(push(99));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&outbox));
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        TEST_ASSERT_EQUAL(DEVICE_EVENT_OFFLINE_CODE_USED, outbox.items[i].type);
    }
    //once one report is confirmed there is room again
    TEST_ASSERT_TRUE(event_outbox_confirm(&outbox, "id-0"));
    TEST_ASSERT_TRUE(push_report(EVENT_OUTBOX_SIZE));
}

static void test_times_are_set_from_the_monotonic_clock(void) {
    device_event_t early = make(1);
    early.mono_ms = 2500;
    event_outbox_push(&outbox, &early);
    device_event_t timed = make(2);
    timed.has_time = true;
    timed.occurred_s = 1794477600;
    event_outbox_push(&outbox, &timed);
    //synced at mono 12500 ms: the first event happened 10 s earlier
    TEST_ASSERT_EQUAL_UINT(1, event_outbox_set_times(&outbox, 1794477610000LL, 12500));
    TEST_ASSERT_TRUE(outbox.items[0].has_time);
    TEST_ASSERT_EQUAL_INT64(1794477600, outbox.items[0].occurred_s);
    TEST_ASSERT_EQUAL_INT64(1794477600, outbox.items[1].occurred_s);
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_set_times(&outbox, 1794477620000LL, 22500));
    TEST_ASSERT_EQUAL_INT64(1794477600, outbox.items[0].occurred_s);
}

static void test_events_without_time_do_not_survive_a_reboot(void) {
    push(1);
    device_event_t timed = make(2);
    timed.has_time = true;
    event_outbox_push(&outbox, &timed);
    push_report(3);
    push(4);
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_drop_untimed(&outbox));
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_count(&outbox));
    TEST_ASSERT_EQUAL_STRING("id-2", outbox.items[0].message_id);
    TEST_ASSERT_EQUAL_STRING("id-3", outbox.items[1].message_id);
}

static void test_damaged_outbox_is_refused(void) {
    push_report(1);
    TEST_ASSERT_TRUE(event_outbox_valid(&outbox));
    event_outbox_t bad = outbox;
    bad.count = EVENT_OUTBOX_SIZE + 1;
    TEST_ASSERT_FALSE(event_outbox_valid(&bad));
    bad = outbox;
    bad.items[0].type = (device_event_type_t)99;
    TEST_ASSERT_FALSE(event_outbox_valid(&bad));
    bad = outbox;
    memset(bad.items[0].code_ref, 'x', sizeof(bad.items[0].code_ref));
    TEST_ASSERT_FALSE(event_outbox_valid(&bad));
    bad = outbox;
    bad.items[0].has_time = false;
    TEST_ASSERT_FALSE(event_outbox_valid(&bad));
    bad = outbox;
    bad.items[0].message_id[0] = '\0';
    TEST_ASSERT_FALSE(event_outbox_valid(&bad));
}

//stage 8: power events go through the same journal and keep the time they happened
static void test_power_events_are_kept_with_their_time(void) {
    static const device_event_type_t types[] = {DEVICE_EVENT_POWER_LOST, DEVICE_EVENT_POWER_RESTORED,
                                                DEVICE_EVENT_BATTERY_LOW};
    for (size_t i = 0; i < 3; i++) {
        device_event_t event = make((int)i + 1);
        event.type = types[i];
        //recorded before the clock was synced
        event.mono_ms = 1000 * (int64_t)(i + 1);
        TEST_ASSERT_TRUE(event_outbox_push(&outbox, &event));
    }
    TEST_ASSERT_TRUE(event_outbox_valid(&outbox));
    TEST_ASSERT_EQUAL_UINT(3, event_outbox_set_times(&outbox, 1794477600000LL, 10000));
    TEST_ASSERT_EQUAL_INT64(1794477591, outbox.items[0].occurred_s);
    TEST_ASSERT_EQUAL_INT64(1794477593, outbox.items[2].occurred_s);
    TEST_ASSERT_EQUAL(DEVICE_EVENT_POWER_LOST, event_outbox_peek(&outbox)->type);
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_drop_untimed(&outbox));
    TEST_ASSERT_TRUE(event_outbox_valid(&outbox));
    //a type after the last known one is still refused
    event_outbox_t bad = outbox;
    bad.items[1].type = (device_event_type_t)(DEVICE_EVENT_LAST + 1);
    TEST_ASSERT_FALSE(event_outbox_valid(&bad));
}

//a power event is not a code report, a full outbox may drop it like a door event
static void test_power_event_never_pushes_out_a_report(void) {
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        push_report(i);
    }
    device_event_t event = make(100);
    event.type = DEVICE_EVENT_POWER_LOST;
    TEST_ASSERT_FALSE(event_outbox_push(&outbox, &event));
    TEST_ASSERT_FALSE(event_outbox_has_type(&outbox, DEVICE_EVENT_POWER_LOST));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&outbox));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_power_events_are_kept_with_their_time);
    RUN_TEST(test_power_event_never_pushes_out_a_report);
    RUN_TEST(test_sequence_numbers_grow);
    RUN_TEST(test_full_outbox_never_drops_a_report);
    RUN_TEST(test_outbox_full_of_reports_refuses_a_report);
    RUN_TEST(test_times_are_set_from_the_monotonic_clock);
    RUN_TEST(test_events_without_time_do_not_survive_a_reboot);
    RUN_TEST(test_damaged_outbox_is_refused);
    RUN_TEST(test_starts_empty);
    RUN_TEST(test_keeps_the_order);
    RUN_TEST(test_peek_does_not_remove);
    RUN_TEST(test_only_the_oldest_can_be_confirmed);
    RUN_TEST(test_full_outbox_drops_the_oldest);
    RUN_TEST(test_ring_wraps_many_times);
    RUN_TEST(test_overflow_keeps_the_newest_and_counts_the_lost);
    return UNITY_END();
}
