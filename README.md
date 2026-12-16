# SmartKey

A key box with an electronic lock for short-term rental cabins, and the web platform that runs it: bookings, one-time access codes, check-in and check-out driven by the box sensors, and an offline mode.

SmartKey is meant for owners of a few holiday cabins who want to hand over keys without being there. It is not designed for large property managers.

[![ci](https://github.com/alex15g/Smartkey/actions/workflows/ci.yml/badge.svg)](https://github.com/alex15g/Smartkey/actions/workflows/ci.yml)
[![firmware](https://github.com/alex15g/Smartkey/actions/workflows/firmware.yml/badge.svg)](https://github.com/alex15g/Smartkey/actions/workflows/firmware.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

![SmartKey prototype with labelled parts](smartkey-backend/docs/images/hardware/00_prototip_adnotat.jpg)
*The SmartKey prototype on the bench, with the main parts labelled.*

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
- the box keeps working without the backend: backup codes (8 digits, valid 30 days, created by the owner) are checked on the box and reported later;
- for testing away from home, an optional backup Wi-Fi network (for example a phone hotspot): the box follows the laptop with the broker between the home network and the hotspot. It is a test aid, not a product feature.

**Reservations and the booking site**
- public property site with search, availability calendar, prices and a booking form; bookings wait for the owner unless the cabin allows instant booking;
- manual bookings by the owner (the manual booking, hold and reservation edit forms offer whole hours only, starting from the property's check-in and check-out hours), iCal import from external calendars with conflict alerts, and a secret iCal export link;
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
- the owner portal, the public site, the guest page and the login pages are in Romanian and English; the staff portal, the cleaner link page and the staff invitation page are in Romanian only.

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

More diagrams, all drawn from the code, are in [smartkey-backend/docs/architecture.md](smartkey-backend/docs/architecture.md): the [data model](smartkey-backend/docs/architecture.md#data-model), the [reservation states](smartkey-backend/docs/architecture.md#reservation-states), the [key box mode](smartkey-backend/docs/architecture.md#key-box-mode), [opening the box with a code](smartkey-backend/docs/architecture.md#opening-the-box-with-a-code), [check-in and check-out](smartkey-backend/docs/architecture.md#check-in-and-check-out) and the [offline mode](smartkey-backend/docs/architecture.md#offline-degraded-mode). The module-by-module description is [smartkey-backend/docs/backend-modules.md](smartkey-backend/docs/backend-modules.md). The UML diagrams drawn at the start of the project (in Romanian, with a table of what still matches the code) are in [smartkey-backend/docs/uml/](smartkey-backend/docs/uml/README.md).

The reservation moves between these states:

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

## Hardware

One prototype box on a bench (ESP32 DevKit with 30 pins), wired by the author. Wiring, wago nodes and measured voltages: [WIRING.md](smartkey-backend/docs/hardware/WIRING.md). Status of each part: [HARDWARE.md](smartkey-backend/docs/hardware/HARDWARE.md).

![Bench prototype](smartkey-backend/docs/images/hardware/01_prototip.jpg)
*The bench prototype: ESP32 and breadboard, RC522 reader, OLED, keypad, relay and lock, door and key sensors, the two buck converters and the 12 V battery. The OLED shows the power-lost screen (`FARA CURENT`).*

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
| Power | 19.5 V adapter, XL4015 buck, diode D1 into a shared rail with the battery (values in [WIRING.md](smartkey-backend/docs/hardware/WIRING.md)), 5 A fuse to the relay, flyback diode on the lock | lock circuit and battery charging |
| Battery | 12 V 5 Ah lead acid with a 5 A car fuse, directly on the rail (no diode in series) | the lock needs it: the adapter alone cannot give the pulse current |
| Power for the board | LM2596 buck at 5.0 V from the rail, common ground with the ESP32 | on VIN through a separate wire, removed while USB is connected |
| Measurement | resistor dividers on GPIO34 (mains, before D1) and GPIO35 (battery, on the rail), values in [WIRING.md](smartkey-backend/docs/hardware/WIRING.md) | power lost and low battery alerts (firmware reading verified on the board by the owner, 15 Dec 2026; the low battery alert is covered by automated tests only) |

The reader, keypad, OLED, buzzer, sensors, relay and lock, the online and offline code flows, the offline journal, the battery with the final power supply and power monitoring (power lost and restored, running on the battery alone, 15 Dec 2026) were checked by hand on the real board. The backup Wi-Fi network was checked on the board on 16 Dec 2026 with IP addresses: the box followed the laptop from the home network to a phone hotspot and back. The backend clock, the 32-event journal and the low battery alert exist only in tests or with the simulator, TLS is prepared and off, and the enclosure and a tamper sensor are not built. The full table, with what each check covered, is in [smartkey-backend/docs/firmware/BOARD_VERIFICATION.md](smartkey-backend/docs/firmware/BOARD_VERIFICATION.md).

![Code entry on the keypad](smartkey-backend/docs/images/hardware/02_cod_pe_tastatura.jpg)
*A code being typed on the keypad; the OLED shows only asterisks for the digits.*

![Registered card accepted](smartkey-backend/docs/images/hardware/03_card_acceptat.jpg)
*A registered card on the reader; the OLED shows `OK` and `DESCHIDE USA` (open the door).*

![Unregistered fob refused](smartkey-backend/docs/images/hardware/04_card_refuzat.jpg)
*An unregistered fob on the reader; the OLED shows `REFUZAT` and `CARD NEINREGISTRAT` (refused, card not registered).*

## Software

Screenshots use demo data only; more are in the [gallery](smartkey-backend/docs/images/README.md#gallery).

![Owner calendar](smartkey-backend/docs/images/screenshots/10-owner-calendar.png)
*Owner portal, calendar timeline of several cabins.*

![Owner alerts](smartkey-backend/docs/images/screenshots/12-owner-alerts.png)
*Owner portal, notifications with device alerts and a check-in notice.*

![Key boxes in the owner portal](smartkey-backend/docs/images/screenshots/13-owner-devices.png)
*Owner portal, key boxes with mode, door and key state, and events.*

![Guest page](smartkey-backend/docs/images/screenshots/14-guest-reservation-page.png)
*Guest page opened from the private link.*

![Reports](smartkey-backend/docs/images/screenshots/17-owner-reports.png)
*Owner portal, occupancy and income report with the PDF button; the CSV export is in the expenses section.*

![Public property site](smartkey-backend/docs/images/screenshots/18-public-property-page.png)
*Public property page with cabins, availability search and prices.*

## MQTT protocol in short

The contract shared by the firmware, the simulator and the backend is [smartkey-backend/docs/mqtt-protocol.md](smartkey-backend/docs/mqtt-protocol.md) (in Romanian). The box publishes `scan`, `acks`, `events` and `status` on `smartkey/devices/{deviceId}/...` and subscribes only to its own `commands` topic; the backend does the opposite. Commands are `UNLOCK`, `DENY`, `SYNC_CODES` (the offline code list as PBKDF2 verifiers) and `TIME`. Delivery is QoS 1 (except `TIME`): every message has a UUID `messageId`, every command has a `commandId` and an `expiresAt`, and the backend acknowledges a message only after its transaction is committed.

## Security in short

No secrets are stored in the repository: configuration comes from environment variables, and `.env` files, keys and certificates are git-ignored.

- PINs are random, shown once and stored only as an HMAC keyed with a secret from the environment; they never appear in logs, the audit log or notifications. Card UIDs are stored the same way.
- Offline codes reach the box only as PBKDF2 verifiers; the comparison is constant-time and each code works once.
- Passwords are BCrypt hashes; access tokens are short-lived JWTs; refresh tokens are stored as hashes, rotated on use and kept by the browser only in an `HttpOnly` cookie. Owner data is scoped to the owner in every repository query; tests cover cross-owner access. Staff see only the cabins granted to them.
- Guest message text and iCal feed URLs are encrypted with AES-GCM; guest data is anonymized after a retention period.
- Rate limits on login, registration, refresh, public booking and box scans; lockout after repeated wrong codes.
- In the production setup the broker has a TLS listener only, no anonymous clients and one account per box limited to its own topics; the backend refuses to start in production with a missing or weak setting.
- The firmware is designed to stay locked in any uncertain state (see [Known limitations](#known-limitations)).

The model, its limits and how to report a problem privately: [SECURITY.md](SECURITY.md).

## Testing

Numbers from the full runs and the test tools' list commands on 16 December 2026.

| Level | Tools | Tests | Last result |
|---|---|---|---|
| Backend unit and integration | JUnit 5, Spring Boot Test, Testcontainers with real PostgreSQL 16 and Mosquitto brokers (including a TLS broker with the production configuration) | 879 in 127 test classes | full run (`mvn test`) on 16 Dec 2026: 879 passed, 0 failures, 0 errors, 0 skipped |
| Frontend unit and component | Vitest, React Testing Library | 576 in 54 files | run (`npm run test`) on 16 Dec 2026: 576 passed |
| Frontend end to end | Playwright with Chromium against a mock API | 85 in 12 files | listed on 16 Dec 2026, not run for this README |
| Firmware logic on the PC | Unity, `pio test -e native`: state machine, protocol, command guard, offline codes, journal, power monitor, Wi-Fi network choice, screens | 410 in 28 suites | run on 16 Dec 2026: 410 passed |
| Real board (hardware in the loop) | pytest, pyserial, paho-mqtt, a TCP proxy that cuts the link | 186: 143 tool tests that need no board, 25 automatic board tests, 18 tests with a person at the box | listed on 16 Dec 2026; tool tests are run by default; the 43 board tests are written, not run on the board |
| Load and performance | k6, SQL benchmarks | measurements, not pass/fail | [smartkey-backend/docs/performance-report.md](smartkey-backend/docs/performance-report.md) |

CI: [ci.yml](.github/workflows/ci.yml) runs the backend tests and package, the frontend lint, type check, Vitest, Playwright and production build, then builds both Docker images; [firmware.yml](.github/workflows/firmware.yml) runs the firmware tests on the PC and the ESP32 build. The badges at the top show the latest GitHub Actions result.

## Repository structure

| Folder | What is in it |
|---|---|
| [smartkey-backend/](smartkey-backend/README.md) | Spring Boot backend (`src/`), Docker and Compose files, project documentation |
| `smartkey-backend/src/main/java/com/smartkey/simulator/` | Java key-box simulator |
| `smartkey-backend/src/main/resources/db/migration/` | Flyway migrations `V1` to `V46` |
| `smartkey-backend/frontend/` | Next.js application: public site, guest page, owner and staff portal |
| [smartkey-backend/docs/](smartkey-backend/docs/README.md) | documentation index, architecture diagrams, API, MQTT contract, operations |
| `smartkey-backend/mosquitto/` | development broker configuration and the production broker example |
| [smartkey-backend/deploy/](smartkey-backend/deploy/README.md) | production example: Compose, Caddy, lab certificates, backups |
| [smartkey-backend/perf/](smartkey-backend/perf/README.md) | k6 scenarios and SQL benchmarks |
| [firmware/](firmware/README.md) | ESP32 firmware: pure-logic components tested on the PC, drivers, tasks |
| [tests/hil/](tests/hil/README.md) | pytest suite for the real board, with its own test stack |
| `.github/workflows/` | CI for backend and frontend, and for the firmware |

## Running locally

Prerequisites: Java 21, Maven 3.9+, Node.js 22, Docker, PowerShell. For the firmware: PlatformIO, and `gcc` for the tests on the PC. In development the backend needs only two secrets to start, `SMARTKEY_JWT_SECRET` and `SMARTKEY_ACCESS_PEPPER` (Base64, at least 32 bytes). The keys for guest messages and iCal feeds are required at startup only in production; in development, guest messages and iCal feeds need them when they are used.

```powershell
cd smartkey-backend
docker compose up -d        # PostgreSQL 16 on localhost:5433, Mosquitto 2 on localhost:1883 (anonymous, development only)
function New-DevKey { $b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b) }
$env:SMARTKEY_JWT_SECRET = New-DevKey
$env:SMARTKEY_ACCESS_PEPPER = New-DevKey
$env:SMARTKEY_MQTT_ENABLED = "true"
$env:SPRING_PROFILES_ACTIVE = "development"
mvn spring-boot:run          # http://localhost:8080, Swagger UI at /swagger-ui/index.html (development profile only)
```

In a second terminal:

```powershell
cd smartkey-backend\frontend
npm ci
npm run dev                  # http://localhost:3000, calls the backend at http://localhost:8080
```

The demo data, the other variables, the key-box simulator and its console commands, the firmware commands and the test commands are in [smartkey-backend/docs/running-locally.md](smartkey-backend/docs/running-locally.md). The real-board suite and its separate test stack: [tests/hil/README.md](tests/hil/README.md).

## Status

| Area | State | Evidence |
|---|---|---|
| Backend | implemented, automated tests pass | 879 tests, last full run 16 Dec 2026 |
| Frontend | implemented, automated tests | 576 Vitest tests passed on 16 Dec 2026, 85 Playwright tests (Playwright uses a mock API) |
| Firmware logic | implemented, tested on the PC | 410 tests passed on 16 Dec 2026 |
| Board: components and flows up to offline mode | checked by hand on the real board | [board verification](smartkey-backend/docs/firmware/BOARD_VERIFICATION.md) |
| Board: battery, final power supply and power monitoring | mounted and checked by hand on the real board, 15 Dec 2026 | [board verification](smartkey-backend/docs/firmware/BOARD_VERIFICATION.md) |
| Board: backup Wi-Fi network (test aid) | checked on the real board with IP addresses, 16 Dec 2026; the hotspot turned off, `net` and `.local` not tested | [board verification](smartkey-backend/docs/firmware/BOARD_VERIFICATION.md) |
| Board: backend clock, 32-event journal, low battery alert, TLS | only in tests on the PC or with the simulator | [board verification](smartkey-backend/docs/firmware/BOARD_VERIFICATION.md) |
| Board: pytest suite | written, not run on the board | [tests/hil/README.md](tests/hil/README.md) |
| Production stack | tried only on a local throwaway stack (lab certificates, no public domain) | [runbook](smartkey-backend/docs/runbook-production.md), [deploy](smartkey-backend/deploy/README.md) |
| Next steps | enclosure, a full run of the board suite, demo | |

## Known limitations

- **"Locked in any uncertain state" is a design rule.** It is covered by the PC tests of the state machine and by the hand checks listed in the [board verification](smartkey-backend/docs/firmware/BOARD_VERIFICATION.md); it was not tested for every possible failure on the board.
- **Flash is not encrypted.** The box keeps the Wi-Fi password, the MQTT password and the offline code verifiers in plain NVS; with physical access an offline code can be found by brute force.
- **No TLS on the box yet.** The production broker setup (TLS only, per-box accounts) exists and is tested with Testcontainers, but the firmware has TLS switched off, so it can only talk to the anonymous development broker.
- **Card UIDs can be cloned.** A UID is an identifier, not a secret.
- **Guest PINs do not work offline.** Only backup codes are loaded on the box; they last 30 days, at most 3 per slot, and are not renewed automatically.
- **No clock, no offline code.** The board has no battery-backed clock; after a reboot without internet and without the broker it refuses every offline code and stays locked.
- **Low battery only in tests.** Power lost and restored were checked on the board; the low battery alert (`BATTERY_LOW`) is covered by automated tests only, not tried on the board with a falling voltage.
- **No tamper sensor.** The backend handles `TAMPER`, but no sensor is mounted.
- **No enclosure.** The box is a bench prototype; the enclosure is not built.
- **Backup Wi-Fi is a test aid.** It is not part of the project plan or the feature list. The box stays on the backup network as long as the broker answers there (there is no periodic return to the home network); with the laptop off, it keeps changing network about once a minute and stays `DEGRADED`; both Wi-Fi passwords stay in RAM while it runs. A broker name such as `<laptop>.local` works only if the laptop name has no `_`, and some routers block the mDNS query; an IP address works in both cases. Not tested on the board: the hotspot turned off, the `net` command, `.local` names. Details: [FIRMWARE.md](smartkey-backend/docs/firmware/FIRMWARE.md#backup-wi-fi-network-test-and-development-aid) and [HOTSPOT_SETUP.md](firmware/HOTSPOT_SETUP.md) (Romanian).
- **`droppedEvents` is not stored.** The box reports how many events a full journal lost; the backend accepts the field but does not keep it.
- **Unlock outcomes.** An unlock whose outcome is uncertain intentionally keeps the PIN used; the owner must check with the guest and issue new codes.
- **Dead letters.** Messages the backend cannot process are kept for 90 days (a provisional value) for investigation; there is no admin screen and no automatic replay.
- **Refresh tokens.** The auth API still returns the refresh token in its JSON response; the Next.js route handler moves it into an `HttpOnly` cookie, so browsers never see it.
- **Data retention.** Guest data is anonymized after 365 days by default, a provisional value; the legal review of that period and of the privacy text is open.
- **Credential provisioning.** If the broker confirms a new box password but the database commit fails, the password is lost; the recovery is to issue it again.
- **Extending a stay re-prices the whole stay at today's tariff** when the price is automatic and has no extras or coupon.
- **Language.** Owner notification texts, the staff portal and the demo descriptions are in Romanian only.
- **Not validated with real providers:** guest emails through a real SMTP provider, iCal with real external calendars. The owner and staff portals have automated tests but no recorded end-to-end manual acceptance.
- **Not deployed:** the production configuration was only tried on a local throwaway stack.

## Documentation

The full index is [smartkey-backend/docs/README.md](smartkey-backend/docs/README.md). The most useful entry points:

- [Architecture diagrams](smartkey-backend/docs/architecture.md) and [backend modules](smartkey-backend/docs/backend-modules.md): system, data model, state machines, sequences, modules, scheduled jobs
- [Design diagrams (UML)](smartkey-backend/docs/uml/README.md): the diagrams from the start of the project, with how far each one still matches the code
- [Project presentation](smartkey-backend/docs/presentation/SmartKey_Prezentare.pdf) (PDF, Romanian): the presentation from the start of the semester; design documentation that may differ from the current implementation (see [architecture.md](smartkey-backend/docs/architecture.md))
- [Running locally](smartkey-backend/docs/running-locally.md)
- [MQTT contract](smartkey-backend/docs/mqtt-protocol.md) (Romanian) and [REST API notes](smartkey-backend/docs/api.md)
- [Security](SECURITY.md)
- [Firmware](firmware/README.md) (Romanian), [detailed firmware notes](smartkey-backend/docs/firmware/FIRMWARE.md) and [real-board tests](tests/hil/README.md) (Romanian)

## License and author

[MIT](LICENSE).

Gavris Alexandru Catalin, Software Engineering, Technical University of Cluj-Napoca (UTCN). A personal university project, not a thesis.
