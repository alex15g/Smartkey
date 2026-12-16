#ifndef SERIAL_CONSOLE_H
#define SERIAL_CONSOLE_H

#include <stdbool.h>

#include "device_config.h"
#include "esp_err.h"
#include "wifi_select.h"

//the running network, given by the application because this component cannot depend on it
typedef struct {
    //false when refused
    bool (*force)(wifi_select_mode_t mode);
    //false when the network is off
    bool (*status)(wifi_select_mode_t *mode, wifi_net_t *net);
    bool (*wifi_up)(void);
    bool (*mqtt_up)(void);
} serial_net_port_t;

//commands on the usb serial port: wifi, wifi2, mqtt, device, net, show, clear, reboot
//passwords are echoed as stars, kept out of any history and never printed
//net may be null, the net command then answers that the network is off
esp_err_t serial_console_start(const device_config_t *current, const serial_net_port_t *net);

#endif
