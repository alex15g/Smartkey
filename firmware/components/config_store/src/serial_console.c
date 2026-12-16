#include "serial_console.h"

#include <stdbool.h>
#include <stdio.h>
#include <string.h>

#include "cli_line.h"
#include "config_store.h"
#include "driver/uart.h"
#include "esp_system.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "secure_wipe.h"

#define CONSOLE_UART UART_NUM_0
#define RX_BUFFER_SIZE 512
#define CONSOLE_LINE_MAX 320
#define MAX_ARGS 6
#define CONSOLE_TASK_STACK 5120
#define CONSOLE_TASK_PRIORITY 1

//what is saved now, it takes effect after a reboot
static device_config_t config;
static serial_net_port_t net_port;

static void print_help(void) {
    printf("commands:\n"
           "  wifi <ssid> <password>\n"
           "  mqtt <host> <port> [user] [password]\n"
           "  wifi2 <ssid> <password> <host> | wifi2 clear   (optional backup network, host as seen from it)\n"
           "  net [primary | backup | auto]   (test only, not saved, a reboot is back to auto)\n"
           "  device <deviceId> <slot>\n"
           "  show | clear | reboot\n"
           "use double quotes for a value with spaces, \"\" for an open wifi network\n");
}

static const char *set_or_not(const char *text) {
    return text[0] == '\0' ? "not set" : "set";
}

static const char *or_dash(const char *text) {
    return text[0] == '\0' ? "-" : text;
}

static void print_config(void) {
    printf("wifi ssid: %s\n", or_dash(config.wifi_ssid));
    printf("wifi password: %s\n", set_or_not(config.wifi_pass));
    printf("mqtt host: %s\n", or_dash(config.mqtt_host));
    printf("mqtt port: %u\n", (unsigned)config.mqtt_port);
    printf("mqtt user: %s\n", or_dash(config.mqtt_user));
    printf("mqtt password: %s\n", set_or_not(config.mqtt_pass));
    printf("device id: %s\n", or_dash(config.device_id));
    printf("slot: %ld\n", (long)config.slot);
    printf("backup wifi ssid: %s\n", or_dash(config.backup_ssid));
    printf("backup wifi password: %s\n", set_or_not(config.backup_pass));
    printf("backup mqtt host: %s\n", or_dash(config.backup_host));
    printf("configuration: %s\n", device_config_complete(&config) ? "complete" : "incomplete, network off");
}

//the new values are kept only when they reached the flash
static void save(bool valid, const device_config_t *next) {
    if (!valid) {
        printf("invalid value, nothing changed\n");
        return;
    }
    esp_err_t err = config_store_save(next);
    if (err != ESP_OK) {
        printf("not saved: %s\n", esp_err_to_name(err));
        return;
    }
    config = *next;
    printf("saved, run reboot to apply%s\n",
           device_config_complete(&config) ? "" : " (configuration still incomplete)");
}

static const char *mode_name(wifi_select_mode_t mode) {
    static const char *names[] = {"auto", "primary", "backup"};
    return names[mode];
}

static void print_network(void) {
    wifi_select_mode_t mode;
    wifi_net_t net;
    if (net_port.status == NULL || !net_port.status(&mode, &net)) {
        printf("network off\n");
        return;
    }
    bool wifi = net_port.wifi_up();
    printf("network mode: %s\n", mode_name(mode));
    printf("wifi: %s\n", !wifi ? "down" : net == WIFI_NET_BACKUP ? "backup network" : "primary network");
    printf("mqtt: %s\n", net_port.mqtt_up() ? "connected" : "not connected");
}

static void force_network(const char *name) {
    wifi_select_mode_t mode;
    if (strcmp(name, "auto") == 0) {
        mode = WIFI_MODE_AUTO;
    } else if (strcmp(name, "primary") == 0) {
        mode = WIFI_MODE_PRIMARY;
    } else if (strcmp(name, "backup") == 0) {
        mode = WIFI_MODE_BACKUP;
    } else {
        print_help();
        return;
    }
    if (net_port.force == NULL || !net_port.force(mode)) {
        printf(mode == WIFI_MODE_BACKUP ? "refused: network off or no backup network configured\n"
                                        : "refused: network off\n");
        return;
    }
    printf("network mode %s, not saved, a reboot is back to auto\n", mode_name(mode));
}

