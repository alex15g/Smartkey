#include <stdio.h>
#include <unity.h>

#include "event_drain.h"

#define BURST 10

static event_outbox_t outbox;
static event_drain_t drain;
static bool unconfirmed;

void setUp(void) {
    event_outbox_init(&outbox);
    event_drain_reset(&drain);
    unconfirmed = false;
}

void tearDown(void) {
}

static void push(int number) {
    device_event_t event = {.type = DEVICE_EVENT_DOOR_OPENED, .slot = 1, .mono_ms = number};
    snprintf(event.message_id, sizeof(event.message_id), "id-%d", number);
    event_outbox_push(&outbox, &event);
}

static void push_burst(int count) {
    for (int i = 0; i < count; i++) {
        push(i);
    }
}

static const device_event_t *next(int64_t now_ms) {
    return event_drain_next(&drain, &outbox, now_ms, &unconfirmed);
}

//publishes the expected event with the given message id
static void publish(int number, int msg_id, int64_t now_ms) {
    char id[16];
    snprintf(id, sizeof(id), "id-%d", number);
    const device_event_t *event = next(now_ms);
    TEST_ASSERT_NOT_NULL(event);
    TEST_ASSERT_EQUAL_STRING(id, event->message_id);
    event_drain_sent(&drain, event, msg_id, now_ms);
}

static void test_nothing_to_send(void) {
    TEST_ASSERT_NULL(next(0));
    TEST_ASSERT_FALSE(unconfirmed);
}

static void test_burst_drains_in_order_as_acks_arrive(void) {
    push_burst(BURST);
    int64_t now = 1000;
    for (int i = 0; i < BURST; i++) {
        publish(i, 100 + i, now);
        TEST_ASSERT_FALSE(unconfirmed);
        now += 50;
        TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 100 + i));
    }
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&outbox));
    TEST_ASSERT_NULL(next(now));
    //the whole burst took only the time of its pubacks
    TEST_ASSERT_EQUAL_INT64(1000 + BURST * 50, now);
}

static void test_next_event_goes_in_the_same_millisecond_as_the_ack(void) {
    push_burst(2);
    publish(0, 7, 500);
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 7));
    publish(1, 8, 500);
}

static void test_event_added_after_an_ack_does_not_wait(void) {
    push(0);
    publish(0, 7, 500);
    event_drain_confirm(&drain, &outbox, 7);
    TEST_ASSERT_NULL(next(600));
    push(1);
    publish(1, 8, 700);
}

static void test_only_one_event_in_flight(void) {
    push_burst(2);
    publish(0, 7, 0);
    TEST_ASSERT_NULL(next(1));
    TEST_ASSERT_NULL(next(EVENT_PUBACK_TIMEOUT_MS - 1));
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_count(&outbox));
}

static void test_missing_ack_sends_the_same_event_again(void) {
    push_burst(2);
    publish(0, 7, 0);
    TEST_ASSERT_NULL(next(EVENT_PUBACK_TIMEOUT_MS - 1));
    publish(0, 9, EVENT_PUBACK_TIMEOUT_MS);
    TEST_ASSERT_TRUE(unconfirmed);
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_count(&outbox));
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 9));
    publish(1, 10, EVENT_PUBACK_TIMEOUT_MS + 50);
    TEST_ASSERT_FALSE(unconfirmed);
}

static void test_missing_acks_retry_only_once_per_timeout(void) {
    push(0);
    int sent = 0;
    for (int64_t now = 0; now < 4 * EVENT_PUBACK_TIMEOUT_MS; now += 100) {
        const device_event_t *event = next(now);
        if (event != NULL) {
            event_drain_sent(&drain, event, 100 + sent, now);
            sent++;
        }
    }
    TEST_ASSERT_EQUAL_INT(4, sent);
    TEST_ASSERT_EQUAL_UINT(1, event_outbox_count(&outbox));
}

static void test_late_ack_of_the_first_attempt_is_ignored(void) {
    push_burst(2);
    publish(0, 7, 0);
    publish(0, 9, EVENT_PUBACK_TIMEOUT_MS);
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_count(&outbox));
    TEST_ASSERT_NULL(next(EVENT_PUBACK_TIMEOUT_MS + 1));
}

static void test_acks_of_other_messages_are_ignored(void) {
    push_burst(2);
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, 55));
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, -1));
    publish(0, 7, 0);
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, 55));
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_count(&outbox));
    TEST_ASSERT_NULL(next(100));
}

static void test_duplicate_ack_confirms_nothing_more(void) {
    push_burst(3);
    publish(0, 7, 0);
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_EQUAL_UINT(2, event_outbox_count(&outbox));
}

static void test_failed_publish_is_tried_again_soon(void) {
    push(0);
    publish(0, -1, 0);
    TEST_ASSERT_NULL(next(EVENT_RETRY_MS - 1));
    publish(0, 7, EVENT_RETRY_MS);
    TEST_ASSERT_FALSE(unconfirmed);
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&outbox));
}

static void test_new_connection_sends_the_unconfirmed_event_first(void) {
    push_burst(2);
    publish(0, 7, 0);
    event_drain_reset(&drain);
    publish(0, 9, 10);
    //a puback of the old connection must not confirm the new attempt
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 9));
    publish(1, 10, 20);
}

static void test_full_outbox_drains_everything_in_order(void) {
    push_burst(EVENT_OUTBOX_SIZE);
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        publish(i, 100 + i, i);
        TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 100 + i));
    }
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&outbox));
    TEST_ASSERT_EQUAL_UINT32(0, outbox.dropped);
}

