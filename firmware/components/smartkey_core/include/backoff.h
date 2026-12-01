#ifndef BACKOFF_H
#define BACKOFF_H

#include <stdint.h>

typedef struct {
    uint32_t min_ms;
    uint32_t max_ms;
    uint32_t next_ms;
} backoff_t;

void backoff_init(backoff_t *backoff, uint32_t min_ms, uint32_t max_ms);

//returns the delay to wait now and doubles the following one up to the maximum
uint32_t backoff_next(backoff_t *backoff);

void backoff_reset(backoff_t *backoff);

#endif
