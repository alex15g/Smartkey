#include <string.h>
#include <unity.h>

#include "box_fsm.h"

static box_fsm_t fsm;
static box_fsm_config_t cfg;
static uint32_t now;

void setUp(void) {
    cfg = box_fsm_default_config();
    now = 1000;
    box_fsm_init(&fsm, &cfg, now);
    box_fsm_handle(&fsm, (box_event_t){.type = BOX_EV_LINK_UP}, now);
}

void tearDown(void) {
}

static box_actions_t send(box_event_type_t type) {
    return box_fsm_handle(&fsm, (box_event_t){.type = type}, now);
}

static box_actions_t press(char key) {
    return box_fsm_handle(&fsm, (box_event_t){.type = BOX_EV_KEY, .key = key}, now);
}

static box_actions_t wait_ms(uint32_t ms) {
    now += ms;
    return send(BOX_EV_TICK);
}

static box_actions_t type_and_submit(const char *code) {
    for (size_t i = 0; code[i] != '\0'; i++) {
        press(code[i]);
    }
    return press('#');
}

static void test_starts_locked_and_degraded(void) {
    box_fsm_t fresh;
    box_fsm_init(&fresh, &cfg, 0);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fresh));
    TEST_ASSERT_EQUAL(BOX_MODE_DEGRADED, box_fsm_mode(&fresh));
}

static void test_six_digits_and_hash_submit_the_code(void) {
    box_actions_t a = type_and_submit("123456");
    TEST_ASSERT_TRUE(a.submit_code);
    TEST_ASSERT_EQUAL(BOX_VALIDATING, box_fsm_state(&fsm));

    char code[BOX_CODE_LEN + 1];
    TEST_ASSERT_EQUAL_UINT(6, box_fsm_take_code(&fsm, code, sizeof(code)));
    TEST_ASSERT_EQUAL_STRING("123456", code);
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
    TEST_ASSERT_EQUAL_STRING("", fsm.code);
}

static void test_short_code_is_refused(void) {
    box_actions_t a = type_and_submit("123");
    TEST_ASSERT_FALSE(a.submit_code);
    TEST_ASSERT_TRUE(a.beep_error);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL(BOX_SCREEN_INVALID_CODE, a.screen);
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
}

static void test_seventh_digit_is_ignored(void) {
    for (int i = 0; i < 6; i++) {
        press('1');
    }
    box_actions_t a = press('2');
    TEST_ASSERT_TRUE(a.beep_error);
    TEST_ASSERT_EQUAL_UINT(6, box_fsm_code_len(&fsm));
}

static void test_star_clears_the_input(void) {
    press('1');
    press('2');
    press('*');
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
}

static void test_input_times_out_from_the_last_key(void) {
    press('1');
    wait_ms(cfg.input_timeout_ms - 1);
    press('2');
    wait_ms(cfg.input_timeout_ms - 1);
    TEST_ASSERT_EQUAL(BOX_INPUT, box_fsm_state(&fsm));
    wait_ms(1);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
}

static void test_no_answer_returns_to_locked(void) {
    type_and_submit("123456");
    box_actions_t a = wait_ms(cfg.validate_timeout_ms);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL(BOX_SCREEN_NO_RESPONSE, a.screen);
    TEST_ASSERT_FALSE(a.pulse_lock);
}

static void test_full_unlock_cycle(void) {
    type_and_submit("123456");
    box_actions_t a = send(BOX_EV_GRANTED);
    TEST_ASSERT_TRUE(a.pulse_lock);
    TEST_ASSERT_EQUAL(BOX_UNLOCKING, box_fsm_state(&fsm));

    wait_ms(cfg.pulse_ms);
    TEST_ASSERT_EQUAL(BOX_WAITING_DOOR_OPEN, box_fsm_state(&fsm));
    send(BOX_EV_DOOR_OPENED);
    TEST_ASSERT_EQUAL(BOX_WAITING_KEY_EVENT, box_fsm_state(&fsm));
    send(BOX_EV_KEY_REMOVED);
    TEST_ASSERT_EQUAL(BOX_WAITING_DOOR_CLOSE, box_fsm_state(&fsm));
    send(BOX_EV_DOOR_CLOSED);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
}

