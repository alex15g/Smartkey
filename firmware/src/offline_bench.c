#include "offline_bench.h"

#include "app_config.h"

#if OFFLINE_BENCH_ITERATIONS > 0

#include <string.h>

#include "esp_log.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "offline_crypto.h"
#include "sdkconfig.h"
#include "sha/sha_parallel_engine.h"

#if OFFLINE_BENCH_ITERATIONS > 5000
#error "the mbedtls runs cannot pause, keep each run far below the 5 s task watchdog"
#endif

//backend default, only used to project the measured time
#define CONTRACT_ITERATIONS 120000

static const char *TAG = "bench";

typedef enum {
    RUN_MBEDTLS_HW,
    RUN_MBEDTLS_SW,
    RUN_CLONED,
    RUN_WORDS,
    RUN_COUNT
} run_t;

static const char *const NAMES[RUN_COUNT] = {"mbedtls md, sha accelerator", "mbedtls md, software sha",
                                             "cloned contexts", "word loop"};

//the fast variants run without pauses here, so all runs measure the same thing
static bool run(run_t which, uint8_t out[OFFLINE_HASH_LEN]) {
    //fixed fake input, not a code
    static const uint8_t password[] = "bench-box:1:12345678";
    static const uint8_t salt[16] = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    const size_t len = sizeof(password) - 1;
    switch (which) {
    case RUN_MBEDTLS_HW:
        return offline_pbkdf2_sha256(password, len, salt, sizeof(salt), OFFLINE_BENCH_ITERATIONS, out);
    case RUN_MBEDTLS_SW: {
        //while the bench holds the accelerator, every new mbedtls sha-256 context falls back to software
        esp_sha_lock_engine(SHA2_256);
        bool ok = offline_pbkdf2_sha256(password, len, salt, sizeof(salt), OFFLINE_BENCH_ITERATIONS, out);
        esp_sha_unlock_engine(SHA2_256);
        return ok;
    }
    case RUN_CLONED:
        return offline_pbkdf2_sha256_cloned(password, len, salt, sizeof(salt), OFFLINE_BENCH_ITERATIONS, NULL, NULL,
                                            out);
    default:
        return offline_pbkdf2_sha256_words(password, len, salt, sizeof(salt), OFFLINE_BENCH_ITERATIONS, NULL, NULL,
                                           out);
    }
}

void offline_bench_run(void) {
    const UBaseType_t own = uxTaskPriorityGet(NULL);
    const UBaseType_t priorities[2] = {tskIDLE_PRIORITY, own};
    uint8_t first[OFFLINE_HASH_LEN];
    uint8_t out[OFFLINE_HASH_LEN];
    bool same = true;
    ESP_LOGI(TAG, "cpu %d MHz, %d iterations per run, core %d", CONFIG_ESP_DEFAULT_CPU_FREQ_MHZ,
             OFFLINE_BENCH_ITERATIONS, xPortGetCoreID());
    for (int p = 0; p < 2; p++) {
        vTaskPrioritySet(NULL, priorities[p]);
        for (int r = 0; r < RUN_COUNT; r++) {
            int64_t start = esp_timer_get_time();
            bool ok = run((run_t)r, out);
            int64_t us = esp_timer_get_time() - start;
            if (p == 0 && r == 0) {
                memcpy(first, out, sizeof(first));
            }
            same = same && ok && memcmp(first, out, sizeof(out)) == 0;
            unsigned long per_1000 = (unsigned long)(us * 1000 / OFFLINE_BENCH_ITERATIONS);
            ESP_LOGI(TAG, "priority %u, %s: %lu us per 1000 iterations, about %lu ms at %d%s", (unsigned)priorities[p],
                     NAMES[r], per_1000, per_1000 * (CONTRACT_ITERATIONS / 1000) / 1000, CONTRACT_ITERATIONS,
                     ok ? "" : ", FAILED");
            //the idle tasks run between two runs
            vTaskDelay(pdMS_TO_TICKS(100));
        }
    }
    vTaskPrioritySet(NULL, own);
    ESP_LOGI(TAG, "all outputs identical: %s", same ? "yes" : "NO");
}

#endif
