#!/bin/bash
#private ca for a lab or a first deployment without a public certificate (S-1 stays open for real certificates)
#creates ca.crt, server.crt, server.key and truststore.p12 for the broker and the backend
#usage: SMARTKEY_MQTT_TRUSTSTORE_PASSWORD=... deploy/make-lab-certs.sh <broker public host name> [output directory]
#the output defaults to deploy/certs, which git ignores; the private key of the ca is deleted at the end
set -euo pipefail
export MSYS_NO_PATHCONV=1

host="${1:?usage: make-lab-certs.sh <broker public host name> [output directory]}"
out="${2:-$(dirname "$0")/certs}"
: "${SMARTKEY_MQTT_TRUSTSTORE_PASSWORD:?set SMARTKEY_MQTT_TRUSTSTORE_PASSWORD}"

if [ -e "$out/ca.crt" ]; then
    echo "refusing to overwrite $out/ca.crt, move the old certificates away first" >&2
    exit 1
fi
mkdir -p "$out"
umask 077

#the backend reaches the broker as "mosquitto", the boxes use the public name
openssl req -x509 -newkey rsa:3072 -nodes -days 3650 -subj "/CN=smartkey-lab-ca" \
    -keyout "$out/ca.key" -out "$out/ca.crt" 2>/dev/null
openssl req -newkey rsa:3072 -nodes -subj "/CN=$host" -keyout "$out/server.key" -out "$out/server.csr" 2>/dev/null
printf 'subjectAltName=DNS:%s,DNS:mosquitto,DNS:localhost\nextendedKeyUsage=serverAuth\n' "$host" > "$out/san.ext"
openssl x509 -req -in "$out/server.csr" -CA "$out/ca.crt" -CAkey "$out/ca.key" -CAcreateserial \
    -days 825 -extfile "$out/san.ext" -out "$out/server.crt" 2>/dev/null

#the truststore holds only the ca, the password comes from the environment
keytool -importcert -noprompt -alias smartkey-ca -file "$out/ca.crt" -storetype PKCS12 \
    -keystore "$out/truststore.p12" -storepass:env SMARTKEY_MQTT_TRUSTSTORE_PASSWORD >/dev/null

rm -f "$out/ca.key" "$out/server.csr" "$out/san.ext" "$out/ca.srl"
#the broker runs as an unprivileged user and must read these files
chmod 644 "$out/ca.crt" "$out/server.crt" "$out/server.key" "$out/truststore.p12"
echo "certificates written to $out (ca.crt, server.crt, server.key, truststore.p12)"
