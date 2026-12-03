#include "power_monitor.h"

#include <string.h>

uint32_t power_rail_mv(uint32_t pin_mv, uint32_t top_ohm, uint32_t bottom_ohm, uint32_t trim_permille) {
    if (bottom_ohm == 0) {
        return 0;
    }
    uint64_t den = (uint64_t)bottom_ohm * 1000u;
    uint64_t num = (uint64_t)pin_mv * ((uint64_t)top_ohm + bottom_ohm) * trim_permille;
    uint64_t mv = (num + den / 2) / den;
    return mv > UINT32_MAX ? UINT32_MAX : (uint32_t)mv;
}

uint32_t power_calibrated_mv(uint32_t pin_mv, const power_calibration_t *cal) {
    uint32_t divided = power_rail_mv(pin_mv, cal->top_ohm, cal->bottom_ohm, 1000);
    float mv = (float)divided * cal->gain + (float)cal->offset_mv;
    if (mv <= 0.0f) {
        return 0;
    }
    if (mv >= (float)UINT32_MAX) {
        return UINT32_MAX;
    }
    return (uint32_t)(mv + 0.5f);
}

static void sort(uint32_t *values, size_t count) {
    for (size_t i = 1; i < count; i++) {
        uint32_t value = values[i];
        size_t j = i;
        while (j > 0 && values[j - 1] > value) {
            values[j] = values[j - 1];
            j--;
        }
        values[j] = value;
    }
}

bool power_filter_mv(uint32_t *samples, size_t count, uint32_t *out_mv) {
    if (count == 0 || count > POWER_FILTER_MAX) {
        return false;
    }
    sort(samples, count);
    size_t skip = count / 4;
    uint64_t sum = 0;
    for (size_t i = skip; i < count - skip; i++) {
        sum += samples[i];
    }
    size_t used = count - 2 * skip;
    *out_mv = (uint32_t)((sum + used / 2) / used);
    return true;
}

static void line_init(power_line_t *line, const power_limits_t *limits, uint32_t now_ms) {
    memset(line, 0, sizeof(*line));
    line->limits = *limits;
    line->since_ms = now_ms;
}

//true when the state of the line changed
static bool line_update(power_line_t *line, uint32_t mv, uint32_t now_ms) {
    //hysteresis: a low line needs more than high_mv to count as good again
    bool low = line->low ? mv < line->limits.high_mv : mv < line->limits.low_mv;
    if (low == line->low) {
        //one reading back on the current side cancels the change, a short dip never fires
        line->pending = false;
        return false;
    }
    if (!line->pending) {
        line->pending = true;
        line->since_ms = now_ms;
    }
    uint32_t wait = line->low ? line->limits.high_ms : line->limits.low_ms;
    //unsigned subtraction keeps working when the ms counter wraps
    if (now_ms - line->since_ms < wait) {
        return false;
    }
    line->low = low;
    line->pending = false;
    return true;
}

//true once, when the errors reach the limit
static bool line_error(power_line_t *line, uint32_t limit) {
    //the state stays, an unknown reading must never look like a lost supply
    line->pending = false;
    if (line->errors < UINT32_MAX) {
        line->errors++;
    }
    return line->errors == limit;
}

void power_monitor_init(power_monitor_t *pm, const power_config_t *cfg, uint32_t now_ms) {
    memset(pm, 0, sizeof(*pm));
    line_init(&pm->mains, &cfg->mains, now_ms);
    line_init(&pm->battery, &cfg->battery, now_ms);
    pm->battery_enabled = cfg->battery_enabled;
    pm->error_limit = cfg->error_limit;
    pm->sensors_off_mv = cfg->sensors_off_mv;
}

//a board running from the rail always sees it on the battery line, so both near 0 v means no dividers
//(or a board on usb only); with the battery line off a lost mains cannot be told apart
static bool sensors_look_off(const power_monitor_t *pm, power_reading_t mains, power_reading_t battery) {
    return pm->battery_enabled && pm->sensors_off_mv > 0 && mains.valid && battery.valid &&
           mains.mv < pm->sensors_off_mv && battery.mv < pm->sensors_off_mv;
}

power_changes_t power_monitor_update(power_monitor_t *pm, power_reading_t mains, power_reading_t battery,
                                     uint32_t now_ms) {
    power_changes_t changes = {0};
    bool off = sensors_look_off(pm, mains, battery);
    if (off != pm->sensors_off) {
        pm->sensors_off = off;
        changes.sensors_off = off;
        changes.sensors_back = !off;
    }
    if (off) {
        pm->mains.pending = false;
        pm->battery.pending = false;
        pm->mains.errors = 0;
        pm->battery.errors = 0;
        return changes;
    }
    if (!mains.valid) {
        changes.mains_failing = line_error(&pm->mains, pm->error_limit);
    } else {
        pm->mains.errors = 0;
        if (line_update(&pm->mains, mains.mv, now_ms)) {
            changes.lost = pm->mains.low;
            changes.restored = !pm->mains.low;
        }
    }
    if (!pm->battery_enabled) {
        return changes;
    }
    if (!battery.valid) {
        changes.battery_failing = line_error(&pm->battery, pm->error_limit);
    } else {
        pm->battery.errors = 0;
        if (line_update(&pm->battery, battery.mv, now_ms)) {
            changes.battery_low = pm->battery.low;
            changes.battery_ok = !pm->battery.low;
        }
    }
    return changes;
}

bool power_monitor_mains_lost(const power_monitor_t *pm) {
    return pm->mains.low;
}

bool power_monitor_battery_low(const power_monitor_t *pm) {
    return pm->battery_enabled && pm->battery.low;
}
