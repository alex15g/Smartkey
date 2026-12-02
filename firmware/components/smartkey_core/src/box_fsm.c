#include "box_fsm.h"

#include <string.h>

#include "secure_wipe.h"

box_fsm_config_t box_fsm_default_config(void) {
    box_fsm_config_t cfg = {
        .input_timeout_ms = 30000,
        .validate_timeout_ms = 15000,
        .offline_validate_timeout_ms = 60000,
        .pulse_ms = 1000,
        .door_open_timeout_ms = 15000,
        .key_event_timeout_ms = 120000,
        .lockout_ms = 300000,
        .message_ms = 3000,
        .max_denials = 5,
    };
    return cfg;
}

void box_fsm_init(box_fsm_t *fsm, const box_fsm_config_t *cfg, uint32_t now_ms) {
    memset(fsm, 0, sizeof(*fsm));
    fsm->cfg = *cfg;
    fsm->state = BOX_LOCKED;
    fsm->mode = BOX_MODE_DEGRADED;
    fsm->screen = BOX_SCREEN_IDLE;
    fsm->entered_at = now_ms;
}

static void wipe_code(box_fsm_t *fsm) {
    secure_wipe(fsm->code, sizeof(fsm->code));
    fsm->code_len = 0;
}

static void set_screen(box_fsm_t *fsm, box_actions_t *out, box_screen_t screen) {
    fsm->screen = screen;
    out->screen = screen;
    out->screen_changed = true;
}

static void enter(box_fsm_t *fsm, box_actions_t *out, box_state_t state, box_screen_t screen, uint32_t now_ms) {
    fsm->state = state;
    fsm->entered_at = now_ms;
    set_screen(fsm, out, screen);
}

//unsigned subtraction keeps working when the ms counter wraps
static uint32_t elapsed(const box_fsm_t *fsm, uint32_t now_ms) {
    return now_ms - fsm->entered_at;
}

static bool is_digit(char c) {
    return c >= '0' && c <= '9';
}

static bool can_unlock(box_state_t state) {
    return state == BOX_LOCKED || state == BOX_INPUT || state == BOX_VALIDATING || state == BOX_LOCKOUT;
}

static void start_unlock(box_fsm_t *fsm, box_actions_t *out, uint32_t now_ms) {
    wipe_code(fsm);
    fsm->denials = 0;
    out->pulse_lock = true;
    out->beep_ok = true;
    enter(fsm, out, BOX_UNLOCKING, BOX_SCREEN_OPEN, now_ms);
}

static void submit_card(box_fsm_t *fsm, box_actions_t *out, uint32_t now_ms) {
    wipe_code(fsm);
    //cards are checked only by the backend, offline they are refused
    if (fsm->mode == BOX_MODE_DEGRADED) {
        out->beep_error = true;
        enter(fsm, out, BOX_LOCKED, BOX_SCREEN_CARD_OFFLINE, now_ms);
        return;
    }
    out->submit_card = true;
    fsm->card_pending = true;
    fsm->local_check = false;
    enter(fsm, out, BOX_VALIDATING, BOX_SCREEN_WAIT, now_ms);
}

static void on_denied(box_fsm_t *fsm, box_actions_t *out, bool locked_out, uint32_t now_ms) {
    if (fsm->state != BOX_VALIDATING) {
        return;
    }
    wipe_code(fsm);
    out->beep_error = true;
    //a refused card must never lock out the guests, so it is not counted
    if (!fsm->card_pending && fsm->denials < UINT8_MAX) {
        fsm->denials++;
    }
    if (locked_out || fsm->denials >= fsm->cfg.max_denials) {
        enter(fsm, out, BOX_LOCKOUT, BOX_SCREEN_LOCKED_OUT, now_ms);
    } else {
        enter(fsm, out, BOX_LOCKED, fsm->card_pending ? BOX_SCREEN_CARD_DENIED : BOX_SCREEN_DENIED, now_ms);
    }
}

static void on_locked(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    switch (ev.type) {
    case BOX_EV_KEY:
        if (is_digit(ev.key)) {
            fsm->code[0] = ev.key;
            fsm->code[1] = '\0';
            fsm->code_len = 1;
            enter(fsm, out, BOX_INPUT, BOX_SCREEN_INPUT, now_ms);
        }
        break;
    case BOX_EV_CARD:
        submit_card(fsm, out, now_ms);
        break;
    case BOX_EV_TICK:
        //short messages go back to the idle screen
        if (fsm->screen != BOX_SCREEN_IDLE && elapsed(fsm, now_ms) >= fsm->cfg.message_ms) {
            set_screen(fsm, out, BOX_SCREEN_IDLE);
        }
        break;
    default:
        break;
    }
}

//online only guest codes exist, offline a backup code has more digits
static size_t max_digits(const box_fsm_t *fsm) {
    return fsm->mode == BOX_MODE_DEGRADED ? BOX_CODE_MAX : BOX_CODE_LEN;
}

