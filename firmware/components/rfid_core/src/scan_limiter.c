#include "scan_limiter.h"

#include <string.h>

void scan_limiter_init(scan_limiter_t *limiter, const scan_limiter_config_t *cfg) {
    memset(limiter, 0, sizeof(*limiter));
    limiter->cfg = *cfg;
    if (limiter->cfg.max_scans > SCAN_LIMITER_MAX) {
        limiter->cfg.max_scans = SCAN_LIMITER_MAX;
    }
}

static void remove_oldest(scan_limiter_t *limiter) {
    limiter->count--;
    memmove(&limiter->times[0], &limiter->times[1], limiter->count * sizeof(limiter->times[0]));
}

bool scan_limiter_allow(scan_limiter_t *limiter, uint32_t now_ms) {
    if (limiter->count > 0 && now_ms - limiter->times[limiter->count - 1] < limiter->cfg.min_gap_ms) {
        return false;
    }
    //unsigned subtraction keeps working when the ms counter wraps
    while (limiter->count > 0 && now_ms - limiter->times[0] >= limiter->cfg.window_ms) {
        remove_oldest(limiter);
    }
    if (limiter->count >= limiter->cfg.max_scans) {
        return false;
    }
    limiter->times[limiter->count++] = now_ms;
    return true;
}
