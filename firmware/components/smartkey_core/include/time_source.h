#ifndef TIME_SOURCE_H
#define TIME_SOURCE_H

#include <stdbool.h>
#include <stdint.h>

//a backend time this far behind the newest accepted one is refused, a small correction passes
#define TIME_SOURCE_MAX_BACK_MS (5 * 60 * 1000)
//2100-01-01, a larger value is a broken message
#define TIME_SOURCE_MAX_EPOCH_S 4102444800LL

typedef enum {
    TIME_SOURCE_NONE,
    TIME_SOURCE_SNTP,
    TIME_SOURCE_BACKEND
} time_source_kind_t;

typedef enum {
    TIME_BACKEND_ACCEPTED,
    //sntp answered, it always wins
    TIME_BACKEND_IGNORED,
    //before the build date of the firmware
    TIME_BACKEND_TOO_OLD,
    TIME_BACKEND_OUT_OF_RANGE,
    TIME_BACKEND_JUMP_BACK
} time_backend_result_t;

//sntp sets the system clock; the backend time is kept as an offset to the monotonic clock,
//so it keeps running between two messages and never depends on the system clock
typedef struct {
    bool sntp;
    bool backend;
    int64_t offset_ms;
    //largest offset accepted so far, many small steps back cannot add up to a large one
    int64_t max_offset_ms;
} time_source_t;

void time_source_init(time_source_t *ts);

//valid is false when sntp answered with a time that cannot be real
void time_source_set_sntp(time_source_t *ts, bool valid);

//epoch_s from the backend, min_epoch_s is the build date, mono_ms the monotonic clock now
time_backend_result_t time_source_set_backend(time_source_t *ts, int64_t epoch_s, int64_t min_epoch_s,
                                              int64_t mono_ms);

time_source_kind_t time_source_kind(const time_source_t *ts);

//system_ms is the clock sntp sets, it is used only while sntp is the source
int64_t time_source_now_ms(const time_source_t *ts, int64_t mono_ms, int64_t system_ms);

//"Dec  3 2026" as written by __DATE__, midnight utc; 0 when it cannot be read
int64_t time_source_date_epoch(const char *date);

#endif
