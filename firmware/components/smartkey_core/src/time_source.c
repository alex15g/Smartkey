#include "time_source.h"

#include <stdio.h>
#include <string.h>

#include "iso8601.h"

void time_source_init(time_source_t *ts) {
    memset(ts, 0, sizeof(*ts));
}

void time_source_set_sntp(time_source_t *ts, bool valid) {
    ts->sntp = valid;
}

time_backend_result_t time_source_set_backend(time_source_t *ts, int64_t epoch_s, int64_t min_epoch_s,
                                              int64_t mono_ms) {
    if (ts->sntp) {
        return TIME_BACKEND_IGNORED;
    }
    if (epoch_s > TIME_SOURCE_MAX_EPOCH_S) {
        return TIME_BACKEND_OUT_OF_RANGE;
    }
    if (epoch_s < min_epoch_s) {
        return TIME_BACKEND_TOO_OLD;
    }
    int64_t offset = epoch_s * 1000 - mono_ms;
    if (ts->backend && offset < ts->max_offset_ms - TIME_SOURCE_MAX_BACK_MS) {
        return TIME_BACKEND_JUMP_BACK;
    }
    if (!ts->backend || offset > ts->max_offset_ms) {
        ts->max_offset_ms = offset;
    }
    ts->offset_ms = offset;
    ts->backend = true;
    return TIME_BACKEND_ACCEPTED;
}

time_source_kind_t time_source_kind(const time_source_t *ts) {
    if (ts->sntp) {
        return TIME_SOURCE_SNTP;
    }
    return ts->backend ? TIME_SOURCE_BACKEND : TIME_SOURCE_NONE;
}

int64_t time_source_now_ms(const time_source_t *ts, int64_t mono_ms, int64_t system_ms) {
    if (!ts->sntp && ts->backend) {
        return mono_ms + ts->offset_ms;
    }
    return system_ms;
}

int64_t time_source_date_epoch(const char *date) {
    static const char months[] = "JanFebMarAprMayJunJulAugSepOctNovDec";
    char name[4] = "";
    int day = 0;
    int year = 0;
    if (date == NULL || sscanf(date, "%3s %d %d", name, &day, &year) != 3 || strlen(name) != 3) {
        return 0;
    }
    const char *found = strstr(months, name);
    if (found == NULL || (found - months) % 3 != 0) {
        return 0;
    }
    if (day < 1 || day > 31 || year < 1970 || year > 9999) {
        return 0;
    }
    unsigned month = (unsigned)(found - months) / 3 + 1;
    char iso[ISO8601_LEN + 1];
    int64_t epoch_s = 0;
    snprintf(iso, sizeof(iso), "%04u-%02u-%02uT00:00:00Z", (unsigned)year % 10000u, month % 100u,
             (unsigned)day % 100u);
    return iso8601_parse_utc(iso, &epoch_s) ? epoch_s : 0;
}
