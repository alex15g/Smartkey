#ifndef SCREEN_VIEW_H
#define SCREEN_VIEW_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "box_fsm.h"
#include "canvas.h"

#define SCREEN_STATUS_MAX 21
#define SCREEN_TITLE_MAX 10
#define SCREEN_HINT_MAX 21
#define SCREEN_NOTE_MAX 21
//after this long without a time from sntp the idle screen says so
#define SCREEN_CLOCK_WAIT_MS 30000
//"mm:ss"
#define SCREEN_MMSS_LEN 5

//what the idle screen says about the clock, offline codes need a time since the boot
typedef enum {
    SCREEN_CLOCK_OK,
    SCREEN_CLOCK_STARTING,
    SCREEN_CLOCK_MISSING
} screen_clock_t;

//everything the display needs, only the number of typed digits and never the digits
typedef struct {
    box_screen_t screen;
    size_t code_len;
    box_mode_t mode;
    bool wifi_up;
    bool mqtt_up;
    bool rfid_missing;
    screen_clock_t clock;
    //0 outside the lockout, so the view changes every second only on that screen
    uint32_t lockout_left_s;
    //from the power monitor; battery_low stays false while no battery is configured
    bool power_lost;
    bool battery_low;
} screen_view_t;

typedef struct {
    char status[SCREEN_STATUS_MAX + 1];
    char title[SCREEN_TITLE_MAX + 1];
    char hint[SCREEN_HINT_MAX + 1];
    //small line between the title and the hint, usually empty
    char note[SCREEN_NOTE_MAX + 1];
} screen_text_t;

screen_clock_t screen_clock_state(bool synced, uint32_t since_boot_ms);

//minutes and seconds, at most 99:59
void screen_format_mmss(uint32_t seconds, char out[SCREEN_MMSS_LEN + 1]);

void screen_view_text(const screen_view_t *view, screen_text_t *out);

void screen_view_render(const screen_view_t *view, canvas_t *canvas);

bool screen_view_equal(const screen_view_t *a, const screen_view_t *b);

#endif
