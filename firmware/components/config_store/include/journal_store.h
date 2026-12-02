#ifndef JOURNAL_STORE_H
#define JOURNAL_STORE_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "esp_err.h"
#include "event_drain.h"
#include "offline_journal.h"

//events waiting for the broker and the used marks of offline codes, in nvs and in ram
//every call takes a mutex, so the app task and the net task can both use it

//loads the saved journal; events without a real time came from the previous boot and are dropped
esp_err_t journal_store_init(void);

//door, key and mode events; true when saved, the event is kept in ram for this boot anyway
bool journal_store_add(const device_event_t *event);

//true only when the report and the used mark of the code were saved together, otherwise nothing changed
bool journal_store_grant(offline_list_t *list, int index, const device_event_t *report);

bool journal_store_has_room(void);
bool journal_store_is_used(const char *code_ref);
void journal_store_mark_list(offline_list_t *list);
//after a new list was stored, forgets the marks it no longer needs
void journal_store_prune(const offline_list_t *list);

//copies the event to publish now, false when there is none or a wait is running
bool journal_store_next(event_drain_t *drain, int64_t now_ms, bool *unconfirmed, device_event_t *out);
//true when the event in flight was confirmed and removed
bool journal_store_confirm(event_drain_t *drain, int msg_id);
//removes an event that can never be sent
void journal_store_discard(const char *message_id);

size_t journal_store_count(void);
//true while a mode change waits, the status then keeps the mode the backend already knows
bool journal_store_mode_pending(void);
//gives the real time to events recorded before the clock was synced
void journal_store_set_times(int64_t now_ms, int64_t now_mono_ms);

#endif
