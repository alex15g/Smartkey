#include "config_store.h"

#include <stdbool.h>
#include <stdio.h>

#include "nvs.h"
#include "nvs_flash.h"
#include "secure_wipe.h"

#define NAMESPACE "smartkey"

static bool ready;

esp_err_t config_store_init(void) {
    esp_err_t err = nvs_flash_init();
    ready = err == ESP_OK;
    return err;
}

static void read_text(nvs_handle_t nvs, const char *key, char *out, size_t size) {
    size_t len = size;
    if (nvs_get_str(nvs, key, out, &len) != ESP_OK) {
        secure_wipe(out, size);
    }
}

//values go through the same checks as the console, a damaged store counts as not configured
static void apply(device_config_t *cfg, const device_config_t *raw, uint32_t port, int32_t slot) {
    char number[12];
    device_config_set_wifi(cfg, raw->wifi_ssid, raw->wifi_pass);
    snprintf(number, sizeof(number), "%lu", (unsigned long)port);
    device_config_set_mqtt(cfg, raw->mqtt_host, number, raw->mqtt_user, raw->mqtt_pass);
    snprintf(number, sizeof(number), "%ld", (long)slot);
    device_config_set_device(cfg, raw->device_id, number);
    //a board configured before the backup existed has none of its keys
    device_config_set_backup(cfg, raw->backup_ssid, raw->backup_pass, raw->backup_host);
}

esp_err_t config_store_load(device_config_t *cfg) {
    device_config_init(cfg);
    nvs_handle_t nvs;
    esp_err_t err = nvs_open(NAMESPACE, NVS_READONLY, &nvs);
    if (err != ESP_OK) {
        return err == ESP_ERR_NVS_NOT_FOUND ? ESP_OK : err;
    }
    device_config_t raw;
    device_config_init(&raw);
    uint16_t port = 0;
    int32_t slot = 0;
    read_text(nvs, "wifi_ssid", raw.wifi_ssid, sizeof(raw.wifi_ssid));
    read_text(nvs, "wifi_pass", raw.wifi_pass, sizeof(raw.wifi_pass));
    read_text(nvs, "mqtt_host", raw.mqtt_host, sizeof(raw.mqtt_host));
    read_text(nvs, "mqtt_user", raw.mqtt_user, sizeof(raw.mqtt_user));
    read_text(nvs, "mqtt_pass", raw.mqtt_pass, sizeof(raw.mqtt_pass));
    read_text(nvs, "device_id", raw.device_id, sizeof(raw.device_id));
    read_text(nvs, "wifi2_ssid", raw.backup_ssid, sizeof(raw.backup_ssid));
    read_text(nvs, "wifi2_pass", raw.backup_pass, sizeof(raw.backup_pass));
    read_text(nvs, "mqtt2_host", raw.backup_host, sizeof(raw.backup_host));
    if (nvs_get_u16(nvs, "mqtt_port", &port) != ESP_OK) {
        port = 0;
    }
    if (nvs_get_i32(nvs, "slot", &slot) != ESP_OK) {
        slot = 0;
    }
    nvs_close(nvs);
    apply(cfg, &raw, port, slot);
    secure_wipe(&raw, sizeof(raw));
    return ESP_OK;
}

esp_err_t config_store_save(const device_config_t *cfg) {
    nvs_handle_t nvs;
    esp_err_t err = nvs_open(NAMESPACE, NVS_READWRITE, &nvs);
    if (err != ESP_OK) {
        return err;
    }
    const struct {
        const char *key;
        const char *value;
    } texts[] = {
        {"wifi_ssid", cfg->wifi_ssid}, {"wifi_pass", cfg->wifi_pass}, {"mqtt_host", cfg->mqtt_host},
        {"mqtt_user", cfg->mqtt_user}, {"mqtt_pass", cfg->mqtt_pass}, {"device_id", cfg->device_id},
        {"wifi2_ssid", cfg->backup_ssid}, {"wifi2_pass", cfg->backup_pass}, {"mqtt2_host", cfg->backup_host},
    };
    for (size_t i = 0; err == ESP_OK && i < sizeof(texts) / sizeof(texts[0]); i++) {
        err = nvs_set_str(nvs, texts[i].key, texts[i].value);
    }
    if (err == ESP_OK) {
        err = nvs_set_u16(nvs, "mqtt_port", cfg->mqtt_port);
    }
    if (err == ESP_OK) {
        err = nvs_set_i32(nvs, "slot", cfg->slot);
    }
    if (err == ESP_OK) {
        err = nvs_commit(nvs);
    }
    nvs_close(nvs);
    return err;
}

esp_err_t config_store_clear(void) {
    if (!ready) {
        //only an explicit clear may erase a partition that cannot be opened
        esp_err_t err = nvs_flash_erase();
        return err == ESP_OK ? config_store_init() : err;
    }
    nvs_handle_t nvs;
    esp_err_t err = nvs_open(NAMESPACE, NVS_READWRITE, &nvs);
    if (err != ESP_OK) {
        return err;
    }
    err = nvs_erase_all(nvs);
    if (err == ESP_OK) {
        err = nvs_commit(nvs);
    }
    nvs_close(nvs);
    return err;
}
