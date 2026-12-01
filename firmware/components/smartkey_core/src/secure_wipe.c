#include "secure_wipe.h"

void secure_wipe(void *data, size_t size) {
    volatile unsigned char *p = (volatile unsigned char *)data;
    while (size--) {
        *p++ = 0;
    }
}
