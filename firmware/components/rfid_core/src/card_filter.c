#include "card_filter.h"

#include "secure_wipe.h"

void card_filter_init(card_filter_t *filter, const card_filter_config_t *cfg) {
    secure_wipe(filter, sizeof(*filter));
    filter->cfg = *cfg;
}

static bool is_new(const card_filter_t *filter, const rfid_uid_t *uid, uint32_t now_ms) {
    if (filter->last.len == 0 || !rfid_uid_equal(&filter->last, uid)) {
        return true;
    }
    //a missing poll does not hide that the card was away
    if (now_ms - filter->seen_ms >= filter->cfg.leave_ms) {
        return true;
    }
    return filter->cfg.repeat_ms != 0 && now_ms - filter->reported_ms >= filter->cfg.repeat_ms;
}

bool card_filter_update(card_filter_t *filter, rfid_status_t status, const rfid_uid_t *uid, uint32_t now_ms) {
    if (status == RFID_NO_CARD) {
        if (now_ms - filter->seen_ms >= filter->cfg.leave_ms) {
            secure_wipe(&filter->last, sizeof(filter->last));
        }
        return false;
    }
    bool report = status == RFID_OK && is_new(filter, uid, now_ms);
    if (report) {
        filter->last = *uid;
        filter->reported_ms = now_ms;
    }
    //an unreadable card is still in the field, so it keeps the last one blocked
    filter->seen_ms = now_ms;
    return report;
}
