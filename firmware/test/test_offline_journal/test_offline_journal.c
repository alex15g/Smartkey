#include <stdio.h>
#include <string.h>
#include <unity.h>

#include "event_drain.h"
#include "offline_journal.h"

#define SLOT 1
#define T0 1794477600

static offline_journal_t journal;
static offline_journal_t scratch;
static offline_list_t list;
static int saves;
static bool save_ok;
static offline_journal_t last_saved;

void setUp(void) {
    offline_journal_init(&journal);
    offline_list_init(&list);
    saves = 0;
    save_ok = true;
}

void tearDown(void) {
}

//stands for the nvs write, the saved bytes are what a reboot reads back
static bool fake_save(const offline_journal_t *data) {
    saves++;
    if (save_ok) {
        last_saved = *data;
    }
    return save_ok;
}

static void add_code(offline_list_t *target, const char *ref) {
    offline_code_t *code = &target->codes[target->count++];
    memset(code, 0, sizeof(*code));
    snprintf(code->code_ref, sizeof(code->code_ref), "%s", ref);
    code->slot = SLOT;
    code->iterations = 1;
    code->salt_len = 1;
    code->valid_from_s = T0 - 3600;
    code->valid_until_s = T0 + 3600;
}

static device_event_t report_for(const char *ref, int64_t at_s) {
    device_event_t report = {.type = DEVICE_EVENT_OFFLINE_CODE_USED, .slot = SLOT, .has_time = true,
                             .occurred_s = at_s, .late = true, .sync_version = list.version};
    snprintf(report.message_id, sizeof(report.message_id), "msg-%s", ref);
    snprintf(report.code_ref, sizeof(report.code_ref), "%s", ref);
    return report;
}

static bool grant(const char *ref, int64_t at_s) {
    device_event_t report = report_for(ref, at_s);
    return offline_journal_grant(&journal, &scratch, &list, offline_list_find(&list, ref), &report, fake_save);
}

static device_event_t door(device_event_type_t type, const char *id, int64_t at_s) {
    device_event_t event = {.type = type, .slot = SLOT, .has_time = true, .occurred_s = at_s, .late = true};
    snprintf(event.message_id, sizeof(event.message_id), "%s", id);
    return event;
}

static void test_grant_saves_report_and_mark_in_one_write(void) {
    list.version = 7;
    add_code(&list, "code-a");
    TEST_ASSERT_TRUE(grant("code-a", T0));
    TEST_ASSERT_EQUAL_INT(1, saves);
    //the single write held both
    TEST_ASSERT_TRUE(offline_journal_is_used(&last_saved, "code-a"));
    TEST_ASSERT_EQUAL_UINT32(1, last_saved.used.count);
    TEST_ASSERT_EQUAL_UINT(1, event_outbox_count(&last_saved.outbox));
    const device_event_t *saved = event_outbox_peek(&last_saved.outbox);
    TEST_ASSERT_EQUAL(DEVICE_EVENT_OFFLINE_CODE_USED, saved->type);
    TEST_ASSERT_EQUAL_STRING("code-a", saved->code_ref);
    TEST_ASSERT_EQUAL_INT64(7, saved->sync_version);
    TEST_ASSERT_EQUAL_INT64(T0, saved->occurred_s);
    TEST_ASSERT_TRUE(saved->late);
    TEST_ASSERT_TRUE(list.codes[0].consumed);
    TEST_ASSERT_FALSE(offline_code_usable(&list.codes[0], SLOT, T0));
}

static void test_write_failure_keeps_the_box_locked(void) {
    add_code(&list, "code-a");
    offline_journal_t before = journal;
    save_ok = false;
    TEST_ASSERT_FALSE(grant("code-a", T0));
    TEST_ASSERT_EQUAL_INT(1, saves);
    //nothing changed in ram, so nothing claims the box opened
    TEST_ASSERT_EQUAL_MEMORY(&before, &journal, sizeof(journal));
    TEST_ASSERT_FALSE(list.codes[0].consumed);
    TEST_ASSERT_FALSE(offline_journal_is_used(&journal, "code-a"));
    //once the flash works again the same code can open
    save_ok = true;
    TEST_ASSERT_TRUE(grant("code-a", T0));
}

