# SmartKey architecture diagrams

The diagrams below are drawn from the code: the Flyway migrations (`src/main/resources/db/migration`), `ReservationStatus`, `DeviceEventService`, the access services and the firmware state machine. The overview is in the [root README](../../README.md); the module-by-module description (boundaries, device channel rules, scheduled jobs, provisioning, production layout) is in [backend-modules.md](backend-modules.md) and the message formats are in [mqtt-protocol.md](mqtt-protocol.md).

## Contents

- [System](#system)
- [Data model](#data-model)
- [Reservation states](#reservation-states)
- [Key box mode](#key-box-mode)
- [Opening the box with a code](#opening-the-box-with-a-code)
- [Check-in and check-out](#check-in-and-check-out)
- [Offline (degraded) mode](#offline-degraded-mode)

## System

```mermaid
flowchart LR
    subgraph BOX["Key box (ESP32 DevKit)"]
        KP["4x3 keypad"] --> FW["Firmware<br/>C, ESP-IDF 5.4, FreeRTOS"]
        RF["RC522 RFID reader"] --> FW
        SEN["Door sensor and key sensor"] --> FW
        FW --> RL["Relay and 12 V fail-secure lock"]
        FW --> UI["OLED and buzzer"]
        FW --> NVS[("NVS flash<br/>config, offline codes, journal")]
    end
    FW <-->|"MQTT, QoS 1"| MQ[("Mosquitto 2")]
    SIM["Java key-box simulator"] -. "same MQTT contract" .-> MQ
    MQ <-->|"MQTT"| BE["Spring Boot 3.5 backend<br/>modular monolith"]
    BE <-->|"JDBC, Flyway"| DB[("PostgreSQL 16")]
    BE -- "SMTP" --> MAIL["Mail server"]
    BE -- "HTTPS fetch" --> ICAL["External iCal feeds"]
    FE["Next.js 16 frontend<br/>public site, guest page,<br/>owner and staff portal"] -- "/api route handler" --> BE
    USERS["Guests, owners, staff"] -- "HTTPS" --> FE
```

- The frontend never talks to the database or the broker. Browser calls to `/api/*` go through a Next.js route handler that keeps the refresh token in an `HttpOnly` cookie.
- PostgreSQL is the only coordination point: row locks, job claims with `FOR UPDATE SKIP LOCKED`, rate-limit counters, idempotency keys.
- Commands to the box go through a transactional outbox (`device_commands`) with retries, an ack timeout and an expiry.

## Data model

Main tables only (46 migrations, `V1` to `V46`, create 59 tables; pricing, cleaning, maintenance, staff, iCal and messaging details are left out). Columns shown are a selection.

```mermaid
erDiagram
    users ||--o{ properties : "owns"
    users ||--o{ key_boxes : "owns"
    users ||--o{ staff_rfid_cards : "registers"
    users ||--o{ owner_notifications : "receives"
    properties ||--o{ cabins : "has"
    cabins ||--o{ reservations : "is booked by"
    cabins ||--o{ calendar_blocks : "is blocked by"
    cabins ||--o{ ical_import_feeds : "imports"
    cabins ||--o{ slots : "is served by"
    key_boxes ||--o{ slots : "has"
    key_boxes ||--o{ device_commands : "receives"
    key_boxes ||--o{ device_events : "reports"
    key_boxes ||--o| device_mqtt_credentials : "has"
    key_boxes ||--o{ offline_codes : "stores"
    reservations ||--o{ access_codes : "gets"
    reservations ||--o{ reservation_payments : "has"
    reservations ||--o{ guest_messages : "sends"
    reservations ||--o{ cleaning_tasks : "creates"
    access_codes ||--o{ device_commands : "unlocks with"
    cabins ||--o{ access_attempts : "logs"

    users {
        uuid id PK
        varchar email
        varchar password_hash
        varchar user_role
    }
    properties {
        uuid id PK
        uuid owner_id FK
        varchar slug
        varchar timezone
    }
    cabins {
        uuid id PK
        uuid property_id FK
        int capacity
        boolean instant_booking
    }
    reservations {
        uuid id PK
        uuid cabin_id FK
        timestamptz check_in_at
        timestamptz check_out_at
        varchar status
        varchar source
    }
    access_codes {
        uuid id PK
        uuid reservation_id FK
        varchar code_hmac
        varchar departure_code_hmac
        timestamptz consumed_at
        timestamptz departure_consumed_at
    }
    key_boxes {
        uuid id PK
        uuid owner_id FK
        varchar device_id
        varchar mode
        timestamptz last_seen_at
    }
    slots {
        uuid id PK
        uuid key_box_id FK
        int slot_number
        uuid cabin_id FK
        varchar key_state
        varchar door_state
    }
    device_commands {
        uuid id PK
        uuid key_box_id FK
        varchar type
        varchar status
        int attempts
        timestamptz expires_at
    }
    device_events {
        uuid id PK
        uuid key_box_id FK
        varchar type
        timestamptz occurred_at
        boolean late
    }
    offline_codes {
        uuid id PK
        uuid key_box_id FK
        varchar kind
        timestamptz valid_until
        timestamptz used_at
    }
```

- Two active reservations of the same cabin cannot overlap: `reservations_no_overlap` is a PostgreSQL `EXCLUDE USING gist` constraint.
- PINs are never stored: `access_codes` keeps an HMAC per phase (arrival, departure).
- A slot is one key compartment of a box and belongs to one cabin; it keeps the last known door and key state.

## Reservation states

From `ReservationStatus` (allowed moves) and the code that triggers them.

```mermaid
stateDiagram-v2
    [*] --> PENDING: direct booking on the public site
    [*] --> CONFIRMED: owner booking or linked iCal event
    PENDING --> CONFIRMED: owner confirms, or at once with instant booking
    PENDING --> REJECTED: owner rejects
    PENDING --> CANCELLED: cancelled
    CONFIRMED --> CANCELLED: cancelled
    CONFIRMED --> CHECKED_IN: key removed and door closed in one opening
    CONFIRMED --> NO_SHOW: stay window over, no check-in
    CHECKED_IN --> CHECKED_OUT: key back in the box and door closed
    CHECKED_IN --> OVERDUE: key not back after check-out plus grace
    OVERDUE --> CHECKED_OUT: key back in the box and door closed
    CHECKED_OUT --> [*]
    CANCELLED --> [*]
    REJECTED --> [*]
    NO_SHOW --> [*]
```

- `OVERDUE` and `NO_SHOW` are set by a scheduled job every minute (`ReservationScheduler`).
- A key removed behind a closed door is not a check-in: the backend raises `KEY_STATE_CONFLICT`.
- `CHECKED_OUT`, `CANCELLED`, `REJECTED` and `NO_SHOW` free the dates.

## Key box mode

The mode is separate from the box state machine (`LOCKED`, `INPUT`, `VALIDATING`, `UNLOCKING`, `WAITING_DOOR_OPEN`, `WAITING_KEY_EVENT`, `WAITING_DOOR_CLOSE`, `LOCKOUT`, `ERROR`).

```mermaid
stateDiagram-v2
    [*] --> DEGRADED: boot
    DEGRADED --> ONLINE: Wi-Fi, MQTT session and a valid clock
    ONLINE --> DEGRADED: Wi-Fi or broker lost
    note right of ONLINE
        6-digit guest PINs and staff cards,
        every decision taken by the backend
    end note
    note right of DEGRADED
        8-digit backup codes only,
        PBKDF2 check on the box (needs a clock),
        events kept in the flash journal
    end note
```

- The clock comes from SNTP or, without internet, from the backend `TIME` message. After a reboot with neither, the box refuses every offline code and stays locked.
- The backend marks a box offline (`DEVICE_OFFLINE`) after 90 s without a heartbeat; that is the backend's view, not the box mode.

## Opening the box with a code

Online mode, arrival phase. The departure phase is the same, except that the departure PIN is used up as soon as it is accepted.

```mermaid
sequenceDiagram
    autonumber
    actor Guest
    participant Box as Key box
    participant MQ as Mosquitto
    participant BE as Backend
    participant DB as PostgreSQL
    Guest->>Box: types the 6-digit arrival PIN and confirms
    Box->>MQ: scan (messageId, slot, code), QoS 1
    MQ->>BE: deliver scan
    BE->>DB: one transaction - skip a duplicate messageId, rate limit, check HMAC and window, insert UNLOCK in the outbox
    BE->>MQ: after commit, UNLOCK (commandId, slot, phase, expiresAt)
    MQ->>Box: UNLOCK
    Box->>Box: save commandId in NVS, then pulse the relay for 1 s
    Box->>MQ: ack OK
    MQ->>BE: ack, command becomes ACKED
    Box->>MQ: DOOR_OPENED event
    Note over BE: a wrong code gets DENY instead, 5 wrong codes lock the slot for 5 minutes
```

- An unacknowledged command is sent again after 15 s, at most 5 times, and never after `expiresAt`; the box also refuses expired or repeated commands.
- If the box rejects the command, the PIN phase is given back. If the outcome is uncertain, the PIN stays used and the owner gets an alert.

## Check-in and check-out

The reservation status follows the physical events, not a button in the portal.

```mermaid
sequenceDiagram
    autonumber
    actor Guest
    participant Box as Key box
    participant BE as Backend
    participant DB as PostgreSQL
    Note over Guest,Box: arrival, after the UNLOCK above
    Box->>BE: DOOR_OPENED
    Guest->>Box: takes the key
    Box->>BE: KEY_REMOVED
    Guest->>Box: closes the door
    Box->>BE: DOOR_CLOSED
    BE->>DB: same opening has key removed and door closed, so CONFIRMED to CHECKED_IN and the arrival PIN is used up
    BE->>BE: owner notification for the check-in
    Note over Guest,Box: departure, departure PIN accepted and UNLOCK sent
    Box->>BE: DOOR_OPENED
    Guest->>Box: puts the key back
    Box->>BE: KEY_RETURNED
    Box->>BE: DOOR_CLOSED
    BE->>DB: key in the box and door closed, so CHECKED_IN to CHECKED_OUT
    BE->>BE: cleaning task created
```

- `KEY_REMOVED` and `DOOR_CLOSED` may arrive in either order; the event that completes the pair decides.
- A door opened without a recent `UNLOCK` raises `UNAUTHORIZED_DOOR_OPEN` and cannot start a stay. A staff card opening never starts a stay.

## Offline (degraded) mode

```mermaid
sequenceDiagram
    autonumber
    actor Owner
    actor Guest
    participant Box as Key box
    participant BE as Backend
    Owner->>BE: create a backup code for a slot (shown once, valid 30 days)
    BE->>Box: SYNC_CODES (PBKDF2 verifiers with salt, not the codes)
    Box->>Box: store the list in NVS, ack OK
    Note over Box,BE: Wi-Fi or broker lost
    Box->>Box: mode DEGRADED, MODE_CHANGED kept in the journal
    Guest->>Box: types the 8-digit backup code
    Box->>Box: PBKDF2 check, about 4 s per usable code, constant-time compare
    Box->>Box: write OFFLINE_CODE_USED and the used mark to the journal, then pulse the relay
    Box->>Box: door and key events kept in the journal (at most 32)
    Note over Box,BE: link back
    Box->>BE: journal in order, each event with its real time and late=true
    Box->>BE: MODE_CHANGED ONLINE, then status with the sensor snapshot
    BE->>BE: match each offline door opening to an OFFLINE_CODE_USED report, alert the owner if none matches
    BE->>Box: SYNC_CODES without the used code
```

- Cards are refused in degraded mode, and guest PINs are not loaded on the box, so only backup codes work offline.
- If the write to the journal fails, the box stays locked.
