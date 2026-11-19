# Guest messaging operations

The messaging module implements owner-managed D1 templates, automated D2–D6 emails, reservation-relative D8 scheduling, and the D9 message log and retry path. D10 supplies an SMTP adapter. No frontend or SMS/WhatsApp channel is included. `docs/api.md` documents the HTTP contract.

## Transactional message outbox

`guest_messages` is both the durable message log and the email outbox. Reservation confirmation, changes, cancellation, and access-code events schedule or invalidate the corresponding message rows inside the same PostgreSQL transaction as the triggering business change. A unique constraint on reservation, message type, and revision prevents duplicate scheduling for one business revision. `device_commands` remains the separate specialized MQTT command outbox; it is not reused for email.

The scheduled worker claims due rows with PostgreSQL `FOR UPDATE SKIP LOCKED`, increments `attempts` when a worker claims a message, and records `PROCESSING` plus a lease timestamp. Other instances skip claimed rows. If a worker stops, a later run can reclaim the row after the lease. A sender may have accepted an email immediately before a process or database failure; SMTP has no transaction shared with PostgreSQL, so a retry after that uncertain boundary can send a duplicate. A stable SMTP `Message-ID` helps correlate retries but does not make SMTP idempotent. The implementation provides durable at-least-once processing, not an exactly-once SMTP guarantee.

Owner alerts use a separate `owner_notifications` outbox because they have no guest reservation message lifecycle. New public booking requests and device alert events create the in-app notification and pending email row in the same transaction as the triggering reservation or device event. The owner portal can list notifications and mark them read. A worker claims email rows with `FOR UPDATE SKIP LOCKED`, honors a five-minute processing lease, and retries transient failures with exponential backoff for up to five attempts. Emails go to the verified account email captured when the notification is created. If SMTP is not configured, rows remain pending; unverified account addresses are retained as in-app notifications with email status `SKIPPED`. Email delivery remains at-least-once across a process crash after SMTP acceptance.

## Message schedule and status

Defaults are configured in `application.yml` and can be overridden with environment variables:

| Message | Default schedule | Behavior |
|---|---|---|
| D2 confirmation | Immediately on confirmation | One message per reservation revision. |
| D2A request received | Immediately after a public `PENDING` booking | Contains the same guest link as the booking response and never a PIN. Cancelled if the owner confirms before it is sent. Created in the booking transaction, so an idempotent replay does not create a second one. |
| D3 arrival instructions | 48 hours before check-in | Includes arrival instructions and guest reservation link. |
| D4 arrival access | 09:00 in the configured timezone on check-in day | Includes both active PINs and explains that returning the key ends the stay. If no valid pair exists, the worker creates the pair in the same transaction as preparing the encrypted email. |
| D5 departure reminder | 24 hours before checkout | Refers to the Departure PIN already delivered in D4; it does not create or revoke a PIN. It waits for D4 to reach `SENT`; waiting does not consume a delivery attempt. If D4 becomes `FAILED` or `CANCELLED`, D5 becomes `FAILED` with its encrypted payload cleared. Reissuing codes creates a replacement D4 and rearms D5 when the previous D5 failed only because D4 was unavailable. |
| D6 post-stay review | One hour after confirmed `CHECKED_OUT` by default | Thanks the guest and asks for a review. The delay is configurable; duplicate checkout handling creates no additional message. |

Late schedules are clamped to the current instant. Reservation cancellation and checkout cancel unsent messages and clear their encrypted payloads. Reservation updates cancel old unsent revisions and schedule a new set. D4 is cancelled when physical check-in makes it no longer relevant if it has not yet been sent.

Status progression is `SCHEDULED` or `PENDING` → `PROCESSING` → `SENT`, `RETRYING`, or `FAILED`; business cancellation can move any unsent row to `CANCELLED`. Temporary SMTP failures use exponential backoff starting at `SMARTKEY_MESSAGING_RETRY_BASE`, capped at six hours, and stop at `SMARTKEY_MESSAGING_MAX_ATTEMPTS`. Permanent failures become `FAILED` immediately. D5 dependency failure, expired messages, and exhausted attempts also become `FAILED`, and their sensitive ciphertext is cleared. A new reservation messaging revision can be created after reservation changes; reissuing codes specifically rearms D5 after a prior D4 dependency failure. `SENT` records acceptance by the configured SMTP server only; it is not a delivery receipt or inbox confirmation.

