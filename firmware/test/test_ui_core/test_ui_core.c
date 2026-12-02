#include <string.h>
#include <unity.h>

#include "canvas.h"
#include "font5x7.h"
#include "screen_view.h"

static screen_view_t view;
static screen_text_t text;

void setUp(void) {
    memset(&view, 0, sizeof(view));
    view.screen = BOX_SCREEN_IDLE;
    view.mode = BOX_MODE_DEGRADED;
}

void tearDown(void) {
}

static void test_pixels_use_the_page_layout(void) {
    canvas_t canvas;
    canvas_clear(&canvas);
    canvas_set(&canvas, 3, 10);
    TEST_ASSERT_EQUAL_HEX8(0x04, canvas.data[CANVAS_WIDTH + 3]);
    TEST_ASSERT_TRUE(canvas_get(&canvas, 3, 10));
    TEST_ASSERT_FALSE(canvas_get(&canvas, 3, 11));
}

static void test_pixels_outside_are_ignored(void) {
    canvas_t canvas;
    canvas_t empty;
    canvas_clear(&canvas);
    canvas_clear(&empty);
    canvas_set(&canvas, -1, 0);
    canvas_set(&canvas, CANVAS_WIDTH, 0);
    canvas_set(&canvas, 0, -1);
    canvas_set(&canvas, 0, CANVAS_HEIGHT);
    canvas_text(&canvas, 200, 70, "A", 2);
    TEST_ASSERT_EQUAL_MEMORY(empty.data, canvas.data, CANVAS_SIZE);
    TEST_ASSERT_FALSE(canvas_get(&canvas, -1, 0));
}

static void test_scaled_text_doubles_every_pixel(void) {
    canvas_t canvas;
    canvas_clear(&canvas);
    canvas_text(&canvas, 0, 0, "I", 2);
    //the middle column of the letter is full height
    TEST_ASSERT_TRUE(canvas_get(&canvas, 4, 0));
    TEST_ASSERT_TRUE(canvas_get(&canvas, 5, 13));
    TEST_ASSERT_FALSE(canvas_get(&canvas, 5, 14));
    TEST_ASSERT_EQUAL_INT(10, canvas_text_width("I", 2));
}

static void test_every_screen_fits_and_has_glyphs(void) {
    for (int s = BOX_SCREEN_IDLE; s <= BOX_SCREEN_ERROR; s++) {
        view.screen = (box_screen_t)s;
        view.code_len = 3;
        screen_view_text(&view, &text);
        TEST_ASSERT_TRUE(strlen(text.title) > 0);
        TEST_ASSERT_TRUE(canvas_text_width(text.title, 2) <= CANVAS_WIDTH);
        TEST_ASSERT_TRUE(canvas_text_width(text.hint, 1) <= CANVAS_WIDTH);
        TEST_ASSERT_TRUE(canvas_text_width(text.status, 1) <= CANVAS_WIDTH);
        const char *parts[] = {text.status, text.title, text.hint};
        for (size_t p = 0; p < 3; p++) {
            for (const char *c = parts[p]; *c != '\0'; c++) {
                TEST_ASSERT_NOT_NULL_MESSAGE(font5x7_glyph(*c), parts[p]);
            }
        }
    }
}

static void test_input_shows_only_asterisks(void) {
    view.screen = BOX_SCREEN_INPUT;
    view.code_len = 4;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("****", text.title);
    TEST_ASSERT_EQUAL_STRING("4/6  #:OK  *:STERGE", text.hint);
}

//stage 7: offline a backup code has 8 digits, online the limit stays 6
static void test_input_never_overflows(void) {
    view.screen = BOX_SCREEN_INPUT;
    view.code_len = 200;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("********", text.title);
    TEST_ASSERT_EQUAL_STRING("8/8  #:OK  *:STERGE", text.hint);
    view.mode = BOX_MODE_ONLINE;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("******", text.title);
    TEST_ASSERT_EQUAL_STRING("6/6  #:OK  *:STERGE", text.hint);
}

