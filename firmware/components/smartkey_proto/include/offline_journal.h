#ifndef OFFLINE_JOURNAL_H
#define OFFLINE_JOURNAL_H

#include <stdbool.h>
#include <stdint.h>

#include "event_outbox.h"
#include "offline_codes.h"

//changes when the saved layout changes; layout 1 is read once and converted, any other counts as empty
#define OFFLINE_JOURNAL_LAYOUT 2
#define OFFLINE_JOURNAL_V1_EVENTS 24

//codes opened here while offline, kept until a stored list no longer has the code and its report is sent
typedef struct {
    uint32_t count;
    char refs[OFFLINE_CODES_MAX][OFFLINE_REF_MAX + 1];
} offline_used_t;

//saved to nvs as one blob, so a code report and the used mark of its code are written together
typedef struct {
    uint32_t layout;
    event_outbox_t outbox;
    offline_used_t used;
} offline_journal_t;

//layout 1, saved by the firmware before etapa 9 pasul 7 with room for 24 events
typedef struct {
    uint32_t layout;
    struct {
        device_event_t items[OFFLINE_JOURNAL_V1_EVENTS];
        uint32_t count;
        uint32_t dropped;
        uint32_t next_seq;
    } outbox;
    offline_used_t used;
} offline_journal_v1_t;

//false when the journal could not be written durably
typedef bool (*journal_save_fn)(const offline_journal_t *journal);

void offline_journal_init(offline_journal_t *journal);

//false for a damaged journal or another layout
bool offline_journal_valid(const offline_journal_t *journal);

//the journal from a blob read back from the flash, the current layout or layout 1 converted
//blob must be aligned like the journal and must not overlap it; false and an empty journal otherwise
bool offline_journal_restore(offline_journal_t *journal, const void *blob, size_t len);

//a code with a used mark or with a report still waiting is never usable
bool offline_journal_is_used(const offline_journal_t *journal, const char *code_ref);

//true when one more offline code can be logged; a full journal means offline codes are refused
bool offline_journal_has_room(const offline_journal_t *journal);

//marks every code of the list that is used here, after loading or replacing the list
void offline_journal_mark_list(const offline_journal_t *journal, offline_list_t *list);

//forgets the marks of codes the list no longer has and whose report is already sent
//returns true when something changed
bool offline_journal_prune(offline_journal_t *journal, const offline_list_t *list);

//the code at index may open the box only after its report and its used mark are saved in one write
//scratch is work memory of the same size; on false nothing changed and the box must stay locked
bool offline_journal_grant(offline_journal_t *journal, offline_journal_t *scratch, offline_list_t *list, int index,
                           const device_event_t *report, journal_save_fn save);

#endif