static void test_a_code_opens_only_once(void) {
    add_code(&list, "code-a");
    TEST_ASSERT_TRUE(grant("code-a", T0));
    TEST_ASSERT_FALSE(grant("code-a", T0 + 1));
    TEST_ASSERT_EQUAL_INT(1, saves);
    TEST_ASSERT_EQUAL_UINT(1, event_outbox_count(&journal.outbox));
}

static void test_grant_refuses_a_report_for_another_code(void) {
    add_code(&list, "code-a");
    add_code(&list, "code-b");
    device_event_t report = report_for("code-b", T0);
    TEST_ASSERT_FALSE(offline_journal_grant(&journal, &scratch, &list, 0, &report, fake_save));
    report = report_for("code-a", T0);
    report.has_time = false;
    TEST_ASSERT_FALSE(offline_journal_grant(&journal, &scratch, &list, 0, &report, fake_save));
    TEST_ASSERT_FALSE(offline_journal_grant(&journal, &scratch, &list, -1, &report, fake_save));
    TEST_ASSERT_FALSE(offline_journal_grant(&journal, &scratch, &list, 5, &report, fake_save));
    TEST_ASSERT_EQUAL_INT(0, saves);
}

static void test_used_mark_survives_a_reboot(void) {
    list.version = 3;
    add_code(&list, "code-a");
    add_code(&list, "code-b");
    offline_list_t stored = list;
    TEST_ASSERT_TRUE(grant("code-a", T0));
    //reboot: the journal comes back from its bytes, the list from its own blob without the mark
    offline_journal_t reloaded;
    memcpy(&reloaded, &last_saved, sizeof(reloaded));
    TEST_ASSERT_TRUE(offline_journal_valid(&reloaded));
    TEST_ASSERT_FALSE(stored.codes[0].consumed);
    offline_journal_mark_list(&reloaded, &stored);
    TEST_ASSERT_TRUE(stored.codes[0].consumed);
    TEST_ASSERT_FALSE(stored.codes[1].consumed);
    //the report was confirmed by the broker before the reboot: the mark alone still holds
    TEST_ASSERT_TRUE(event_outbox_confirm(&reloaded.outbox, "msg-code-a"));
    offline_list_t again = list;
    again.codes[0].consumed = false;
    offline_journal_mark_list(&reloaded, &again);
    TEST_ASSERT_TRUE(again.codes[0].consumed);
}

//the same flow as a SYNC_CODES in the firmware: prepare, save, replace, prune, mark
static void store_list(offline_list_t *incoming) {
    if (offline_list_prepare(&list, incoming)) {
        list = *incoming;
    }
    offline_journal_prune(&journal, &list);
    offline_journal_mark_list(&journal, &list);
}

static void test_resent_list_does_not_clear_the_mark(void) {
    list.version = 3;
    add_code(&list, "code-a");
    TEST_ASSERT_TRUE(grant("code-a", T0));
    //the backend resends before it got the report: same code, newer version, no mark in it
    offline_list_t resent;
    offline_list_init(&resent);
    resent.version = 4;
    add_code(&resent, "code-a");
    add_code(&resent, "code-b");
    store_list(&resent);
    TEST_ASSERT_EQUAL_INT64(4, list.version);
    TEST_ASSERT_TRUE(list.codes[0].consumed);
    TEST_ASSERT_FALSE(list.codes[1].consumed);
    //also after the report was confirmed, as long as the list still has the code
    TEST_ASSERT_TRUE(event_outbox_confirm(&journal.outbox, "msg-code-a"));
    offline_list_t again;
    offline_list_init(&again);
    again.version = 5;
    add_code(&again, "code-a");
    store_list(&again);
    TEST_ASSERT_TRUE(list.codes[0].consumed);
    TEST_ASSERT_TRUE(offline_journal_is_used(&journal, "code-a"));
    //an equal version changes nothing
    offline_list_t same = again;
    same.codes[0].consumed = false;
    store_list(&same);
    TEST_ASSERT_TRUE(list.codes[0].consumed);
}

