# SmartKey – backend, module by module

How the current system works, module by module: boundaries, flows, scheduled jobs, provisioning and the production layout. The diagrams of the system, the data model, the state machines and the key box flows are in [architecture.md](architecture.md); this page does not repeat them. Contracts are in [mqtt-protocol.md](mqtt-protocol.md) and [api.md](api.md).

## Overview

- One deployable backend; modules are Java packages under `com.smartkey`. The system diagram is in [architecture.md](architecture.md#system).
- The frontend never talks to the database or the broker. Browser calls to `/api/*` go through the Next.js BFF route handler `frontend/app/api/[...path]/route.ts`, which forwards them to `SMARTKEY_API_URL` (read at runtime), keeps the refresh token in an `HttpOnly` cookie and refuses cross-origin state-changing requests. Server-rendered public pages call the backend directly with the same variable. There is no `/api` rewrite: a rewrite would run before the dynamic route and bypass the handler.
- PostgreSQL is the coordination point for all instances: row locks, `FOR UPDATE SKIP LOCKED` job claims, rate-limit counters, idempotency keys. There is no Redis.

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

The schema is created only by Flyway migrations (`V1` … `V46`); Hibernate runs in `validate` mode. Old migrations are never edited, every change is a new forward migration. Notable constraints are enforced by the database itself: the reservation overlap exclusion constraint (half-open stay periods `[check-in, check-out)`), allowed status values, and unique keys for idempotency and deduplication.

## Backend modules and boundaries

| Package | Owns | Talks to others through |
|---|---|---|
| `auth` | users, tokens, roles, security filter chain | used by every controller via JWT |
| `property`, `cabin` | properties, public profiles, cabins, media | `CabinGateway` (locks, ownership checks) |
| `pricing` | price rules and quotes | quote service used by reservations |
| `reservation` | reservations, status machine, overdue job | `ReservationGateway`; events `ReservationCreatedEvent`, `ReservationConfirmedEvent`, `ReservationCheckedOutEvent`, cancellations |
| `calendar` | blocks, holds, availability | `CalendarBlockGateway` |
| `ical` | import feeds, events, export tokens | calendar availability queries read its events |
| `payment` | offline payment records | reservation repository |
| `access` | PIN issue, verification, consumption, restore | `AccessGateway` (`verify`, `restoreAfterUnlockNotPerformed`) |
| `device` | key boxes, slots, MQTT gateway, commands, events, DLQ, broker accounts | `CommandPublisher`, `DeviceCredentialBroker` interfaces (MQTT vs disabled/no-op implementations); `DeviceAlertEvent` |
| `messaging` | guest message templates, schedule, encryption, SMTP | listens to reservation events |
| `owner` | notifications plus outbox, audit, expenses, reports, cleaning, maintenance, staff | listens to device alerts, reservation and checkout events; `OwnerAuditService` used by controllers |
| `security` | rate limiting, client address resolution | used by auth, booking and scan paths |
| `shared` | errors (Problem Details), idempotency, clock, scheduling, OpenAPI | everyone |
| `simulator` | key-box simulator (separate main class) | MQTT only |

Cross-module rules: a module does not reach into another module's repositories when a gateway exists. Side effects that belong to other modules (alerts, notifications, guest messages, cleaning tasks) are Spring events handled in the publisher's transaction (`Propagation.MANDATORY`) or after commit.

## Booking flow

```mermaid
sequenceDiagram
    participant Guest
    participant FE as Frontend
    participant BE as Backend
    participant DB as PostgreSQL
    Guest->>FE: search, quote, booking form
    FE->>BE: POST /api/public/properties/{slug}/reservations (Idempotency-Key, terms accepted)
    BE->>DB: lock cabin, check blocks/holds/iCal, insert PENDING (exclusion constraint)
    BE-->>BE: ReservationCreatedEvent -> owner notification + email outbox
    BE-->>FE: 201 PENDING + guestReservationUrl (D2A email carries the same link, never a PIN)
    Note over BE: owner confirms in the portal
    BE->>DB: status CONFIRMED
    BE-->>BE: ReservationConfirmedEvent -> guest messages scheduled
    Note over BE: owner issues PINs: POST /api/reservations/{id}/access-code (HMAC stored, PIN shown once)
```

Manual bookings by the owner (`POST /api/reservations/manual`) skip the `PENDING` step. iCal imports create unavailable periods (flagged as conflicts instead of rejected).

## Device channel

The sequence of opening the box with a code is in [architecture.md](architecture.md#opening-the-box-with-a-code). The rules the backend applies:

- **Box to backend:** `scan`, `acks`, `events`, `status` (heartbeat and last will). **Backend to box:** `commands`.
- **Delivery:** QoS 1 with persistent sessions. The backend acknowledges a message only after its database transaction commits; every box message carries a `messageId` that is deduplicated in `processed_messages`. A scan and its `UNLOCK` command are written in one transaction, the command is published after the commit.
- **Retries:** an unacknowledged command is re-sent after `ackTimeout` until `maxAttempts`, then it becomes `FAILED`. A command never runs after `expiresAt`, because the box also refuses expired commands. Startup validation ensures `max-attempts × (ack-timeout + 2 s scheduling)` fits within `unlock-ttl`.
- **Failures:** temporary database failures leave the message unacknowledged so the broker redelivers it. Permanent or unreadable messages are stored in a dead-letter table (`device_dead_letters`) before they are acknowledged; scan payloads are stored without the PIN.
- **Physical consistency:** `KEY_REMOVED` is accepted only behind an open (or not yet reported) door; behind a closed door it changes nothing and raises a `KEY_STATE_CONFLICT` alert. Repeated and out-of-order events cannot overwrite newer state, they stay in the history only.
- **Check-in rule:** a stay becomes `CHECKED_IN` only when one opening (after the last unlock) shows both `KEY_REMOVED` and `DOOR_CLOSED`, in any arrival order, and the opening came from an arrival PIN, an owner remote unlock or an offline backup code. A staff card opening never checks a guest in. The arrival PIN is used up at that moment, not when the door opens; if the box reports that the key is missing the door still opens, the PIN stays valid and the owner gets an `ARRIVAL_KEY_MISSING` alert. A stay turns `OVERDUE` exactly when the departure PIN window ends (`smartkey.reservation.departure-grace`, 2 hours by default, one property for both). Checkout publishes `ReservationCheckedOutEvent`, which creates a cleaning task.
- **Failed unlocks** (`UnlockOutcomes`): a PIN is given back only when the box proves the door stayed locked (a `REJECTED` acknowledgement, or a command that expired before any publish attempt). When the result is uncertain (no acknowledgement, expired after sending), the PIN stays used and the owner gets an alert with instructions to issue new codes.
- The firmware state machine (`firmware/components/smartkey_core`, plus `LOCKOUT` and `ERROR`) is `LOCKED → INPUT → VALIDATING → UNLOCKING → WAITING_DOOR_OPEN → WAITING_KEY_EVENT → WAITING_DOOR_CLOSE → LOCKED`. The backend rules follow it.

## Degraded mode and the offline journal

The sequence is in [architecture.md](architecture.md#offline-degraded-mode). While the broker is away the box is `DEGRADED`: it opens only with offline backup codes (PBKDF2 list kept in NVS), never with RFID cards. After the reconnect it sends its journal in order, each event with its real `occurredAt` and `late=true`: `MODE_CHANGED` to `DEGRADED`, `OFFLINE_CODE_USED`, the door and key events, `MODE_CHANGED` to `ONLINE`, then the status. The backend then sends `SYNC_CODES` without the used code.

- **Mode at a moment:** taken from the last `MODE_CHANGED` with `occurredAt` at or before that moment, not from the mode at arrival. A box with no mode change in its history falls back to its current mode.
- **Current mode:** the newest information wins. `MODE_CHANGED` counts at `occurredAt`, the status counts at `at` (arrival time when `at` is missing); `key_boxes.mode_changed_at` (V44) keeps the time. An older heartbeat or a late mode change is history only.
- **Door opened in degraded mode** (`OfflineDoorCheck`): it must follow an accepted `OFFLINE_CODE_USED` of the same box and slot, at most `smartkey.offline.door-match-window` before it (default 2 minutes, both ends included). One report justifies one opening (`device_events.matched_event_id`, unique index). The arrival order does not matter: an opening without a report stays `PENDING` and a later report of the batch can still match it. At `MODE_CHANGED ONLINE` (end of the journal) every opening still `PENDING` up to that moment gets the owner alert `UNAUTHORIZED_DOOR_OPEN` with the opening's `occurredAt` and `detail=OFFLINE`. If `ONLINE` never comes, a job alerts openings waiting longer than `smartkey.offline.door-match-wait` (default 5 minutes). An opening is alerted at most once.
- **Door opened online:** unchanged, it needs a recent `UNLOCK` command (`unlock-grace`, 2 minutes) and the alert is immediate.
- **Event history:** `late` (every box event, default `false` for old rows) and `previousMode` (only `MODE_CHANGED`) are stored (V44) and returned by `GET /api/key-boxes/{id}/events` and `/alerts`. The owner portal shows them in the history of events and alerts.
- **Reported list version:** `syncVersion` of `OFFLINE_CODE_USED` is stored in `offline_codes.used_sync_version`. A report from an older list is accepted and the audit says `olderList=true`; dedup by `codeRef` is unchanged.

| Part | Status |
|---|---|
| Firmware: offline check, list in NVS | IMPLEMENTED, TESTED ON THE BOARD (2 December 2026) |
| Firmware: offline journal in NVS, `OFFLINE_CODE_USED` saved before the relay, queue sent after the reconnect with real times, `late`/`previousMode` | IMPLEMENTED, TESTED ON THE BOARD (2 December 2026) |
| Backend `OFFLINE_CODE_USED` handling and new list after the report | IMPLEMENTED, TESTED LOCALLY, checked by hand with the board (2 December 2026) |
| Backend: degraded door matching, heartbeat/mode timestamps, `late`/`previousMode` in history and API, `syncVersion` (V44) | IMPLEMENTED, TESTED LOCALLY |
| Whole chain (board + broker + backend + owner portal) for the rules above | NOT VERIFIED END-TO-END |

## Notifications and scheduled jobs

```mermaid
flowchart LR
    EV[Device event recorder] -->|DeviceAlertEvent| ON[OwnerNotificationService]
    RC[ReservationCreatedEvent] --> ON
    ON -->|row + email outbox| DB[(owner_notifications)]
    DISP[OwnerNotificationDispatcher<br/>every 10 s] -->|claim, send, retry/backoff| MAIL[EmailSender]
    RE[Reservation events] --> GM[GuestMessageService] --> GMS[GuestMessageScheduler<br/>every 5 s]
```

| Job | Interval |
|---|---|
| command dispatch, unacknowledged requeue (`DeviceScheduler`) | every 1 s |
| device watchdog (offline boxes) | every 30 s |
| offline door openings still waiting for a code report (`OfflineDoorCheck`) | every 30 s |
| expired rate-limit counters purge | every 5 minutes |
| device cleanup (old processed message ids, finished commands) | 03:30 daily |
| overdue reservations (`ReservationScheduler`) | every 1 minute |
| iCal sync | `smartkey.ical.sync-delay`, default 5 minutes |
| guest message dispatch | every 5 s; expired guest links cleared at 03:00 |
| owner notification emails | every 10 s |

All jobs are off when `smartkey.scheduling.enabled=false` (tests call them directly).

## Device provisioning (production broker)

```mermaid
sequenceDiagram
    participant Owner
    participant BE as Backend
    participant DB as PostgreSQL
    participant MQ as Mosquitto Dynamic Security
    Owner->>BE: POST /api/key-boxes {deviceId}
    BE->>DB: insert key box + credential row PENDING (commit)
    BE->>DB: lock credential row
    BE->>MQ: $CONTROL/dynamic-security/v1: createRole smartkey-box-{id}, createClient/setClientPassword, enableClient
    MQ-->>BE: response (correlationData)
    BE->>DB: ACTIVE, version+1 (only after the broker confirmed)
    BE-->>Owner: 201 with one-time password (no-store)
    Note over BE,MQ: broker down -> 503 / box stays PENDING, last_error saved, call can be repeated
```

- **Rotation:** the same call, with a new password. The broker closes sessions opened with the old one.
- **Revocation:** `disableClient` closes the open session and blocks reconnects.
- **Bootstrap:** the admin and backend accounts are created by `mosquitto/dynsec-setup.sh`.
- **Not covered:** the password reaching the physical box is outside the backend: it is typed in the serial console of the firmware and kept in NVS ([FIRMWARE.md](firmware/FIRMWARE.md); NOT VERIFIED on the board). If the broker confirms a new password but the database commit fails, the password is lost and the recovery is to issue it again.

## Frontend language (RO/EN)

- The language is a cookie (`lang`, default `ro`). Server components read it with `getTranslator()` (`lib/i18n/server.ts`), client components with `useT()`/`useLocale()` (`lib/i18n/context.tsx`, provided by the root layout). `LanguageSwitcher` stores the cookie and calls `router.refresh()`; there is no URL prefix, so there is no `hreflang`.
- Dictionaries live in `frontend/lib/i18n/`: `ro.ts` is the source of the keys, `en.ts` has the type `Record<keyof typeof ro, string>` (a missing key does not compile), `owner-ro.ts`/`owner-en.ts` hold the owner portal texts and are spread into the main dictionaries. A test checks key and placeholder parity.
- Dates and money use `intlLocale(locale)` (`ro-RO`/`en-GB`). Helpers that are not components (error mappers, label functions, `formatValue`, `formatCalendarDate`) take an optional `locale` that defaults to Romanian.
- Text that comes from the backend (error `detail`, notification and email text, owner-written content) is shown as it arrives. The staff portal, the cleaner link page and the staff invitation page are not translated: they are in Romanian only.

## Infrastructure

| Environment | Components |
|---|---|
| Local development | `docker-compose.yml` (PostgreSQL 16 on 5433, anonymous Mosquitto on 1883); backend with `mvn spring-boot:run` and the `development` profile (Swagger, the dev HTTP scan endpoint and relaxed MQTT checks); frontend with `npm run dev` |
| Tests | Testcontainers PostgreSQL 16 and Mosquitto, cleaned up by Ryuk; the frontend E2E uses a mock API (`frontend/e2e/mock-api.mjs`) |
| Images | `Dockerfile` (backend, user `smartkey`, port 8080, actuator health check on the management port 8081) and `frontend/Dockerfile` (standalone Next.js, user `node`, port 3000, health check `/healthz`). Secrets are given at run time through environment variables |
| CI | `.github/workflows/ci.yml`: backend `mvn clean verify` + jar artifact; frontend lint/typecheck/Vitest/Playwright/build; Docker image builds after both |
| Production | `docker-compose.prod.yml` with the Spring profile `production`; target: one Linux VPS with Docker Compose. **Verified only on a local throwaway stack, not deployed.** See the diagram below, [deploy/README.md](../deploy/README.md) and [runbook-production.md](runbook-production.md) |

```mermaid
flowchart LR
    NET[Internet] -->|80, 443| CD[Caddy<br/>TLS, HSTS, overwrites X-Forwarded-*]
    BOXES[Key boxes] -->|8883 TLS| MQ[Mosquitto<br/>Dynamic Security]
    subgraph edge["edge network"]
        CD -->|Host, X-Forwarded-For/Host| FE[Next.js frontend<br/>BFF, SMARTKEY_TRUST_PROXY_HEADERS=true]
    end
    subgraph internal["internal network, no published ports"]
        FE -->|fixed address = only trusted proxy| BE[Spring Boot, profile production<br/>8080 API, 8081 actuator]
        BE --> DB[(PostgreSQL 16)]
        BE <-->|ssl://mosquitto:8883| MQ
    end
```

- Only Caddy (80, 443) and the broker (8883) publish ports. Actuator listens on 8081 inside the backend container only; the proxy also answers 404 for `/actuator`.
- Client address chain: Caddy sets `X-Forwarded-For` to the real peer, the BFF forwards it (opt-in), the backend honours it only from the frontend address (`SMARTKEY_TRUSTED_PROXIES`). A client-supplied header never survives Caddy (checked: 33 logins with 33 different spoofed addresses were still limited after 30).
- Backend and frontend containers run with a read-only root file system (`/tmp` and the Next cache are tmpfs); data lives in named volumes (database, media, broker, Caddy).
- Startup safety: `ProductionStartupValidator` refuses to start with a missing or weak setting.