Scheduling controls:

- `SMARTKEY_MESSAGING_TIMEZONE` (IANA timezone, default `UTC`)
- `SMARTKEY_MESSAGING_INSTRUCTIONS_LEAD` (default `PT48H`)
- `SMARTKEY_MESSAGING_ARRIVAL_TIME` (default `09:00`)
- `SMARTKEY_MESSAGING_DEPARTURE_LEAD` (default `PT24H`)
- `SMARTKEY_MESSAGING_RETRY_BASE` (default `PT5M`)
- `SMARTKEY_MESSAGING_PROCESSING_LEASE` (default `PT5M`)
- `SMARTKEY_MESSAGING_MAX_ATTEMPTS` (default `5`)
- `SMARTKEY_GUEST_LINK_RETENTION` (default `P7D`)
- `SMARTKEY_PUBLIC_BASE_URL` (default `http://localhost:3000`)

## PIN and guest-link protection

The database stores access-code HMACs as the source of truth. For delivery, the complete rendered email—including PINs and its opaque reservation URL—is encrypted using AES-256-GCM with a fresh 12-byte nonce and message-specific additional authenticated data. The dedicated key is read from `SMARTKEY_MESSAGE_ENCRYPTION_KEY` as Base64 for exactly 32 random bytes; it must not reuse the JWT secret, access-code pepper, or MQTT credentials. The key ID comes from `SMARTKEY_MESSAGE_ENCRYPTION_KEY_ID`.

The worker decrypts only when it is ready to call the sender. It clears the encrypted email after SMTP acceptance, cancellation, permanent failure, or expiry. An opaque guest-link token is generated randomly; only its SHA-256 hash is used for lookup and its encrypted copy is retained so scheduled emails can reuse the same link. The public endpoint returns limited reservation information, no access PINs, and no cacheable response. The guest token is revoked on reservation cancellation or update and encrypted token material is cleared on expiry.

The implementation has one active encryption key and no keyring. Rotation therefore requires an operational drain/cancel-and-regenerate procedure for pending encrypted messages and guest links. Changing the key ID without decryptable old-key support makes existing ciphertext unreadable; processing fails closed and clears the payload rather than sending corrupted or unprotected content. The key must be backed up and delivered through the deployment secret manager. Losing it can make pending messages unrecoverable.

## Templates and owner API

Templates are scoped to the authenticated owner and a D2–D6 message type. Substitution accepts only the allowlisted variables; arbitrary expressions are not evaluated. The renderer escapes values for HTML and restricts tags and anchor attributes. An invalid template fails its message with a sanitized category and must not expose its contents in logs or the message API. D6 has an owner-customizable template. No per-owner review URL is currently available in the property model or settings, so D6 does not add a review link.

The owner API returns templates and delivery metadata, but never the encrypted payload or rendered email. A guest link exposes only the read-only reservation response described in `docs/api.md`. The frontend route is `/reservations/{token}`, which calls `/api/public/reservations/{token}`. The guest link is created with the booking (also returned as `guestReservationUrl`) and later messages reuse the same token while it is valid; it expires at check-out plus `SMARTKEY_GUEST_LINK_RETENTION`. Editing a reservation revokes the link; the limitation that a `PENDING` request gets no replacement link or email after an edit is left for FN-12. PINs are never shown on the guest page (DEC-06).

## SMTP configuration and verification

Set `SMARTKEY_SMTP_ENABLED=true` and provide `SMARTKEY_SMTP_HOST`, `SMARTKEY_SMTP_PORT`, `SMARTKEY_SMTP_USERNAME`, `SMARTKEY_SMTP_PASSWORD`, `SMARTKEY_SMTP_STARTTLS`, and `SMARTKEY_SMTP_FROM` through environment or a deployment secret manager. Credentials do not belong in the repository. SMTP remains disabled by default so local and test application contexts can start without real credentials. The tests use an in-process mock sender and do not send real email. Configure a real provider and verify its authentication, sender policy, bounce behavior, and delivery reporting separately before production use.

For database-backed tests, leave `SMARTKEY_TEST_DB_URL` unset so `PostgresTestBase` starts an isolated PostgreSQL 16 Testcontainer. Never set it to the development database. MQTT tests use their existing isolated Mosquitto Testcontainer.
