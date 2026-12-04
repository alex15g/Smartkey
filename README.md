# SmartKey

A key box with an electronic lock for short-term rental cabins, and the web platform that runs it: bookings, one-time access codes, check-in and check-out driven by the box sensors, and an offline mode.

[![ci](https://github.com/alex15g/Smartkey/actions/workflows/ci.yml/badge.svg)](https://github.com/alex15g/Smartkey/actions/workflows/ci.yml)
[![firmware](https://github.com/alex15g/Smartkey/actions/workflows/firmware.yml/badge.svg)](https://github.com/alex15g/Smartkey/actions/workflows/firmware.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

<!-- main photo: the prototype key box closed, from the front, keypad and OLED visible, idle screen on; no address, no house number, no real key tag -->
![SmartKey key box prototype](smartkey-backend/docs/images/hardware/01-keybox-closed.jpg)

## What SmartKey is

SmartKey replaces the hand-over of keys at a holiday cabin. The owner publishes the cabins on a small booking site; a guest books, receives two one-time PIN codes (arrival and departure) and a private guest link. At the cabin, the guest types the arrival code on the box keypad, the backend checks it over MQTT and the box opens one key compartment. The reservation becomes `CHECKED_IN` only when the box reports that the key left the compartment and the door closed again; it becomes `CHECKED_OUT` when the key is back and the door is closed. If the internet or the backend is down, the box switches to a degraded mode and accepts backup codes that it checks locally, and it reports everything it did when the link comes back.

It is a personal university project (Software Engineering, UTCN), built as a working prototype: one real board on a bench, a software simulator for everything else, nothing deployed on a public server. See [Status](#status) and [Known limitations](#known-limitations) for exactly what was checked and how.

## Contents

- [Features](#features)
- [Architecture](#architecture)
- [Hardware](#hardware)
- [Software](#software)
- [MQTT protocol in short](#mqtt-protocol-in-short)
- [Security in short](#security-in-short)
- [Testing](#testing)
- [Repository structure](#repository-structure)
- [Running locally](#running-locally)
- [Status](#status)
- [Known limitations](#known-limitations)
- [Documentation](#documentation)
- [License and author](#license-and-author)

## Features

**Access codes and the key box**
- two distinct 6-digit one-time PINs per reservation, one for arrival and one for departure, each valid only in its own time window and shown once;
- the arrival PIN is used up by the check-in itself (key removed and door closed in the same opening), so a guest who opens and closes without taking the key can try again; the departure PIN works only after check-in;
- staff RFID cards registered by the owner per cabin, and remote unlock from the portal with a mandatory reason;
- lockout after 5 wrong codes for 5 minutes, on the backend and on the box;
- the box keeps working without the backend: backup codes (8 digits, valid 30 days, created by the owner) are checked on the box and reported later.

**Reservations and the booking site**
- public property site with search, availability calendar, prices and a booking form; bookings wait for the owner unless the cabin allows instant booking;
- manual bookings by the owner, iCal import from external calendars with conflict alerts, and a secret iCal export link;
- overlapping reservations of the same cabin are impossible (PostgreSQL exclusion constraint);
- statuses `PENDING`, `CONFIRMED`, `CHECKED_IN`, `CHECKED_OUT`, `OVERDUE`, `NO_SHOW`, `CANCELLED`, `REJECTED`;
- pricing with seasons, weekend prices, cleaning and extra-guest fees, long-stay discount, extras and coupons;
- early check-in and late check-out requests, extending a stay in progress, guest cancellation within the policy.

**Guest page**
- private link, no account: stay details, online check-in (arrival time, vehicle plate, house rules), house guide, early check-in and late check-out requests, cancellation when the policy allows it;
- the property site also has a contact page with the owner's FAQ.

**Messages**
- scheduled guest emails around the stay (confirmation, arrival instructions, codes, departure reminder, review request, changes and cancellations) from editable templates with preview;
- retries with backoff; the message text is stored encrypted until the mail server accepts it.

**Owner and staff portal**
- overview, calendar timeline, reservations, payments (offline records only: cash, bank transfer, Revolut), deposits, expenses, reports with CSV and PDF export;
- key boxes and slots with live door and key state, event history, alerts, backup codes, staff cards, per-box MQTT accounts;
- cleaning tasks (with a private link for the cleaner), maintenance tickets, incidents, recurring tasks, trade contacts;
- staff invitations with per-cabin permissions, audit log of owner actions, in-app notifications with email copies;
- Romanian and English.

**Alerts**
- device offline, door left open, door opened without an unlock, key state conflicts, failed or unconfirmed unlocks, repeated wrong codes, backup code used, power lost, low battery.

## Architecture

```mermaid
flowchart LR
    subgraph BOX["Key box (ESP32)"]
        KP["Keypad"] --> FW["Firmware<br/>ESP-IDF, FreeRTOS"]
        RF["RFID reader"] --> FW
        SEN["Door and key sensors"] --> FW
        FW --> RL["Relay and lock"]
        FW --> UI["OLED and buzzer"]
    end
    FW <-->|"MQTT, QoS 1"| MQ[("Mosquitto")]
    SIM["Java simulator"] -. "same MQTT contract" .-> MQ
    MQ <-->|"MQTT"| BE["Spring Boot backend"]
    BE <-->|"JDBC"| DB[("PostgreSQL")]
    BE -- "SMTP" --> MAIL["Email"]
    BE -- "HTTPS" --> ICAL["iCal feeds"]
    FE["Next.js frontend"] -- "/api route handler" --> BE
    USERS["Guests, owners, staff"] -- "HTTPS" --> FE
```

- **Backend:** one Spring Boot application split into modules (auth, property, cabin, pricing, reservation, payment, calendar, ical, access, device, messaging, owner, security, privacy). Modules talk through small gateway interfaces and Spring events. The schema is created only by 46 Flyway migrations.
- **Device channel:** the box publishes `scan`, `acks`, `events` and `status`; the backend publishes `commands`. Commands go through a transactional outbox with retries, an ack timeout and an expiry; box messages are deduplicated by `messageId`, and messages that cannot be processed go to a dead-letter table.
- **Frontend:** public site, guest page, owner portal and staff portal in one Next.js application. Browser calls go through a route handler that keeps the refresh token in an `HttpOnly` cookie.
- **Simulator:** a Java key box that speaks the same MQTT contract, used for everything the real board was not tested with.

The full set of diagrams is in [smartkey-backend/docs/architecture.md](smartkey-backend/docs/architecture.md): the [data model](smartkey-backend/docs/architecture.md#data-model) from the migrations, [check-in and check-out](smartkey-backend/docs/architecture.md#check-in-and-check-out), and the [offline mode](smartkey-backend/docs/architecture.md#offline-degraded-mode) sequence.

### Design diagrams (UML)

The UML diagrams drawn at the start of the project (context, use cases, classes, database, components, activity, sequences, collaboration) are in [smartkey-backend/docs/uml/](smartkey-backend/docs/uml/README.md), in Romanian, with a table that says which ones still match the code. Two that still do:

Use cases of the public site and of reservations: the guest books without an account, the owner and staff manage reservations, prices and access codes.

![Use cases: public site and reservations](smartkey-backend/docs/uml/01-use-case-public-site.png)

Use cases of the key handover: check-in and check-out with a code, checking the key return, manual opening with a staff card.

![Use cases: access and key handover](smartkey-backend/docs/uml/03-use-case-access-and-keys.png)

### Reservation states

```mermaid
stateDiagram-v2
    [*] --> PENDING: direct booking
    [*] --> CONFIRMED: owner booking or linked iCal event
    PENDING --> CONFIRMED: owner confirms, or instant booking
    PENDING --> REJECTED: owner rejects
    PENDING --> CANCELLED: cancelled
    CONFIRMED --> CANCELLED: cancelled
    CONFIRMED --> CHECKED_IN: key removed and door closed
    CONFIRMED --> NO_SHOW: window over, no check-in
    CHECKED_IN --> CHECKED_OUT: key back and door closed
    CHECKED_IN --> OVERDUE: key not back after check-out
    OVERDUE --> CHECKED_OUT: key back and door closed
```

### Key box mode

```mermaid
stateDiagram-v2
    [*] --> DEGRADED: boot
    DEGRADED --> ONLINE: Wi-Fi, MQTT session and a valid clock
    ONLINE --> DEGRADED: Wi-Fi or broker lost
    note right of ONLINE
        guest PINs and staff cards,
        decided by the backend
    end note
    note right of DEGRADED
        backup codes only, checked on the box,
        events kept in a flash journal
    end note
```

### Opening the box with a code

```mermaid
sequenceDiagram
    actor Guest
    participant Box as Key box
    participant BE as Backend
    participant DB as PostgreSQL
    Guest->>Box: arrival PIN
    Box->>BE: scan over MQTT (messageId, slot, code)
    BE->>DB: check the HMAC and the time window, store UNLOCK in the outbox
    BE->>Box: UNLOCK (commandId, expiresAt)
    Box->>Box: relay pulse, the compartment opens
    Box->>BE: ack OK, then DOOR_OPENED, KEY_REMOVED, DOOR_CLOSED
    BE->>DB: reservation CHECKED_IN, arrival PIN used up
```

## Hardware

One prototype box on a bench (ESP32 DevKit with 30 pins), wired by the author. The components and the measured values come from the project's hardware notes.

| Part | What is used | Role |
|---|---|---|
| Controller | ESP32 DevKit, 30 pins | firmware, Wi-Fi, MQTT |
| Card reader | RC522 RFID module on SPI, 3.3 V | staff cards |
| Keypad | 4x3 matrix keypad | codes |
| Display | SSD1306 OLED 128x64 on I2C | mode, prompts, lockout countdown |
| Buzzer | active buzzer | feedback beeps |
| Relay | 5 V relay module, active high, driven from 3.3 V, pull-down on the input | switches the lock; no click at power-up or reset |
| Lock | 12 V electromagnetic lock, fail-secure (locked without power) | opened by a 1 s pulse; about 2.1 A measured |
| Sensors | door contact sensor and key micro-switch, internal pull-ups | door closed, key in the compartment |
| Power | 19.5 V adapter, XL4015 buck set to 12 V, 5 A fuse, flyback diode on the lock | lock circuit |
| Power (planned) | LM2596 buck at 5 V for the ESP32 and the relay; 12 V 5 Ah battery with its own fuse and diode | the board runs from USB for now; the battery is not mounted |
| Measurement | 220 kΩ / 10 kΩ dividers with 100 nF on GPIO34 (mains) and GPIO35 (battery) | power lost and low battery alerts (firmware ready, wiring not tested) |

<!-- schematic: ESP32, RC522, keypad, OLED, buzzer, relay, lock with flyback diode, door and key sensors, power chain (adapter, XL4015, fuse, LM2596, battery marked as planned), divider on GPIO34; drawn in KiCad, Fritzing or draw.io -->
![Wiring schematic](smartkey-backend/docs/images/hardware/03-wiring-diagram.png)

<!-- photo: the box open, key compartment, key micro-switch, lock and strike plate, door sensor; no real key tag -->
![Inside the key box](smartkey-backend/docs/images/hardware/02-keybox-inside.jpg)

<!-- photo: the whole prototype on the bench, all modules wired, ideally with labels; no laptop screen in the background -->
![Prototype on the bench](smartkey-backend/docs/images/hardware/04-bench-prototype.jpg)

<!-- photo: close-up of the keypad and the OLED top bar (mode, Wi-Fi, MQTT); no hand typing a real code -->
![Keypad and OLED](smartkey-backend/docs/images/hardware/05-keypad-and-oled.jpg)

<!-- collage of OLED screens: idle ONLINE, input with asterisks, OFFLINE / FOLOSESTE UN COD, BLOCAT with the countdown, FARA ORA -->
![OLED screens](smartkey-backend/docs/images/hardware/06-oled-screens.jpg)

<!-- photo: 12 V lock, relay module, flyback diode and 5 A fuse -->
![Lock and relay](smartkey-backend/docs/images/hardware/07-lock-and-relay.jpg)

<!-- photo: power chain, 19.5 V adapter input, XL4015 at 12 V, fuse, LM2596 when mounted; caption says what is not mounted yet -->
![Power chain](smartkey-backend/docs/images/hardware/08-power-chain.jpg)

<!-- photo: magnetic door sensor and key micro-switch in place -->
![Door and key sensors](smartkey-backend/docs/images/hardware/09-sensors.jpg)

**What was checked on the real board** (by the author, by hand; no automated board run is recorded):

| Checked on the board | Only in tests or with the simulator | Not built yet |
|---|---|---|
| RC522 reader, keypad, OLED, buzzer, door sensor, key sensor, relay, lock (current and voltage measured) | the clock taken from the backend (`TIME`) and SNTP as a fallback | LM2596 supply and the battery |
| codes checked online, staff cards, door and key events, resets without a relay click | the 32-event journal and the conversion of the old journal | the enclosure |
| degraded mode with offline codes (about 4 s per PBKDF2 check, measured), lockout, the offline journal sent after reconnecting | power monitoring (dividers not mounted, `POWER_MAINS_ENABLED` is `false`) and the low battery alert | a tamper sensor |
| | TLS in the firmware (code present, switched off) | |
| | the pytest suite for the real board (written, not run) | |

## Software

Screenshots use demo data only (see [smartkey-backend/docs/images/README.md](smartkey-backend/docs/images/README.md) for what each one must show and what must never appear).

<!-- screenshot: owner portal, Reservations, calendar timeline with several cabins and demo reservations over two or three weeks -->
![Owner calendar](smartkey-backend/docs/images/screenshots/10-owner-calendar.png)

<!-- screenshot: owner portal, reservations list with status badges and payment state; demo guests only, no full real emails -->
![Owner reservations](smartkey-backend/docs/images/screenshots/11-owner-reservations.png)

<!-- screenshot: owner portal, Notifications, a few device alerts (door left open, device offline) and a check-in notice -->
![Owner alerts](smartkey-backend/docs/images/screenshots/12-owner-alerts.png)

<!-- screenshot: owner portal, Devices, a key box with its mode, slot door and key state, recent events; no MQTT password dialog, no backup code values -->
![Key boxes in the owner portal](smartkey-backend/docs/images/screenshots/13-owner-devices.png)

<!-- screenshot: guest page from the guest link, stay details, online check-in form, early check-in / late check-out request; address bar cropped (it holds the token), no codes -->
![Guest page](smartkey-backend/docs/images/screenshots/14-guest-reservation-page.png)

<!-- screenshot: staff portal (/staff) logged in as a staff member, the tasks and cabins the staff member sees -->
![Staff portal](smartkey-backend/docs/images/screenshots/15-staff-portal.png)

<!-- screenshot: owner portal, Devices, message templates, the list of guest messages and one template with its preview -->
![Message templates](smartkey-backend/docs/images/screenshots/16-message-templates.png)

<!-- screenshot: owner portal, Reports, occupancy and income for a period with the CSV / PDF export buttons; demo data only -->
![Reports](smartkey-backend/docs/images/screenshots/17-owner-reports.png)

<!-- screenshot: public site /p/<slug>, property page with cabins, availability search and prices -->
![Public property site](smartkey-backend/docs/images/screenshots/18-public-property-page.png)

## MQTT protocol in short

The contract shared by the firmware, the simulator and the backend is [smartkey-backend/docs/mqtt-protocol.md](smartkey-backend/docs/mqtt-protocol.md) (in Romanian).

| Topic | From | To | Notes |
|---|---|---|---|
| `smartkey/devices/{deviceId}/scan` | box | backend | a typed code or a card, QoS 1 |
| `smartkey/devices/{deviceId}/commands` | backend | box | the only topic a box subscribes to |
| `smartkey/devices/{deviceId}/acks` | box | backend | `OK` or `REJECTED` with a reason |
| `smartkey/devices/{deviceId}/events` | box | backend | physical events, each with `late` |
| `smartkey/devices/{deviceId}/status` | box, broker (last will) | backend | heartbeat every 30 s, retained |

- **Commands:** `UNLOCK`, `DENY`, `SYNC_CODES` (the offline code list as PBKDF2 verifiers) and `TIME` (the backend clock for a box without SNTP). Every command except `TIME` has a `commandId` and an `expiresAt`; the box refuses expired and repeated commands.
- **Box events:** `DOOR_OPENED`, `DOOR_CLOSED`, `KEY_REMOVED`, `KEY_RETURNED`, `MODE_CHANGED`, `OFFLINE_CODE_USED`, `POWER_LOST`, `POWER_RESTORED`, `BATTERY_LOW` (and `TAMPER`, which the backend accepts but no sensor sends).
- **Alerts created by the backend:** for example `DEVICE_OFFLINE`, `DOOR_LEFT_OPEN`, `UNAUTHORIZED_DOOR_OPEN`, `KEY_STATE_CONFLICT`, `KEY_NOT_RETURNED`, `UNLOCK_UNCONFIRMED`, `COMMAND_FAILED`, `ACCESS_LOCKED_OUT`, `BACKUP_CODE_USED`.
- **Delivery:** QoS 1 everywhere except `TIME`; every message has a UUID `messageId` and the backend acknowledges a message only after its transaction is committed.

## Security in short

No secrets are stored in the repository: configuration comes from environment variables, and `.env` files, keys and certificates are git-ignored.

- PINs are random, shown once and stored only as an HMAC keyed with a secret from the environment; they never appear in logs, the audit log or notifications. Card UIDs are stored the same way.
- Offline codes reach the box only as PBKDF2 verifiers; the comparison is constant-time and each code works once.
- Passwords are BCrypt hashes; access tokens are short-lived JWTs; refresh tokens are stored as hashes, rotated on use and kept by the browser only in an `HttpOnly` cookie. Every query is scoped to its owner, and staff see only the cabins granted to them.
- Guest message text and iCal feed URLs are encrypted with AES-GCM; guest data is anonymized after a retention period.
- Rate limits on login, registration, refresh, public booking and box scans; lockout after repeated wrong codes.
- In the production setup the broker has a TLS listener only, no anonymous clients and one account per box limited to its own topics; the backend refuses to start in production with a missing or weak setting.
- In any uncertain state the box stays locked.

The model, its limits and how to report a problem privately: [smartkey-backend/docs/SECURITY.md](smartkey-backend/docs/SECURITY.md).

## Testing

Numbers counted in the code and with the test tools' list commands on 3 December 2026; backend recounted on 4 December 2026.

| Level | Tools | Tests | Last result |
|---|---|---|---|
| Backend unit and integration | JUnit 5, Spring Boot Test, Testcontainers with real PostgreSQL 16 and Mosquitto brokers (including a TLS broker with the production configuration) | 872 in 126 test classes | full run on 4 Dec 2026: 872 passed, 0 failures, 0 skipped (`target/surefire-reports`) |
| Frontend unit and component | Vitest, React Testing Library | 566 in 53 files | listed, not run for this README |
| Frontend end to end | Playwright with Chromium against a mock API | 85 in 12 files | listed, not run for this README |
| Firmware logic on the PC | Unity, `pio test -e native`: state machine, protocol, command guard, offline codes, journal, power monitor, screens | 363 in 23 suites | run on 3 Dec 2026: 363 passed |
| Real board (hardware in the loop) | pytest, pyserial, paho-mqtt, a TCP proxy that cuts the link | 180: 137 tool tests that need no board, 25 automatic board tests, 18 tests with a person at the box | tool tests are run by default; the 43 board tests are written, not run on the board |
| Load and performance | k6, SQL benchmarks | measurements, not pass/fail | [smartkey-backend/docs/performance-report.md](smartkey-backend/docs/performance-report.md) |

CI: [ci.yml](.github/workflows/ci.yml) runs the backend tests and package, the frontend lint, type check, Vitest, Playwright and production build, then builds both Docker images; [firmware.yml](.github/workflows/firmware.yml) runs the firmware tests on the PC and the ESP32 build. The badges at the top show the latest GitHub Actions result.

## Repository structure

| Folder | What is in it |
|---|---|
| [smartkey-backend/](smartkey-backend/README.md) | Spring Boot backend (`src/`), Docker and Compose files, project documentation |
| `smartkey-backend/src/main/java/com/smartkey/simulator/` | Java key-box simulator |
| `smartkey-backend/src/main/resources/db/migration/` | Flyway migrations `V1` to `V46` |
| `smartkey-backend/frontend/` | Next.js application: public site, guest page, owner and staff portal |
| [smartkey-backend/docs/](smartkey-backend/docs/README.md) | documentation index, architecture diagrams, API, MQTT contract, security, operations |
| `smartkey-backend/mosquitto/` | development broker configuration and the production broker example |
| [smartkey-backend/deploy/](smartkey-backend/deploy/README.md) | production example: Compose, Caddy, lab certificates, backups |
| [smartkey-backend/perf/](smartkey-backend/perf/README.md) | k6 scenarios and SQL benchmarks |
| [firmware/](firmware/README.md) | ESP32 firmware: pure-logic components tested on the PC, drivers, tasks |
| [tests/hil/](tests/hil/README.md) | pytest suite for the real board, with its own test stack |
| `.github/workflows/` | CI for backend and frontend, and for the firmware |

## Running locally

Prerequisites: Java 21, Maven 3.9+, Node.js 22, Docker, PowerShell. For the firmware: PlatformIO, and `gcc` for the tests on the PC. Commands start from the repository root.

**1. Database and broker**

```powershell
cd smartkey-backend
docker compose up -d        # PostgreSQL 16 on localhost:5433, Mosquitto 2 on localhost:1883 (anonymous, development only)
```

**2. Backend**

The backend refuses to start without four secrets (Base64, 32 bytes each). The lines below generate fresh ones for the current PowerShell session; keep your own values in a local file that git ignores (for example `smartkey-backend/start-dev.local.ps1`), because new encryption keys make previously stored messages unreadable. [start-dev.ps1.example](smartkey-backend/start-dev.ps1.example) lists the other variables, including the optional SMTP settings.

```powershell
function New-DevKey { $b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b) }
$env:SMARTKEY_JWT_SECRET = New-DevKey
$env:SMARTKEY_ACCESS_PEPPER = New-DevKey
$env:SMARTKEY_MESSAGE_ENCRYPTION_KEY = New-DevKey
$env:SMARTKEY_ICAL_ENCRYPTION_KEY = New-DevKey
$env:SMARTKEY_MQTT_ENABLED = "true"
$env:SPRING_PROFILES_ACTIVE = "development"
mvn spring-boot:run          # http://localhost:8080, Swagger UI at /swagger-ui/index.html (development profile only)
```

For a ready-made owner with a property, cabins and reservations, add the demo profile before `mvn spring-boot:run`, choose a password, and log in as `demo@smartkey.local`:

```powershell
$env:SPRING_PROFILES_ACTIVE = "development,demo"
$env:SMARTKEY_DEMO_ENABLED = "true"
$env:SMARTKEY_DEMO_PASSWORD = Read-Host "demo owner password"
```

Email stays off unless `SMARTKEY_SMTP_ENABLED` is `true`.

**3. Frontend** (second terminal)

```powershell
cd smartkey-backend\frontend
npm ci
npm run dev                  # http://localhost:3000, calls the backend at http://localhost:8080
```

`SMARTKEY_API_URL` changes the backend address (see [frontend/.env.example](smartkey-backend/frontend/.env.example)).

**4. Simulator** (a fake key box; needs the broker and a key box registered in the owner portal)

```powershell
cd smartkey-backend
mvn -q exec:java "-Dexec.mainClass=com.smartkey.simulator.KeyBoxSimulator" "-Dexec.args=--broker tcp://localhost:1883 --device box-1 --slots 2"
```

The Maven exec plugin is not declared in `pom.xml`; Maven resolves it by its prefix, or start the class from an IDE. The console commands of the simulator are in [smartkey-backend/README.md](smartkey-backend/README.md).

**5. Firmware** (ESP32 DevKit)

```powershell
cd firmware
pio test -e native           # logic tests on the PC
pio run -e esp32dev          # build
pio run -e esp32dev -t upload
pio device monitor           # 115200 baud; configure with the wifi, mqtt and device commands
```

Serial configuration and the provisioning script: [firmware/README.md](firmware/README.md). Voltage calibration: [firmware/POWER_CALIBRATION.md](firmware/POWER_CALIBRATION.md).

**6. Tests**

```powershell
cd smartkey-backend
mvn clean verify             # backend, Docker must be running
cd frontend
npm run lint; npm run typecheck
npm test                     # Vitest
npm run test:e2e             # Playwright against the mock API
```

The real-board suite and its separate test stack: [tests/hil/README.md](tests/hil/README.md).

## Status

| Area | State | Evidence |
|---|---|---|
| Backend | implemented, automated tests pass | 872 tests, last full run 4 Dec 2026 |
| Frontend | implemented, automated tests | 566 Vitest and 85 Playwright tests (Playwright uses a mock API) |
| Firmware logic | implemented, tested on the PC | 363 tests passed on 3 Dec 2026 |
| Board: components and flows up to offline mode | checked by hand on the real board | see [Hardware](#hardware) |
| Board: backend clock, 32-event journal, power monitoring, TLS | only in tests on the PC or with the simulator | see [Hardware](#hardware) |
| Board: pytest suite | written, not run on the board | [tests/hil/README.md](tests/hil/README.md) |
| Production stack | tried only on a local throwaway stack (lab certificates, no public domain) | [runbook](smartkey-backend/docs/runbook-production.md), [deploy](smartkey-backend/deploy/README.md) |
| Next steps | battery and final power supply, power monitoring on the board, a full run of the board suite, enclosure, demo | |

## Known limitations

- **Flash is not encrypted.** The box keeps the Wi-Fi password, the MQTT password and the offline code verifiers in plain NVS; with physical access an offline code can be found by brute force.
- **No TLS on the box yet.** The production broker setup (TLS only, per-box accounts) exists and is tested with Testcontainers, but the firmware has TLS switched off, so it can only talk to the anonymous development broker.
- **Card UIDs can be cloned.** A UID is an identifier, not a secret.
- **Guest PINs do not work offline.** Only backup codes are loaded on the box; they last 30 days, at most 3 per slot, and are not renewed automatically.
- **No clock, no offline code.** The board has no battery-backed clock; after a reboot without internet and without the broker it refuses every offline code and stays locked.
- **No battery yet.** Without it, an adapter outage switches the box off; the backend shows it offline after 90 s instead of reporting a power loss.
- **No tamper sensor.** The backend handles `TAMPER`, but no sensor is mounted.
- **`droppedEvents` is not stored.** The box reports how many events a full journal lost; the backend accepts the field but does not keep it.
- **Extending a stay re-prices the whole stay at today's tariff** when the price is automatic and has no extras or coupon.
- **Not validated with real providers:** guest emails through a real SMTP provider, iCal with real external calendars. The owner and staff portals have automated tests but no recorded end-to-end manual acceptance.
- **Not deployed:** the production configuration was only tried on a local throwaway stack.

## Documentation

The full index is [smartkey-backend/docs/README.md](smartkey-backend/docs/README.md). The most useful entry points:

- [Architecture diagrams](smartkey-backend/docs/architecture.md): system, data model, state machines, sequences
- [Design diagrams (UML)](smartkey-backend/docs/uml/README.md): the diagrams from the start of the project, with how far each one still matches the code
- [Project presentation](smartkey-backend/docs/presentation/SmartKey_Prezentare.pdf) (PDF, Romanian): the presentation from the start of the semester; design documentation that may differ from the current implementation (see [architecture.md](smartkey-backend/docs/architecture.md))
- [Architecture notes](smartkey-backend/docs/development/ARCHITECTURE.md): modules, scheduled jobs, provisioning, production layout
- [MQTT contract](smartkey-backend/docs/mqtt-protocol.md) (Romanian) and [REST API notes](smartkey-backend/docs/api.md)
- [Security](smartkey-backend/docs/SECURITY.md)
- [Firmware](firmware/README.md) (Romanian), [detailed firmware notes](smartkey-backend/docs/firmware/FIRMWARE.md) and [real-board tests](tests/hil/README.md) (Romanian)

## License and author

[MIT](LICENSE).

Gavris Alexandru Catalin, Software Engineering, Technical University of Cluj-Napoca (UTCN). A personal university project, not a thesis.
