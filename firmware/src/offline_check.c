#include "offline_check.h"

#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#include "app_config.h"
#include "device_config.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include "offline_bench.h"
#include "offline_crypto.h"
#include "secure_wipe.h"

#define TASK_STACK 4096
//measured once at the start with a fake input, enough to see the real speed and short enough for the boot
#define CALIBRATION_ITERATIONS 2000

#if OFFLINE_TASK_PRIORITY > 0 && OFFLINE_PBKDF2_VARIANT == OFFLINE_VARIANT_MBEDTLS
#error "the mbedtls variant cannot pause, above priority 0 it starves the idle task and trips the task watchdog"
#endif

static const char *TAG = "offline";

typedef struct {
    uint32_t seq;
    offline_list_t list;
    char device_id[CONFIG_DEVICE_ID_MAX + 1];
    int32_t slot;
    char pin[OFFLINE_PIN_MAX + 1];
    int64_t now_s;
    int64_t deadline_us;
} request_t;

static QueueHandle_t requests;
static bool (*result_cb)(const offline_result_t *result);
static uint32_t budget_ms;
static atomic_uint latest;
//used only in the worker task
static uint32_t working;
static int64_t deadline_us;
//cost of 1000 iterations, 0 while not measured
static uint32_t us_per_1000;

//a code typed later or the time limit makes the running check useless
static bool must_stop(void) {
    return atomic_load(&latest) != working || esp_timer_get_time() >= deadline_us;
}

#if OFFLINE_PBKDF2_VARIANT != OFFLINE_VARIANT_MBEDTLS
//called every OFFLINE_PBKDF2_STEP iterations
static bool step(void *arg) {
    (void)arg;
    if (must_stop()) {
        return false;
    }
    //one tick for the idle task of this core, it feeds the task watchdog
    vTaskDelay(1);
    return true;
}
#endif

static bool run_pbkdf2(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                       uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]) {
#if OFFLINE_PBKDF2_VARIANT == OFFLINE_VARIANT_WORDS
    return offline_pbkdf2_sha256_words(password, password_len, salt, salt_len, iterations, step, NULL, out);
#elif OFFLINE_PBKDF2_VARIANT == OFFLINE_VARIANT_CLONED
    return offline_pbkdf2_sha256_cloned(password, password_len, salt, salt_len, iterations, step, NULL, out);
#else
    return offline_pbkdf2_sha256(password, password_len, salt, salt_len, iterations, out);
#endif
}

//matches offline_derive_fn
static bool derive(const uint8_t *password, size_t password_len, const uint8_t *salt, size_t salt_len,
                   uint32_t iterations, uint8_t out[OFFLINE_HASH_LEN]) {
    if (must_stop()) {
        return false;
    }
    return run_pbkdf2(password, password_len, salt, salt_len, iterations, out);
}

static void calibrate(void) {
    //fixed fake input, not a code
    static const uint8_t password[] = "calibration:1:00000000";
    static const uint8_t salt[16] = {0};
    uint8_t out[OFFLINE_HASH_LEN];
    working = atomic_load(&latest);
    deadline_us = INT64_MAX;
    int64_t start = esp_timer_get_time();
    if (run_pbkdf2(password, sizeof(password) - 1, salt, sizeof(salt), CALIBRATION_ITERATIONS, out)) {
        us_per_1000 = (uint32_t)((esp_timer_get_time() - start) * 1000 / CALIBRATION_ITERATIONS);
        ESP_LOGI(TAG, "pbkdf2 variant %d: %lu us per 1000 iterations, time limit %lu ms", OFFLINE_PBKDF2_VARIANT,
                 (unsigned long)us_per_1000, (unsigned long)budget_ms);
    } else {
        ESP_LOGW(TAG, "pbkdf2 cost not measured, checks are limited by the time limit only");
    }
}

//the worst case is no match, every usable code derived; refused at once when that cannot finish in time
static bool fits(const request_t *req) {
    uint32_t codes = 0;
    uint64_t iterations = offline_list_work(&req->list, req->slot, req->now_s, &codes);
    uint32_t estimate_ms = offline_work_ms(iterations, us_per_1000);
    int64_t left_ms = (req->deadline_us - esp_timer_get_time()) / 1000;
    if (us_per_1000 == 0 || estimate_ms <= left_ms) {
        return true;
    }
    ESP_LOGW(TAG, "check refused: %lu usable codes need about %lu ms, only %lld ms left of the %lu ms limit",
             (unsigned long)codes, (unsigned long)estimate_ms, (long long)left_ms, (unsigned long)budget_ms);
    return false;
}

static void check(request_t *req) {
    working = req->seq;
    deadline_us = req->deadline_us;
    int64_t start = esp_timer_get_time();
    offline_result_t result = {.seq = req->seq, .index = -1};
    if (!fits(req)) {
        result.error = true;
        result.over_budget = true;
    } else {
        offline_verify_result_t found =
            offline_list_verify(&req->list, req->device_id, req->slot, req->pin, req->now_s, derive);
        result.index = found.index;
        result.derivations = found.derivations;
        result.error = found.error;
        if (found.error && esp_timer_get_time() >= deadline_us) {
            ESP_LOGW(TAG, "check stopped at the time limit of %lu ms", (unsigned long)budget_ms);
            result.over_budget = true;
        }
        if (found.index >= 0) {
            strcpy(result.code_ref, req->list.codes[found.index].code_ref);
        }
    }
    result.elapsed_ms = (uint32_t)((esp_timer_get_time() - start) / 1000);
    secure_wipe(req, sizeof(*req));
    free(req);
    //a lost result only means the fsm shows no response after its timeout
    result_cb(&result);
}

static void worker_task(void *arg) {
    (void)arg;
#if OFFLINE_BENCH_ITERATIONS > 0
    offline_bench_run();
#endif
    calibrate();
    request_t *req;
    for (;;) {
        if (xQueueReceive(requests, &req, portMAX_DELAY) == pdTRUE) {
            check(req);
        }
    }
}

esp_err_t offline_check_start(bool (*on_result)(const offline_result_t *result), uint32_t budget) {
    if (on_result == NULL || budget == 0) {
        return ESP_ERR_INVALID_ARG;
    }
    result_cb = on_result;
    budget_ms = budget;
    requests = xQueueCreate(1, sizeof(request_t *));
    if (requests == NULL) {
        return ESP_ERR_NO_MEM;
    }
    if (xTaskCreatePinnedToCore(worker_task, "offline", TASK_STACK, NULL, OFFLINE_TASK_PRIORITY, NULL,
                                OFFLINE_TASK_CORE) != pdPASS) {
        return ESP_ERR_NO_MEM;
    }
    return ESP_OK;
}

bool offline_check_submit(uint32_t seq, const offline_list_t *list, const char *device_id, int32_t slot,
                          const char *pin, int64_t now_s) {
    if (requests == NULL || strlen(device_id) > CONFIG_DEVICE_ID_MAX || strlen(pin) > OFFLINE_PIN_MAX) {
        return false;
    }
    request_t *req = malloc(sizeof(*req));
    if (req == NULL) {
        return false;
    }
    req->seq = seq;
    req->list = *list;
    strcpy(req->device_id, device_id);
    req->slot = slot;
    strcpy(req->pin, pin);
    req->now_s = now_s;
    //the state machine starts its own timeout at the same moment
    req->deadline_us = esp_timer_get_time() + (int64_t)budget_ms * 1000;
    atomic_store(&latest, seq);
    if (xQueueSend(requests, &req, 0) != pdTRUE) {
        secure_wipe(req, sizeof(*req));
        free(req);
        return false;
    }
    return true;
}
