#include "screen_view.h"

#include <stdio.h>
#include <string.h>

#define STATUS_Y 0
#define SEPARATOR_Y 10
#define TITLE_Y 22
#define NOTE_Y 39
#define HINT_Y 50

typedef struct {
    const char *title;
    const char *hint;
} screen_label_t;

//indexed by box_screen_t, the input title is built from the digit count
static const screen_label_t labels[] = {
    [BOX_SCREEN_IDLE] = {"SMARTKEY", "INTRODU CODUL"},
    [BOX_SCREEN_INPUT] = {"", ""},
    [BOX_SCREEN_WAIT] = {"VERIFIC", "ASTEAPTA..."},
    [BOX_SCREEN_OPEN] = {"OK", "DESCHIDE USA"},
    [BOX_SCREEN_TAKE_OR_RETURN_KEY] = {"CHEIE", "IA SAU PUNE CHEIA"},
    [BOX_SCREEN_CLOSE_DOOR] = {"INCHIDE", "INCHIDE USA"},
    [BOX_SCREEN_DENIED] = {"REFUZAT", "COD NEACCEPTAT"},
    [BOX_SCREEN_INVALID_CODE] = {"INCOMPLET", "CODUL ARE 6 CIFRE"},
    [BOX_SCREEN_NO_RESPONSE] = {"REINCEARCA", "FARA RASPUNS"},
    [BOX_SCREEN_LOCKED_OUT] = {"BLOCAT", "PREA MULTE INCERCARI"},
    [BOX_SCREEN_CARD_OFFLINE] = {"OFFLINE", "FOLOSESTE UN COD"},
    [BOX_SCREEN_CARD_DENIED] = {"REFUZAT", "CARD NEACCEPTAT"},
    [BOX_SCREEN_ERROR] = {"EROARE", "CUTIA RAMANE INCUIATA"},
};

//offline a backup code has 8 digits, the target grows once the guest types past 6
static void input_text(size_t code_len, box_mode_t mode, screen_text_t *out) {
    size_t limit = mode == BOX_MODE_DEGRADED ? BOX_CODE_MAX : BOX_CODE_LEN;
    size_t count = code_len < limit ? code_len : limit;
    size_t target = count > BOX_CODE_LEN ? BOX_CODE_MAX : BOX_CODE_LEN;
    memset(out->title, '*', count);
    out->title[count] = '\0';
    snprintf(out->hint, sizeof(out->hint), "%u/%u  #:OK  *:STERGE", (unsigned)count, (unsigned)target);
}

void screen_view_text(const screen_view_t *view, screen_text_t *out) {
    snprintf(out->status, sizeof(out->status), "%-8s WIFI%c MQTT%c",
             view->mode == BOX_MODE_ONLINE ? "ONLINE" : "DEGRADED",
             view->wifi_up ? '+' : '-', view->mqtt_up ? '+' : '-');
    bool show_note = view->screen == BOX_SCREEN_IDLE && view->rfid_missing;
    snprintf(out->note, sizeof(out->note), "%s", show_note ? "CITITOR CARD ABSENT" : "");
    if (view->screen == BOX_SCREEN_INPUT) {
        input_text(view->code_len, view->mode, out);
        return;
    }
    size_t index = (size_t)view->screen;
    if (index >= sizeof(labels) / sizeof(labels[0])) {
        index = BOX_SCREEN_ERROR;
    }
    const char *hint = labels[index].hint;
    if (index == BOX_SCREEN_INVALID_CODE && view->mode == BOX_MODE_DEGRADED) {
        hint = "COD DE 6 SAU 8 CIFRE";
    }
    snprintf(out->title, sizeof(out->title), "%s", labels[index].title);
    snprintf(out->hint, sizeof(out->hint), "%s", hint);
}

void screen_view_render(const screen_view_t *view, canvas_t *canvas) {
    screen_text_t text;
    screen_view_text(view, &text);
    canvas_clear(canvas);
    canvas_text(canvas, 0, STATUS_Y, text.status, 1);
    canvas_hline(canvas, SEPARATOR_Y);
    canvas_text_centered(canvas, TITLE_Y, text.title, 2);
    canvas_text_centered(canvas, NOTE_Y, text.note, 1);
    canvas_text_centered(canvas, HINT_Y, text.hint, 1);
}

bool screen_view_equal(const screen_view_t *a, const screen_view_t *b) {
    return a->screen == b->screen && a->code_len == b->code_len && a->mode == b->mode &&
           a->wifi_up == b->wifi_up && a->mqtt_up == b->mqtt_up &&
           a->rfid_missing == b->rfid_missing;
}
