#include "journal_store.h"

#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "nvs.h"

#define NAMESPACE "smartkey_log"
#define KEY "journal"

static const char *TAG = "journal";

//entries of 32 bytes on a 4 kb page, used for the free space check at boot
#define NVS_ENTRY_SIZE 32

static SemaphoreHandle_t mutex;
//about 4.5 kb each, static because the task stacks are small
static offline_journal_t journal;
static offline_journal_t scratch;

static bool save(const offline_journal_t *data) {
    nvs_handle_t nvs;
    esp_err_t err = nvs_open(NAMESPACE, NVS_READWRITE, &nvs);
    if (err == ESP_OK) {
        err = nvs_set_blob(nvs, KEY, data, sizeof(*data));
        if (err == ESP_OK) {
            err = nvs_commit(nvs);
        }
        nvs_close(nvs);
    }
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "journal not saved: %s", esp_err_to_name(err));
    }
    return err == ESP_OK;
}

//scratch holds the raw blob, it is large enough for the older and smaller layout too
static void load(void) {
    offline_journal_init(&journal);
    nvs_handle_t nvs;
    if (nvs_open(NAMESPACE, NVS_READONLY, &nvs) != ESP_OK) {
        return;
    }
    size_t len = sizeof(scratch);
    esp_err_t err = nvs_get_blob(nvs, KEY, &scratch, &len);
    nvs_close(nvs);
    if (err != ESP_OK || !offline_journal_restore(&journal, &scratch, len)) {
        //a damaged journal would hide used marks, so it is reported loudly
        ESP_LOGE(TAG, "no valid journal in nvs (%s), starting empty", esp_err_to_name(err));
        return;
    }
    if (scratch.layout != OFFLINE_JOURNAL_LAYOUT) {
        ESP_LOGW(TAG, "journal of layout %lu converted, room for %d events now", (unsigned long)scratch.layout,
                 EVENT_OUTBOX_SIZE);
        save(&journal);
    }
}

//the old and the new copy of the journal are both in the flash while it is written
static void log_nvs_space(void) {
    nvs_stats_t stats;
    if (nvs_get_stats(NULL, &stats) != ESP_OK) {
        return;
    }
    size_t needed = sizeof(journal) / NVS_ENTRY_SIZE + 4;
    ESP_LOGI(TAG, "nvs entries: %u used, %u free, a journal write needs about %u", (unsigned)stats.used_entries,
             (unsigned)stats.free_entries, (unsigned)needed);
    if (stats.free_entries < needed) {
        ESP_LOGW(TAG, "nvs may be too full to save the journal, offline codes would then be refused");
    }
}

esp_err_t journal_store_init(void) {
    mutex = xSemaphoreCreateMutex();
    if (mutex == NULL) {
        return ESP_ERR_NO_MEM;
    }
    load();
    size_t dropped = event_outbox_drop_untimed(&journal.outbox);
    if (dropped > 0) {
        ESP_LOGW(TAG, "%u events of the previous boot had no time and were dropped", (unsigned)dropped);
        //counted with the events lost to a full journal, the backend learns about them too
        journal.outbox.dropped += (uint32_t)dropped;
        save(&journal);
    }
    log_nvs_space();
    ESP_LOGI(TAG, "%u events waiting, %u used offline codes, next seq %lu", (unsigned)journal.outbox.count,
             (unsigned)journal.used.count, (unsigned long)journal.outbox.next_seq);
    return ESP_OK;
}

static bool lock(void) {
    return mutex != NULL && xSemaphoreTake(mutex, portMAX_DELAY) == pdTRUE;
}

static void unlock(void) {
    xSemaphoreGive(mutex);
}

bool journal_store_add(const device_event_t *event) {
    if (!lock()) {
        return false;
    }
    uint32_t seq = journal.outbox.next_seq;
    if (!event_outbox_push(&journal.outbox, event)) {
        ESP_LOGW(TAG, "journal full, %lu events dropped so far", (unsigned long)journal.outbox.dropped);
    }
    bool saved = save(&journal);
    unlock();
    ESP_LOGI(TAG, "event seq %lu %s", (unsigned long)seq, saved ? "saved" : "kept in ram only");
    return saved;
}

bool journal_store_grant(offline_list_t *list, int index, const device_event_t *report) {
    if (!lock()) {
        return false;
    }
    uint32_t seq = journal.outbox.next_seq;
    bool granted = offline_journal_grant(&journal, &scratch, list, index, report, save);
    unlock();
    if (granted) {
        ESP_LOGI(TAG, "offline code use saved as seq %lu", (unsigned long)seq);
    }
    return granted;
}

bool journal_store_has_room(void) {
    if (!lock()) {
        return false;
    }
    bool room = offline_journal_has_room(&journal);
    unlock();
    return room;
}

bool journal_store_is_used(const char *code_ref) {
    if (!lock()) {
        //unknown counts as used, the box stays locked
        return true;
    }
    bool used = offline_journal_is_used(&journal, code_ref);
    unlock();
    return used;
}

void journal_store_mark_list(offline_list_t *list) {
    if (lock()) {
        offline_journal_mark_list(&journal, list);
        unlock();
    }
}

void journal_store_prune(const offline_list_t *list) {
    if (!lock()) {
        return;
    }
    //a failed save only keeps marks longer than needed, never shorter
    if (offline_journal_prune(&journal, list)) {
        save(&journal);
    }
    unlock();
}

bool journal_store_next(event_drain_t *drain, int64_t now_ms, bool *unconfirmed, device_event_t *out) {
    *unconfirmed = false;
    if (!lock()) {
        return false;
    }
    const device_event_t *event = event_drain_next(drain, &journal.outbox, now_ms, unconfirmed);
    if (event != NULL) {
        *out = *event;
    }
    unlock();
    return event != NULL;
}

bool journal_store_confirm(event_drain_t *drain, int msg_id) {
    if (!lock()) {
        return false;
    }
    size_t before = journal.outbox.count;
    uint32_t dropped_before = journal.outbox.dropped;
    bool confirmed = event_drain_confirm(drain, &journal.outbox, msg_id);
    //a failed save sends the event again after a reboot, the backend drops it by its messageId
    if (journal.outbox.count != before || journal.outbox.dropped != dropped_before) {
        save(&journal);
    }
    unlock();
    return confirmed;
}

void journal_store_discard(const char *message_id) {
    if (lock()) {
        if (event_outbox_confirm(&journal.outbox, message_id)) {
            save(&journal);
        }
        unlock();
    }
}

size_t journal_store_count(void) {
    if (!lock()) {
        return 0;
    }
    size_t count = event_outbox_count(&journal.outbox);
    unlock();
    return count;
}

bool journal_store_mode_pending(void) {
    if (!lock()) {
        return false;
    }
    bool pending = event_outbox_has_type(&journal.outbox, DEVICE_EVENT_MODE_ONLINE) ||
                   event_outbox_has_type(&journal.outbox, DEVICE_EVENT_MODE_DEGRADED);
    unlock();
    return pending;
}

void journal_store_set_times(int64_t now_ms, int64_t now_mono_ms) {
    if (!lock()) {
        return;
    }
    if (event_outbox_set_times(&journal.outbox, now_ms, now_mono_ms) > 0) {
        save(&journal);
    }
    unlock();
}