static void test_door_opened_during_pulse(void) {
    send(BOX_EV_GRANTED);
    send(BOX_EV_DOOR_OPENED);
    TEST_ASSERT_EQUAL(BOX_WAITING_KEY_EVENT, box_fsm_state(&fsm));
}

static void test_door_never_opened(void) {
    send(BOX_EV_GRANTED);
    wait_ms(cfg.pulse_ms);
    wait_ms(cfg.door_open_timeout_ms);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
}

static void test_key_event_timeout_asks_to_close(void) {
    send(BOX_EV_GRANTED);
    send(BOX_EV_DOOR_OPENED);
    wait_ms(cfg.key_event_timeout_ms);
    TEST_ASSERT_EQUAL(BOX_WAITING_DOOR_CLOSE, box_fsm_state(&fsm));
}

static void test_unlock_refused_while_door_is_open(void) {
    send(BOX_EV_GRANTED);
    send(BOX_EV_DOOR_OPENED);
    box_actions_t a = send(BOX_EV_GRANTED);
    TEST_ASSERT_FALSE(a.pulse_lock);
    TEST_ASSERT_TRUE(a.unlock_rejected);
}

static void test_repeated_denials_lock_out(void) {
    for (int i = 0; i < cfg.max_denials - 1; i++) {
        type_and_submit("000000");
        send(BOX_EV_DENIED);
        TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    }
    type_and_submit("000000");
    box_actions_t a = send(BOX_EV_DENIED);
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL(BOX_SCREEN_LOCKED_OUT, a.screen);

    press('1');
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
    wait_ms(cfg.lockout_ms);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL(0, fsm.denials);
}

static void test_backend_lockout(void) {
    type_and_submit("000000");
    send(BOX_EV_LOCKED_OUT);
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
}

static void test_denial_outside_validation_is_ignored(void) {
    box_actions_t a = send(BOX_EV_DENIED);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_FALSE(a.beep_error);
}

static void test_grant_resets_denials(void) {
    type_and_submit("000000");
    send(BOX_EV_DENIED);
    send(BOX_EV_GRANTED);
    TEST_ASSERT_EQUAL(0, fsm.denials);
}

static void test_fault_blocks_unlock_until_cleared(void) {
    send(BOX_EV_FAULT);
    TEST_ASSERT_EQUAL(BOX_ERROR, box_fsm_state(&fsm));
    box_actions_t a = send(BOX_EV_GRANTED);
    TEST_ASSERT_FALSE(a.pulse_lock);
    TEST_ASSERT_TRUE(a.unlock_rejected);
    send(BOX_EV_FAULT_CLEARED);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
}

static void test_card_is_refused_offline(void) {
    send(BOX_EV_LINK_DOWN);
    box_actions_t a = send(BOX_EV_CARD);
    TEST_ASSERT_FALSE(a.submit_card);
    TEST_ASSERT_EQUAL(BOX_SCREEN_CARD_OFFLINE, a.screen);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
}

static void test_card_is_submitted_online(void) {
    box_actions_t a = send(BOX_EV_CARD);
    TEST_ASSERT_TRUE(a.submit_card);
    TEST_ASSERT_EQUAL(BOX_VALIDATING, box_fsm_state(&fsm));
}

static void test_card_offline_gives_a_beep(void) {
    send(BOX_EV_LINK_DOWN);
    TEST_ASSERT_TRUE(send(BOX_EV_CARD).beep_error);
    box_actions_t a = wait_ms(cfg.message_ms);
    TEST_ASSERT_EQUAL(BOX_SCREEN_IDLE, a.screen);
}

static void test_card_grant_opens_like_a_code(void) {
    send(BOX_EV_CARD);
    box_actions_t a = send(BOX_EV_GRANTED);
    TEST_ASSERT_TRUE(a.pulse_lock);
    TEST_ASSERT_EQUAL(BOX_UNLOCKING, box_fsm_state(&fsm));
}

static void test_card_without_answer_returns_to_locked(void) {
    send(BOX_EV_CARD);
    box_actions_t a = wait_ms(cfg.validate_timeout_ms);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL(BOX_SCREEN_NO_RESPONSE, a.screen);
}