static void test_overflow_of_the_event_in_flight_keeps_the_rest(void) {
    push_burst(EVENT_OUTBOX_SIZE);
    publish(0, 7, 0);
    //the newest event pushes out the one in flight
    push(EVENT_OUTBOX_SIZE);
    TEST_ASSERT_EQUAL_UINT32(1, outbox.dropped);
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&outbox));
    for (int i = 1; i <= EVENT_OUTBOX_SIZE; i++) {
        publish(i, 100 + i, 50);
        TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 100 + i));
    }
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&outbox));
}

//etapa 9 pasul 7: the count of lost events goes with the first event sent and is forgotten after its puback
static void overflow_by(int lost) {
    push_burst(EVENT_OUTBOX_SIZE + lost);
    TEST_ASSERT_EQUAL_UINT32((uint32_t)lost, outbox.dropped);
}

static void test_lost_events_are_reported_with_the_first_event(void) {
    overflow_by(3);
    publish(3, 7, 0);
    TEST_ASSERT_EQUAL_UINT32(3, event_drain_dropped_to_report(&drain));
    //still counted until the broker confirmed the message that carries it
    TEST_ASSERT_EQUAL_UINT32(3, outbox.dropped);
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_EQUAL_UINT32(0, outbox.dropped);
    publish(4, 8, 10);
    TEST_ASSERT_EQUAL_UINT32(0, event_drain_dropped_to_report(&drain));
}

static void test_lost_count_is_sent_again_without_a_puback(void) {
    overflow_by(2);
    publish(2, 7, 0);
    //no puback, the same event goes again with the same count
    publish(2, 8, EVENT_PUBACK_TIMEOUT_MS);
    TEST_ASSERT_TRUE(unconfirmed);
    TEST_ASSERT_EQUAL_UINT32(2, event_drain_dropped_to_report(&drain));
    //the late puback of the first attempt forgets nothing
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_EQUAL_UINT32(2, outbox.dropped);
    //a new connection sends it again too
    event_drain_reset(&drain);
    publish(2, 9, EVENT_PUBACK_TIMEOUT_MS + 1);
    TEST_ASSERT_EQUAL_UINT32(2, event_drain_dropped_to_report(&drain));
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 9));
    TEST_ASSERT_EQUAL_UINT32(0, outbox.dropped);
}

static void test_failed_publish_forgets_nothing(void) {
    overflow_by(1);
    publish(1, -1, 0);
    TEST_ASSERT_FALSE(event_drain_confirm(&drain, &outbox, -1));
    TEST_ASSERT_EQUAL_UINT32(1, outbox.dropped);
}

static void test_losses_during_the_flight_stay_counted(void) {
    overflow_by(2);
    publish(2, 7, 0);
    push(1000);
    TEST_ASSERT_EQUAL_UINT32(3, outbox.dropped);
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 7));
    //only the two that were reported are forgotten; the event in flight was the one pushed out
    TEST_ASSERT_EQUAL_UINT32(1, outbox.dropped);
    publish(3, 8, 10);
    TEST_ASSERT_EQUAL_UINT32(1, event_drain_dropped_to_report(&drain));
}

static void test_code_report_never_carries_the_count(void) {
    device_event_t report = {.type = DEVICE_EVENT_OFFLINE_CODE_USED, .slot = 1, .has_time = true};
    snprintf(report.message_id, sizeof(report.message_id), "report");
    snprintf(report.code_ref, sizeof(report.code_ref), "code-a");
    event_outbox_push_report(&outbox, &report);
    push(1);
    outbox.dropped = 4;
    const device_event_t *event = next(0);
    TEST_ASSERT_EQUAL(DEVICE_EVENT_OFFLINE_CODE_USED, event->type);
    TEST_ASSERT_EQUAL_UINT32(0, event_drain_dropped_to_report(&drain));
    event_drain_sent(&drain, event, 7, 0);
    TEST_ASSERT_TRUE(event_drain_confirm(&drain, &outbox, 7));
    TEST_ASSERT_EQUAL_UINT32(4, outbox.dropped);
    //the door event after it carries the count
    publish(1, 8, 10);
    TEST_ASSERT_EQUAL_UINT32(4, event_drain_dropped_to_report(&drain));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_lost_events_are_reported_with_the_first_event);
    RUN_TEST(test_lost_count_is_sent_again_without_a_puback);
    RUN_TEST(test_failed_publish_forgets_nothing);
    RUN_TEST(test_losses_during_the_flight_stay_counted);
    RUN_TEST(test_code_report_never_carries_the_count);
    RUN_TEST(test_nothing_to_send);
    RUN_TEST(test_burst_drains_in_order_as_acks_arrive);
    RUN_TEST(test_next_event_goes_in_the_same_millisecond_as_the_ack);
    RUN_TEST(test_event_added_after_an_ack_does_not_wait);
    RUN_TEST(test_only_one_event_in_flight);
    RUN_TEST(test_missing_ack_sends_the_same_event_again);
    RUN_TEST(test_missing_acks_retry_only_once_per_timeout);
    RUN_TEST(test_late_ack_of_the_first_attempt_is_ignored);
    RUN_TEST(test_acks_of_other_messages_are_ignored);
    RUN_TEST(test_duplicate_ack_confirms_nothing_more);
    RUN_TEST(test_failed_publish_is_tried_again_soon);
    RUN_TEST(test_new_connection_sends_the_unconfirmed_event_first);
    RUN_TEST(test_full_outbox_drains_everything_in_order);
    RUN_TEST(test_overflow_of_the_event_in_flight_keeps_the_rest);
    return UNITY_END();
}