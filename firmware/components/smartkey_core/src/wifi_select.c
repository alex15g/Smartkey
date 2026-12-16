#include "wifi_select.h"

void wifi_select_init(wifi_select_t *s, bool has_backup) {
    s->has_backup = has_backup;
    s->current = WIFI_NET_PRIMARY;
    s->failures = 0;
    s->connected = false;
    s->leaving = false;
    s->broker_seen_ms = 0;
    s->mode = WIFI_MODE_AUTO;
}

wifi_net_t wifi_select_current(const wifi_select_t *s) {
    return s->current;
}

wifi_select_mode_t wifi_select_mode(const wifi_select_t *s) {
    return s->mode;
}

void wifi_select_connected(wifi_select_t *s, int64_t now_ms) {
    s->connected = true;
    s->leaving = false;
    s->failures = 0;
    s->broker_seen_ms = now_ms;
}

static void other_network(wifi_select_t *s) {
    s->current = s->current == WIFI_NET_PRIMARY ? WIFI_NET_BACKUP : WIFI_NET_PRIMARY;
    s->failures = 0;
}

//the disconnect that follows is a loss, not a failed attempt
static void leave_link(wifi_select_t *s) {
    s->connected = false;
    s->leaving = true;
}

bool wifi_select_failed(wifi_select_t *s) {
    if (s->connected || s->leaving) {
        //a router that restarts gets its own attempts before the other network
        s->connected = false;
        s->leaving = false;
        s->failures = 0;
        return false;
    }
    if (!s->has_backup || s->mode != WIFI_MODE_AUTO) {
        return false;
    }
    s->failures++;
    if (s->failures < WIFI_SELECT_ATTEMPTS) {
        return false;
    }
    other_network(s);
    return true;
}

bool wifi_select_broker(wifi_select_t *s, bool session_up, int64_t now_ms) {
    if (!s->connected) {
        return false;
    }
    if (session_up) {
        s->broker_seen_ms = now_ms;
        return false;
    }
    if (!s->has_backup || s->mode != WIFI_MODE_AUTO || now_ms - s->broker_seen_ms < WIFI_SELECT_BROKER_WAIT_MS) {
        return false;
    }
    other_network(s);
    leave_link(s);
    return true;
}

bool wifi_select_force(wifi_select_t *s, wifi_select_mode_t mode, int64_t now_ms, bool *leave) {
    *leave = false;
    if (mode == WIFI_MODE_BACKUP && !s->has_backup) {
        return false;
    }
    s->mode = mode;
    s->failures = 0;
    //auto starts a full wait for the broker on the current network
    s->broker_seen_ms = now_ms;
    wifi_net_t wanted = mode == WIFI_MODE_BACKUP ? WIFI_NET_BACKUP : WIFI_NET_PRIMARY;
    if (mode == WIFI_MODE_AUTO || wanted == s->current) {
        return true;
    }
    s->current = wanted;
    //an attempt on the old network may be running, it is dropped too
    *leave = true;
    if (s->connected) {
        leave_link(s);
    }
    return true;
}
