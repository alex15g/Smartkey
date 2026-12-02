#include "offline_crypto.h"

#include <string.h>

#include "mbedtls/base64.h"
#include "mbedtls/md.h"
#include "mbedtls/pkcs5.h"
#include "mbedtls/sha256.h"
#include "secure_wipe.h"

#define BLOCK_LEN 64
#define BLOCK_WORDS 16
#define STATE_WORDS 8
#define INDEX_LEN 4
//the second block of a hash over a 64 byte pad and a 32 byte digest: the digest, 0x80, zeros, the bit length
#define TAIL_PAD_WORD 0x80000000u
#define TAIL_BITS ((BLOCK_LEN + OFFLINE_HASH_LEN) * 8)

//pbkdf2 block index 1, the only block of a 32 byte output
static const uint8_t FIRST_INDEX[INDEX_LEN] = {0, 0, 0, 1};

static const uint32_t IV[STATE_WORDS] = {0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
                                         0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19};

static const uint32_t K[64] = {
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2};

bool offline_pbkdf2_sha256(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                           uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]) {
    if (password == NULL || salt == NULL || out == NULL || iterations < 1) {
        return false;
    }
    int ret = mbedtls_pkcs5_pbkdf2_hmac_ext(MBEDTLS_MD_SHA256, password, password_len, salt, salt_len,
                                            (unsigned int)iterations, OFFLINE_HASH_LEN, out);
    if (ret != 0) {
        secure_wipe(out, OFFLINE_HASH_LEN);
        return false;
    }
    return true;
}

static bool input_valid(const uint8_t *password, const uint8_t *salt, uint32_t iterations, const uint8_t *out) {
    return password != NULL && salt != NULL && out != NULL && iterations >= 1;
}

//the hmac key is the password, or its sha-256 when it is longer than one block
static bool hmac_key(const uint8_t *password, size_t password_len, uint8_t key[BLOCK_LEN]) {
    memset(key, 0, BLOCK_LEN);
    if (password_len > BLOCK_LEN) {
        return mbedtls_sha256(password, password_len, key, 0) == 0;
    }
    memcpy(key, password, password_len);
    return true;
}

//asks the caller after every OFFLINE_PBKDF2_STEP iterations
static bool keep_going(uint32_t done, offline_step_fn step, void *arg) {
    return step == NULL || done % OFFLINE_PBKDF2_STEP != 0 || step(arg);
}

//state after the block key xor pad, as a software context
static bool pad_context(mbedtls_sha256_context *ctx, const uint8_t key[BLOCK_LEN], uint8_t pad) {
    uint8_t block[BLOCK_LEN];
    for (size_t i = 0; i < BLOCK_LEN; i++) {
        block[i] = key[i] ^ pad;
    }
    mbedtls_sha256_context first;
    mbedtls_sha256_init(&first);
    bool ok = mbedtls_sha256_starts(&first, 0) == 0 && mbedtls_sha256_update(&first, block, BLOCK_LEN) == 0;
    //on the esp32 the clone of an accelerator context is a software one and the free releases the accelerator
    mbedtls_sha256_clone(ctx, &first);
    mbedtls_sha256_free(&first);
    secure_wipe(block, sizeof(block));
    return ok;
}

//hmac of first || second; out may be first, it is written only after first was read
static bool hmac_cloned(mbedtls_sha256_context *work, const mbedtls_sha256_context *inner,
                        const mbedtls_sha256_context *outer, const uint8_t *first, size_t first_len,
                        const uint8_t *second, size_t second_len, uint8_t out[OFFLINE_HASH_LEN]) {
    uint8_t digest[OFFLINE_HASH_LEN];
    mbedtls_sha256_clone(work, inner);
    bool ok = mbedtls_sha256_update(work, first, first_len) == 0 &&
              mbedtls_sha256_update(work, second, second_len) == 0 && mbedtls_sha256_finish(work, digest) == 0;
    mbedtls_sha256_clone(work, outer);
    ok = ok && mbedtls_sha256_update(work, digest, sizeof(digest)) == 0 && mbedtls_sha256_finish(work, out) == 0;
    secure_wipe(digest, sizeof(digest));
    return ok;
}