static bool complete_code(const box_fsm_t *fsm) {
    return fsm->code_len == BOX_CODE_LEN || (fsm->mode == BOX_MODE_DEGRADED && fsm->code_len == BOX_CODE_MAX);
}

static void on_input(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    switch (ev.type) {
    case BOX_EV_KEY:
        //the timeout counts from the last key
        fsm->entered_at = now_ms;
        if (is_digit(ev.key)) {
            if (fsm->code_len < max_digits(fsm)) {
                fsm->code[fsm->code_len++] = ev.key;
                fsm->code[fsm->code_len] = '\0';
                set_screen(fsm, out, BOX_SCREEN_INPUT);
            } else {
                out->beep_error = true;
            }
        } else if (ev.key == '*') {
            wipe_code(fsm);
            enter(fsm, out, BOX_LOCKED, BOX_SCREEN_IDLE, now_ms);
        } else if (ev.key == '#') {
            if (complete_code(fsm)) {
                out->submit_code = true;
                fsm->card_pending = false;
                fsm->local_check = fsm->mode == BOX_MODE_DEGRADED;
                enter(fsm, out, BOX_VALIDATING, BOX_SCREEN_WAIT, now_ms);
            } else {
                wipe_code(fsm);
                out->beep_error = true;
                enter(fsm, out, BOX_LOCKED, BOX_SCREEN_INVALID_CODE, now_ms);
            }
        }
        break;
    case BOX_EV_CARD:
        submit_card(fsm, out, now_ms);
        break;
    case BOX_EV_TICK:
        if (elapsed(fsm, now_ms) >= fsm->cfg.input_timeout_ms) {
            wipe_code(fsm);
            enter(fsm, out, BOX_LOCKED, BOX_SCREEN_IDLE, now_ms);
        }
        break;
    default:
        break;
    }
}

static void on_validating(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    uint32_t timeout = fsm->local_check ? fsm->cfg.offline_validate_timeout_ms : fsm->cfg.validate_timeout_ms;
    if (ev.type == BOX_EV_TICK && elapsed(fsm, now_ms) >= timeout) {
        wipe_code(fsm);
        out->beep_error = true;
        enter(fsm, out, BOX_LOCKED, BOX_SCREEN_NO_RESPONSE, now_ms);
    }
}

static void on_unlocking(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    if (ev.type == BOX_EV_DOOR_OPENED) {
        enter(fsm, out, BOX_WAITING_KEY_EVENT, BOX_SCREEN_TAKE_OR_RETURN_KEY, now_ms);
    } else if (ev.type == BOX_EV_TICK && elapsed(fsm, now_ms) >= fsm->cfg.pulse_ms) {
        enter(fsm, out, BOX_WAITING_DOOR_OPEN, BOX_SCREEN_OPEN, now_ms);
    }
}

static void on_waiting_door_open(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    if (ev.type == BOX_EV_DOOR_OPENED) {
        enter(fsm, out, BOX_WAITING_KEY_EVENT, BOX_SCREEN_TAKE_OR_RETURN_KEY, now_ms);
    } else if (ev.type == BOX_EV_TICK && elapsed(fsm, now_ms) >= fsm->cfg.door_open_timeout_ms) {
        //the latch catches again by itself, nothing to switch off
        enter(fsm, out, BOX_LOCKED, BOX_SCREEN_IDLE, now_ms);
    }
}

static void on_waiting_key(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    switch (ev.type) {
    case BOX_EV_KEY_REMOVED:
    case BOX_EV_KEY_RETURNED:
        out->beep_ok = true;
        enter(fsm, out, BOX_WAITING_DOOR_CLOSE, BOX_SCREEN_CLOSE_DOOR, now_ms);
        break;
    case BOX_EV_DOOR_CLOSED:
        enter(fsm, out, BOX_LOCKED, BOX_SCREEN_IDLE, now_ms);
        break;
    case BOX_EV_TICK:
        if (elapsed(fsm, now_ms) >= fsm->cfg.key_event_timeout_ms) {
            enter(fsm, out, BOX_WAITING_DOOR_CLOSE, BOX_SCREEN_CLOSE_DOOR, now_ms);
        }
        break;
    default:
        break;
    }
}

static void on_waiting_door_close(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    if (ev.type == BOX_EV_DOOR_CLOSED) {
        enter(fsm, out, BOX_LOCKED, BOX_SCREEN_IDLE, now_ms);
    }
}

static void on_lockout(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    if (ev.type == BOX_EV_TICK && elapsed(fsm, now_ms) >= fsm->cfg.lockout_ms) {
        fsm->denials = 0;
        enter(fsm, out, BOX_LOCKED, BOX_SCREEN_IDLE, now_ms);
    }
}

static void on_error(box_fsm_t *fsm, box_event_t ev, box_actions_t *out, uint32_t now_ms) {
    if (ev.type == BOX_EV_FAULT_CLEARED) {
        enter(fsm, out, BOX_LOCKED, BOX_SCREEN_IDLE, now_ms);
    }
}