static void clear_config(void) {
    esp_err_t err = config_store_clear();
    if (err != ESP_OK) {
        printf("not cleared: %s\n", esp_err_to_name(err));
        return;
    }
    device_config_init(&config);
    printf("cleared, run reboot to apply\n");
}

static void run(int argc, char **argv) {
    const char *name = argv[0];
    device_config_t next = config;
    if (strcmp(name, "wifi") == 0 && argc == 3) {
        save(device_config_set_wifi(&next, argv[1], argv[2]), &next);
    } else if (strcmp(name, "mqtt") == 0 && argc >= 3 && argc <= 5) {
        save(device_config_set_mqtt(&next, argv[1], argv[2], argc > 3 ? argv[3] : NULL,
                                    argc > 4 ? argv[4] : NULL), &next);
    } else if (strcmp(name, "wifi2") == 0 && argc == 4) {
        save(device_config_set_backup(&next, argv[1], argv[2], argv[3]), &next);
    } else if (strcmp(name, "wifi2") == 0 && argc == 2 && strcmp(argv[1], "clear") == 0) {
        device_config_clear_backup(&next);
        save(true, &next);
    } else if (strcmp(name, "net") == 0 && argc == 1) {
        print_network();
    } else if (strcmp(name, "net") == 0 && argc == 2) {
        force_network(argv[1]);
    } else if (strcmp(name, "device") == 0 && argc == 3) {
        save(device_config_set_device(&next, argv[1], argv[2]), &next);
    } else if (strcmp(name, "show") == 0 && argc == 1) {
        print_config();
    } else if (strcmp(name, "clear") == 0 && argc == 1) {
        clear_config();
    } else if (strcmp(name, "reboot") == 0 && argc == 1) {
        printf("rebooting\n");
        fflush(stdout);
        esp_restart();
    } else {
        print_help();
    }
    secure_wipe(&next, sizeof(next));
}

static void execute_line(char *line) {
    char *argv[MAX_ARGS];
    int argc = cli_split(line, argv, MAX_ARGS);
    if (argc < 0) {
        printf("open quote or too many values\n");
    } else if (argc > 0) {
        run(argc, argv);
    }
}

static void echo(char c) {
    uart_write_bytes(CONSOLE_UART, &c, 1);
}

static void console_task(void *arg) {
    (void)arg;
    char line[CONSOLE_LINE_MAX];
    size_t len = 0;
    bool overflow = false;
    char c;
    memset(line, 0, sizeof(line));
    for (;;) {
        if (uart_read_bytes(CONSOLE_UART, &c, 1, portMAX_DELAY) != 1) {
            continue;
        }
        if (c == '\r' || c == '\n') {
            printf("\n");
            if (overflow) {
                printf("line too long, ignored\n");
            } else {
                execute_line(line);
            }
            secure_wipe(line, sizeof(line));
            len = 0;
            overflow = false;
        } else if ((c == '\b' || c == 0x7F) && len > 0) {
            line[--len] = '\0';
            uart_write_bytes(CONSOLE_UART, "\b \b", 3);
        } else if (c >= 0x20 && c < 0x7F) {
            if (len + 1 >= sizeof(line)) {
                overflow = true;
                continue;
            }
            echo(cli_types_secret(line) ? '*' : c);
            line[len++] = c;
        }
    }
}

esp_err_t serial_console_start(const device_config_t *current, const serial_net_port_t *net) {
    config = *current;
    if (net != NULL) {
        net_port = *net;
    }
    esp_err_t err = uart_driver_install(CONSOLE_UART, RX_BUFFER_SIZE, 0, 0, NULL, 0);
    if (err != ESP_OK) {
        return err;
    }
    if (xTaskCreate(console_task, "console", CONSOLE_TASK_STACK, NULL, CONSOLE_TASK_PRIORITY, NULL) != pdPASS) {
        return ESP_ERR_NO_MEM;
    }
    return ESP_OK;
}
