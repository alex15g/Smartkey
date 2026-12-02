#include "codes_store.h"

#include "nvs.h"

#define NAMESPACE "smartkey_codes"
#define KEY "list"

void codes_store_load(offline_list_t *list) {
    offline_list_init(list);
    nvs_handle_t nvs;
    if (nvs_open(NAMESPACE, NVS_READONLY, &nvs) != ESP_OK) {
        return;
    }
    size_t len = sizeof(*list);
    esp_err_t err = nvs_get_blob(nvs, KEY, list, &len);
    nvs_close(nvs);
    //a damaged or older layout counts as no list, the box then refuses every offline code
    if (err != ESP_OK || len != sizeof(*list) || !offline_list_valid(list)) {
        offline_list_init(list);
    }
}

esp_err_t codes_store_save(const offline_list_t *list) {
    nvs_handle_t nvs;
    esp_err_t err = nvs_open(NAMESPACE, NVS_READWRITE, &nvs);
    if (err != ESP_OK) {
        return err;
    }
    err = nvs_set_blob(nvs, KEY, list, sizeof(*list));
    if (err == ESP_OK) {
        err = nvs_commit(nvs);
    }
    nvs_close(nvs);
    return err;
}
