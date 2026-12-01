#ifndef CANVAS_H
#define CANVAS_H

#include <stdbool.h>
#include <stdint.h>

#define CANVAS_WIDTH 128
#define CANVAS_HEIGHT 64
#define CANVAS_SIZE (CANVAS_WIDTH * CANVAS_HEIGHT / 8)

//one bit per pixel in the ssd1306 page layout, each byte is a vertical strip of 8 pixels
typedef struct {
    uint8_t data[CANVAS_SIZE];
} canvas_t;

void canvas_clear(canvas_t *canvas);

//pixels outside the canvas are ignored
void canvas_set(canvas_t *canvas, int x, int y);
bool canvas_get(const canvas_t *canvas, int x, int y);

void canvas_hline(canvas_t *canvas, int y);

void canvas_text(canvas_t *canvas, int x, int y, const char *text, int scale);
void canvas_text_centered(canvas_t *canvas, int y, const char *text, int scale);

int canvas_text_width(const char *text, int scale);

#endif
