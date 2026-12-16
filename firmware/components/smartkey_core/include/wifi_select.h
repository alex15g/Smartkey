#ifndef WIFI_SELECT_H
#define WIFI_SELECT_H

#include <stdbool.h>
#include <stdint.h>

//failed attempts on one network before the other one is tried
#define WIFI_SELECT_ATTEMPTS 3
//wifi connected but no mqtt session this long: the broker is on the other network
#define WIFI_SELECT_BROKER_WAIT_MS 60000

typedef enum {
    WIFI_NET_PRIMARY = 0,
    WIFI_NET_BACKUP = 1
} wifi_net_t;

//auto follows the broker, the other two keep one network until auto again (ram only, for tests)
typedef enum {
    WIFI_MODE_AUTO = 0,
    WIFI_MODE_PRIMARY,
    WIFI_MODE_BACKUP
} wifi_select_mode_t;

//which network to use, without the wifi driver so it can be tested on the pc
//without a backup network every function keeps the primary, like the firmware before the backup existed
typedef struct {
    bool has_backup;
    wifi_net_t current;
    uint32_t failures;
    bool connected;
    //the box left a working link on purpose, its disconnect is not a failed attempt
    bool leaving;
    //last time with an mqtt session, or when the wifi link came up
    int64_t broker_seen_ms;
    wifi_select_mode_t mode;
} wifi_select_t;

void wifi_select_init(wifi_select_t *s, bool has_backup);

//the network to connect to now
wifi_net_t wifi_select_current(const wifi_select_t *s);

wifi_select_mode_t wifi_select_mode(const wifi_select_t *s);

void wifi_select_connected(wifi_select_t *s, int64_t now_ms);

//a disconnect: the loss of a working link is not counted, a failed attempt is
//returns true when the next attempt goes to the other network
bool wifi_select_failed(wifi_select_t *s);

//call often with the mqtt state; true when the box must leave the current network now
bool wifi_select_broker(wifi_select_t *s, bool session_up, int64_t now_ms);

//false when refused (backup without a backup network)
//leave is true when the network changed, the link or the running attempt must be dropped now
bool wifi_select_force(wifi_select_t *s, wifi_select_mode_t mode, int64_t now_ms, bool *leave);

#endif
