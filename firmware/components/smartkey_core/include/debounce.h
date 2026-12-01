#ifndef DEBOUNCE_H
#define DEBOUNCE_H

#include <stdbool.h>
#include <stdint.h>

typedef struct {
    bool stable;
    bool candidate;
    uint32_t since_ms;
    uint32_t delay_ms;
} debounce_t;

void debounce_init(debounce_t *db, bool initial, uint32_t delay_ms, uint32_t now_ms);

//returns true when the stable value changed
bool debounce_update(debounce_t *db, bool raw, uint32_t now_ms);

#endif