bool offline_pbkdf2_sha256_cloned(const uint8_t *password, size_t password_len, const uint8_t *salt,
                                  size_t salt_len, uint32_t iterations, offline_step_fn step, void *arg,
                                  uint8_t out[OFFLINE_HASH_LEN]) {
    if (!input_valid(password, salt, iterations, out)) {
        return false;
    }
    uint8_t key[BLOCK_LEN];
    uint8_t u[OFFLINE_HASH_LEN];
    uint8_t sum[OFFLINE_HASH_LEN];
    mbedtls_sha256_context inner;
    mbedtls_sha256_context outer;
    mbedtls_sha256_context work;
    mbedtls_sha256_init(&inner);
    mbedtls_sha256_init(&outer);
    mbedtls_sha256_init(&work);

    bool ok = hmac_key(password, password_len, key) && pad_context(&inner, key, 0x36) &&
              pad_context(&outer, key, 0x5c) &&
              hmac_cloned(&work, &inner, &outer, salt, salt_len, FIRST_INDEX, INDEX_LEN, u);
    memcpy(sum, u, sizeof(sum));
    for (uint32_t i = 1; ok && i < iterations; i++) {
        ok = hmac_cloned(&work, &inner, &outer, u, sizeof(u), NULL, 0, u);
        for (size_t j = 0; j < sizeof(sum); j++) {
            sum[j] ^= u[j];
        }
        ok = ok && keep_going(i, step, arg);
    }
    if (ok) {
        memcpy(out, sum, OFFLINE_HASH_LEN);
    } else {
        secure_wipe(out, OFFLINE_HASH_LEN);
    }
    mbedtls_sha256_free(&inner);
    mbedtls_sha256_free(&outer);
    mbedtls_sha256_free(&work);
    secure_wipe(key, sizeof(key));
    secure_wipe(u, sizeof(u));
    secure_wipe(sum, sizeof(sum));
    return ok;
}

#define ROTR(x, n) (((x) >> (n)) | ((x) << (32 - (n))))

//one sha-256 round; the callers rotate the names instead of moving eight values
#define ROUND(a, b, c, d, e, f, g, h, t)                                                                    \
    do {                                                                                                     \
        uint32_t t1 = h + (ROTR(e, 6) ^ ROTR(e, 11) ^ ROTR(e, 25)) + (g ^ (e & (f ^ g))) + K[t] + w[t];      \
        uint32_t t2 = (ROTR(a, 2) ^ ROTR(a, 13) ^ ROTR(a, 22)) + ((a & b) | (c & (a | b)));                 \
        d += t1;                                                                                             \
        h = t1 + t2;                                                                                         \
    } while (0)

//fips 180-4 compression of one block given as big-endian words
//w is the caller's message schedule buffer, wiped once by the caller and not after every block
static void sha256_block(uint32_t state[STATE_WORDS], const uint32_t block[BLOCK_WORDS], uint32_t w[64]) {
    memcpy(w, block, BLOCK_WORDS * sizeof(uint32_t));
    for (int t = BLOCK_WORDS; t < 64; t++) {
        uint32_t s0 = ROTR(w[t - 15], 7) ^ ROTR(w[t - 15], 18) ^ (w[t - 15] >> 3);
        uint32_t s1 = ROTR(w[t - 2], 17) ^ ROTR(w[t - 2], 19) ^ (w[t - 2] >> 10);
        w[t] = w[t - 16] + s0 + w[t - 7] + s1;
    }
    uint32_t a = state[0], b = state[1], c = state[2], d = state[3];
    uint32_t e = state[4], f = state[5], g = state[6], h = state[7];
    for (int t = 0; t < 64; t += 8) {
        ROUND(a, b, c, d, e, f, g, h, t);
        ROUND(h, a, b, c, d, e, f, g, t + 1);
        ROUND(g, h, a, b, c, d, e, f, t + 2);
        ROUND(f, g, h, a, b, c, d, e, t + 3);
        ROUND(e, f, g, h, a, b, c, d, t + 4);
        ROUND(d, e, f, g, h, a, b, c, t + 5);
        ROUND(c, d, e, f, g, h, a, b, t + 6);
        ROUND(b, c, d, e, f, g, h, a, t + 7);
    }
    state[0] += a;
    state[1] += b;
    state[2] += c;
    state[3] += d;
    state[4] += e;
    state[5] += f;
    state[6] += g;
    state[7] += h;
}

static void load_words(const uint8_t *bytes, uint32_t *words, size_t count) {
    for (size_t i = 0; i < count; i++) {
        const uint8_t *p = bytes + 4 * i;
        words[i] = (uint32_t)p[0] << 24 | (uint32_t)p[1] << 16 | (uint32_t)p[2] << 8 | p[3];
    }
}