static void test_mark_is_forgotten_only_after_the_report_and_a_list_without_the_code(void) {
    list.version = 3;
    add_code(&list, "code-a");
    TEST_ASSERT_TRUE(grant("code-a", T0));
    //revoked on the server: the list drops it while the report still waits
    offline_list_t dropped;
    offline_list_init(&dropped);
    dropped.version = 4;
    store_list(&dropped);
    TEST_ASSERT_TRUE(offline_journal_is_used(&journal, "code-a"));
    //even if a later list had it again it stays refused
    offline_list_t back;
    offline_list_init(&back);
    back.version = 5;
    add_code(&back, "code-a");
    store_list(&back);
    TEST_ASSERT_TRUE(list.codes[0].consumed);
    //report delivered, then the backend sends the list without the code: the mark goes
    TEST_ASSERT_TRUE(event_outbox_confirm(&journal.outbox, "msg-code-a"));
    offline_list_t after;
    offline_list_init(&after);
    after.version = 6;
    add_code(&after, "code-b");
    TEST_ASSERT_TRUE(offline_list_prepare(&list, &after));
    list = after;
    TEST_ASSERT_TRUE(offline_journal_prune(&journal, &list));
    TEST_ASSERT_FALSE(offline_journal_is_used(&journal, "code-a"));
    TEST_ASSERT_EQUAL_UINT32(0, journal.used.count);
}

static void test_full_used_marks_refuse_offline_codes(void) {
    for (int i = 0; i < OFFLINE_CODES_MAX; i++) {
        char ref[16];
        snprintf(ref, sizeof(ref), "code-%d", i);
        add_code(&list, ref);
        TEST_ASSERT_TRUE(offline_journal_has_room(&journal));
        TEST_ASSERT_TRUE(grant(ref, T0 + i));
    }
    TEST_ASSERT_FALSE(offline_journal_has_room(&journal));
    //a new list with a fresh code while every old mark is still needed
    offline_list_t next;
    offline_list_init(&next);
    next.version = 1;
    add_code(&next, "code-new");
    for (int i = 0; i < OFFLINE_CODES_MAX - 1; i++) {
        char ref[16];
        snprintf(ref, sizeof(ref), "code-%d", i);
        add_code(&next, ref);
    }
    list = next;
    int before = saves;
    TEST_ASSERT_FALSE(grant("code-new", T0 + 100));
    TEST_ASSERT_EQUAL_INT(before, saves);
    TEST_ASSERT_FALSE(list.codes[0].consumed);
}

static void test_full_queue_of_reports_refuses_offline_codes(void) {
    add_code(&list, "code-a");
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        device_event_t old = report_for("old", T0 - 100 + i);
        snprintf(old.message_id, sizeof(old.message_id), "old-%d", i);
        TEST_ASSERT_TRUE(event_outbox_push_report(&journal.outbox, &old));
    }
    TEST_ASSERT_FALSE(offline_journal_has_room(&journal));
    offline_journal_t before = journal;
    TEST_ASSERT_FALSE(grant("code-a", T0));
    TEST_ASSERT_EQUAL_INT(0, saves);
    TEST_ASSERT_EQUAL_MEMORY(&before, &journal, sizeof(journal));
    TEST_ASSERT_FALSE(list.codes[0].consumed);
}

static void test_door_events_make_room_for_a_code(void) {
    add_code(&list, "code-a");
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        char id[16];
        snprintf(id, sizeof(id), "door-%d", i);
        device_event_t event = door(DEVICE_EVENT_DOOR_OPENED, id, T0 - 100 + i);
        event_outbox_push(&journal.outbox, &event);
    }
    TEST_ASSERT_TRUE(offline_journal_has_room(&journal));
    TEST_ASSERT_TRUE(grant("code-a", T0));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&journal.outbox));
    TEST_ASSERT_EQUAL_STRING("door-1", event_outbox_peek(&journal.outbox)->message_id);
    TEST_ASSERT_TRUE(event_outbox_has_report(&journal.outbox, "code-a"));
}

