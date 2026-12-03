#ifndef POWER_MONITOR_H
#define POWER_MONITOR_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

//most samples taken for one reading
#define POWER_FILTER_MAX 32

//thresholds of one supply line, the gap between low_mv and high_mv is the hysteresis
typedef struct {
    //below this the line counts as low
    uint32_t low_mv;
    //a low line counts as good again only above this
    uint32_t high_mv;
    //how long every reading must stay low before the state changes
    uint32_t low_ms;
    //how long every reading must stay good again before the state changes
    uint32_t high_ms;
} power_limits_t;

//divider and multimeter correction of one line: rail mv = divider mv * gain + offset_mv
typedef struct {
    uint32_t top_ohm;
    uint32_t bottom_ohm;
    //1.0f means no correction
    float gain;
    int32_t offset_mv;
} power_calibration_t;

typedef struct {
    power_limits_t mains;
    power_limits_t battery;
    //false until the battery is mounted, the battery line is then ignored
    bool battery_enabled;
    //consecutive read errors after which the errors are reported once
    uint32_t error_limit;
    //both lines below this mean the dividers are not wired, 0 turns the check off; needs the battery line
    uint32_t sensors_off_mv;
} power_config_t;

//one filtered reading of a line in mv on the rail, valid is false after a read error
typedef struct {
    bool valid;
    uint32_t mv;
} power_reading_t;

typedef struct {
    power_limits_t limits;
    bool low;
    //a reading on the other side of the threshold was seen at since_ms
    bool pending;
    uint32_t since_ms;
    uint32_t errors;
} power_line_t;

typedef struct {
    power_line_t mains;
    power_line_t battery;
    bool battery_enabled;
    uint32_t error_limit;
    uint32_t sensors_off_mv;
    //both lines read near 0 v, no state changes until they read again
    bool sensors_off;
} power_monitor_t;

//what changed with one update, each flag is set once per state change
typedef struct {
    //POWER_LOST to report
    bool lost;
    //POWER_RESTORED to report
    bool restored;
    //BATTERY_LOW to report
    bool battery_low;
    //the contract has no event for it, only the log and the screen change
    bool battery_ok;
    //read errors reached the limit
    bool mains_failing;
    bool battery_failing;
    //both lines started or stopped reading near 0 v, only the log changes
    bool sensors_off;
    bool sensors_back;
} power_changes_t;

//voltage on the rail from the voltage on the pin, trim_permille 1000 means no correction
uint32_t power_rail_mv(uint32_t pin_mv, uint32_t top_ohm, uint32_t bottom_ohm, uint32_t trim_permille);

//voltage on the rail with the divider ratio, the gain and the offset of the line, never below 0
uint32_t power_calibrated_mv(uint32_t pin_mv, const power_calibration_t *cal);

//average of the middle half, so a few spikes do not move the result; sorts the samples in place
//works the same on raw adc codes; false when count is 0 or above POWER_FILTER_MAX
bool power_filter_mv(uint32_t *samples, size_t count, uint32_t *out_mv);

//starts with the mains present and the battery good, as long as nothing else is known
void power_monitor_init(power_monitor_t *pm, const power_config_t *cfg, uint32_t now_ms);

//a read error keeps the last state and restarts the wait of a pending change
//a lost mains at the first readings after boot is reported like any other loss, after the same wait
//both lines near 0 v keep the state and restart the waits, nothing is reported for them
power_changes_t power_monitor_update(power_monitor_t *pm, power_reading_t mains, power_reading_t battery,
                                     uint32_t now_ms);

bool power_monitor_mains_lost(const power_monitor_t *pm);
//always false while the battery is disabled
bool power_monitor_battery_low(const power_monitor_t *pm);

#endif
