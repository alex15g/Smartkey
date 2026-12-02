#ifndef BOX_FSM_H
#define BOX_FSM_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

//guest codes, checked by the backend
#define BOX_CODE_LEN 6
//backup codes are longer, they are typed only in degraded mode
#define BOX_CODE_MAX 8

typedef enum {
    BOX_LOCKED,
    BOX_INPUT,
    BOX_VALIDATING,
    BOX_UNLOCKING,
    BOX_WAITING_DOOR_OPEN,
    BOX_WAITING_KEY_EVENT,
    BOX_WAITING_DOOR_CLOSE,
    BOX_LOCKOUT,
    BOX_ERROR
} box_state_t;

//the mode is kept apart from the state, a degraded box still runs the same flow
typedef enum {
    BOX_MODE_ONLINE,
    BOX_MODE_DEGRADED
} box_mode_t;

typedef enum {
    BOX_EV_KEY,
    BOX_EV_CARD,
    BOX_EV_TICK,
    BOX_EV_GRANTED,
    BOX_EV_DENIED,
    BOX_EV_LOCKED_OUT,
    BOX_EV_DOOR_OPENED,
    BOX_EV_DOOR_CLOSED,
    BOX_EV_KEY_REMOVED,
    BOX_EV_KEY_RETURNED,
    BOX_EV_LINK_UP,
    BOX_EV_LINK_DOWN,
    BOX_EV_FAULT,
    BOX_EV_FAULT_CLEARED
} box_event_type_t;

typedef struct {
    box_event_type_t type;
    char key;
} box_event_t;

typedef enum {
    BOX_SCREEN_IDLE,
    BOX_SCREEN_INPUT,
    BOX_SCREEN_WAIT,
    BOX_SCREEN_OPEN,
    BOX_SCREEN_TAKE_OR_RETURN_KEY,
    BOX_SCREEN_CLOSE_DOOR,
    BOX_SCREEN_DENIED,
    BOX_SCREEN_INVALID_CODE,
    BOX_SCREEN_NO_RESPONSE,
    BOX_SCREEN_LOCKED_OUT,
    BOX_SCREEN_CARD_OFFLINE,
    BOX_SCREEN_CARD_DENIED,
    BOX_SCREEN_ERROR
} box_screen_t;

//what the app layer must do after an event, the fsm never touches hardware
typedef struct {
    bool pulse_lock;
    bool submit_code;
    bool submit_card;
    bool unlock_rejected;
    bool beep_ok;
    bool beep_error;
    bool screen_changed;
    box_screen_t screen;
} box_actions_t;

typedef struct {
    uint32_t input_timeout_ms;
    uint32_t validate_timeout_ms;
    //a local pbkdf2 check takes seconds for every stored code
    uint32_t offline_validate_timeout_ms;
    uint32_t pulse_ms;
    uint32_t door_open_timeout_ms;
    uint32_t key_event_timeout_ms;
    uint32_t lockout_ms;
    uint32_t message_ms;
    uint8_t max_denials;
} box_fsm_config_t;

typedef struct {
    box_fsm_config_t cfg;
    box_state_t state;
    box_mode_t mode;
    box_screen_t screen;
    char code[BOX_CODE_MAX + 1];
    size_t code_len;
    uint32_t entered_at;
    uint8_t denials;
    //what the backend is checking now
    bool card_pending;
    //the submitted code is checked on the box against the offline list
    bool local_check;
} box_fsm_t;

box_fsm_config_t box_fsm_default_config(void);

//starts locked and degraded, the link comes up later
void box_fsm_init(box_fsm_t *fsm, const box_fsm_config_t *cfg, uint32_t now_ms);

box_actions_t box_fsm_handle(box_fsm_t *fsm, box_event_t event, uint32_t now_ms);

//a card tapped in any other state is ignored
bool box_fsm_accepts_card(const box_fsm_t *fsm);

//copies the submitted code out and wipes it from the fsm, returns its length
size_t box_fsm_take_code(box_fsm_t *fsm, char *out, size_t out_size);

//true while a code submitted in degraded mode waits for the local check
bool box_fsm_checks_locally(const box_fsm_t *fsm);

box_state_t box_fsm_state(const box_fsm_t *fsm);
box_mode_t box_fsm_mode(const box_fsm_t *fsm);
box_screen_t box_fsm_screen(const box_fsm_t *fsm);
size_t box_fsm_code_len(const box_fsm_t *fsm);

//whole seconds left of the lockout rounded up, 0 outside the lockout
uint32_t box_fsm_lockout_left_s(const box_fsm_t *fsm, uint32_t now_ms);

const char *box_state_name(box_state_t state);
const char *box_screen_name(box_screen_t screen);

#endif