box_actions_t box_fsm_handle(box_fsm_t *fsm, box_event_t ev, uint32_t now_ms) {
    box_actions_t out = {0};
    out.screen = fsm->screen;

    //events that behave the same in every state
    switch (ev.type) {
    case BOX_EV_FAULT:
        wipe_code(fsm);
        enter(fsm, &out, BOX_ERROR, BOX_SCREEN_ERROR, now_ms);
        return out;
    case BOX_EV_LINK_UP:
    case BOX_EV_LINK_DOWN:
        fsm->mode = ev.type == BOX_EV_LINK_UP ? BOX_MODE_ONLINE : BOX_MODE_DEGRADED;
        if (fsm->state == BOX_LOCKED && fsm->screen == BOX_SCREEN_IDLE) {
            set_screen(fsm, &out, BOX_SCREEN_IDLE);
        }
        return out;
    case BOX_EV_GRANTED:
        if (can_unlock(fsm->state)) {
            start_unlock(fsm, &out, now_ms);
        } else {
            out.unlock_rejected = true;
        }
        return out;
    case BOX_EV_DENIED:
        on_denied(fsm, &out, false, now_ms);
        return out;
    case BOX_EV_LOCKED_OUT:
        on_denied(fsm, &out, true, now_ms);
        return out;
    default:
        break;
    }

    switch (fsm->state) {
    case BOX_LOCKED:
        on_locked(fsm, ev, &out, now_ms);
        break;
    case BOX_INPUT:
        on_input(fsm, ev, &out, now_ms);
        break;
    case BOX_VALIDATING:
        on_validating(fsm, ev, &out, now_ms);
        break;
    case BOX_UNLOCKING:
        on_unlocking(fsm, ev, &out, now_ms);
        break;
    case BOX_WAITING_DOOR_OPEN:
        on_waiting_door_open(fsm, ev, &out, now_ms);
        break;
    case BOX_WAITING_KEY_EVENT:
        on_waiting_key(fsm, ev, &out, now_ms);
        break;
    case BOX_WAITING_DOOR_CLOSE:
        on_waiting_door_close(fsm, ev, &out, now_ms);
        break;
    case BOX_LOCKOUT:
        on_lockout(fsm, ev, &out, now_ms);
        break;
    case BOX_ERROR:
        on_error(fsm, ev, &out, now_ms);
        break;
    }
    return out;
}

bool box_fsm_accepts_card(const box_fsm_t *fsm) {
    return fsm->state == BOX_LOCKED || fsm->state == BOX_INPUT;
}

size_t box_fsm_take_code(box_fsm_t *fsm, char *out, size_t out_size) {
    size_t len = fsm->code_len;
    if (out == NULL || out_size <= len) {
        wipe_code(fsm);
        return 0;
    }
    memcpy(out, fsm->code, len);
    out[len] = '\0';
    wipe_code(fsm);
    return len;
}

bool box_fsm_checks_locally(const box_fsm_t *fsm) {
    return fsm->state == BOX_VALIDATING && fsm->local_check;
}

box_state_t box_fsm_state(const box_fsm_t *fsm) {
    return fsm->state;
}

box_mode_t box_fsm_mode(const box_fsm_t *fsm) {
    return fsm->mode;
}

box_screen_t box_fsm_screen(const box_fsm_t *fsm) {
    return fsm->screen;
}

size_t box_fsm_code_len(const box_fsm_t *fsm) {
    return fsm->code_len;
}

uint32_t box_fsm_lockout_left_s(const box_fsm_t *fsm, uint32_t now_ms) {
    uint32_t passed = elapsed(fsm, now_ms);
    if (fsm->state != BOX_LOCKOUT || passed >= fsm->cfg.lockout_ms) {
        return 0;
    }
    uint32_t left_ms = fsm->cfg.lockout_ms - passed;
    return left_ms / 1000 + (left_ms % 1000 != 0);
}

const char *box_state_name(box_state_t state) {
    static const char *names[] = {
        "LOCKED", "INPUT", "VALIDATING", "UNLOCKING", "WAITING_DOOR_OPEN",
        "WAITING_KEY_EVENT", "WAITING_DOOR_CLOSE", "LOCKOUT", "ERROR",
    };
    return (unsigned)state < sizeof(names) / sizeof(names[0]) ? names[state] : "UNKNOWN";
}

const char *box_screen_name(box_screen_t screen) {
    static const char *names[] = {
        "IDLE", "INPUT", "WAIT", "OPEN", "TAKE_OR_RETURN_KEY", "CLOSE_DOOR",
        "DENIED", "INVALID_CODE", "NO_RESPONSE", "LOCKED_OUT", "CARD_OFFLINE", "CARD_DENIED", "ERROR",
    };
    return (unsigned)screen < sizeof(names) / sizeof(names[0]) ? names[screen] : "UNKNOWN";
}
