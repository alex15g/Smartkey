# SmartKey

SmartKey is a platform for running short-term rental cabins with smart key boxes. It combines a web platform (owner portal, staff portal, public guest website) with an IoT key-box system that hands out physical keys using one-time PIN codes over MQTT.

The project is a Java 21 / Spring Boot modular monolith with a PostgreSQL database, an MQTT gateway to the key boxes, a Next.js frontend and a software key-box simulator. It is a working prototype: the software parts are implemented and covered by automated tests, while cloud deployment is not done (see [Current status](#current-status)). The ESP32 firmware and the hardware notes live in the repository root (`../firmware`, `../tests/hil`); the project overview is in the [root README](../README.md).

## The problem

Small rental owners usually coordinate bookings, payments, cleaning and key handover by hand: messages, phone calls and someone waiting at the cabin with a key. SmartKey connects these steps:

- a guest books on the property website and receives arrival and departure PINs;
- the key box at the cabin checks the PIN through the backend and releases the key;
- the physical key events (key removed, key returned) drive the reservation state (checked in, checked out, overdue);
- the owner sees reservations, payments, device alerts, cleaning and maintenance in one portal.

The key box is a core part of the design, not an optional extra: check-in and check-out are confirmed by the physical events it reports.

## Main features

**Reservations and calendar**
- direct bookings from the public site (status `PENDING` until the owner confirms) and manual owner bookings;
- overlap protection with a PostgreSQL exclusion constraint on half-open stay periods `[check-in, check-out)`;
- manual calendar blocks, temporary reservation holds and iCal import/export (import feed URLs stored encrypted, SSRF-protected fetching);
- pricing with seasons, weekend prices, cleaning and extra-guest fees, long-stay discounts.

**Owner operations**
- offline payment records (cash, bank transfer, Revolut) with partial/paid status; there is no online payment processing;
- expenses and reports with CSV export, cleaning tasks with private cleaner links, maintenance tickets with history;
- staff invitations with per-cabin `CLEANING` or `RESERVATIONS` permissions;
- owner audit log and in-app notifications with an email outbox (retries, permanent failures, duplicate prevention).

**Guest side**
- public property and cabin pages, availability search, quotes and booking form;
- opaque guest reservation link with cancellation according to the accepted policy;
- scheduled guest messages (D1–D6, D8–D9) with encrypted payloads.

**Access and devices**
- two 6-digit one-time PINs per reservation (arrival and departure), stored only as HMAC-SHA256 values;
- PIN scans over MQTT become `UNLOCK` or `DENY` commands through a transactional outbox with retries, TTL and acknowledgements;
- physical events keep key, door and reservation state consistent (see [MQTT and IoT](#mqtt-and-iot-architecture));
- device alerts (tamper, power, forced door, unconfirmed unlocks, key state conflicts) reach the owner.

## Architecture

```
 Guests / owners / staff
          │  HTTPS
 ┌────────▼─────────┐       /api rewrite        ┌──────────────────────────────┐
 │ Next.js frontend │ ────────────────────────▶ │ Spring Boot backend          │
 │ public site,     │                           │ modular monolith:            │
 │ owner & staff    │                           │ auth, property, cabin,       │
 │ portal           │                           │ reservation, pricing,        │
 └──────────────────┘                           │ payment, calendar, ical,     │
                                                │ access, device, messaging,   │
                                                │ owner, security              │
                                                └───────┬──────────────┬───────┘
                                                        │ JDBC         │ MQTT (QoS 1)
                                                ┌───────▼──────┐  ┌────▼─────────┐
                                                │ PostgreSQL 16│  │  Mosquitto   │
                                                │ + Flyway     │  │  broker      │
                                                └──────────────┘  └────┬─────────┘
                                                                       │
                                                        key boxes (ESP32) /     
                                                        Java key-box simulator
```

Modules talk to each other through small gateway interfaces (for example `AccessGateway`, `CabinGateway`, `ReservationGateway`) and Spring events, inside one deployable application.

## Technology

| Area | Stack |
|---|---|
| Backend | Java 21, Spring Boot 3.5 (Web, Security, OAuth2 resource server with JWT, Data JPA, Validation, Mail, Actuator), SpringDoc OpenAPI |
| Database | PostgreSQL 16, Flyway forward-only migrations (`src/main/resources/db/migration`) |
| Messaging | Eclipse Paho MQTT client 1.2.5, Eclipse Mosquitto 2 |
| Frontend | Next.js 16, React 19, TypeScript 5, Tailwind CSS 4 |
| Tests | JUnit 5, Spring Boot Test, Testcontainers (PostgreSQL, Mosquitto), Mockito; Vitest + React Testing Library; Playwright |
| Delivery | GitHub Actions, multi-stage Dockerfiles |

## Database and migrations

The schema is created only by Flyway migrations (`V1` … `V46`); Hibernate runs in `validate` mode. Old migrations are never edited, every change is a new forward migration. Notable constraints are enforced by the database itself: the reservation overlap exclusion constraint, allowed status values, and unique keys for idempotency and deduplication.

## MQTT and IoT architecture

Topics (`smartkey/devices/{deviceId}/...`) and payloads are defined in [docs/mqtt-protocol.md](docs/mqtt-protocol.md).

- **Box → backend:** `scan`, `acks`, `events`, `status` (heartbeat and last will). **Backend → box:** `commands`.
- **Delivery:** QoS 1 with persistent sessions. The backend acknowledges a message only after its database transaction commits; every box message carries a `messageId` that is deduplicated in `processed_messages`.
- **Failures:** temporary database failures leave the message unacknowledged so the broker redelivers it. Permanent or unreadable messages are stored in a dead-letter table (`device_dead_letters`) before they are acknowledged; scan payloads are stored without the PIN.
- **Commands:** written to a transactional outbox, retried until acknowledged or until they expire, and never executed late. Startup validation ensures `max-attempts × (ack-timeout + 2 s scheduling)` fits within `unlock-ttl`.
- **Physical consistency:** `KEY_REMOVED` is accepted only behind an open (or not yet reported) door; behind a closed door it changes nothing and raises a `KEY_STATE_CONFLICT` alert. Repeated and out-of-order events cannot overwrite newer state.
- **Check-in rule:** a stay becomes `CHECKED_IN` only when one opening (after the last unlock) shows both `KEY_REMOVED` and `DOOR_CLOSED`, in any arrival order, and the opening came from an arrival PIN, an owner remote unlock or an offline backup code. A staff card opening never checks a guest in. The arrival PIN is used up at that moment, not when the door opens; if the box reports that the key is missing the door still opens, the PIN stays valid and the owner gets an `ARRIVAL_KEY_MISSING` alert. A stay turns `OVERDUE` exactly when the departure PIN window ends (`smartkey.reservation.departure-grace`, 2 hours by default, one property for both).
- **Failed unlocks:** a PIN is given back only when the box proves the door stayed locked (a `REJECTED` acknowledgement, or a command that expired before any publish attempt). When the result is uncertain (no acknowledgement, expired after sending), the PIN stays used and the owner gets an alert with instructions to issue new codes.

### Device simulator

`com.smartkey.simulator.KeyBoxSimulator` behaves like a key box over MQTT: scans, door and key events, heartbeats and last will, and command acknowledgements. It is used for local development and in tests. It supports plain TCP for the development broker and TLS with per-box credentials:

```bash
mvn -q exec:java -Dexec.mainClass=com.smartkey.simulator.KeyBoxSimulator \
  -Dexec.args="--broker tcp://localhost:1883 --device box-1 --slots 2"
# production-like broker
#  --broker ssl://broker.example:8883 --username box-1 --password <box password> \
#  --truststore ca.p12 --truststore-password <store password>
```

The `exec:java` invocation assumes the Maven exec plugin is available from your local Maven setup; the class can also be started from the IDE.

## Security

- **Owner accounts:** BCrypt password hashes, HS256 access tokens, rotating refresh tokens stored as hashes with reuse detection. Roles are `OWNER` and `STAFF`, and staff access is limited to the cabins they were granted.
- **Authorization:** owner data is isolated by ownership checks in queries; another owner's resources answer `404`.
- **Rate limiting:** PostgreSQL-backed fixed-window limits for login, registration, refresh, public booking and access scans (HTTP 429 with Problem Details), plus failed-PIN lockout.
- **Sensitive data:** PINs are never stored, logged, audited or put in notifications in plain text. iCal feed URLs and guest message payloads are encrypted with AES-GCM.
- **API documentation:** Swagger UI and `/v3/api-docs` are enabled only in the `development` profile (or explicitly with `SMARTKEY_API_DOCS_ENABLED=true`). Everywhere else they are disabled and denied by Spring Security.
- **Device authentication:**
  - The shared `X-Device-Key` HTTP endpoint exists only in the `development` profile.
  - In production the backend refuses to start without MQTT credentials and an `ssl://` broker URL, and it validates the broker certificate against a configured truststore with hostname verification.
  - The production Mosquitto example ([mosquitto/production.conf.example](mosquitto/production.conf.example)) has a single TLS listener, no anonymous access, one password entry per key box, and an ACL ([mosquitto/acl.example](mosquitto/acl.example)) that limits each box (username = `deviceId`) to its own topics. Integration tests run this exact configuration in a broker container.

## Automated testing

```bash
# backend: unit and integration tests, then the jar (Docker must be running)
mvn clean verify

# frontend
cd frontend
npm ci
npm run lint
npm run typecheck
npm test            # Vitest
npm run test:e2e    # Playwright against a local mock API
npm run build
```

- **Backend integration tests:** they use Testcontainers. Leave `SMARTKEY_TEST_DB_URL` unset so every run gets an isolated PostgreSQL 16 container; never point it at a development database. MQTT tests start their own Mosquitto containers, including a TLS broker built from the production configuration with certificates generated at test time.
- **Coverage:** access codes, the device flow and reliability, DLQ, key-event consistency and failed unlocks; payments, iCal, calendar blocks and holds; staff, audit, notifications, maintenance and cleaning; rate limiting and authentication; API documentation exposure.

## CI pipeline

[.github/workflows/ci.yml](../.github/workflows/ci.yml) runs on every push and pull request:

1. **backend** – Java 21, Maven cache, `docker compose config`, `mvn clean verify`, uploads the jar;
2. **frontend** – Node.js 22, `npm ci`, lint, type check, Vitest, Playwright (mock API), production build;
3. **docker-images** – builds the backend and frontend images after both test jobs pass.

## Docker

```bash
# backend image (multi-stage, JRE-only runtime, non-root user)
docker build -t smartkey-backend .

# frontend image (Next.js standalone server, non-root user);
# the /api rewrite target is fixed at build time
docker build -t smartkey-frontend --build-arg SMARTKEY_API_URL=http://backend:8080 frontend
```

Run the backend with secrets from the environment (never baked into the image):

```bash
docker run -p 8080:8080 \
  -e SMARTKEY_DB_URL=jdbc:postgresql://db:5432/smartkey -e SMARTKEY_DB_USER=... -e SMARTKEY_DB_PASSWORD=... \
  -e SMARTKEY_JWT_SECRET=... -e SMARTKEY_ACCESS_PEPPER=... \
  -v smartkey-uploads:/app/data smartkey-backend
docker run -p 3000:3000 smartkey-frontend
```

`docker-compose.yml` provides only the local development dependencies (PostgreSQL on port 5433 and an anonymous development Mosquitto on 1883).

## Local development

**Prerequisites:** Java 21, Maven 3.9+, Node.js 20.9+ (CI uses 22), Docker Desktop or Docker Engine.

```bash
docker compose up -d                         # PostgreSQL + development broker
export SMARTKEY_JWT_SECRET="$(openssl rand -base64 32)"
export SMARTKEY_ACCESS_PEPPER="$(openssl rand -base64 32)"
export SPRING_PROFILES_ACTIVE=development     # dev conveniences, Swagger UI
export SMARTKEY_MQTT_ENABLED=true             # optional: talk to the local broker
mvn spring-boot:run

cd frontend && npm ci && npm run dev          # http://localhost:3000
```

In the `development` profile, Swagger UI is at `http://localhost:8080/swagger-ui/index.html`.

### Environment variables

| Variable | Needed for |
|---|---|
| `SMARTKEY_JWT_SECRET` | required, Base64, at least 32 bytes |
| `SMARTKEY_ACCESS_PEPPER` | required for access codes, Base64, at least 32 bytes |
| `SMARTKEY_DB_URL`, `SMARTKEY_DB_USER`, `SMARTKEY_DB_PASSWORD` | database (default `jdbc:postgresql://localhost:5433/smartkey`) |
| `SMARTKEY_MESSAGE_ENCRYPTION_KEY`, `SMARTKEY_MESSAGE_ENCRYPTION_KEY_ID` | encrypted guest messages (32-byte AES key, Base64) |
| `SMARTKEY_ICAL_ENCRYPTION_KEY` | iCal import feeds (32-byte AES key, Base64) |
| `SMARTKEY_MQTT_ENABLED`, `SMARTKEY_MQTT_URL`, `SMARTKEY_MQTT_USER`, `SMARTKEY_MQTT_PASSWORD` | MQTT gateway (outside development: `ssl://` URL and credentials) |
| `SMARTKEY_MQTT_TRUSTSTORE_PATH`, `SMARTKEY_MQTT_TRUSTSTORE_PASSWORD` | PKCS12 truststore with the broker CA |
| `SMARTKEY_SMTP_*` | email delivery (disabled by default) |
| `SMARTKEY_PUBLIC_BASE_URL` | links in guest messages and iCal export |
| `SMARTKEY_TRUSTED_PROXIES` | CIDRs whose `X-Forwarded-For` is trusted |
| `SMARTKEY_API_DOCS_ENABLED` | expose API docs outside the development profile (default `false`) |
| `SMARTKEY_MEDIA_STORAGE_PATH` | uploaded images (default `./.smartkey-uploads`) |

Generate every secret freshly and keep it out of source control. More detail is in [docs/api.md](docs/api.md), [docs/messaging.md](docs/messaging.md), [docs/public-website.md](docs/public-website.md) and [docs/mqtt-protocol.md](docs/mqtt-protocol.md).

## Current status

**Implemented and covered by automated tests:**
- the backend features above, including the MQTT reliability and security behaviour;
- the frontend unit tests and the public guest booking flow in Playwright, against a mock API.

**Implemented, not yet manually validated end to end:**
- the owner and staff portals against a real backend;
- SMTP delivery with a real provider;
- iCal sync with real external calendars;
- a production Mosquitto deployment with real certificates.

**Planned or outside this repository:**
- the assembled key-box enclosure and battery operation (the firmware is in `../firmware`, see the root README for what was checked on the board);
- cloud deployment;
- online payment processing.

## Known limitations and future work

- **Credential provisioning:** per-box MQTT accounts are created, rotated and revoked through the backend with the Mosquitto Dynamic Security plugin (`/api/key-boxes/{id}/mqtt-credentials`); a rotation or revocation closes the open session. The broker confirming a new password while the database commit fails is covered by "issue again" (see `docs/development/NEXT_TASKS.md`, R-1).
- **Unlock outcomes:** an unlock whose outcome is uncertain intentionally keeps the PIN used; the owner must check with the guest and issue new codes.
- **Message reprocessing:** dead-letter messages are kept for investigation and manual reprocessing; there is no admin UI or automatic replay, and no retention cleanup for that table yet.
- **Refresh tokens:** the auth API still returns the refresh token in its JSON response; the Next.js route handler moves it into an `HttpOnly` cookie, so browsers never see it.
- **Data retention:** guest data is anonymized after a retention period (default 365 days, a provisional value); the legal review of that period and of the privacy text is open.