static void test_denied_cards_never_lock_out(void) {
    for (int i = 0; i < 3 * cfg.max_denials; i++) {
        send(BOX_EV_CARD);
        box_actions_t a = send(BOX_EV_DENIED);
        TEST_ASSERT_TRUE(a.beep_error);
        TEST_ASSERT_EQUAL(BOX_SCREEN_CARD_DENIED, a.screen);
        TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    }
    TEST_ASSERT_EQUAL(0, fsm.denials);
}

static void test_codes_still_lock_out_after_a_card(void) {
    send(BOX_EV_CARD);
    send(BOX_EV_DENIED);
    for (int i = 0; i < cfg.max_denials; i++) {
        type_and_submit("000000");
        send(BOX_EV_DENIED);
    }
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
}

static void test_backend_lockout_for_a_card_is_kept(void) {
    send(BOX_EV_CARD);
    send(BOX_EV_LOCKED_OUT);
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
}

static void test_card_wipes_a_half_typed_code(void) {
    press('1');
    press('2');
    TEST_ASSERT_TRUE(send(BOX_EV_CARD).submit_card);
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
}

static void test_card_is_ignored_while_busy(void) {
    TEST_ASSERT_TRUE(box_fsm_accepts_card(&fsm));
    press('1');
    TEST_ASSERT_TRUE(box_fsm_accepts_card(&fsm));
    press('*');
    type_and_submit("123456");
    TEST_ASSERT_FALSE(box_fsm_accepts_card(&fsm));
    TEST_ASSERT_FALSE(send(BOX_EV_CARD).submit_card);
    send(BOX_EV_GRANTED);
    TEST_ASSERT_FALSE(box_fsm_accepts_card(&fsm));
    TEST_ASSERT_FALSE(send(BOX_EV_CARD).submit_card);
}

static void test_card_is_ignored_in_lockout(void) {
    type_and_submit("000000");
    send(BOX_EV_LOCKED_OUT);
    TEST_ASSERT_FALSE(box_fsm_accepts_card(&fsm));
    TEST_ASSERT_FALSE(send(BOX_EV_CARD).submit_card);
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
}

static void test_message_returns_to_idle(void) {
    type_and_submit("12");
    box_actions_t a = wait_ms(cfg.message_ms);
    TEST_ASSERT_TRUE(a.screen_changed);
    TEST_ASSERT_EQUAL(BOX_SCREEN_IDLE, a.screen);
}

static void test_timeouts_survive_counter_wrap(void) {
    now = UINT32_MAX - 10;
    box_fsm_init(&fsm, &cfg, now);
    press('1');
    wait_ms(100);
    TEST_ASSERT_EQUAL(BOX_INPUT, box_fsm_state(&fsm));
    wait_ms(cfg.input_timeout_ms);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
}

static void test_online_code_is_checked_by_the_backend(void) {
    type_and_submit("123456");
    TEST_ASSERT_FALSE(box_fsm_checks_locally(&fsm));
}

static void test_offline_backup_code_has_eight_digits(void) {
    send(BOX_EV_LINK_DOWN);
    for (int i = 0; i < BOX_CODE_MAX; i++) {
        TEST_ASSERT_FALSE(press('1').beep_error);
    }
    TEST_ASSERT_TRUE(press('2').beep_error);
    TEST_ASSERT_EQUAL_UINT(BOX_CODE_MAX, box_fsm_code_len(&fsm));
    box_actions_t a = press('#');
    TEST_ASSERT_TRUE(a.submit_code);
    TEST_ASSERT_TRUE(box_fsm_checks_locally(&fsm));

    char code[BOX_CODE_MAX + 1];
    TEST_ASSERT_EQUAL_UINT(BOX_CODE_MAX, box_fsm_take_code(&fsm, code, sizeof(code)));
    TEST_ASSERT_EQUAL_STRING("11111111", code);
    TEST_ASSERT_EQUAL_STRING("", fsm.code);
}

static void test_offline_six_digits_are_checked_locally(void) {
    send(BOX_EV_LINK_DOWN);
    TEST_ASSERT_TRUE(type_and_submit("123456").submit_code);
    TEST_ASSERT_TRUE(box_fsm_checks_locally(&fsm));
}

