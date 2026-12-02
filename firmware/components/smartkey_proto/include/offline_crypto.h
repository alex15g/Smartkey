#ifndef OFFLINE_CRYPTO_H
#define OFFLINE_CRYPTO_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "offline_codes.h"

//the step callback of the faster variants is called after every this many iterations
#define OFFLINE_PBKDF2_STEP 1000

//false stops the derivation, which then fails
typedef bool (*offline_step_fn)(void *arg);

//three implementations of pbkdf2-hmac-sha256 with 32 bytes out, all give the same bytes
//the output is wiped when one fails

//reference, mbedtls_pkcs5_pbkdf2_hmac_ext through the md layer; matches offline_derive_fn
//it hashes both hmac pads again in every iteration and cannot be paused or stopped
bool offline_pbkdf2_sha256(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                           uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]);

//the hmac pads are hashed once, every iteration clones the two mbedtls sha-256 contexts
//the esp32 accelerator cannot resume a saved state, so these clones run in software there
bool offline_pbkdf2_sha256_cloned(const uint8_t *password, size_t password_len, const uint8_t *salt,
                                  size_t salt_len, uint32_t iterations, offline_step_fn step, void *arg,
                                  uint8_t out[OFFLINE_HASH_LEN]);

//the hmac pads are hashed once, every iteration runs two software sha-256 blocks on 32-bit words
//salt_len is at most OFFLINE_SALT_MAX
bool offline_pbkdf2_sha256_words(const uint8_t *password, size_t password_len, const uint8_t *salt,
                                 size_t salt_len, uint32_t iterations, offline_step_fn step, void *arg,
                                 uint8_t out[OFFLINE_HASH_LEN]);

//standard base64 with padding, false when the text is not valid or does not fit
bool offline_base64_decode(const char *text, uint8_t *out, size_t out_size, size_t *out_len);

#endif