static void store_words(const uint32_t *words, uint8_t *bytes, size_t count) {
    for (size_t i = 0; i < count; i++) {
        bytes[4 * i] = (uint8_t)(words[i] >> 24);
        bytes[4 * i + 1] = (uint8_t)(words[i] >> 16);
        bytes[4 * i + 2] = (uint8_t)(words[i] >> 8);
        bytes[4 * i + 3] = (uint8_t)words[i];
    }
}

//state after the block key xor pad
static void pad_state(const uint8_t key[BLOCK_LEN], uint32_t pad, uint32_t state[STATE_WORDS], uint32_t w[64]) {
    uint32_t block[BLOCK_WORDS];
    load_words(key, block, BLOCK_WORDS);
    for (size_t i = 0; i < BLOCK_WORDS; i++) {
        block[i] ^= pad;
    }
    memcpy(state, IV, sizeof(IV));
    sha256_block(state, block, w);
    secure_wipe(block, sizeof(block));
}

bool offline_pbkdf2_sha256_words(const uint8_t *password, size_t password_len, const uint8_t *salt,
                                 size_t salt_len, uint32_t iterations, offline_step_fn step, void *arg,
                                 uint8_t out[OFFLINE_HASH_LEN]) {
    if (!input_valid(password, salt, iterations, out) || salt_len > OFFLINE_SALT_MAX) {
        return false;
    }
    uint8_t key[BLOCK_LEN];
    uint8_t message[OFFLINE_SALT_MAX + INDEX_LEN];
    uint8_t first[OFFLINE_HASH_LEN];
    uint32_t inner[STATE_WORDS];
    uint32_t outer[STATE_WORDS];
    uint32_t u[STATE_WORDS];
    uint32_t sum[STATE_WORDS];
    uint32_t block[BLOCK_WORDS] = {0};
    uint32_t w[64];

    //the first hmac has a salt of any length, mbedtls computes it once
    memcpy(message, salt, salt_len);
    memcpy(message + salt_len, FIRST_INDEX, INDEX_LEN);
    bool ok = hmac_key(password, password_len, key) &&
              mbedtls_md_hmac(mbedtls_md_info_from_type(MBEDTLS_MD_SHA256), password, password_len, message,
                              salt_len + INDEX_LEN, first) == 0;
    if (ok) {
        pad_state(key, 0x36363636u, inner, w);
        pad_state(key, 0x5c5c5c5cu, outer, w);
        load_words(first, u, STATE_WORDS);
        memcpy(sum, u, sizeof(sum));
        block[STATE_WORDS] = TAIL_PAD_WORD;
        block[BLOCK_WORDS - 1] = TAIL_BITS;
    }
    for (uint32_t i = 1; ok && i < iterations; i++) {
        //inner hash of the previous u, then the outer hash of that digest
        memcpy(block, u, sizeof(u));
        memcpy(u, inner, sizeof(u));
        sha256_block(u, block, w);
        memcpy(block, u, sizeof(u));
        memcpy(u, outer, sizeof(u));
        sha256_block(u, block, w);
        for (size_t j = 0; j < STATE_WORDS; j++) {
            sum[j] ^= u[j];
        }
        ok = keep_going(i, step, arg);
    }
    if (ok) {
        store_words(sum, out, STATE_WORDS);
    } else {
        secure_wipe(out, OFFLINE_HASH_LEN);
    }
    secure_wipe(key, sizeof(key));
    secure_wipe(message, sizeof(message));
    secure_wipe(first, sizeof(first));
    secure_wipe(inner, sizeof(inner));
    secure_wipe(outer, sizeof(outer));
    secure_wipe(u, sizeof(u));
    secure_wipe(sum, sizeof(sum));
    secure_wipe(block, sizeof(block));
    secure_wipe(w, sizeof(w));
    return ok;
}

bool offline_base64_decode(const char *text, uint8_t *out, size_t out_size, size_t *out_len) {
    if (text == NULL || out == NULL || out_len == NULL) {
        return false;
    }
    size_t len = 0;
    int ret = mbedtls_base64_decode(out, out_size, &len, (const unsigned char *)text, strlen(text));
    if (ret != 0) {
        secure_wipe(out, out_size);
        return false;
    }
    *out_len = len;
    return true;
}
