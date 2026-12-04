# Guest messaging operations

The messaging module implements owner-managed message templates, the automated guest emails D2–D6 (and the change, cancellation and payment reminder emails below), their scheduling relative to the reservation, the message log with its retry path, and an SMTP adapter. The frontend uses it too: the guest page `/reservations/[token]` and the owner template editor and message log; no SMS/WhatsApp channel is included. `docs/api.md` documents the HTTP contract.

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
| D4 arrival access | 09:00 in the time zone of the property on check-in day | Includes both active PINs and explains that returning the key ends the stay. If no valid pair exists, the worker creates the pair in the same transaction as preparing the encrypted email. |
| D5 departure reminder | 24 hours before checkout | Refers to the Departure PIN already delivered in D4; it does not create or revoke a PIN. It waits for D4 to reach `SENT`; waiting does not consume a delivery attempt. If D4 becomes `FAILED` or `CANCELLED`, D5 becomes `FAILED` with its encrypted payload cleared. Reissuing codes creates a replacement D4 and rearms D5 when the previous D5 failed only because D4 was unavailable. The text names the check-out, so when the check-out changes (an approved late check-out, or an extension of the stay by the owner) a waiting D5 is cancelled and a new revision with the new check-out is created; a D5 that was already sent is not touched by a late check-out (an extension adds a new one). |
| D6 post-stay review | One hour after confirmed `CHECKED_OUT` by default | Thanks the guest and asks for a review. The delay is configurable; duplicate checkout handling creates no additional message. |
| D7 cancellation (`D7_CANCELLATION`) | Immediately after a reservation reaches `CANCELLED` (owner or guest cancellation) | Created after all unsent messages are cancelled, revision 0. Rejected requests get none. Has no reservation link (it is revoked), so `{{reservationLink}}` is not allowed in its template. |
| D7 modification (`D7_RESERVATION_CHANGED`) | Immediately after an edit that changes dates, guest count or total price, or after an owner price change (`ReservationPriceChangedEvent`) | Shows the new details and total price with a fresh guest link, also for a `PENDING` request. A name or email only edit sends nothing. A newer change replaces one that was not sent yet. Replaces the confirmation: an edit no longer re-sends D2. |
| D7 payment reminder (`D7_PAYMENT_REMINDER`) | Scheduler every 15 minutes: when a deposit or balance due date is within `SMARTKEY_MESSAGING_PAYMENT_REMINDER_LEAD` (default `P3D`) or already passed | Only for `CONFIRMED` and `CHECKED_IN` priced reservations whose deposit (status `NOT_RECORDED`/`PENDING`/`PARTIAL`) or balance (status not `PAID`) is still open. One reminder per kind: deposit is revision 0, balance revision 1, enforced by the unique `(reservation, type, revision)` key, so repeated scheduler runs and several instances never send a second one. Moving a due date after a reminder was sent does not create another. A reminder cancelled by the owner is not recreated. |

Late schedules are clamped to the current instant. Reservation cancellation and checkout cancel unsent messages and clear their encrypted payloads. Reservation updates cancel old unsent revisions of D2–D6 and the change email, and schedule a new set (without D2); unsent payment reminders and cancellation emails are not touched by an edit. D4 is cancelled when physical check-in makes it no longer relevant if it has not yet been sent.

Status progression is `SCHEDULED` or `PENDING` → `PROCESSING` → `SENT`, `RETRYING`, or `FAILED`; business cancellation can move any unsent row to `CANCELLED`. Temporary SMTP failures use exponential backoff starting at `SMARTKEY_MESSAGING_RETRY_BASE`, capped at six hours, and stop at `SMARTKEY_MESSAGING_MAX_ATTEMPTS`. Permanent failures become `FAILED` immediately. D5 dependency failure, expired messages, and exhausted attempts also become `FAILED`, and their sensitive ciphertext is cleared. A new reservation messaging revision can be created after reservation changes; reissuing codes specifically rearms D5 after a prior D4 dependency failure. `SENT` records acceptance by the configured SMTP server only; it is not a delivery receipt or inbox confirmation.

Scheduling controls:

- `SMARTKEY_MESSAGING_TIMEZONE` (IANA timezone, default `UTC`): only a fallback. Dates and times in guest emails and the D4 time follow the time zone of the property (`properties.timezone`); this value is used only when the stored zone is missing or invalid.
- `SMARTKEY_MESSAGING_INSTRUCTIONS_LEAD` (default `PT48H`)
- `SMARTKEY_MESSAGING_ARRIVAL_TIME` (default `09:00`)
- `SMARTKEY_MESSAGING_DEPARTURE_LEAD` (default `PT24H`)
- `SMARTKEY_MESSAGING_RETRY_BASE` (default `PT5M`)
- `SMARTKEY_MESSAGING_PROCESSING_LEASE` (default `PT5M`)
- `SMARTKEY_MESSAGING_MAX_ATTEMPTS` (default `5`)
- `SMARTKEY_MESSAGING_PAYMENT_REMINDER_LEAD` (default `P3D`)
- `SMARTKEY_GUEST_LINK_RETENTION` (default `P7D`)
- `SMARTKEY_GUEST_RETENTION_DAYS` (default `365`, placeholder until the legal review): days after check-out before a finished reservation is anonymized
- `SMARTKEY_PRIVACY_NOTICE_VERSION` (default `placeholder-1`): stored with the guest consent
- `SMARTKEY_PUBLIC_BASE_URL` (default `http://localhost:3000`)

