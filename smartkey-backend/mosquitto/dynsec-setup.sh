#!/bin/sh
#prepares the dynamic security plugin of the production broker, every password comes from the environment
#  dynsec-setup.sh init     broker stopped: creates the admin account used by the backend for box accounts
#  dynsec-setup.sh backend  broker running: creates the smartkey-backend role and the backend runtime account
#box accounts are not created here, the backend provisions them when a key box is registered
set -eu

CONFIG_FILE="${DYNSEC_FILE:-/mosquitto/data/dynamic-security.json}"

ctrl() {
    mosquitto_ctrl -h "${MQTT_HOST:-localhost}" -p "${MQTT_PORT:-8883}" --cafile "${MQTT_CAFILE:-/mosquitto/certs/ca.crt}" \
        -u "$SMARTKEY_MQTT_ADMIN_USER" -P "$SMARTKEY_MQTT_ADMIN_PASSWORD" dynsec "$@"
}

case "${1:-}" in
    init)
        mosquitto_ctrl dynsec init "$CONFIG_FILE" "$SMARTKEY_MQTT_ADMIN_USER" "$SMARTKEY_MQTT_ADMIN_PASSWORD"
        ;;
    backend)
        ctrl createRole smartkey-backend
        for channel in scan acks events status; do
            ctrl addRoleACL smartkey-backend subscribePattern "smartkey/devices/+/$channel" allow
            ctrl addRoleACL smartkey-backend publishClientReceive "smartkey/devices/+/$channel" allow
        done
        ctrl addRoleACL smartkey-backend publishClientSend "smartkey/devices/+/commands" allow
        ctrl createClient "$SMARTKEY_MQTT_USER" -p "$SMARTKEY_MQTT_PASSWORD"
        ctrl addClientRole "$SMARTKEY_MQTT_USER" smartkey-backend
        ;;
    *)
        echo "usage: dynsec-setup.sh init|backend" >&2
        exit 2
        ;;
esac
