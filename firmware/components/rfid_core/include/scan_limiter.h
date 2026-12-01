#ifndef SCAN_LIMITER_H
#define SCAN_LIMITER_H

#include <stdbool.h>
#include <stdint.h>

#define SCAN_LIMITER_MAX 8

typedef struct {
    //at most this many scans in the window, 1 to SCAN_LIMITER_MAX
    uint8_t max_scans;
    uint32_t window_ms;
    uint32_t min_gap_ms;
} scan_limiter_config_t;

//sliding window over the times of the last scans
typedef struct {
    scan_limiter_config_t cfg;
    uint32_t times[SCAN_LIMITER_MAX];
    uint8_t count;
} scan_limiter_t;

void scan_limiter_init(scan_limiter_t *limiter, const scan_limiter_config_t *cfg);

//true means the scan may be sent and is counted, a refused scan is not counted
bool scan_limiter_allow(scan_limiter_t *limiter, uint32_t now_ms);

#endif