static void test_backup_code_input_offline(void) {
    view.screen = BOX_SCREEN_INPUT;
    view.code_len = 7;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("*******", text.title);
    TEST_ASSERT_EQUAL_STRING("7/8  #:OK  *:STERGE", text.hint);
    view.screen = BOX_SCREEN_INVALID_CODE;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("COD DE 6 SAU 8 CIFRE", text.hint);
    TEST_ASSERT_TRUE(canvas_text_width(text.hint, 1) <= CANVAS_WIDTH);
    view.mode = BOX_MODE_ONLINE;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("CODUL ARE 6 CIFRE", text.hint);
}

static void test_status_bar_shows_mode_and_links(void) {
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("DEGRADED WIFI- MQTT-", text.status);
    view.mode = BOX_MODE_ONLINE;
    view.wifi_up = true;
    view.mqtt_up = true;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("ONLINE   WIFI+ MQTT+", text.status);
}

static void test_unknown_screen_shows_the_error(void) {
    view.screen = (box_screen_t)99;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("EROARE", text.title);
}

static void test_render_draws_the_bar_and_the_title(void) {
    canvas_t canvas;
    screen_view_render(&view, &canvas);
    TEST_ASSERT_TRUE(canvas_get(&canvas, 0, 10));
    TEST_ASSERT_TRUE(canvas_get(&canvas, CANVAS_WIDTH - 1, 10));
    int lit = 0;
    for (int x = 0; x < CANVAS_WIDTH; x++) {
        for (int y = 22; y < 36; y++) {
            lit += canvas_get(&canvas, x, y);
        }
    }
    TEST_ASSERT_TRUE(lit > 100);
}

static void test_equal_compares_every_field(void) {
    screen_view_t other = view;
    TEST_ASSERT_TRUE(screen_view_equal(&view, &other));
    other.mqtt_up = true;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &other));
    other = view;
    other.code_len = 1;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &other));
}

static void test_missing_reader_is_shown_only_when_idle(void) {
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("", text.note);
    view.rfid_missing = true;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("CITITOR CARD ABSENT", text.note);
    TEST_ASSERT_TRUE(canvas_text_width(text.note, 1) <= CANVAS_WIDTH);
    for (const char *c = text.note; *c != '\0'; c++) {
        TEST_ASSERT_NOT_NULL(font5x7_glyph(*c));
    }
    //the keypad hint stays
    TEST_ASSERT_EQUAL_STRING("INTRODU CODUL", text.hint);
    view.screen = BOX_SCREEN_INPUT;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("", text.note);
}

static void test_missing_reader_redraws(void) {
    screen_view_t other = view;
    other.rfid_missing = true;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &other));
    canvas_t without;
    canvas_t with;
    screen_view_render(&view, &without);
    screen_view_render(&other, &with);
    TEST_ASSERT_TRUE(memcmp(without.data, with.data, CANVAS_SIZE) != 0);
}

static void test_card_screens(void) {
    view.screen = BOX_SCREEN_CARD_OFFLINE;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("FOLOSESTE UN COD", text.hint);
    view.screen = BOX_SCREEN_CARD_DENIED;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("CARD NEACCEPTAT", text.hint);
}

static void assert_fits(const screen_text_t *t) {
    TEST_ASSERT_TRUE(canvas_text_width(t->title, 2) <= CANVAS_WIDTH);
    TEST_ASSERT_TRUE(canvas_text_width(t->note, 1) <= CANVAS_WIDTH);
    TEST_ASSERT_TRUE(canvas_text_width(t->hint, 1) <= CANVAS_WIDTH);
    const char *parts[] = {t->title, t->note, t->hint};
    for (size_t p = 0; p < 3; p++) {
        for (const char *c = parts[p]; *c != '\0'; c++) {
            TEST_ASSERT_NOT_NULL_MESSAGE(font5x7_glyph(*c), parts[p]);
        }
    }
}

