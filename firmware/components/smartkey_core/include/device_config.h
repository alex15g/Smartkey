#ifndef DEVICE_CONFIG_H
#define DEVICE_CONFIG_H

#include <stdbool.h>
#include <stdint.h>

#define CONFIG_SSID_MAX 32
#define CONFIG_WIFI_PASS_MAX 63
#define CONFIG_HOST_MAX 63
#define CONFIG_MQTT_USER_MAX 64
#define CONFIG_MQTT_PASS_MAX 128
#define CONFIG_DEVICE_ID_MAX 64

//an empty text or a zero number means not configured
typedef struct {
    char wifi_ssid[CONFIG_SSID_MAX + 1];
    char wifi_pass[CONFIG_WIFI_PASS_MAX + 1];
    char mqtt_host[CONFIG_HOST_MAX + 1];
    uint16_t mqtt_port;
    char mqtt_user[CONFIG_MQTT_USER_MAX + 1];
    char mqtt_pass[CONFIG_MQTT_PASS_MAX + 1];
    char device_id[CONFIG_DEVICE_ID_MAX + 1];
    int32_t slot;
    //optional backup network for tests away from the primary one, with the broker host seen from it
    //port, user and password of the broker are shared with the primary network
    char backup_ssid[CONFIG_SSID_MAX + 1];
    char backup_pass[CONFIG_WIFI_PASS_MAX + 1];
    char backup_host[CONFIG_HOST_MAX + 1];
} device_config_t;

void device_config_init(device_config_t *cfg);

//the setters check everything first, a refused value leaves the config unchanged
bool device_config_set_wifi(device_config_t *cfg, const char *ssid, const char *pass);
//user and pass may be null for a broker without accounts
bool device_config_set_mqtt(device_config_t *cfg, const char *host, const char *port, const char *user,
                            const char *pass);
bool device_config_set_device(device_config_t *cfg, const char *device_id, const char *slot);
//host is an ipv4 address or a name, for example one ending in .local
bool device_config_set_backup(device_config_t *cfg, const char *ssid, const char *pass, const char *host);
void device_config_clear_backup(device_config_t *cfg);
bool device_config_has_backup(const device_config_t *cfg);

bool device_config_complete(const device_config_t *cfg);

#endif
