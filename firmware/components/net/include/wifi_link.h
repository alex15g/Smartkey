#ifndef WIFI_LINK_H
#define WIFI_LINK_H

#include <stdbool.h>

#include "esp_err.h"

//station mode, reconnects forever with a growing delay
esp_err_t wifi_link_start(const char *ssid, const char *pass);

//call often from one task, starts the next attempt when its delay has passed
void wifi_link_service(void);

//true while the station has an ip address
bool wifi_link_up(void);

#endif
