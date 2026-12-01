#ifndef SCREEN_VIEW_H
#define SCREEN_VIEW_H

#include <stdbool.h>
#include <stddef.h>

#include "box_fsm.h"
#include "canvas.h"

#define SCREEN_STATUS_MAX 21
#define SCREEN_TITLE_MAX 10
#define SCREEN_HINT_MAX 21
#define SCREEN_NOTE_MAX 21

//everything the display needs, only the number of typed digits and never the digits
typedef struct {
    box_screen_t screen;
    size_t code_len;
    box_mode_t mode;
    bool wifi_up;
    bool mqtt_up;
    bool rfid_missing;
} screen_view_t;

typedef struct {
    char status[SCREEN_STATUS_MAX + 1];
    char title[SCREEN_TITLE_MAX + 1];
    char hint[SCREEN_HINT_MAX + 1];
    //small line between the title and the hint, usually empty
    char note[SCREEN_NOTE_MAX + 1];
} screen_text_t;

void screen_view_text(const screen_view_t *view, screen_text_t *out);

void screen_view_render(const screen_view_t *view, canvas_t *canvas);

bool screen_view_equal(const screen_view_t *a, const screen_view_t *b);

#endif