## PIN and guest-link protection

The database stores access-code HMACs as the source of truth. For delivery, the complete rendered email—including PINs and its opaque reservation URL—is encrypted using AES-256-GCM with a fresh 12-byte nonce and message-specific additional authenticated data. The dedicated key is read from `SMARTKEY_MESSAGE_ENCRYPTION_KEY` as Base64 for exactly 32 random bytes; it must not reuse the JWT secret, access-code pepper, or MQTT credentials. The key ID comes from `SMARTKEY_MESSAGE_ENCRYPTION_KEY_ID`.

The worker decrypts only when it is ready to call the sender. It clears the encrypted email after SMTP acceptance, cancellation, permanent failure, or expiry. An opaque guest-link token is generated randomly; only its SHA-256 hash is used for lookup and its encrypted copy is retained so scheduled emails can reuse the same link. The public endpoint returns limited reservation information, no access PINs, and no cacheable response. The guest token is revoked on reservation cancellation or update and encrypted token material is cleared on expiry.

The implementation has one active encryption key and no keyring. Rotation therefore requires an operational drain/cancel-and-regenerate procedure for pending encrypted messages and guest links. Changing the key ID without decryptable old-key support makes existing ciphertext unreadable; processing fails closed and clears the payload rather than sending corrupted or unprotected content. The key must be backed up and delivered through the deployment secret manager. Losing it can make pending messages unrecoverable.

## Guest data retention

When a reservation is anonymized (daily job after the retention period, or the owner action), unsent messages are cancelled with their encrypted payload cleared, the guest link is revoked and its ciphertext cleared, and `guest_messages.recipient_email` becomes `anonymized@invalid`. Message rows, types, statuses and timestamps stay for the delivery history. Only finished reservations (`CHECKED_OUT`, `CANCELLED`, `REJECTED`) are anonymized, so a manual anonymization right after check-out also cancels a not yet sent post-stay message.

## Templates and owner API

Templates are scoped to the authenticated owner and a message type (D2–D6, D2A, D7). Substitution accepts only the allowlisted variables; arbitrary expressions are not evaluated. The payment variables are type specific: `totalPrice` is valid for `D7_RESERVATION_CHANGED` and `D7_PAYMENT_REMINDER`, `amountDue` and `dueDate` only for `D7_PAYMENT_REMINDER` (amounts include the currency). `POST /api/message-templates/preview` renders any template text with fixed sample values (no reservation, guest link, PIN or email is involved) and the owner UI shows the result in a sandboxed frame. The renderer escapes values for HTML and restricts tags and anchor attributes. An invalid template fails its message with a sanitized category and must not expose its contents in logs or the message API. D6 has an owner-customizable template. No per-owner review URL is currently available in the property model or settings, so D6 does not add a review link.

The owner API returns templates and delivery metadata, but never the encrypted payload or rendered email. A guest link exposes only the read-only reservation response described in `docs/api.md`. The frontend route is `/reservations/{token}`, which calls `/api/public/reservations/{token}`. The guest link is created with the booking (also returned as `guestReservationUrl`) and later messages reuse the same token while it is valid; it expires at check-out plus `SMARTKEY_GUEST_LINK_RETENTION`. Editing a reservation revokes the link; when dates, guest count or price changed, the `D7_RESERVATION_CHANGED` email carries a fresh link (this also covers a `PENDING` request). A name or email only edit still revokes the link without an email. PINs are never shown on the guest page.

## SMTP configuration and verification

Set `SMARTKEY_SMTP_ENABLED=true` and provide `SMARTKEY_SMTP_HOST`, `SMARTKEY_SMTP_PORT`, `SMARTKEY_SMTP_USERNAME`, `SMARTKEY_SMTP_PASSWORD`, `SMARTKEY_SMTP_STARTTLS`, and `SMARTKEY_SMTP_FROM` through environment or a deployment secret manager. Credentials do not belong in the repository. SMTP remains disabled by default so local and test application contexts can start without real credentials. The tests use an in-process mock sender and do not send real email. Configure a real provider and verify its authentication, sender policy, bounce behavior, and delivery reporting separately before production use.

For database-backed tests, leave `SMARTKEY_TEST_DB_URL` unset so `PostgresTestBase` starts an isolated PostgreSQL 16 Testcontainer. Never set it to the development database. MQTT tests use their existing isolated Mosquitto Testcontainer.
