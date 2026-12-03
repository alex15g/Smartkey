# SmartKey – architecture

How the current system works. Planned parts are marked as such. Contracts are in `docs/mqtt-protocol.md` and `docs/api.md`.

## Overview

```mermaid
flowchart LR
    G[Guest browser] -->|HTTPS| FE[Next.js frontend<br/>public site, owner and staff portal]
    O[Owner / staff browser] -->|HTTPS| FE
    FE -->|BFF route handler /api| BE[Spring Boot backend<br/>modular monolith]
    BE -->|JDBC, Flyway| DB[(PostgreSQL 16)]
    BE <-->|MQTT QoS 1, TLS in production| MQ[Mosquitto broker<br/>Dynamic Security]
    BOX[Key box<br/>ESP32 firmware / Java simulator] <-->|MQTT| MQ
    BE -->|SMTP, disabled by default| MAIL[Mail server]
    BE -->|HTTPS fetch| ICAL[External iCal feeds]
```

- One deployable backend; modules are Java packages under `com.smartkey`.
- The frontend never talks to the database or the broker. Browser calls to `/api/*` go through the Next.js BFF route handler `frontend/app/api/[...path]/route.ts`, which forwards them to `SMARTKEY_API_URL` (read at runtime), keeps the refresh token in an `HttpOnly` cookie and refuses cross-origin state-changing requests. Server-rendered public pages call the backend directly with the same variable. There is no `/api` rewrite: a rewrite would run before the dynamic route and bypass the handler.
- PostgreSQL is the coordination point for all instances: row locks, `FOR UPDATE SKIP LOCKED` job claims, rate-limit counters, idempotency keys. There is no Redis.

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

## Guest access and unlock flow

```mermaid
sequenceDiagram
    participant Box as Key box
    participant MQ as Broker
    participant BE as Backend
    participant DB as PostgreSQL
    Box->>MQ: smartkey/devices/{id}/scan {messageId, slot, code}
    MQ->>BE: deliver (QoS 1)
    BE->>DB: one transaction: dedup messageId, rate limit, verify + consume PIN phase,<br/>insert UNLOCK (or DENY) command linked to the code
    BE->>MQ: after commit: publish command to .../{id}/commands
    MQ->>Box: UNLOCK {commandId, slot, phase, expiresAt}
    Box->>MQ: .../{id}/acks {commandId, status}
    MQ->>BE: ack -> command ACKED or REJECTED
    BE->>MQ: PUBACK for each inbound message only after its transaction committed
```

- **Retries:** an unacknowledged command is re-sent after `ackTimeout` until `maxAttempts`, then it becomes `FAILED`. A command never runs after `expiresAt`, because the box also refuses expired commands.
- **Outcomes** (`UnlockOutcomes`):
  - `REJECTED`, or expired before any publish call started: the PIN phase is restored;
  - `FAILED`, expired after sending, or an uncertain publish: the PIN stays consumed and the owner is alerted.
- **Inbound failures:** a temporary database failure leaves the MQTT message unacknowledged so the broker redelivers it. A permanent failure stores a sanitised dead letter and then acknowledges.

## Key pickup and key return

```mermaid
stateDiagram-v2
    [*] --> CONFIRMED
    CONFIRMED --> CHECKED_IN: KEY_REMOVED and DOOR_CLOSED in the same arrival opening
    CHECKED_IN --> CHECKED_OUT: key back in the box and door closed, after the departure PIN
    CHECKED_IN --> OVERDUE: key not returned after check-out + tolerance (scheduled job)
    OVERDUE --> CHECKED_OUT: key back in the box and door closed
```

- The firmware state machine (`firmware/components/smartkey_core`, plus `LOCKOUT` and `ERROR`) is `LOCKED → INPUT → VALIDATING → UNLOCKING → WAITING_DOOR_OPEN → WAITING_KEY_EVENT → WAITING_DOOR_CLOSE → LOCKED`. The backend rules follow it.
- `KEY_REMOVED` behind a `CLOSED` door changes nothing and raises `KEY_STATE_CONFLICT`.
- Events older than the last event of the slot are kept in history only.
- Checkout publishes `ReservationCheckedOutEvent`, which creates a cleaning task.

## Degraded mode and the offline journal

While the broker is away the box is `DEGRADED`: it opens only with offline backup codes (PBKDF2 list kept in NVS), never with RFID cards. After the reconnect it sends its journal in order, each event with its real `occurredAt` and `late=true`:

```mermaid
sequenceDiagram
    participant Box as Key box
    participant BE as Backend
    Box->>BE: MODE_CHANGED DEGRADED (previousMode ONLINE, late)
    Box->>BE: OFFLINE_CODE_USED (codeRef, syncVersion)
    Box->>BE: DOOR_OPENED, KEY_REMOVED, KEY_RETURNED, DOOR_CLOSED
    Box->>BE: MODE_CHANGED ONLINE
    Box->>BE: status (mode, at, sensor snapshot)
    BE->>Box: SYNC_CODES without the used code
```