//what the broker gets after the link comes back: everything in order, each with the time it happened
static void test_queued_events_go_out_in_order_with_their_own_times(void) {
    add_code(&list, "code-a");
    device_event_t lost = door(DEVICE_EVENT_MODE_DEGRADED, "mode-down", T0 - 60);
    event_outbox_push(&journal.outbox, &lost);
    TEST_ASSERT_TRUE(grant("code-a", T0));
    device_event_t opened = door(DEVICE_EVENT_DOOR_OPENED, "door-open", T0 + 3);
    device_event_t removed = door(DEVICE_EVENT_KEY_REMOVED, "key-out", T0 + 9);
    device_event_t closed = door(DEVICE_EVENT_DOOR_CLOSED, "door-shut", T0 + 15);
    device_event_t back = door(DEVICE_EVENT_MODE_ONLINE, "mode-up", T0 + 3600);
    back.late = false;
    event_outbox_push(&journal.outbox, &opened);
    event_outbox_push(&journal.outbox, &removed);
    event_outbox_push(&journal.outbox, &closed);
    event_outbox_push(&journal.outbox, &back);

    static const struct {
        const char *id;
        device_event_type_t type;
        int64_t at;
        bool late;
    } expected[] = {
        {"mode-down", DEVICE_EVENT_MODE_DEGRADED, T0 - 60, true},
        {"msg-code-a", DEVICE_EVENT_OFFLINE_CODE_USED, T0, true},
        {"door-open", DEVICE_EVENT_DOOR_OPENED, T0 + 3, true},
        {"key-out", DEVICE_EVENT_KEY_REMOVED, T0 + 9, true},
        {"door-shut", DEVICE_EVENT_DOOR_CLOSED, T0 + 15, true},
        {"mode-up", DEVICE_EVENT_MODE_ONLINE, T0 + 3600, false},
    };
    event_drain_t drain;
    event_drain_reset(&drain);
    uint32_t last_seq = 0;
    int64_t now = 0;
    for (size_t i = 0; i < sizeof(expected) / sizeof(expected[0]); i++) {
        bool unconfirmed;
        const device_event_t *event = event_drain_next(&drain, &journal.outbox, now, &unconfirmed);
        TEST_ASSERT_NOT_NULL(event);
        TEST_ASSERT_EQUAL_STRING(expected[i].id, event->message_id);
        TEST_ASSERT_EQUAL(expected[i].type, event->type);
        TEST_ASSERT_EQUAL_INT64(expected[i].at, event->occurred_s);
        TEST_ASSERT_EQUAL(expected[i].late, event->late);
        if (i > 0) {
            TEST_ASSERT_TRUE(event->seq > last_seq);
        }
        last_seq = event->seq;
        //kept until its puback
        event_drain_sent(&drain, event, 100 + (int)i, now);
        TEST_ASSERT_EQUAL_UINT(sizeof(expected) / sizeof(expected[0]) - i, event_outbox_count(&journal.outbox));
        TEST_ASSERT_NULL(event_drain_next(&drain, &journal.outbox, now + 10, &unconfirmed));
        TEST_ASSERT_TRUE(event_drain_confirm(&drain, &journal.outbox, 100 + (int)i));
        now += 50;
    }
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&journal.outbox));
    //the mark stays after the report left, until a list without the code
    TEST_ASSERT_TRUE(offline_journal_is_used(&journal, "code-a"));
}