static void expect_mmss(uint32_t seconds, const char *expected) {
    char out[SCREEN_MMSS_LEN + 1];
    screen_format_mmss(seconds, out);
    TEST_ASSERT_EQUAL_STRING(expected, out);
}

static void test_countdown_format_at_the_edges(void) {
    expect_mmss(300, "05:00");
    expect_mmss(299, "04:59");
    expect_mmss(272, "04:32");
    expect_mmss(61, "01:01");
    expect_mmss(60, "01:00");
    expect_mmss(59, "00:59");
    expect_mmss(1, "00:01");
    expect_mmss(0, "00:00");
    expect_mmss(99 * 60 + 59, "99:59");
    expect_mmss(100 * 60, "99:59");
    expect_mmss(UINT32_MAX, "99:59");
}

static void test_lockout_screen_counts_down(void) {
    view.screen = BOX_SCREEN_LOCKED_OUT;
    view.lockout_left_s = 272;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("BLOCAT", text.title);
    TEST_ASSERT_EQUAL_STRING("ASTEAPTA 04:32", text.note);
    TEST_ASSERT_EQUAL_STRING("PREA MULTE INCERCARI", text.hint);
    assert_fits(&text);
    //same text online
    view.mode = BOX_MODE_ONLINE;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("ASTEAPTA 04:32", text.note);
    //every second is a new view, so the display redraws
    screen_view_t next = view;
    next.lockout_left_s = 271;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &next));
    canvas_t before;
    canvas_t after;
    screen_view_render(&view, &before);
    screen_view_render(&next, &after);
    TEST_ASSERT_TRUE(memcmp(before.data, after.data, CANVAS_SIZE) != 0);
}

static void test_clock_state_from_boot(void) {
    TEST_ASSERT_EQUAL(SCREEN_CLOCK_STARTING, screen_clock_state(false, 0));
    TEST_ASSERT_EQUAL(SCREEN_CLOCK_STARTING, screen_clock_state(false, SCREEN_CLOCK_WAIT_MS - 1));
    TEST_ASSERT_EQUAL(SCREEN_CLOCK_MISSING, screen_clock_state(false, SCREEN_CLOCK_WAIT_MS));
    TEST_ASSERT_EQUAL(SCREEN_CLOCK_MISSING, screen_clock_state(false, UINT32_MAX));
    //a sync clears both on its own, also a late one
    TEST_ASSERT_EQUAL(SCREEN_CLOCK_OK, screen_clock_state(true, 0));
    TEST_ASSERT_EQUAL(SCREEN_CLOCK_OK, screen_clock_state(true, 10 * SCREEN_CLOCK_WAIT_MS));
}

static void test_startup_screens_replace_only_the_idle_screen(void) {
    view.clock = SCREEN_CLOCK_STARTING;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("SMARTKEY", text.title);
    TEST_ASSERT_EQUAL_STRING("SE PORNESTE...", text.hint);
    assert_fits(&text);
    view.clock = SCREEN_CLOCK_MISSING;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("FARA ORA", text.title);
    TEST_ASSERT_EQUAL_STRING("CODURI OFFLINE OPRITE", text.hint);
    assert_fits(&text);
    view.clock = SCREEN_CLOCK_OK;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("SMARTKEY", text.title);
    TEST_ASSERT_EQUAL_STRING("INTRODU CODUL", text.hint);
    //the keypad keeps working: typing shows the input screen whatever the clock
    view.clock = SCREEN_CLOCK_MISSING;
    view.screen = BOX_SCREEN_INPUT;
    view.code_len = 2;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("**", text.title);
    view.screen = BOX_SCREEN_DENIED;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("REFUZAT", text.title);
}

static void test_startup_change_redraws(void) {
    screen_view_t other = view;
    other.clock = SCREEN_CLOCK_STARTING;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &other));
    other.clock = SCREEN_CLOCK_MISSING;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &other));
}

