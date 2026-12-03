#include "offline_journal.h"

#include <string.h>

void offline_journal_init(offline_journal_t *journal) {
    memset(journal, 0, sizeof(*journal));
    journal->layout = OFFLINE_JOURNAL_LAYOUT;
}

static int used_find(const offline_used_t *used, const char *code_ref) {
    for (uint32_t i = 0; code_ref != NULL && i < used->count; i++) {
        if (strcmp(used->refs[i], code_ref) == 0) {
            return (int)i;
        }
    }
    return -1;
}

//false when full
static bool used_add(offline_used_t *used, const char *code_ref) {
    if (used_find(used, code_ref) >= 0) {
        return true;
    }
    if (used->count >= OFFLINE_CODES_MAX || strlen(code_ref) > OFFLINE_REF_MAX) {
        return false;
    }
    strcpy(used->refs[used->count++], code_ref);
    return true;
}

bool offline_journal_valid(const offline_journal_t *journal) {
    if (journal->layout != OFFLINE_JOURNAL_LAYOUT || journal->used.count > OFFLINE_CODES_MAX ||
        !event_outbox_valid(&journal->outbox)) {
        return false;
    }
    for (uint32_t i = 0; i < journal->used.count; i++) {
        const char *ref = journal->used.refs[i];
        if (memchr(ref, '\0', OFFLINE_REF_MAX + 1) == NULL || ref[0] == '\0') {
            return false;
        }
    }
    return true;
}

_Static_assert(EVENT_OUTBOX_SIZE >= OFFLINE_JOURNAL_V1_EVENTS, "an older journal must fit in the new one");

//the events, the counters and the used marks are kept, nothing is lost by an update
static void convert_v1(offline_journal_t *journal, const offline_journal_v1_t *old) {
    offline_journal_init(journal);
    memcpy(journal->outbox.items, old->outbox.items, old->outbox.count * sizeof(old->outbox.items[0]));
    journal->outbox.count = old->outbox.count;
    journal->outbox.dropped = old->outbox.dropped;
    journal->outbox.next_seq = old->outbox.next_seq;
    journal->used = old->used;
}

bool offline_journal_restore(offline_journal_t *journal, const void *blob, size_t len) {
    uint32_t layout = 0;
    if (blob != NULL && len >= sizeof(layout)) {
        memcpy(&layout, blob, sizeof(layout));
    }
    if (layout == OFFLINE_JOURNAL_LAYOUT && len == sizeof(*journal)) {
        memcpy(journal, blob, sizeof(*journal));
    } else if (layout == 1 && len == sizeof(offline_journal_v1_t) &&
               ((const offline_journal_v1_t *)blob)->outbox.count <= OFFLINE_JOURNAL_V1_EVENTS) {
        convert_v1(journal, blob);
    } else {
        offline_journal_init(journal);
        return false;
    }
    if (!offline_journal_valid(journal)) {
        offline_journal_init(journal);
        return false;
    }
    return true;
}

bool offline_journal_is_used(const offline_journal_t *journal, const char *code_ref) {
    return used_find(&journal->used, code_ref) >= 0 || event_outbox_has_report(&journal->outbox, code_ref);
}

bool offline_journal_has_room(const offline_journal_t *journal) {
    return journal->used.count < OFFLINE_CODES_MAX && event_outbox_has_room_for_report(&journal->outbox);
}

void offline_journal_mark_list(const offline_journal_t *journal, offline_list_t *list) {
    for (uint32_t i = 0; i < list->count && i < OFFLINE_CODES_MAX; i++) {
        if (offline_journal_is_used(journal, list->codes[i].code_ref)) {
            list->codes[i].consumed = true;
        }
    }
}

bool offline_journal_prune(offline_journal_t *journal, const offline_list_t *list) {
    offline_used_t *used = &journal->used;
    bool changed = false;
    uint32_t i = 0;
    while (i < used->count) {
        const char *ref = used->refs[i];
        if (offline_list_find(list, ref) >= 0 || event_outbox_has_report(&journal->outbox, ref)) {
            i++;
            continue;
        }
        memmove(used->refs[i], used->refs[i + 1], (used->count - i - 1) * sizeof(used->refs[0]));
        used->count--;
        memset(used->refs[used->count], 0, sizeof(used->refs[0]));
        changed = true;
    }
    return changed;
}

static bool report_matches(const device_event_t *report, const offline_code_t *code) {
    return report->type == DEVICE_EVENT_OFFLINE_CODE_USED && report->has_time &&
           strcmp(report->code_ref, code->code_ref) == 0;
}

bool offline_journal_grant(offline_journal_t *journal, offline_journal_t *scratch, offline_list_t *list, int index,
                           const device_event_t *report, journal_save_fn save) {
    if (index < 0 || (uint32_t)index >= list->count || save == NULL) {
        return false;
    }
    offline_code_t *code = &list->codes[index];
    if (code->consumed || offline_journal_is_used(journal, code->code_ref) || !report_matches(report, code)) {
        return false;
    }
    //the live journal changes only after the write succeeded
    *scratch = *journal;
    if (!used_add(&scratch->used, code->code_ref) || !event_outbox_push_report(&scratch->outbox, report) ||
        !save(scratch)) {
        return false;
    }
    *journal = *scratch;
    code->consumed = true;
    return true;
}
