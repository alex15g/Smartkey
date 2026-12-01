#ifndef UUID_H
#define UUID_H

#include <stdint.h>

#define UUID_LEN 36

//version 4 uuid from 16 random bytes, the caller provides the randomness
void uuid_v4_format(const uint8_t random[16], char out[UUID_LEN + 1]);

#endif