//stage 8: the supply state takes the note line of the idle screen
static void test_power_lost_on_the_idle_screen(void) {
    view.power_lost = true;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("FARA CURENT", text.note);
    TEST_ASSERT_EQUAL_STRING("SMARTKEY", text.title);
    TEST_ASSERT_EQUAL_STRING("INTRODU CODUL", text.hint);
    assert_fits(&text);
    //also next to the startup and missing clock screens
    view.clock = SCREEN_CLOCK_MISSING;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("FARA CURENT", text.note);
    TEST_ASSERT_EQUAL_STRING("FARA ORA", text.title);
}

static void test_battery_low_on_the_idle_screen(void) {
    view.battery_low = true;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("BATERIE SLABA", text.note);
    assert_fits(&text);
    view.power_lost = true;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("FARA CURENT BAT SLABA", text.note);
    assert_fits(&text);
}

static void test_power_ok_shows_nothing(void) {
    //no battery configured means battery_low is never set, so no battery line
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("", text.note);
    view.mode = BOX_MODE_ONLINE;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("", text.note);
}

static void test_power_note_wins_over_the_missing_reader(void) {
    view.rfid_missing = true;
    view.power_lost = true;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("FARA CURENT", text.note);
    view.power_lost = false;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("CITITOR CARD ABSENT", text.note);
}

static void test_power_note_only_when_idle(void) {
    view.power_lost = true;
    view.battery_low = true;
    view.screen = BOX_SCREEN_INPUT;
    view.code_len = 3;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("", text.note);
    TEST_ASSERT_EQUAL_STRING("***", text.title);
    view.screen = BOX_SCREEN_LOCKED_OUT;
    view.lockout_left_s = 60;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("ASTEAPTA 01:00", text.note);
    view.screen = BOX_SCREEN_OPEN;
    screen_view_text(&view, &text);
    TEST_ASSERT_EQUAL_STRING("", text.note);
    TEST_ASSERT_EQUAL_STRING("OK", text.title);
}

static void test_power_change_redraws(void) {
    screen_view_t other = view;
    other.power_lost = true;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &other));
    other = view;
    other.battery_low = true;
    TEST_ASSERT_FALSE(screen_view_equal(&view, &other));
    canvas_t without;
    canvas_t with;
    other.power_lost = true;
    screen_view_render(&view, &without);
    screen_view_render(&other, &with);
    TEST_ASSERT_TRUE(memcmp(without.data, with.data, CANVAS_SIZE) != 0);
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_power_lost_on_the_idle_screen);
    RUN_TEST(test_battery_low_on_the_idle_screen);
    RUN_TEST(test_power_ok_shows_nothing);
    RUN_TEST(test_power_note_wins_over_the_missing_reader);
    RUN_TEST(test_power_note_only_when_idle);
    RUN_TEST(test_power_change_redraws);
    RUN_TEST(test_countdown_format_at_the_edges);
    RUN_TEST(test_lockout_screen_counts_down);
    RUN_TEST(test_clock_state_from_boot);
    RUN_TEST(test_startup_screens_replace_only_the_idle_screen);
    RUN_TEST(test_startup_change_redraws);
    RUN_TEST(test_pixels_use_the_page_layout);
    RUN_TEST(test_pixels_outside_are_ignored);
    RUN_TEST(test_scaled_text_doubles_every_pixel);
    RUN_TEST(test_every_screen_fits_and_has_glyphs);
    RUN_TEST(test_input_shows_only_asterisks);
    RUN_TEST(test_input_never_overflows);
    RUN_TEST(test_backup_code_input_offline);
    RUN_TEST(test_status_bar_shows_mode_and_links);
    RUN_TEST(test_unknown_screen_shows_the_error);
    RUN_TEST(test_render_draws_the_bar_and_the_title);
    RUN_TEST(test_equal_compares_every_field);
    RUN_TEST(test_missing_reader_is_shown_only_when_idle);
    RUN_TEST(test_missing_reader_redraws);
    RUN_TEST(test_card_screens);
    return UNITY_END();
}