static void test_offline_seven_digits_are_refused(void) {
    send(BOX_EV_LINK_DOWN);
    box_actions_t a = type_and_submit("1234567");
    TEST_ASSERT_FALSE(a.submit_code);
    TEST_ASSERT_EQUAL(BOX_SCREEN_INVALID_CODE, a.screen);
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
}

static void test_eight_digits_are_refused_when_the_link_comes_back(void) {
    send(BOX_EV_LINK_DOWN);
    for (int i = 0; i < BOX_CODE_MAX; i++) {
        press('1');
    }
    send(BOX_EV_LINK_UP);
    box_actions_t a = press('#');
    TEST_ASSERT_FALSE(a.submit_code);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
}

static void test_local_check_has_its_own_timeout(void) {
    send(BOX_EV_LINK_DOWN);
    type_and_submit("12345678");
    wait_ms(cfg.validate_timeout_ms);
    TEST_ASSERT_EQUAL(BOX_VALIDATING, box_fsm_state(&fsm));
    box_actions_t a = wait_ms(cfg.offline_validate_timeout_ms - cfg.validate_timeout_ms);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL(BOX_SCREEN_NO_RESPONSE, a.screen);
    TEST_ASSERT_FALSE(a.pulse_lock);
    //a late result must find nothing waiting for it
    TEST_ASSERT_FALSE(box_fsm_checks_locally(&fsm));
}

static void test_local_grant_opens(void) {
    send(BOX_EV_LINK_DOWN);
    type_and_submit("12345678");
    box_actions_t a = send(BOX_EV_GRANTED);
    TEST_ASSERT_TRUE(a.pulse_lock);
    TEST_ASSERT_EQUAL(BOX_UNLOCKING, box_fsm_state(&fsm));
    TEST_ASSERT_FALSE(box_fsm_checks_locally(&fsm));
}

static void test_local_refusals_lock_out(void) {
    send(BOX_EV_LINK_DOWN);
    for (int i = 0; i < cfg.max_denials - 1; i++) {
        type_and_submit("00000000");
        send(BOX_EV_DENIED);
        TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    }
    type_and_submit("00000000");
    box_actions_t a = send(BOX_EV_DENIED);
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL(BOX_SCREEN_LOCKED_OUT, a.screen);
    //no code is taken during the lockout
    TEST_ASSERT_FALSE(type_and_submit("12345678").submit_code);
}

static void test_card_is_refused_while_typing_offline(void) {
    send(BOX_EV_LINK_DOWN);
    press('1');
    box_actions_t a = send(BOX_EV_CARD);
    TEST_ASSERT_FALSE(a.submit_card);
    TEST_ASSERT_EQUAL(BOX_SCREEN_CARD_OFFLINE, a.screen);
    TEST_ASSERT_EQUAL_UINT(0, box_fsm_code_len(&fsm));
}

static void lock_out(const char *code) {
    for (int i = 0; i < cfg.max_denials; i++) {
        type_and_submit(code);
        send(BOX_EV_DENIED);
    }
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
}

