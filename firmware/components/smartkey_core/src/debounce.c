#include "debounce.h"

void debounce_init(debounce_t *db, bool initial, uint32_t delay_ms, uint32_t now_ms) {
    db->stable = initial;
    db->candidate = initial;
    db->since_ms = now_ms;
    db->delay_ms = delay_ms;
}

bool debounce_update(debounce_t *db, bool raw, uint32_t now_ms) {
    if (raw != db->candidate) {
        db->candidate = raw;
        db->since_ms = now_ms;
        return false;
    }
    //unsigned subtraction keeps working when the ms counter wraps
    if (raw != db->stable && now_ms - db->since_ms >= db->delay_ms) {
        db->stable = raw;
        return true;
    }
    return false;
}
