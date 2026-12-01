#include "guard_store.h"

#include "nvs.h"

#define NAMESPACE "smartkey_cmd"
#define KEY "guard"

void guard_store_load(cmd_guard_t *guard) {
    cmd_guard_init(guard);
    nvs_handle_t nvs;
    if (nvs_open(NAMESPACE, NVS_READONLY, &nvs) != ESP_OK) {
        return;
    }
    size_t len = sizeof(*guard);
    if (nvs_get_blob(nvs, KEY, guard, &len) != ESP_OK || len != sizeof(*guard)) {
        cmd_guard_init(guard);
    }
    nvs_close(nvs);
    for (size_t i = 0; i < CMD_GUARD_SIZE; i++) {
        guard->records[i].id[CMD_ID_MAX] = '\0';
    }
}

esp_err_t guard_store_save(const cmd_guard_t *guard) {
    nvs_handle_t nvs;
    esp_err_t err = nvs_open(NAMESPACE, NVS_READWRITE, &nvs);
    if (err != ESP_OK) {
        return err;
    }
    err = nvs_set_blob(nvs, KEY, guard, sizeof(*guard));
    if (err == ESP_OK) {
        err = nvs_commit(nvs);
    }
    nvs_close(nvs);
    return err;
}