static void check_countdown(void) {
    TEST_ASSERT_EQUAL_UINT32(300, box_fsm_lockout_left_s(&fsm, now));
    TEST_ASSERT_EQUAL_UINT32(300, box_fsm_lockout_left_s(&fsm, now + 1));
    TEST_ASSERT_EQUAL_UINT32(299, box_fsm_lockout_left_s(&fsm, now + 1000));
    TEST_ASSERT_EQUAL_UINT32(61, box_fsm_lockout_left_s(&fsm, now + 239000));
    TEST_ASSERT_EQUAL_UINT32(60, box_fsm_lockout_left_s(&fsm, now + 240000));
    TEST_ASSERT_EQUAL_UINT32(1, box_fsm_lockout_left_s(&fsm, now + 299999));
    TEST_ASSERT_EQUAL_UINT32(0, box_fsm_lockout_left_s(&fsm, now + 300000));
    //the rules did not change: 5 minutes, then locked again with the counter cleared
    wait_ms(cfg.lockout_ms - 1);
    TEST_ASSERT_EQUAL(BOX_LOCKOUT, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL_UINT32(1, box_fsm_lockout_left_s(&fsm, now));
    wait_ms(1);
    TEST_ASSERT_EQUAL(BOX_LOCKED, box_fsm_state(&fsm));
    TEST_ASSERT_EQUAL_UINT32(0, box_fsm_lockout_left_s(&fsm, now));
    TEST_ASSERT_EQUAL(0, fsm.denials);
}

static void test_lockout_countdown_online(void) {
    TEST_ASSERT_EQUAL_UINT32(0, box_fsm_lockout_left_s(&fsm, now));
    lock_out("000000");
    check_countdown();
}

static void test_lockout_countdown_degraded(void) {
    send(BOX_EV_LINK_DOWN);
    lock_out("00000000");
    check_countdown();
}

static void test_lockout_countdown_survives_counter_wrap(void) {
    now = UINT32_MAX - 1000;
    box_fsm_init(&fsm, &cfg, now);
    lock_out("00000000");
    TEST_ASSERT_EQUAL_UINT32(300, box_fsm_lockout_left_s(&fsm, now));
    TEST_ASSERT_EQUAL_UINT32(298, box_fsm_lockout_left_s(&fsm, now + 2000));
}

static void test_no_countdown_outside_the_lockout(void) {
    type_and_submit("000000");
    TEST_ASSERT_EQUAL_UINT32(0, box_fsm_lockout_left_s(&fsm, now));
    send(BOX_EV_GRANTED);
    TEST_ASSERT_EQUAL_UINT32(0, box_fsm_lockout_left_s(&fsm, now));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_lockout_countdown_online);
    RUN_TEST(test_lockout_countdown_degraded);
    RUN_TEST(test_lockout_countdown_survives_counter_wrap);
    RUN_TEST(test_no_countdown_outside_the_lockout);
    RUN_TEST(test_starts_locked_and_degraded);
    RUN_TEST(test_six_digits_and_hash_submit_the_code);
    RUN_TEST(test_short_code_is_refused);
    RUN_TEST(test_seventh_digit_is_ignored);
    RUN_TEST(test_star_clears_the_input);
    RUN_TEST(test_input_times_out_from_the_last_key);
    RUN_TEST(test_no_answer_returns_to_locked);
    RUN_TEST(test_full_unlock_cycle);
    RUN_TEST(test_door_opened_during_pulse);
    RUN_TEST(test_door_never_opened);
    RUN_TEST(test_key_event_timeout_asks_to_close);
    RUN_TEST(test_unlock_refused_while_door_is_open);
    RUN_TEST(test_repeated_denials_lock_out);
    RUN_TEST(test_backend_lockout);
    RUN_TEST(test_denial_outside_validation_is_ignored);
    RUN_TEST(test_grant_resets_denials);
    RUN_TEST(test_fault_blocks_unlock_until_cleared);
    RUN_TEST(test_card_is_refused_offline);
    RUN_TEST(test_card_is_submitted_online);
    RUN_TEST(test_card_offline_gives_a_beep);
    RUN_TEST(test_card_grant_opens_like_a_code);
    RUN_TEST(test_card_without_answer_returns_to_locked);
    RUN_TEST(test_denied_cards_never_lock_out);
    RUN_TEST(test_codes_still_lock_out_after_a_card);
    RUN_TEST(test_backend_lockout_for_a_card_is_kept);
    RUN_TEST(test_card_wipes_a_half_typed_code);
    RUN_TEST(test_card_is_ignored_while_busy);
    RUN_TEST(test_card_is_ignored_in_lockout);
    RUN_TEST(test_message_returns_to_idle);
    RUN_TEST(test_timeouts_survive_counter_wrap);
    RUN_TEST(test_online_code_is_checked_by_the_backend);
    RUN_TEST(test_offline_backup_code_has_eight_digits);
    RUN_TEST(test_offline_six_digits_are_checked_locally);
    RUN_TEST(test_offline_seven_digits_are_refused);
    RUN_TEST(test_eight_digits_are_refused_when_the_link_comes_back);
    RUN_TEST(test_local_check_has_its_own_timeout);
    RUN_TEST(test_local_grant_opens);
    RUN_TEST(test_local_refusals_lock_out);
    RUN_TEST(test_card_is_refused_while_typing_offline);
    return UNITY_END();
}