- **Mode at a moment:** taken from the last `MODE_CHANGED` with `occurredAt` at or before that moment, not from the mode at arrival. A box with no mode change in its history falls back to its current mode.
- **Current mode:** the newest information wins. `MODE_CHANGED` counts at `occurredAt`, the status counts at `at` (arrival time when `at` is missing); `key_boxes.mode_changed_at` (V44) keeps the time. An older heartbeat or a late mode change is history only.
- **Door opened in degraded mode** (`OfflineDoorCheck`): it must follow an accepted `OFFLINE_CODE_USED` of the same box and slot, at most `smartkey.offline.door-match-window` before it (default 2 minutes, both ends included). One report justifies one opening (`device_events.matched_event_id`, unique index). The arrival order does not matter: an opening without a report stays `PENDING` and a later report of the batch can still match it. At `MODE_CHANGED ONLINE` (end of the journal) every opening still `PENDING` up to that moment gets the owner alert `UNAUTHORIZED_DOOR_OPEN` with the opening's `occurredAt` and `detail=OFFLINE`. If `ONLINE` never comes, a job alerts openings waiting longer than `smartkey.offline.door-match-wait` (default 5 minutes). An opening is alerted at most once.
- **Door opened online:** unchanged, it needs a recent `UNLOCK` command (`unlock-grace`, 2 minutes) and the alert is immediate.
- **Event history:** `late` (every box event, default `false` for old rows) and `previousMode` (only `MODE_CHANGED`) are stored (V44) and returned by `GET /api/key-boxes/{id}/events` and `/alerts`. The owner portal does not show them yet.
- **Reported list version:** `syncVersion` of `OFFLINE_CODE_USED` is stored in `offline_codes.used_sync_version`. A report from an older list is accepted and the audit says `olderList=true`; dedup by `codeRef` is unchanged.

| Part | Status |
|---|---|
| Firmware stage 7a: offline check, list in NVS | IMPLEMENTED, TESTED ON THE BOARD (2 December 2026) |
| Firmware stage 7b: offline journal in NVS, `OFFLINE_CODE_USED` saved before the relay, queue sent after the reconnect with real times, `late`/`previousMode` | IMPLEMENTED, TESTED ON THE BOARD (2 December 2026) |
| Backend `OFFLINE_CODE_USED` handling and new list after the report | IMPLEMENTED, TESTED LOCALLY, checked by the user on the board (2 December 2026) |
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
- **Not covered:** the password reaching the physical box is outside the backend: it is typed in the serial console of the firmware and kept in NVS (`docs/firmware/FIRMWARE.md`; NOT VERIFIED on the board).

## Frontend language (RO/EN)

- The language is a cookie (`lang`, default `ro`). Server components read it with `getTranslator()` (`lib/i18n/server.ts`), client components with `useT()`/`useLocale()` (`lib/i18n/context.tsx`, provided by the root layout). `LanguageSwitcher` stores the cookie and calls `router.refresh()`; there is no URL prefix, so there is no `hreflang`.
- Dictionaries live in `frontend/lib/i18n/`: `ro.ts` is the source of the keys, `en.ts` has the type `Record<keyof typeof ro, string>` (a missing key does not compile), `owner-ro.ts`/`owner-en.ts` hold the owner portal texts and are spread into the main dictionaries. A test checks key and placeholder parity.
- Dates and money use `intlLocale(locale)` (`ro-RO`/`en-GB`). Helpers that are not components (error mappers, label functions, `formatValue`, `formatCalendarDate`) take an optional `locale` that defaults to Romanian.
- Text that comes from the backend (error `detail`, notification and email text, owner-written content) is shown as it arrives.

## Infrastructure

| Environment | Components |
|---|---|
| Local development | `docker-compose.yml` (PostgreSQL 16 on 5433, anonymous Mosquitto on 1883); backend with `mvn spring-boot:run` and the `development` profile (Swagger, the dev HTTP scan endpoint and relaxed MQTT checks); frontend with `npm run dev` |
| Tests | Testcontainers PostgreSQL 16 and Mosquitto, cleaned up by Ryuk; the frontend E2E uses a mock API (`frontend/e2e/mock-api.mjs`) |
| Images | `Dockerfile` (backend, user `smartkey`, port 8080, actuator health check on the management port 8081) and `frontend/Dockerfile` (standalone Next.js, user `node`, port 3000, health check `/healthz`). Secrets are given at run time through environment variables |
| CI | `.github/workflows/ci.yml`: backend `mvn clean verify` + jar artifact; frontend lint/typecheck/Vitest/Playwright/build; Docker image builds after both |
| Production (R-6) | `docker-compose.prod.yml` with the Spring profile `production`; target: one Linux VPS with Docker Compose. **Verified only on a local throwaway stack, not deployed.** See the diagram below, `deploy/README.md` and `docs/runbook-production.md` |

```mermaid
flowchart LR
    NET[Internet] -->|80, 443| CD[Caddy<br/>TLS, HSTS, overwrites X-Forwarded-*]
    BOXES[Key boxes] -->|8883 TLS| MQ[Mosquitto<br/>Dynamic Security]
    subgraph edge network
        CD -->|Host, X-Forwarded-For/Host| FE[Next.js frontend<br/>BFF, SMARTKEY_TRUST_PROXY_HEADERS=true]
    end
    subgraph internal network, no published ports
        FE -->|fixed address = only trusted proxy| BE[Spring Boot, profile production<br/>8080 API, 8081 actuator]
        BE --> DB[(PostgreSQL 16)]
        BE <-->|ssl://mosquitto:8883| MQ
    end
```

- Only Caddy (80, 443) and the broker (8883) publish ports. Actuator listens on 8081 inside the backend container only; the proxy also answers 404 for `/actuator`.
- Client address chain: Caddy sets `X-Forwarded-For` to the real peer, the BFF forwards it (opt-in), the backend honours it only from the frontend address (`SMARTKEY_TRUSTED_PROXIES`). A client-supplied header never survives Caddy (checked: 33 logins with 33 different spoofed addresses were still limited after 30).
- Backend and frontend containers run with a read-only root file system (`/tmp` and the Next cache are tmpfs); data lives in named volumes (database, media, broker, Caddy).
- Startup safety: `ProductionStartupValidator` refuses to start with a missing or weak setting.
