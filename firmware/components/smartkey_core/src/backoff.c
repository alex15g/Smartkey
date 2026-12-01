#include "backoff.h"

void backoff_init(backoff_t *backoff, uint32_t min_ms, uint32_t max_ms) {
    backoff->min_ms = min_ms;
    backoff->max_ms = max_ms;
    backoff->next_ms = min_ms;
}

uint32_t backoff_next(backoff_t *backoff) {
    uint32_t delay = backoff->next_ms;
    backoff->next_ms = delay > backoff->max_ms / 2 ? backoff->max_ms : delay * 2;
    return delay;
}

void backoff_reset(backoff_t *backoff) {
    backoff->next_ms = backoff->min_ms;
}