static void test_damaged_journal_is_refused(void) {
    add_code(&list, "code-a");
    TEST_ASSERT_TRUE(grant("code-a", T0));
    TEST_ASSERT_TRUE(offline_journal_valid(&journal));
    offline_journal_t bad = journal;
    bad.layout = OFFLINE_JOURNAL_LAYOUT + 1;
    TEST_ASSERT_FALSE(offline_journal_valid(&bad));
    bad = journal;
    bad.used.count = OFFLINE_CODES_MAX + 1;
    TEST_ASSERT_FALSE(offline_journal_valid(&bad));
    bad = journal;
    memset(bad.used.refs[0], 'x', sizeof(bad.used.refs[0]));
    TEST_ASSERT_FALSE(offline_journal_valid(&bad));
    bad = journal;
    bad.outbox.count = EVENT_OUTBOX_SIZE + 1;
    TEST_ASSERT_FALSE(offline_journal_valid(&bad));
}

//etapa 9 pasul 7: the bytes saved before a reboot give the same journal back
static void test_full_journal_survives_a_reboot(void) {
    list.version = 4;
    add_code(&list, "code-a");
    TEST_ASSERT_TRUE(grant("code-a", T0));
    for (int i = 0; i < EVENT_OUTBOX_SIZE + 3; i++) {
        char id[16];
        snprintf(id, sizeof(id), "door-%d", i);
        device_event_t event = door(DEVICE_EVENT_DOOR_OPENED, id, T0 + i);
        event_outbox_push(&journal.outbox, &event);
    }
    TEST_ASSERT_TRUE(fake_save(&journal));
    //static, about 4.5 kb
    static offline_journal_t flash;
    memcpy(&flash, &last_saved, sizeof(flash));

    offline_journal_t reloaded;
    TEST_ASSERT_TRUE(offline_journal_restore(&reloaded, &flash, sizeof(flash)));
    TEST_ASSERT_EQUAL_UINT(EVENT_OUTBOX_SIZE, event_outbox_count(&reloaded.outbox));
    TEST_ASSERT_EQUAL_UINT32(journal.outbox.next_seq, reloaded.outbox.next_seq);
    for (int i = 0; i < EVENT_OUTBOX_SIZE; i++) {
        TEST_ASSERT_EQUAL_STRING(journal.outbox.items[i].message_id, reloaded.outbox.items[i].message_id);
        TEST_ASSERT_EQUAL_INT64(journal.outbox.items[i].occurred_s, reloaded.outbox.items[i].occurred_s);
    }
    TEST_ASSERT_EQUAL_UINT32(4, reloaded.outbox.dropped);
    //the code report is never the one dropped and its mark stays
    TEST_ASSERT_EQUAL(DEVICE_EVENT_OFFLINE_CODE_USED, event_outbox_peek(&reloaded.outbox)->type);
    TEST_ASSERT_TRUE(offline_journal_is_used(&reloaded, "code-a"));
}

