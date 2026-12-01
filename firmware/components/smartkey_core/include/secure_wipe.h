#ifndef SECURE_WIPE_H
#define SECURE_WIPE_H

#include <stddef.h>

//clears memory that held a secret, the compiler cannot drop it
void secure_wipe(void *data, size_t size);

#endif
