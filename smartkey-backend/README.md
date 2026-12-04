# smartkey-backend

This folder holds the Spring Boot backend (`src/`), the Next.js frontend (`frontend/`), the Docker and Compose files, the production example (`deploy/`), the performance tests (`perf/`) and the project documentation (`docs/`). The project overview, the features, the architecture and the status are in the [main README](../README.md); the documentation index is [docs/README.md](docs/README.md); how to run everything is [docs/running-locally.md](docs/running-locally.md).

## Environment variables

In development only `SMARTKEY_JWT_SECRET` and `SMARTKEY_ACCESS_PEPPER` are needed to start. The message and iCal keys are required at startup only in production (`ProductionStartupValidator`). Generate every secret freshly and keep it out of source control.

| Variable | Needed for |
|---|---|
| `SMARTKEY_JWT_SECRET` | required in every profile, Base64, at least 32 bytes |
| `SMARTKEY_ACCESS_PEPPER` | required in every profile, for access codes, Base64, at least 32 bytes |
| `SMARTKEY_MESSAGE_ENCRYPTION_KEY`, `SMARTKEY_MESSAGE_ENCRYPTION_KEY_ID` | guest messages (32-byte AES key, Base64); required at startup only in production |
| `SMARTKEY_ICAL_ENCRYPTION_KEY` | iCal import feeds (32-byte AES key, Base64); required at startup only in production |
| `SMARTKEY_DB_URL`, `SMARTKEY_DB_USER`, `SMARTKEY_DB_PASSWORD` | database (default `jdbc:postgresql://localhost:5433/smartkey`) |
| `SMARTKEY_MQTT_ENABLED`, `SMARTKEY_MQTT_URL`, `SMARTKEY_MQTT_USER`, `SMARTKEY_MQTT_PASSWORD` | MQTT gateway (outside development: `ssl://` URL and credentials) |
| `SMARTKEY_MQTT_TRUSTSTORE_PATH`, `SMARTKEY_MQTT_TRUSTSTORE_PASSWORD` | PKCS12 truststore with the broker CA |
| `SMARTKEY_SMTP_*` | email delivery (disabled by default) |
| `SMARTKEY_PUBLIC_BASE_URL` | links in guest messages and iCal export |
| `SMARTKEY_TRUSTED_PROXIES` | CIDRs whose `X-Forwarded-For` is trusted |
| `SMARTKEY_API_DOCS_ENABLED` | expose API docs outside the development profile (default `false`) |
| `SMARTKEY_MEDIA_STORAGE_PATH` | uploaded images (default `./.smartkey-uploads`) |

Details are in [docs/api.md](docs/api.md), [docs/messaging.md](docs/messaging.md) and [docs/mqtt-protocol.md](docs/mqtt-protocol.md); the production settings are in [deploy/README.md](deploy/README.md).
