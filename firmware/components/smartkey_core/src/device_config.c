#include "device_config.h"

#include <stddef.h>
#include <string.h>

#include "secure_wipe.h"

static bool is_alnum(char c) {
    return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
}

static bool fits(const char *text, size_t min, size_t max) {
    if (text == NULL) {
        return false;
    }
    size_t len = strlen(text);
    return len >= min && len <= max;
}

static bool only_chars(const char *text, const char *extra) {
    for (; *text != '\0'; text++) {
        if (!is_alnum(*text) && strchr(extra, *text) == NULL) {
            return false;
        }
    }
    return true;
}

static bool parse_number(const char *text, int32_t min, int32_t max, int32_t *value) {
    if (!fits(text, 1, 10)) {
        return false;
    }
    int64_t result = 0;
    for (; *text != '\0'; text++) {
        if (*text < '0' || *text > '9') {
            return false;
        }
        result = result * 10 + (*text - '0');
    }
    if (result < min || result > max) {
        return false;
    }
    *value = (int32_t)result;
    return true;
}

//clears the old value too, a shorter password must not leave the tail of the previous one
static void store(char *field, size_t size, const char *text) {
    secure_wipe(field, size);
    memcpy(field, text, strlen(text));
}

void device_config_init(device_config_t *cfg) {
    secure_wipe(cfg, sizeof(*cfg));
}

static bool valid_wifi(const char *ssid, const char *pass) {
    if (!fits(ssid, 1, CONFIG_SSID_MAX) || !fits(pass, 0, CONFIG_WIFI_PASS_MAX)) {
        return false;
    }
    //an empty password means an open network, wpa needs at least 8 characters
    return pass[0] == '\0' || strlen(pass) >= 8;
}

static bool valid_host(const char *host) {
    return fits(host, 1, CONFIG_HOST_MAX) && only_chars(host, ".-");
}

bool device_config_set_wifi(device_config_t *cfg, const char *ssid, const char *pass) {
    if (!valid_wifi(ssid, pass)) {
        return false;
    }
    store(cfg->wifi_ssid, sizeof(cfg->wifi_ssid), ssid);
    store(cfg->wifi_pass, sizeof(cfg->wifi_pass), pass);
    return true;
}

bool device_config_set_mqtt(device_config_t *cfg, const char *host, const char *port, const char *user,
                            const char *pass) {
    const char *u = user == NULL ? "" : user;
    const char *p = pass == NULL ? "" : pass;
    int32_t port_number;
    if (!valid_host(host) || !parse_number(port, 1, UINT16_MAX, &port_number) ||
        !fits(u, 0, CONFIG_MQTT_USER_MAX) || !fits(p, 0, CONFIG_MQTT_PASS_MAX)) {
        return false;
    }
    //mqtt does not allow a password without a user
    if (u[0] == '\0' && p[0] != '\0') {
        return false;
    }
    store(cfg->mqtt_host, sizeof(cfg->mqtt_host), host);
    cfg->mqtt_port = (uint16_t)port_number;
    store(cfg->mqtt_user, sizeof(cfg->mqtt_user), u);
    store(cfg->mqtt_pass, sizeof(cfg->mqtt_pass), p);
    return true;
}

bool device_config_set_device(device_config_t *cfg, const char *device_id, const char *slot) {
    int32_t slot_number;
    if (!fits(device_id, 1, CONFIG_DEVICE_ID_MAX) || !only_chars(device_id, "_-") ||
        !parse_number(slot, 1, INT32_MAX, &slot_number)) {
        return false;
    }
    store(cfg->device_id, sizeof(cfg->device_id), device_id);
    cfg->slot = slot_number;
    return true;
}

bool device_config_set_backup(device_config_t *cfg, const char *ssid, const char *pass, const char *host) {
    if (!valid_wifi(ssid, pass) || !valid_host(host)) {
        return false;
    }
    store(cfg->backup_ssid, sizeof(cfg->backup_ssid), ssid);
    store(cfg->backup_pass, sizeof(cfg->backup_pass), pass);
    store(cfg->backup_host, sizeof(cfg->backup_host), host);
    return true;
}

void device_config_clear_backup(device_config_t *cfg) {
    secure_wipe(cfg->backup_ssid, sizeof(cfg->backup_ssid));
    secure_wipe(cfg->backup_pass, sizeof(cfg->backup_pass));
    secure_wipe(cfg->backup_host, sizeof(cfg->backup_host));
}

bool device_config_has_backup(const device_config_t *cfg) {
    return cfg->backup_ssid[0] != '\0' && cfg->backup_host[0] != '\0';
}

bool device_config_complete(const device_config_t *cfg) {
    return cfg->wifi_ssid[0] != '\0' && cfg->mqtt_host[0] != '\0' && cfg->mqtt_port != 0 &&
           cfg->device_id[0] != '\0' && cfg->slot >= 1;
}
