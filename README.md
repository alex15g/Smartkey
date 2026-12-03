# SmartKey

A key box with an electronic lock for short-term rental cabins, plus the web platform that runs it. A guest gets two one-time PIN codes, types the arrival code on the box keypad, takes the key, and later returns it with the departure code. The box reports what physically happened (door, key) and the reservation state follows those events.

It is a personal university project (Software Engineering, UTCN), not a thesis project.

It is a working prototype: the backend, the frontend and the firmware are implemented and tested, one real box (an ESP32 board on a bench, not yet in an enclosure) was used for the hardware checks, and everything else is covered by a software key-box simulator. Nothing is deployed on a server. The [Status](#status) and [Known limitations](#known-limitations) sections say exactly what was and was not checked.

<!-- draft: de rescris -->
## What problem it solves

Small rental owners usually hand over keys by hand: messages, phone calls, someone waiting at the cabin. SmartKey replaces the handover with a box at the cabin:

- the guest books on the property website and receives an arrival code and a departure code;
- the box checks the code and releases the key;
- the key and door events (key removed, key returned, door closed) decide the check-in and the check-out, not a button in the portal;
- the owner sees reservations, payments, cleaning and device alerts in one portal.

If the internet or the backend is down, the box falls back to a degraded mode where it accepts pre-loaded backup codes checked locally.

## Architecture

```mermaid
flowchart LR
    subgraph Box["Key box (ESP32)"]
        KP[Keypad] --- FW[Firmware]
        RF[RFID reader] --- FW
        SE[Door and key sensors] --- FW
        FW --- RL[Relay and lock]
        FW --- OL[OLED]
    end
    Box -- "MQTT, QoS 1" --> MQ[(Mosquitto)]
    MQ <-- "MQTT" --> BE[Spring Boot backend]
    BE <-- "JDBC" --> DB[(PostgreSQL)]
    FE[Next.js frontend] -- "/api (route handler)" --> BE
    BE -- SMTP --> MAIL[Email]
    BE -- "iCal import" --> CAL[External calendars]
    G[Guests, owners, staff] --> FE
    SIM[Java simulator] -. "same MQTT contract" .-> MQ
```

- **Box to backend:** the box publishes `scan`, `acks`, `events` and `status` messages; the backend publishes `commands` (`UNLOCK`, `DENY`, `SYNC_CODES`, `TIME`). The contract is in [smartkey-backend/docs/mqtt-protocol.md](smartkey-backend/docs/mqtt-protocol.md).
- **Reliability:** commands go through a transactional outbox with retries, a time limit and acknowledgements. Box messages are deduplicated by `messageId`, and messages that cannot be processed go to a dead-letter table.
- **Backend:** one Spring Boot application split into modules (auth, property, cabin, pricing, reservation, payment, calendar, ical, access, device, messaging, owner, security, privacy). Modules talk through small gateway interfaces and Spring events.
- **Frontend:** the public site, the guest reservation page, the owner portal and the staff portal in one Next.js application. Browser calls to `/api/*` go through a route handler that keeps the refresh token in an `HttpOnly` cookie.

## Main features

<!-- draft: de rescris -->
**Access and codes**
- two distinct 6-digit one-time PINs per reservation (arrival and departure), shown once, each usable once;
- the arrival PIN is only used up when the stay actually checks in (key removed and door closed in the same opening); the departure PIN works only after check-in and until check-out plus a grace period;
- staff RFID cards registered by the owner, and remote unlock from the portal with a mandatory reason;
- lockout after repeated wrong codes, on the backend and on the box.

**Reservations**
- direct bookings from the public site (pending until the owner confirms) and manual owner bookings;
- no two active reservations overlap, enforced by a PostgreSQL exclusion constraint;
- states `PENDING`, `CONFIRMED`, `CHECKED_IN`, `CHECKED_OUT`, `CANCELLED`, `OVERDUE`, `NO_SHOW`;
- pricing with seasons, weekend prices, cleaning and extra-guest fees, long-stay discount, extras and coupons;
- early check-in and late check-out requests, and extending a stay that is in progress.

**Messages to guests**
- scheduled emails around the stay (confirmation, guest link, codes, departure reminder, thank-you);
- editable templates, previews, retries with backoff; message text is stored encrypted until the SMTP server accepts it.

**Owner and staff portal**
- dashboard, calendar and timeline, reservations, reports with CSV and PDF export, expenses;
- cleaning tasks with private cleaner links, maintenance tickets, incidents, recurring tasks;
- staff invitations with per-cabin permissions, an audit log, in-app notifications with an email outbox;
- Romanian and English.

**Payments**
- offline payment records only (cash, bank transfer, Revolut): deposits, balances, refunds, due dates, a pro-forma PDF. There is no online payment processing.

**Calendar and iCal**
- manual blocks and temporary holds;
- iCal import (feed URLs stored encrypted, SSRF-protected fetching) with explicit linking and conflict alerts, and a secret-token iCal export.

**Alerts**
- device offline, door left open, forced door, key state conflicts, failed or unconfirmed unlocks, repeated wrong codes, power lost, low battery;
- shown in the portal, important ones also by email.

**Degraded (offline) mode**
- when the box loses the broker it keeps working locally with backup codes the backend sent in advance (PBKDF2 verifiers, not the codes);
- it keeps a journal of events in flash and reports them with their real times after reconnecting.

## Technology

| Area | Stack |
|---|---|
| Backend | Java 21, Spring Boot 3.5.7 (Web, Security with JWT, Data JPA, Validation, Mail, Actuator), Flyway, SpringDoc OpenAPI, OpenPDF, Eclipse Paho MQTT 1.2.5 |
| Database | PostgreSQL 16, 46 Flyway migrations |
| Broker | Eclipse Mosquitto 2 (Dynamic Security plugin in the production setup) |
| Frontend | Next.js 16, React 19, TypeScript 5, Tailwind CSS 4 |
| Firmware | C, ESP-IDF 5.4 on FreeRTOS, built with PlatformIO |
| Tests | JUnit 5, Spring Boot Test, Testcontainers; Vitest, React Testing Library, Playwright; Unity (firmware on PC); pytest, pyserial, paho-mqtt (real board) |
| Delivery | Docker (multi-stage images), Docker Compose, Caddy, GitHub Actions |

## Repository structure

| Folder | What is in it |
|---|---|
| `smartkey-backend/` | the Spring Boot backend (`src/`), its Docker and Compose files, and the project documentation |
| `smartkey-backend/frontend/` | the Next.js application (public site, guest page, owner and staff portal) |
| `smartkey-backend/src/main/java/com/smartkey/simulator/` | the Java key-box simulator |
| `smartkey-backend/docs/` | architecture, API, MQTT contract, firmware and hardware notes, runbook, [index](smartkey-backend/docs/README.md) |
| `smartkey-backend/mosquitto/` | the development broker config and the production broker example |
| `smartkey-backend/deploy/` | production example: Caddyfile, lab certificates script, backup scripts |
| `smartkey-backend/perf/` | performance measurements (k6 and SQL benchmarks) |
| `firmware/` | ESP32 firmware: pure logic components, drivers, tasks, host tests |
| `tests/hil/` | pytest tests that run against the real board, with their own test stack |
| `.github/workflows/` | CI for the backend and frontend, and for the firmware |

## Running locally

Prerequisites: Java 21, Maven 3.9+, Node.js 22 (CI version), Docker, PowerShell. For the firmware: PlatformIO and, for the host tests, `gcc`. Commands are for PowerShell, from the repository root.

**1. Backend**

```powershell
cd smartkey-backend
docker compose up -d                       # PostgreSQL on 5433 and an anonymous development broker on 1883
Copy-Item start-dev.ps1.example start-dev.local.ps1   # ignored by git
```

Fill `start-dev.local.ps1` with your own values. It needs `SMARTKEY_MESSAGE_ENCRYPTION_KEY` and `SMARTKEY_ICAL_ENCRYPTION_KEY` (Base64, 32 bytes). The backend also needs `SMARTKEY_JWT_SECRET` and `SMARTKEY_ACCESS_PEPPER` (Base64, at least 32 bytes); set them in the same file. One way to generate a value:

```powershell
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

```powershell
.\start-dev.ps1                            # profile "development", runs "mvn spring-boot:run", MQTT on
```

Swagger UI is at `http://localhost:8080/swagger-ui/index.html` in the development profile only. SMTP stays off unless `SMARTKEY_SMTP_ENABLED` is `true`.

**2. Frontend**

```powershell
cd smartkey-backend\frontend
npm ci
npm run dev                                # http://localhost:3000, calls the backend at http://localhost:8080
```

`SMARTKEY_API_URL` changes the backend address (see `frontend/.env.example`).

**3. Simulator** (a fake key box over MQTT; needs the broker from step 1 and a registered box in the portal)

```powershell
cd smartkey-backend
mvn -q exec:java "-Dexec.mainClass=com.smartkey.simulator.KeyBoxSimulator" "-Dexec.args=--broker tcp://localhost:1883 --device box-1 --slots 2"
```

The `exec:java` goal assumes the Maven exec plugin is available on your machine; the class can also be started from an IDE. Console commands of the simulator are described in [smartkey-backend/README.md](smartkey-backend/README.md).

**4. Firmware** (ESP32 DevKit, 30 pins)

```powershell
cd firmware
pio test -e native                         # logic tests on the PC, needs gcc
pio run -e esp32dev                        # build
pio run -e esp32dev -t upload              # upload to the board
pio device monitor                         # serial monitor, 115200
```

In the serial monitor the box is configured with `wifi`, `mqtt` and `device` commands (details in [firmware/README.md](firmware/README.md)). If `pio` is not in `PATH`, use `$env:USERPROFILE\.platformio\penv\Scripts\pio.exe`.

**5. Tests**

```powershell
cd smartkey-backend
mvn clean verify                           # all backend tests, Docker must be running

cd frontend
npm run lint; npm run typecheck
npm test                                   # Vitest
npm run test:e2e                           # Playwright against a mock API
```

The tests on the real board are described in [tests/hil/README.md](tests/hil/README.md).

## Testing strategy

| Level | What | How many |
|---|---|---|
| Backend unit and integration | JUnit 5 and Spring Boot Test against a real PostgreSQL 16 and real Mosquitto brokers started by Testcontainers; includes concurrency, MQTT redelivery, dead letters, a TLS broker with the production configuration | 871 tests; the last full run (3 Dec 2026, from `target/surefire-reports`) had 0 failures, 0 errors, 0 skipped |
| Frontend unit and component | Vitest and React Testing Library | 566 tests in 53 files (listed with `vitest list`; not run when this was written) |
| Frontend end to end | Playwright with Chromium against a mock API | 85 tests in 12 files (listed with `playwright test --list`; not run when this was written) |
| Firmware logic on the PC | Unity, `pio test -e native`: state machine, protocol, command guard, offline code check, journal, power monitor | 363 tests, all passed (run on 3 Dec 2026) |
| Real board | pytest with a serial port, MQTT client and a TCP proxy that can cut the link; part 1 needs no person, part 2 needs a person at the box | 180 pytest tests collected: 137 tool tests that need no board, 25 automatic board tests, 18 tests with a person (written, not run on the board) |
| Load and performance | k6 scenarios and SQL benchmarks, results in [smartkey-backend/docs/performance-report.md](smartkey-backend/docs/performance-report.md) | measurements, not pass/fail tests |

Test counts are taken from the code and tool output, not from memory; they change as tests are added.

CI is defined in `.github/workflows/ci.yml` (backend, frontend, Docker images) and `.github/workflows/firmware.yml` (host tests and build). The project documents say these workflows had not been run on GitHub yet; check the Actions tab for current results.

## Security design

What is protected and how (no secrets are stored in the repository: configuration comes from environment variables, and `.env`, keys and certificates are git-ignored):

- **Access codes.** PINs are generated with a cryptographic random generator and never stored in plain text: the backend stores an HMAC-SHA256 keyed with a secret pepper from the environment, and the HMAC also covers the cabin and the box identity. PINs are not written to logs, audit entries or notifications, and are shown once.
- **Offline codes.** A box in degraded mode checks backup codes locally. The backend sends it PBKDF2-HMAC-SHA256 verifiers with a random salt, not the codes. Comparison is constant-time, every code works once, and a use is reported after reconnecting.
- **RFID cards.** Only an HMAC of the card UID is stored.
- **Accounts.** BCrypt password hashes, short-lived JWT access tokens, rotating refresh tokens stored as hashes with reuse detection, delivered to the browser as an `HttpOnly` cookie by the frontend. Staff see only the cabins they were granted; another owner's resources answer `404`.
- **Sensitive data at rest.** Guest message text and iCal feed URLs are encrypted with AES-GCM. Guest data is anonymized after a retention period.
- **Abuse limits.** PostgreSQL-backed rate limiting on login, registration, token refresh, public booking and box scans (HTTP 429), and a lockout after repeated wrong PINs.
- **Audit log.** Owner actions (remote unlock, price changes, backup codes, staff changes and more) are recorded without secrets.
- **Device channel.** In the production configuration the broker has one TLS listener, no anonymous clients, and one account per box; each box can only use its own topics (ACL through the Dynamic Security plugin). The backend refuses to start in production without TLS, credentials and a truststore. The backend never trusts a state change that does not match the physical events (for example, a key removed behind a closed door is a conflict, not a check-in).
- **Commands.** Every command has an id and an expiry; the box ignores duplicates and expired commands, and stays locked when anything is uncertain.
- **Production startup check.** The backend lists weak or missing settings by name (never by value) and refuses to start.

To report a vulnerability, see [smartkey-backend/docs/SECURITY.md](smartkey-backend/docs/SECURITY.md).

## License

License: MIT (see [LICENSE](LICENSE)).

## Known limitations

Each item was checked against the code or the documents when this README was written.

- **Flash is not encrypted.** The box keeps the Wi-Fi password, the MQTT password and the offline code verifiers in plain NVS. Someone with physical access to the board can read them, and an offline PIN can then be found by brute force.
- **TLS to the broker is implemented on the backend side only.** The production broker setup (TLS on 8883, no anonymous access, per-box accounts) exists and is tested with Testcontainers. The development broker is plain TCP on 1883 and anonymous. The firmware has the TLS code path switched off (`MQTT_USE_TLS false`) and no CA provisioning, so the current firmware cannot connect to the TLS-only production broker.
- **RFID UIDs can be cloned.** A card UID is an identifier, not a secret.
- **Guest PINs do not work offline.** Reservation codes are not pre-loaded to the box; offline, only backup codes work.
- **Backup codes last 30 days and are not renewed automatically.** The owner must create a new one before it expires (at most 3 live per box slot).
- **No time, no offline code.** The box has no battery-backed clock; after a reboot without both internet and broker, it refuses every offline code.
- **Extending a stay re-prices the whole stay at today's tariff** when the price is automatic and has no extras or coupon.
- **`droppedEvents` is not stored.** The box reports how many events it lost with a full journal; the backend accepts the field but does not save it.
- **`POWER_RESTORED` can be missed after a reboot.** The power monitor starts by assuming the mains is present, so if the adapter returns while the box is down, no `POWER_RESTORED` is sent (from reading the code; not tested on the board).
- **No tamper sensor.** The backend can handle a `TAMPER` event, but no sensor is chosen or mounted.
- **"Door left open" exists only in the backend.** The backend raises it after a limit (5 minutes by default); the box itself has no such alert.
- **The box dies with the adapter if there is no battery.** It is powered from the 12 V chain; without a battery it cannot report the outage, and the backend then shows it offline after about 90 seconds, not as a power loss. The battery is not installed yet.
- **Real email providers.** SMTP delivery of guest messages was not validated with a real provider; account emails were checked manually with one provider.
- **Owner and staff portals** have automated tests but were not manually accepted end to end.
- **Production deployment** was only tried on a throwaway local stack (lab CA, no public domain).

## Status

| Area | State | Evidence |
|---|---|---|
| Backend | implemented, verified by automated tests | 871 tests, 0 failures in the last full run (3 Dec 2026) |
| Frontend | implemented, verified by automated tests | 566 Vitest and 85 Playwright tests (Playwright uses a mock API) |
| Firmware logic | implemented, verified on the PC | 363 native tests passed (3 Dec 2026) |
| Production stack | verified on a local throwaway stack only | documented in `docs/runbook-production.md` and `docs/development/CURRENT_STATE.md` |
| Board: RC522 RFID reader, keypad, OLED, buzzer, door sensor, key sensor, relay and lock | verified on the board by the project owner | `docs/hardware/HARDWARE.md` |
| Board: flows up to stage 8 (cards, door events, degraded mode, offline codes, offline journal, resets) | verified on the board by the project owner (about 4 s per offline check measured) | `docs/firmware/FIRMWARE.md` |
| Board: not verified | time from the backend (`TIME`) and SNTP as a fallback clock, the journal of 32 events and the conversion of the old one, the relay pulse log line, power calibration and monitoring (`POWER_MAINS_ENABLED` and `POWER_BATTERY_ENABLED` are `false`), TLS in the firmware (off). These have only PC or simulator tests | `docs/firmware/FIRMWARE.md` |
| Board: tests with pytest (real-board suite) | written, not run | `tests/hil/README.md` |
| Next | battery and final power supply, power monitoring on the board, full test run on the real board, enclosure, demo | `docs/hardware/HARDWARE.md`, `firmware/POWER_CALIBRATION.md` |

<!-- draft: de rescris -->
## Documentation

The index of all documents is in [smartkey-backend/docs/README.md](smartkey-backend/docs/README.md). Start with the [master plan](smartkey-backend/docs/SMARTKEY_MASTER_PLAN.md) (what is built and why), the [MQTT contract](smartkey-backend/docs/mqtt-protocol.md) and the [firmware notes](smartkey-backend/docs/firmware/FIRMWARE.md).
