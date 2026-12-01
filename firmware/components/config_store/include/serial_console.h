#ifndef SERIAL_CONSOLE_H
#define SERIAL_CONSOLE_H

#include "device_config.h"
#include "esp_err.h"

//commands on the usb serial port: wifi, mqtt, device, show, clear, reboot
//passwords are echoed as stars, kept out of any history and never printed
esp_err_t serial_console_start(const device_config_t *current);

#endif
