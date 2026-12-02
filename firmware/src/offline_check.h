#ifndef OFFLINE_CHECK_H
#define OFFLINE_CHECK_H

#include <stdbool.h>
#include <stdint.h>

#include "esp_err.h"
#include "offline_codes.h"

//what the worker found, never the pin or a hash
typedef struct {
    uint32_t seq;
    //-1 when no code matched
    int index;
    char code_ref[OFFLINE_REF_MAX + 1];
    uint32_t derivations;
    uint32_t elapsed_ms;
    bool error;
    //refused because the work does not fit in the time limit, or stopped at it; always a refusal
    bool over_budget;
} offline_result_t;

//pbkdf2 takes seconds on the esp32, so it runs in its own task
//on_result is called from that task and must not block
//budget_ms is the longest a check may run, counted from its submit
esp_err_t offline_check_start(bool (*on_result)(const offline_result_t *result), uint32_t budget_ms);

//copies everything it needs, a newer request stops an older one within OFFLINE_PBKDF2_STEP iterations
//(at its next code with the mbedtls variant)
bool offline_check_submit(uint32_t seq, const offline_list_t *list, const char *device_id, int32_t slot,
                          const char *pin, int64_t now_s);

#endif
