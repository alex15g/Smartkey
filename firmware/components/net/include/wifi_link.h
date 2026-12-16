#ifndef WIFI_LINK_H
#define WIFI_LINK_H

#include <stdbool.h>

#include "esp_err.h"
#include "wifi_select.h"

typedef struct {
    const char *ssid;
    const char *pass;
    //empty or null when there is no backup network
    const char *backup_ssid;
    const char *backup_pass;
} wifi_link_config_t;

//station mode, reconnects forever with a growing delay
//with a backup network it changes network after WIFI_SELECT_ATTEMPTS failures or WIFI_SELECT_BROKER_WAIT_MS without a broker
//the texts are copied, the caller may wipe them afterwards
esp_err_t wifi_link_start(const wifi_link_config_t *cfg);

//call often from one task, starts the next attempt when its delay has passed
void wifi_link_service(void);

//call often from the same task with the mqtt state, leaves a network where the broker does not answer
void wifi_link_broker(bool session_up);

//ram only, a reboot is back to auto; false when refused
bool wifi_link_force(wifi_select_mode_t mode);
wifi_select_mode_t wifi_link_mode(void);

//true while the station has an ip address
bool wifi_link_up(void);

//the network of the current link, meaningful only while wifi_link_up is true
wifi_net_t wifi_link_network(void);

#endif
