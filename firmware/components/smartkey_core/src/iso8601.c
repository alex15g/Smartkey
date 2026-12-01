#include "iso8601.h"

#include <stdio.h>

static bool read_number(const char *text, size_t digits, int *value) {
    int result = 0;
    for (size_t i = 0; i < digits; i++) {
        char c = text[i];
        if (c < '0' || c > '9') {
            return false;
        }
        result = result * 10 + (c - '0');
    }
    *value = result;
    return true;
}

static bool is_leap(int year) {
    return (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
}

static int days_in_month(int year, int month) {
    static const int days[] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    if (month == 2 && is_leap(year)) {
        return 29;
    }
    return days[month - 1];
}

//days since 1970-01-01, civil calendar algorithm by howard hinnant
static int64_t days_from_civil(int64_t year, int month, int day) {
    year -= month <= 2;
    int64_t era = (year >= 0 ? year : year - 399) / 400;
    int64_t yoe = year - era * 400;
    int64_t mp = month > 2 ? month - 3 : month + 9;
    int64_t doy = (153 * mp + 2) / 5 + day - 1;
    int64_t doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    return era * 146097 + doe - 719468;
}

bool iso8601_parse_utc(const char *text, int64_t *epoch_s) {
    if (text == NULL || epoch_s == NULL) {
        return false;
    }
    int year, month, day, hour, minute, second;
    if (!read_number(text, 4, &year) || text[4] != '-' ||
        !read_number(text + 5, 2, &month) || text[7] != '-' ||
        !read_number(text + 8, 2, &day) || text[10] != 'T' ||
        !read_number(text + 11, 2, &hour) || text[13] != ':' ||
        !read_number(text + 14, 2, &minute) || text[16] != ':' ||
        !read_number(text + 17, 2, &second)) {
        return false;
    }
    const char *rest = text + 19;
    if (*rest == '.') {
        rest++;
        if (*rest < '0' || *rest > '9') {
            return false;
        }
        while (*rest >= '0' && *rest <= '9') {
            rest++;
        }
    }
    if (rest[0] != 'Z' || rest[1] != '\0') {
        return false;
    }
    if (month < 1 || month > 12 || day < 1 || day > days_in_month(year, month) ||
        hour > 23 || minute > 59 || second > 59) {
        return false;
    }
    *epoch_s = days_from_civil(year, month, day) * 86400 + hour * 3600 + minute * 60 + second;
    return true;
}

//inverse of days_from_civil
static void civil_from_days(int64_t days, int *year, int *month, int *day) {
    days += 719468;
    int64_t era = days / 146097;
    int64_t doe = days - era * 146097;
    int64_t yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    int64_t doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    int64_t mp = (5 * doy + 2) / 153;
    *day = (int)(doy - (153 * mp + 2) / 5 + 1);
    *month = (int)(mp < 10 ? mp + 3 : mp - 9);
    *year = (int)(yoe + era * 400 + (*month <= 2));
}

bool iso8601_format_utc(int64_t epoch_s, char *out, size_t out_size) {
    if (out == NULL || out_size < ISO8601_LEN + 1 || epoch_s < 0) {
        return false;
    }
    int year, month, day;
    civil_from_days(epoch_s / 86400, &year, &month, &day);
    if (year > 9999) {
        return false;
    }
    int rest = (int)(epoch_s % 86400);
    int written = snprintf(out, out_size, "%04d-%02d-%02dT%02d:%02d:%02dZ", year, month, day,
                           rest / 3600, rest / 60 % 60, rest % 60);
    return written == ISO8601_LEN;
}
