#ifndef FONT5X7_H
#define FONT5X7_H

#include <stdint.h>

#define FONT_WIDTH 5
#define FONT_HEIGHT 7

//five columns with the top row in bit 0, null when the character has no glyph
const uint8_t *font5x7_glyph(char c);

#endif