static void test_journal_of_the_older_firmware_is_converted(void) {
    static offline_journal_v1_t old;
    memset(&old, 0, sizeof(old));
    old.layout = 1;
    for (int i = 0; i < OFFLINE_JOURNAL_V1_EVENTS; i++) {
        device_event_t *event = &old.outbox.items[i];
        event->type = DEVICE_EVENT_KEY_REMOVED;
        event->slot = SLOT;
        event->has_time = true;
        event->occurred_s = T0 + i;
        event->seq = 100 + (uint32_t)i;
        snprintf(event->message_id, sizeof(event->message_id), "old-%d", i);
    }
    old.outbox.count = OFFLINE_JOURNAL_V1_EVENTS;
    old.outbox.dropped = 2;
    old.outbox.next_seq = 100 + OFFLINE_JOURNAL_V1_EVENTS;
    old.used.count = 1;
    strcpy(old.used.refs[0], "code-old");

    TEST_ASSERT_TRUE(offline_journal_restore(&journal, &old, sizeof(old)));
    TEST_ASSERT_EQUAL_UINT32(OFFLINE_JOURNAL_LAYOUT, journal.layout);
    TEST_ASSERT_EQUAL_UINT(OFFLINE_JOURNAL_V1_EVENTS, event_outbox_count(&journal.outbox));
    TEST_ASSERT_EQUAL_UINT32(2, journal.outbox.dropped);
    TEST_ASSERT_EQUAL_UINT32(100 + OFFLINE_JOURNAL_V1_EVENTS, journal.outbox.next_seq);
    TEST_ASSERT_EQUAL_STRING("old-0", journal.outbox.items[0].message_id);
    TEST_ASSERT_EQUAL_STRING("old-23", journal.outbox.items[OFFLINE_JOURNAL_V1_EVENTS - 1].message_id);
    TEST_ASSERT_EQUAL_INT64(T0 + 23, journal.outbox.items[OFFLINE_JOURNAL_V1_EVENTS - 1].occurred_s);
    //the used mark of the older firmware still keeps the code closed
    TEST_ASSERT_TRUE(offline_journal_is_used(&journal, "code-old"));
    //the converted journal has room for more events than before
    device_event_t event = door(DEVICE_EVENT_DOOR_CLOSED, "new-0", T0 + 100);
    TEST_ASSERT_TRUE(event_outbox_push(&journal.outbox, &event));
    TEST_ASSERT_EQUAL_UINT32(100 + OFFLINE_JOURNAL_V1_EVENTS, journal.outbox.items[OFFLINE_JOURNAL_V1_EVENTS].seq);
}

static void test_unknown_or_damaged_blob_gives_an_empty_journal(void) {
    static offline_journal_v1_t old;
    memset(&old, 0, sizeof(old));
    old.layout = 1;
    old.outbox.count = OFFLINE_JOURNAL_V1_EVENTS + 1;
    TEST_ASSERT_FALSE(offline_journal_restore(&journal, &old, sizeof(old)));
    TEST_ASSERT_EQUAL_UINT(0, event_outbox_count(&journal.outbox));
    TEST_ASSERT_EQUAL_UINT32(OFFLINE_JOURNAL_LAYOUT, journal.layout);
    //layout 1 with another size, or the new layout with the old size
    old.outbox.count = 0;
    TEST_ASSERT_FALSE(offline_journal_restore(&journal, &old, sizeof(old) - 4));
    static offline_journal_t current;
    offline_journal_init(&current);
    TEST_ASSERT_FALSE(offline_journal_restore(&journal, &current, sizeof(offline_journal_v1_t)));
    current.layout = 3;
    TEST_ASSERT_FALSE(offline_journal_restore(&journal, &current, sizeof(current)));
    TEST_ASSERT_FALSE(offline_journal_restore(&journal, &current, 2));
    TEST_ASSERT_FALSE(offline_journal_restore(&journal, NULL, 0));
    current.layout = OFFLINE_JOURNAL_LAYOUT;
    TEST_ASSERT_TRUE(offline_journal_restore(&journal, &current, sizeof(current)));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_full_journal_survives_a_reboot);
    RUN_TEST(test_journal_of_the_older_firmware_is_converted);
    RUN_TEST(test_unknown_or_damaged_blob_gives_an_empty_journal);
    RUN_TEST(test_grant_saves_report_and_mark_in_one_write);
    RUN_TEST(test_write_failure_keeps_the_box_locked);
    RUN_TEST(test_a_code_opens_only_once);
    RUN_TEST(test_grant_refuses_a_report_for_another_code);
    RUN_TEST(test_used_mark_survives_a_reboot);
    RUN_TEST(test_resent_list_does_not_clear_the_mark);
    RUN_TEST(test_mark_is_forgotten_only_after_the_report_and_a_list_without_the_code);
    RUN_TEST(test_full_used_marks_refuse_offline_codes);
    RUN_TEST(test_full_queue_of_reports_refuses_offline_codes);
    RUN_TEST(test_door_events_make_room_for_a_code);
    RUN_TEST(test_queued_events_go_out_in_order_with_their_own_times);
    RUN_TEST(test_damaged_journal_is_refused);
    return UNITY_END();
}
