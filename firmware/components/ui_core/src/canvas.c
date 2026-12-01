#include "canvas.h"

#include <stddef.h>
#include <string.h>

#include "font5x7.h"

//one empty column between characters
#define CHAR_STEP (FONT_WIDTH + 1)

static bool inside(int x, int y) {
    return x >= 0 && x < CANVAS_WIDTH && y >= 0 && y < CANVAS_HEIGHT;
}

void canvas_clear(canvas_t *canvas) {
    memset(canvas->data, 0, sizeof(canvas->data));
}

void canvas_set(canvas_t *canvas, int x, int y) {
    if (inside(x, y)) {
        canvas->data[y / 8 * CANVAS_WIDTH + x] |= (uint8_t)(1u << (y % 8));
    }
}

bool canvas_get(const canvas_t *canvas, int x, int y) {
    return inside(x, y) && (canvas->data[y / 8 * CANVAS_WIDTH + x] >> (y % 8) & 1u) != 0;
}

void canvas_hline(canvas_t *canvas, int y) {
    for (int x = 0; x < CANVAS_WIDTH; x++) {
        canvas_set(canvas, x, y);
    }
}

static void draw_glyph(canvas_t *canvas, int x, int y, const uint8_t *columns, int scale) {
    for (int col = 0; col < FONT_WIDTH * scale; col++) {
        for (int row = 0; row < FONT_HEIGHT * scale; row++) {
            if (columns[col / scale] >> (row / scale) & 1) {
                canvas_set(canvas, x + col, y + row);
            }
        }
    }
}

void canvas_text(canvas_t *canvas, int x, int y, const char *text, int scale) {
    for (; *text != '\0'; text++, x += CHAR_STEP * scale) {
        const uint8_t *columns = font5x7_glyph(*text);
        if (columns != NULL) {
            draw_glyph(canvas, x, y, columns, scale);
        }
    }
}

int canvas_text_width(const char *text, int scale) {
    int length = (int)strlen(text);
    return length == 0 ? 0 : (length * CHAR_STEP - 1) * scale;
}

void canvas_text_centered(canvas_t *canvas, int y, const char *text, int scale) {
    canvas_text(canvas, (CANVAS_WIDTH - canvas_text_width(text, scale)) / 2, y, text, scale);
}
