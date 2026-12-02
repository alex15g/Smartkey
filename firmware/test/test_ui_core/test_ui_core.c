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

int main(void) {
    UNITY_BEGIN();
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
