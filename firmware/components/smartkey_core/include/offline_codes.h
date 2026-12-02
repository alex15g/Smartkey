#ifndef OFFLINE_CODES_H
#define OFFLINE_CODES_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

//codes of this box's slot kept from the last SYNC_CODES, the rest of the list is not stored
#define OFFLINE_CODES_MAX 16
#define OFFLINE_REF_MAX 40
#define OFFLINE_SALT_MAX 32
#define OFFLINE_HASH_LEN 32
//a larger cost could keep one check busy for minutes on the esp32
#define OFFLINE_ITERATIONS_MAX 1000000
//longest pin the keypad accepts
#define OFFLINE_PIN_MAX 8
//deviceId + ":" + slot + ":" + pin
#define OFFLINE_PASSWORD_MAX (64 + 1 + 10 + 1 + OFFLINE_PIN_MAX)

//only a pbkdf2 verifier, the pin itself never reaches the box
typedef struct {
    char code_ref[OFFLINE_REF_MAX + 1];
    int32_t slot;
    uint32_t iterations;
    uint8_t salt[OFFLINE_SALT_MAX];
    uint8_t salt_len;
    uint8_t hash[OFFLINE_HASH_LEN];
    int64_t valid_from_s;
    int64_t valid_until_s;
    //used here while offline, kept until a later list no longer has the code
    bool consumed;
} offline_code_t;

//saved to nvs as one blob, so a new list replaces the old one all or nothing
typedef struct {
    int64_t version;
    uint32_t count;
    offline_code_t codes[OFFLINE_CODES_MAX];
} offline_list_t;

//false on any error, the output is then not usable
typedef bool (*offline_derive_fn)(const uint8_t *password, size_t password_len, const uint8_t *salt,
                                  size_t salt_len, uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]);

typedef struct {
    //index of the matching code, -1 when none matched
    int index;
    uint32_t derivations;
    //a derivation failed or was stopped, the result is a refusal
    bool error;
} offline_verify_result_t;

//empty list, version 0
void offline_list_init(offline_list_t *list);

//false for a damaged list, for example one read back from the flash
bool offline_list_valid(const offline_list_t *list);

//false when the incoming list is not newer, the stored one then stays as it is
//otherwise the consumed marks of codes that are still listed are copied into the incoming list
bool offline_list_prepare(const offline_list_t *current, offline_list_t *incoming);

//-1 when the code is not in the list
int offline_list_find(const offline_list_t *list, const char *code_ref);

//inside [valid_from, valid_until), for this slot and not consumed yet
bool offline_code_usable(const offline_code_t *code, int32_t slot, int64_t now_s);

//the time does not depend on where the buffers differ
bool offline_ct_equal(const uint8_t *a, const uint8_t *b, size_t len);

//deviceId:slot:pin, returns the length or 0 when it does not fit or the pin is not digits
size_t offline_password(char *out, size_t size, const char *device_id, int32_t slot, const char *pin);

//pbkdf2 iterations a check would run at now_s, summed over the usable codes of the slot only
//codes gets how many derivations that is
uint64_t offline_list_work(const offline_list_t *list, int32_t slot, int64_t now_s, uint32_t *codes);

//estimated time of that work from a measured cost per 1000 iterations, saturates at UINT32_MAX
uint32_t offline_work_ms(uint64_t iterations, uint32_t us_per_1000);

//checks the pin against every usable code of the slot, the first match wins
//the password and the derived hashes are wiped before it returns
offline_verify_result_t offline_list_verify(const offline_list_t *list, const char *device_id, int32_t slot,
                                            const char *pin, int64_t now_s, offline_derive_fn derive);

#endif
