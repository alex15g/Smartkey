# SmartKey Backend API

The MQTT contract between the backend and the key box is in [mqtt-protocol.md](mqtt-protocol.md); this page covers the REST API.

## OpenAPI and Swagger UI

With the `development` profile the backend serves its OpenAPI schema at `GET /v3/api-docs` and Swagger UI at `/swagger-ui/index.html`, both without authentication. In every other profile SpringDoc is disabled and Spring Security denies these paths (401 anonymous, 403 authenticated). `SMARTKEY_API_DOCS_ENABLED=true` switches them on explicitly; do not do that on a publicly reachable deployment.

Offline payments are recorded per reservation: `GET/POST /api/reservations/{id}/payments` (owner only). A payment cannot exceed the outstanding balance (total price minus the net paid amount), the reservation must have a price, and a `REJECTED` reservation cannot receive payments; the reservation payment status becomes `PARTIAL`, `DEPOSIT_PAID` or `PAID` (`NOT_RECORDED` while nothing is paid). `DEPOSIT_PAID` means the paid sum reached the deposit but not the total price.

`PUT /api/reservations/{id}/payments/price` (owner only) sets the total price by hand. Body: `{ "totalPrice": 420.00, "currency": "RON" }`; `totalPrice` is at least 0.01 with at most 2 decimals, and `currency` (3 capital letters) is required only while the reservation has no price, afterwards it must be omitted or equal to the existing one. It returns the reservation with `priceManuallySet=true` and the recalculated `paymentStatus`. Errors: 422 when the reservation is `REJECTED`, when the new price is below the amount already paid or below the deposit (the owner lowers the deposit first), when the currency is missing or different; 400 for invalid values; 404 for another owner's reservation. Every change is audited as `RESERVATION_PRICE_CHANGED` with the old and new price and currency (never guest data). A manual price is kept when the dates or guest count change later (`PUT /api/reservations/{id}`); an automatic price is recomputed and the same rules apply (422 and nothing changes if the new automatic price would be below the paid amount or the deposit, or would disappear while a deposit or payments exist).

`GET /api/stay-time-requests?status=PENDING` (owner only; `status` is optional: `PENDING`, `APPROVED` or `REJECTED`) lists the early check-in and late check-out requests of the owner, newest first, with `id`, `reservationId`, `kind` (`EARLY_CHECK_IN` or `LATE_CHECK_OUT`), `status`, `requestedAt`, `originalAt`, `guestNote`, `decisionReason`, `cabinName`, `guestName`, the current `checkIn`/`checkOut`, `neighbourAt` (the next check-in or the previous check-out on the cabin) and `conflict` (true when the requested period overlaps a reservation, block, hold or iCal event). `POST /api/reservations/{reservationId}/stay-time-requests/{requestId}/approve` (no body) moves the check-in or check-out of the reservation, widens the windows of the active access code in place (the PINs do not change) and answers `409` when the cabin is booked in the requested period or the request was already decided, `422` when the reservation no longer accepts the request. `POST .../reject` takes `{ "reason": "..." }` (required, at most 500 characters). Another owner gets `404`. Each decision is written to `owner_audit_log` (`STAY_TIME_REQUEST_APPROVED`, `STAY_TIME_REQUEST_REJECTED`, entity `RESERVATION`) without any code.

`GET /api/reservations/{id}/history?limit=100` (owner only, limit capped at 200) returns the audit entries of that reservation and of its payments, newest first: `id`, `action`, `entityType`, `entityId`, `detail`, `createdAt`. Another owner's reservation returns 404. Guest-side actions (for example a guest cancelling through the guest page) are not part of the owner audit log and do not appear.

Payment terms: `PUT /api/reservations/{id}/payments/terms` (owner only) with `{depositAmount, depositDueAt, balanceDueAt}` replaces all three values; a null value clears the field and a deposit of 0 means no deposit. All three are optional. The deposit must be between 0 and the total price (a deposit needs a price), `balanceDueAt` must not be before `depositDueAt`, and a `REJECTED` reservation cannot have terms (422); a negative or non-money amount returns 400. The status is recomputed after the change and the updated reservation is returned. Reservation responses (`GET /api/reservations/{id}` and the owner list) also contain `depositAmount`, `depositDueAt`, `balanceDueAt`, `depositOverdue` (deposit open and its due date passed), `balanceOverdue` (not `PAID` and the balance due date passed) and `paymentOverdue` (either one). Cancelled and rejected reservations are never overdue. Overdue flags use the server clock.

Refunds, cancellation penalty and pro-forma (owner only, another owner's reservation returns 404 on every route):
- `POST /api/reservations/{id}/refunds` with `{amount, method, refundedAt, note}` records money given back (`method` is `CASH`, `BANK_TRANSFER` or `REVOLUT`, `amount` at least 0.01 with at most 2 decimals, `note` up to 500 characters). A refund is allowed for any reservation status and cannot exceed the net paid amount (`payments - refunds`): 422 otherwise. The payment status is recomputed from the net paid amount, so a full refund returns it to `NOT_RECORDED`. Refunds are audited as `PAYMENT_REFUNDED` and appear in the reservation history. `GET /api/reservations/{id}/refunds` lists them, newest first.
- Everywhere the paid amount is used (payment cap, price floor, payment status, payment reminder amount, report `collected`, overdue amount) it is the net paid amount, never the gross payments.
- `GET /api/reservations/{id}/payments/summary` returns `{totalPrice, currency, depositAmount, paidTotal, refundedTotal, netPaid, balanceDue, cancellationPenaltyAmount, cancellationPenaltyNote, suggestedRefund}`; `suggestedRefund = max(0, netPaid - penalty)` and is informational only (it is not enforced and is null without a penalty).
- `PUT /api/reservations/{id}/cancellation-penalty` with `{amount, note}` sets the amount the owner keeps after a cancellation. The reservation must be `CANCELLED` and the amount at most the total price (422 otherwise); an amount of 0 clears the penalty and its note; a negative or non-money amount returns 400. Audited as `CANCELLATION_PENALTY_SET`. Reservation responses carry `cancellationPenaltyAmount` and `cancellationPenaltyNote`.
- `GET /api/reservations/{id}/pro-forma.pdf` returns an informational pro-forma (`application/pdf`, `Cache-Control: no-store`, attachment `proforma-<id prefix>.pdf`). It is a payment summary in Romanian with the property, cabin, guest name, dates, total, deposit and due dates, payments and refunds, the balance and the penalty, and it states that it is not a fiscal invoice. It never contains PINs, tokens or guest contact data. Each download is audited as `PRO_FORMA_DOWNLOADED`.
- Overdue payment alert: when a deposit or balance passes its due date and is still open, the owner gets one `PAYMENT_OVERDUE` notification (in-app and email outbox) per reservation, kind and due date, checked every 5 minutes with no grace period. A new due date alerts again; paid, cancelled and rejected reservations never alert.
- Extend a stay: `POST /api/reservations/{id}/extend` with `{days}` (1 to 90) moves the check-out of a `CHECKED_IN` reservation by whole days in the property time zone (owner only). `422` for any other status, `400` for invalid days, `404` for another owner's reservation, `409` when the new period overlaps another reservation, block, hold or imported event (nothing changes). The pins stay the same and the active code's windows move (the departure pin works until the new check-out plus the departure grace). The guest link stays and is valid until the retention period after the new check-out. The guest gets one change email (`D7_RESERVATION_CHANGED`) with the new check-out and total, and the waiting departure reminder (D5) is replaced by one for the new day (a D5 already sent is not touched, a new one is added). A pending late check-out request is rejected. The cleaning task is created at the real check-out, so there is nothing to move. Price: with an automatic price, no extras and no coupon, the whole stay is priced again with the tariff of today (the same rule as editing a reservation; a last-minute discount is not applied to a stay that already started); with a price set by hand, or with extras or a coupon, the price is not changed and `priceRecalculated` is `false`. Response `{reservation, priceRecalculated}`. Audited as `RESERVATION_EXTENDED` (days, new check-out, whether the price was recalculated).
- No-show: a `CONFIRMED` reservation whose check-out plus the departure grace (`smartkey.reservation.departure-grace`, default 2 h) passed without a check-in becomes `NO_SHOW` (job every minute; migration V46 only widens the status check). It is final: it cannot be cancelled or edited, its pins are revoked, waiting guest messages are cancelled, the guest link is closed and the guest gets no email. The owner gets one in-app only notification `RESERVATION_NO_SHOW` (never emailed). Its dates do not block the calendar, it is anonymized like a finished stay, and it stays in reports and in the payments view. Clients must accept the new `status` value.

## Rate limits

Rate-limited endpoints return HTTP 429 with an RFC 9457 Problem Details response and a `Retry-After` header, in seconds. Limits and the fixed-window duration are configurable with `SMARTKEY_RATE_LIMIT_*` settings. The direct TCP peer is the client address unless it matches one of the CIDRs in `SMARTKEY_TRUSTED_PROXIES`; forwarded headers from any other peer are ignored.

Guest-link reads default to 60 requests per client IP per window (`SMARTKEY_RATE_LIMIT_GUEST_LINK_GET_IP`); guest-link cancellation defaults to 10 (`SMARTKEY_RATE_LIMIT_GUEST_LINK_CANCEL_IP`). The configured trusted-proxy rules are used to resolve the client address. Tokens are not used as rate-limit keys.

## Public owner registration

`POST /api/auth/register` is open by default. `smartkey.auth.registration-enabled` (environment `SMARTKEY_REGISTRATION_ENABLED`, default `true`) switches it off: with `false` the endpoint answers `403` with the Problem Details `detail` `Registration is disabled on this server` before the rate limit, the database or the email sender are touched, and no user or property is created. Login, email verification, password reset and refresh are not affected, so existing owners keep working. In the production stack the value comes from `.env.prod` (`SMARTKEY_REGISTRATION_ENABLED`, see `.env.prod.example`); while it is `false`, new owners must be created by the operator.

## Content security policy

The frontend sends an enforced `Content-Security-Policy` on every page: `default-src 'self'`, scripts and styles `'self' 'unsafe-inline'` (Next.js inline code, until a nonce setup exists), `img-src 'self' data: blob:`, `connect-src 'self'`, `object-src 'none'`, `base-uri 'self'`, `form-action 'self'`, `frame-ancestors 'none'`. Only `next dev` (used by the e2e suite) adds `'unsafe-eval'` to `script-src`; a production build does not.

## Idempotent reservation creation

`POST /api/reservations` and the owner route `POST /api/reservations/manual` accept an optional `Idempotency-Key` header containing 16–128 characters. A repeated key with the same request returns the previously created reservation. Reusing it with a different request returns 409. The key and request fingerprint are hashed in the database and expire after 24 hours.

The access-code issue endpoint deliberately does not replay the returned PINs. Replaying would show a one-time secret more than once; safe recovery for automated delivery requires a separate encrypted-delivery design.

## Owner access-code issue and state

`POST /api/reservations/{reservationId}/access-code` (owner only) issues or reissues the PIN pair. It revokes the active pair, returns `arrivalCode` (null unless the reservation is `CONFIRMED`), `departureCode` and the four window instants once, and for a `CONFIRMED` reservation also schedules a new D4 email with the new PINs.

`GET /api/reservations/{reservationId}/access-code` (owner only, read-only) returns the state of the active pair and never a PIN or HMAC: `issued`, `validPair`, `issuedAt`, `arrival` and `departure` (`NONE`, `ACTIVE`, `USED` or `EXPIRED`) and `arrivalFrom`, `arrivalUntil`, `departureFrom`, `departureUntil`. `ACTIVE` means not used and not expired; its window may open later. `validPair` is true when the reservation still needs access and the departure phase, plus the arrival phase for a `CONFIRMED` reservation, are `ACTIVE`. Without an active pair, `issued` is false and both phases are `NONE`. Another owner's reservation returns 404; staff tokens get 403.

## Owner device history and alerts

`GET /api/key-boxes/{keyBoxId}/events?limit=50` returns the latest events. To continue, pass both `beforeAt` and `beforeId` from the last item returned. `GET /api/key-boxes/{keyBoxId}/alerts` uses the same cursor and returns only alert event types. Both endpoints require the owning user's JWT. Scan history stores the result but never the scanned PIN.

## Backup codes for the degraded mode

All endpoints need the owner JWT. A box or code of another owner returns 404. A backup code is an 8-digit one-time PIN, not tied to a reservation, that the box can check without the backend. Only a PBKDF2 verifier and an HMAC are stored; the PIN is returned once.

- `POST /api/key-boxes/{keyBoxId}/slots/{slotNumber}/backup-codes` with optional body `{ "label": "...", "validDays": 90 }` (`label` up to 60 characters, `validDays` 1 to 365, default 30). Returns `201` with `id`, `slotNumber`, `label`, `code` (the PIN, shown only here, `Cache-Control: no-store`), `validFrom`, `validUntil`. At most 3 live codes per slot (409 after that). Audit `BACKUP_CODE_CREATED`. When the box is online a `SYNC_CODES` command is queued.
- `GET /api/key-boxes/{keyBoxId}/backup-codes` lists `id`, `slotNumber`, `kind`, `label`, `status` (`ACTIVE`, `USED`, `REVOKED`, `EXPIRED`), `needsReview`, `synced` (the box confirmed a list that contains the code), `validFrom`, `validUntil`, `usedAt`, `createdAt`. It never returns a PIN, hash or salt.
- `DELETE /api/key-boxes/{keyBoxId}/backup-codes/{codeId}` revokes a live code (`204`, repeating it is a no-op, 409 for a used code). Audit `BACKUP_CODE_REVOKED`. The box learns about it with the next sync.
- `POST /api/key-boxes/{keyBoxId}/backup-codes/{codeId}/review` confirms that an offline use was legitimate (`204`, 409 if the code was not used). Audit `BACKUP_CODE_REVIEWED`.
- `POST /api/key-boxes/{keyBoxId}/sync-codes` queues a `SYNC_CODES` command with the current list and returns `202` with the command (same shape as remote unlock). 409 when the box is offline, 429 after 5 requests in 5 minutes. An equal version already in flight is reused. Audit `CODES_SYNC_REQUESTED`.

When the box reports a use (`OFFLINE_CODE_USED`), the audit action `BACKUP_CODE_USED` is written and the owner gets the notification `DEVICE_BACKUP_CODE_USED`; the code shows `USED` with `needsReview: true` until reviewed. Configuration: `smartkey.offline.pbkdf2-iterations` (120000), `max-backup-codes-per-slot` (3), `backup-validity` (30d; backup codes are not renewed automatically), `clock-tolerance` (5m).

## Staff RFID cards

All endpoints need the owner JWT. A card or cabin of another owner returns 404. A card opens the compartment of the cabins in its list when a staff member taps it on the box (MQTT contract: `docs/mqtt-protocol.md`, "unlock cu card de personal"). The card UID is a secret: only an HMAC of it is stored, and no response, log, audit entry or event ever contains the UID.

- `POST /api/staff-cards` with body `{ "label": "...", "uid": "04A1B2C3", "cabinIds": ["..."] }` (`label` 1 to 60 characters, `uid` 8 to 20 hexadecimal characters with an even length, `:`, `-` and spaces are ignored, `cabinIds` 1 to 50 cabins of the owner). Returns `201` with `id`, `label`, `cabinIds`, `status` (`ACTIVE`), `createdAt`, `revokedAt`, `lastUsedAt`; never the UID. `400` for an invalid body or UID, `404` for a cabin that is not the owner's, `409` when a live card with the same UID is already registered (the UID is unique among live cards, across owners). Audit `STAFF_CARD_CREATED`.
- `GET /api/staff-cards` lists the cards of the owner (same fields, `status` `ACTIVE` or `REVOKED`), newest first.
- `PATCH /api/staff-cards/{id}` with `{ "label": "...", "cabinIds": ["..."] }` replaces the label and the cabin list (the UID cannot be changed: register a new card). `409` for a revoked card. Audit `STAFF_CARD_UPDATED`.
- `DELETE /api/staff-cards/{id}` revokes the card (`204`, repeating it is a no-op). A revoked card is refused at once because the backend decides on every tap. Its UID can be registered again. Audit `STAFF_CARD_REVOKED`.

Every accepted tap writes the audit action `STAFF_CARD_USED` (`entityType` `STAFF_CARD`) and the device event `STAFF_CARD_USED`; a refused tap writes the alert `STAFF_CARD_REJECTED` and the owner gets the notification `DEVICE_STAFF_CARD_REJECTED`.

## Remote unlock

`POST /api/key-boxes/{keyBoxId}/slots/{slotNumber}/unlock` with body `{ "reason": "..." }` (owner JWT; the reason is mandatory, 5 to 200 characters after trimming) queues an `UNLOCK` command with `source` `OWNER` and returns `202` with the command (`id`, `type`, `slotNumber`, `status` `PENDING`, `expiresAt`). The outcome (`ACKED`, `REJECTED`, `FAILED`, `EXPIRED`) is read from `GET /api/key-boxes/{keyBoxId}/commands`. The request writes the audit action `REMOTE_UNLOCK_REQUESTED` (slot, command id and reason, never a PIN) in the same transaction as the command.

| Status | Cause |
|---|---|
| 400 | missing, blank, too short or too long `reason` |
| 401 | no valid login |
| 404 | box or slot missing, or the box belongs to another owner |
| 409 | box offline or without a fresh heartbeat, box in `DEGRADED` mode, door of the slot `OPEN`, or an unlock of the same slot still `PENDING`/`SENT` |
| 429 | more than 5 requests in 5 minutes for the owner (`Retry-After` is set) |

A remote unlock never changes the reservation, the key state or any access code.

## Guest messaging

Messaging endpoints require an owner JWT except for the opaque guest reservation link:

| Method | Endpoint | Contract |
|---|---|---|
| GET | `/api/message-templates` | Lists the owner's custom templates and defaults for D2–D6, D2A and the three D7 types (`D7_CANCELLATION`, `D7_RESERVATION_CHANGED`, `D7_PAYMENT_REMINDER`). |
| POST | `/api/message-templates/preview` | Body `{type, subjectTemplate, bodyTemplate}` (same validation as save, 400 when invalid). Renders the posted text with fixed sample values and returns `{subject, bodyHtml}`. Stateless: it reads and stores nothing, creates no guest link and sends no email; real guest data and PINs never appear (PINs are placeholders). Requires an owner JWT (401 otherwise). |
| POST | `/api/message-templates` | Creates a custom template for one message type. |
| PUT | `/api/message-templates/{id}` | Updates an owned template; its message type is immutable. |
| PATCH | `/api/message-templates/{id}/enabled` | Enables or disables an owned template. |
| GET | `/api/messages?limit=50&beforeAt=...&beforeId=...` | Lists delivery metadata only; supports keyset pagination. |
| GET | `/api/messages/{id}` | Reads one message's metadata if it belongs to the owner. |
| POST | `/api/messages/{id}/cancel` | Cancels an owned message while it is scheduled, pending or retrying. |
| GET | `/api/public/reservations/{token}` | Returns limited reservation details for a valid, unexpired opaque token. |

Template bodies accept only documented variables and a limited set of HTML tags; values are escaped before substitution. The message history API does not return message bodies, reservation tokens or access PINs. The public reservation response is read-only and does not return access codes. It sets `Cache-Control: no-store` and `Referrer-Policy: no-referrer`.

The message statuses are `SCHEDULED`, `PENDING`, `PROCESSING`, `RETRYING`, `SENT`, `FAILED` and `CANCELLED`. `SENT` means the SMTP server accepted the send request; it does not prove delivery to the recipient's inbox. See [messaging operations](messaging.md) for schedule settings, retry/lease behavior, encryption and SMTP configuration.

## iCal import, export and linking

All `/api/ical/**` routes except the public export require an owner JWT. Another owner's feed, event, cabin or reservation returns 404.

| Method | Endpoint | Contract |
|---|---|---|
| GET | `/api/ical/import-feeds?cabinId=...` | Lists import feeds with sync status. The feed URL is stored encrypted and is never returned. |
| POST | `/api/ical/import-feeds/cabins/{cabinId}` | Adds an HTTPS feed (`{"url": "..."}`). Private or loopback addresses are refused when the feed is downloaded. |
| POST | `/api/ical/import-feeds/{feedId}/sync` | Syncs the feed now (otherwise every 3 hours). A failed download keeps the last good import. |
| DELETE | `/api/ical/import-feeds/{feedId}` | Deletes the feed and its events. Linked reservations stay; only their link is lost. |
| GET | `/api/ical/events?from=...&to=...&cabinId=...&includeRemoved=false` | Imported events with `state` (`IMPORTED`, `CONFLICT`, `LINKED`, `DATES_CHANGED`, `REMOVED`), `conflicted`, `linkedReservationId`, `linkedGuestName` and `removedAt`. Removed events are listed only with `includeRemoved=true`. |
| GET | `/api/ical/events/{eventId}/candidates` | Suggested reservations to link: same cabin, active status, overlapping dates, not linked to another event. `exactMatch` is true when the local check-in and check-out dates equal the event dates; exact matches come first. |
| POST | `/api/ical/events/{eventId}/link` | Links the event to a reservation (`{"reservationId": "..."}`) and stores the event dates at link time. Linking the same reservation again confirms changed dates. Audited as `ICAL_EVENT_LINKED`. |
| DELETE | `/api/ical/events/{eventId}/link` | Unlinks the event (204); an event already removed from the feed is deleted. Audited as `ICAL_EVENT_UNLINKED`. |
| POST | `/api/ical/events/{eventId}/reservation` | Creates a confirmed `AIRBNB_ICAL` reservation that claims the event (same body as `/api/reservations/manual`). The claimed event does not count as an overlap; every other reservation, block, hold or event still does. Returns 201 and the reservation; the event becomes `LINKED`. |
| GET/POST/DELETE | `/api/ical/export-feeds/cabins/{cabinId}` | Export status, create or rotate the export link (shown once), revoke it. |
| GET | `/api/public/ical/{token}.ics` | Public busy-period feed without guest data. Removed imported events are not exported. |

Linking rules:
- A link is never created automatically; the system only suggests candidates.
- The reservation and the event must be in the same cabin, the reservation must be active (`PENDING`, `CONFIRMED`, `CHECKED_IN`, `OVERDUE`) and the dates must overlap, otherwise 422. One event links to at most one reservation and the reverse, otherwise 409. A removed event cannot be linked (422).
- A linked event still blocks public availability. It no longer counts as a conflict with its own reservation and does not block edits of that reservation.
- Sync matches events by their external UID, so event ids, links and notifications survive repeated syncs without duplicates. When a linked event's dates change, the reservation is not modified and the state becomes `DATES_CHANGED`. When a linked event disappears from the feed, it is kept as `REMOVED` and no longer blocks dates. An unlinked event that disappears is deleted.
- Owner notifications (in-app and email outbox): `ICAL_CONFLICT` once per event, `ICAL_DATES_CHANGED` once per new date pair, `ICAL_REMOVED` once per event. The stored `conflicted` flag is refreshed on every sync and on link or unlink.

Other owner notifications (in-app and email outbox, each created once): `GUEST_CANCELLATION` when the guest cancels through the guest page (not when the owner cancels or rejects), `GUEST_MESSAGE_FAILED` once per guest message that ends `FAILED` (the body names the error category and never the message content, recipient or PINs; a D5 reminder that fails only because D4 was not delivered does not notify), and `ACCESS_CODES_MISSING` once per confirmed reservation whose arrival codes were not delivered within `smartkey.owner-notifications.missing-codes-lead` (default 6h) before check-in, checked every 5 minutes and only after `missing-codes-grace` (default 30m) past the due time of the code message.

## Owner portal operations

The owner portal API is scoped by the authenticated owner. Staff accounts use separate `/api/staff/**` routes and can only read reservations or update cleaning tasks for cabins with an active grant.

| GET | `/api/owner/dashboard?from=...&to=...` | Owner-only counts, upcoming reservations, cabin states (`FREE`, `OCCUPIED`, `TO_CLEAN`, `OFFLINE`, `ALERT`) up to ten device alerts from the last 24 hours, and payments: `counts.payments_overdue` (open deposits/balances past their due date), `counts.payments_due` (open ones due within the next 7 days; this key used to count unpaid stays in progress) and `paymentsDue` (up to ten items `{reservationId, cabinName, guestName, kind: DEPOSIT or BALANCE, dueAt, overdue}`, oldest first). Cancelled and rejected reservations are excluded. |
| GET/POST/DELETE | `/api/calendar/holds?from=...&to=...&cabinId=...` | Owner-scoped temporary holds. New holds expire after 24 hours by default (or an earlier requested expiry), prevent overlapping reservations and blocks, and are ignored after expiry. |

| Method | Endpoint | Purpose |
|---|---|---|
| GET/POST/DELETE | `/api/expenses?from=YYYY-MM-DD&to=YYYY-MM-DD&cabinId=...` | Owner-scoped expense list, create, and delete. Each entry has a category, amount, ISO currency, date, and optional description. |
| GET | `/api/reports/summary?from=...&to=...` | Booking and collection summaries, reservation statuses and sources, monthly totals, per-cabin occupancy, occupied nights, average nightly rate, average stay, expenses, and net collected income. Costs include recorded expenses and maintenance ticket costs. |
| GET | `/api/reports/summary.csv?from=...&to=...` | CSV report by cabin and currency. |
| GET | `/api/reports/summary.pdf?from=...&to=...` | PDF version of the same report (`application/pdf`, `Cache-Control: no-store`, attachment `smartkey-report.pdf`). Romanian labels, A4 landscape, same rows and 11 columns as the CSV; the period is shown in Europe/Bucharest time. Owner scoped, no PINs or guest data. Each download is audited as `REPORT_PDF_DOWNLOADED` (`entity_type` `REPORT`, `entity_id` = owner id, period in `detail`). |

Staff roles do not grant access to owner routes, pricing, payments, expenses, reports, audit records, device administration, or other cabins. A staff account with no remaining active grants remains unable to read or change cabin data.
| GET | `/api/cleaning/tasks?from=...&to=...&cabinId=...` | Owner's cleaning tasks. A task is inserted after a confirmed checkout event; its `scheduledAt` is the real checkout time (the box event that completes "key back and door closed"), not the planned check-out. The migration also backfills existing checked-out reservations. |
| PATCH | `/api/cleaning/tasks/{id}` | Update an owned task's status and internal note. |
| POST | `/api/cleaning/tasks/{id}/share-link` | Rotate and return a 30-day cleaner link. The bearer token is stored as SHA-256; the raw token is shown only on creation. SmartKey does not email it. |
| GET/POST | `/api/public/cleaning-tasks/{token}` | Read the minimum task data and update its cleaning status through the private link. Responses are `no-store` and `no-referrer`; guest details are not included. Marking `CLEAN` is refused with 409 while a required checklist is incomplete. |
| GET/POST/PATCH | `/api/maintenance/tickets` | Owner-scoped maintenance ticket list, create, and status/cost update. A ticket carries an optional `contactId` (own active trade contact; `PATCH` replaces it, `null` clears it). |
| GET | `/api/maintenance/tickets/{id}/history` | Ticket change history. |
| GET | `/api/owner/audit?from=...&to=...&limit=100` | Owner-only audit events, capped at 200. PINs, passwords, and message bodies are never included. It also records `CALENDAR_BLOCK_CREATED/DELETED`, `KEY_BOX_REGISTERED`, `KEY_BOX_SLOT_ASSIGNED`, `MQTT_CREDENTIALS_ISSUED` (also when the credentials are issued at registration), `ICAL_IMPORT_FEED_ADDED/DELETED`, `ICAL_EXPORT_TOKEN_ROTATED/REVOKED` and `MESSAGE_TEMPLATE_CREATED/UPDATED/ENABLED/DISABLED`. Their `detail` holds only ids, slot numbers, dates and the message type: never the block reason, device id, feed URL, export token or template subject/body. Also recorded: `PRICING_UPDATED` (entity `CABIN`, detail lists only the changed fields as `field old -> new`, `none` when there was no old value, `no changes` for an identical save), `SEASON_CREATED` and `SEASON_DELETED` (entity `SEASON`, detail `cabin=<id> name=<name> <start>..<end> night=<price> weekend=<price or none> minNights=<n or none>`; a delete logs the removed values), `PROPERTY_PROFILE_UPDATED` (entity `PROPERTY`; short fields as `old -> new`; description, location, terms, cancellation policy, public email and phone, and payment instructions only name the field; payment toggles as `payment.<METHOD> enabled false -> true`), `CABIN_CREATED`, `CABIN_UPDATED` (name, capacity and featured as `old -> new`; description, house rules and facilities only name the field) and `CABIN_DEACTIVATED` (entity `CABIN`), and `CABIN_PHOTO_ADDED/DELETED` (entity `CABIN_PHOTO`) and `CABIN_PHOTOS_REORDERED` (entity `CABIN`) with only the cabin id and the photo count (no file names or storage keys). |
| GET | `/api/owner/notifications?limit=100` | Owner-only persisted notifications, unread count, and email delivery status. Limit is capped at 200. In-app only categories (stored with `emailStatus` `SKIPPED`, never emailed): `RESERVATION_CHECKED_IN` (the guest took the key), `RESERVATION_CHECKED_OUT` (key back and door closed), one per reservation, and `DEVICE_POWER_RESTORED`, one per box event. Staff accounts receive no notifications. |
| PATCH | `/api/owner/notifications/{id}/read` | Marks one owned notification as read; returns 404 when it belongs to another owner or does not exist. |
| GET | `/api/owner/team` | Active staff grants and pending invitations. |
| POST | `/api/owner/team/invitations` | Create a seven-day invitation for one cabin and `CLEANING` or `RESERVATIONS` permission. Returns a one-time invite link; no email is sent. |
| DELETE | `/api/owner/team/invitations/{invitationId}` | Revoke an unaccepted invitation immediately. Expired invitations cannot be accepted or listed. |
| GET/POST | `/api/public/staff-invitations/{token}` | Read invite scope and accept it with a new password. The invitation is hashed, single-use, and creates a `STAFF` account. |
| DELETE | `/api/owner/team/grants/{grantId}` | Revoke one staff permission grant. |
| GET | `/api/staff/cleaning/tasks`, `/api/staff/reservations` | Staff-scoped views; each row is limited to cabins assigned for the matching permission. |
| PATCH | `/api/staff/cleaning/tasks/{id}` | Update an assigned cleaning task. |
| GET/PUT | `/api/cabins/{cabinId}/checklist` | Owner-only cleaning checklist template of a cabin: `{items: [text], required}` (up to 50 items of 160 characters). A new cleaning task gets a **copy** of the items when it is created; later edits do not change existing tasks. With `required: true`, a task cannot become `CLEAN` (owner, staff or cleaner link) until every item is ticked (409); a task without items is never blocked. Audit `CHECKLIST_TEMPLATE_UPDATED`. |
| GET/PATCH | `/api/cleaning/tasks/{taskId}/checklist[/{itemId}]` | Owner view of the task checklist and ticking (`{done}`). Another owner's task returns 404. |
| GET/POST/DELETE | `/api/cleaning/tasks/{taskId}/photos[/{photoId}]` | Owner photos of a cleaning task. Upload is multipart (`file`, JPEG or PNG, 5 MB, same content checks as cabin photos, at most 10 per task); the list returns `{id, url, contentType, size}` and never the storage key; reading a photo needs the bearer token and is `no-store`; only the owner deletes (audit `CLEANING_PHOTO_ADDED`/`CLEANING_PHOTO_DELETED`). Invalid image 422, another owner's task 404. |
| GET/PATCH, GET/POST | `/api/staff/cleaning/tasks/{taskId}/checklist[/{itemId}]`, `/api/staff/cleaning/tasks/{taskId}/photos[/{photoId}]` | Staff versions: only for tasks of cabins with an active `CLEANING` grant (404 otherwise); staff cannot delete photos. The public cleaner link stays status-only: no checklist ticking, photos or incidents. |
| GET/POST/PATCH | `/api/incidents`, `/api/incidents/{id}` | Owner incident log (the manual security deposit is a separate resource, see `/api/security-deposits`). `POST {cabinId, cleaningTaskId?, title, description?}`; `PATCH {status: OPEN\|IN_PROGRESS\|RESOLVED, contactId?}` replaces status and the assigned contact (`null` clears it); `GET ?cabinId=&status=`. `resolvedAt` is set on `RESOLVED`. Unknown status 422, another owner's incident or cabin 404, another owner's or an inactive contact 404/422. Audit `INCIDENT_CREATED`/`INCIDENT_UPDATED` (no description text). |
| GET | `/api/incidents/{id}/history` | Incident events (`CREATED`, `UPDATED`). |
| GET/POST | `/api/staff/incidents` | Staff report an incident for a cabin with an active `CLEANING` grant (404 otherwise) and list the incidents they reported there; the staff view has no contact and no status change. A staff report creates the owner notification `INCIDENT_REPORTED` (email through the outbox). |
| GET/POST/PUT/DELETE | `/api/trade-contacts[/{id}]` | Owner directory of tradespeople: `{name, trade, phone?, email?, notes?}`. `DELETE` only deactivates (`active=false`) so history stays readable; an inactive contact cannot be assigned. Staff get 403. Audit `TRADE_CONTACT_CREATED/UPDATED/DEACTIVATED` (no phone or email). |
| GET/POST/PATCH/DELETE | `/api/security-deposits[/{id}]` | Manual security (damage) deposit, one per reservation and **separate from the booking deposit**: it is not a payment, does not change `paymentStatus` and does not appear in reports. `POST {reservationId, incidentId?, amount > 0, currency, ownerNote?}` creates it as `PENDING` (409 if the reservation already has one, 422 for a `PENDING`, `CANCELLED` or `REJECTED` reservation, 404 for another owner's reservation or an incident of another owner or cabin). `PATCH {amount, currency, incidentId?, ownerNote?}` and `DELETE` only while `PENDING` (otherwise 422). `GET ?reservationId=&status=`. Statuses: `PENDING`, `COLLECTED`, `RETURNED`, `PARTIALLY_WITHHELD`, `WITHHELD`; the response also has `withheldAmount`, `collectedAt`, `settledAt`, cabin name, stay dates and the guest name (anonymized with the reservation). Staff get 403, another owner's deposit 404. Audit `SECURITY_DEPOSIT_CREATED/UPDATED/COLLECTED/SETTLED/DELETED` (amounts and statuses only, never the note). Anonymizing the reservation clears `ownerNote`. |
| POST | `/api/security-deposits/{id}/collect` | `PENDING` to `COLLECTED` (422 from any other status). |
| POST | `/api/security-deposits/{id}/settle` | `{outcome: RETURNED\|PARTIALLY_WITHHELD\|WITHHELD, withheldAmount?, ownerNote?}`, only from `COLLECTED`. `PARTIALLY_WITHHELD` needs `0 < withheldAmount < amount` (422); `WITHHELD` withholds the full amount, `RETURNED` nothing. |
| GET/POST/PUT | `/api/recurring-tasks[/{id}]` | Owner recurring tasks per cabin: `{cabinId, title, category, description?, contactId?, currency, intervalDays 1-366, nextDueDate}`. `GET ?cabinId=`. Own cabin and own active contact only (404 otherwise); another owner's task 404. Audit `RECURRING_TASK_CREATED/UPDATED` (no description text). |
| PATCH | `/api/recurring-tasks/{id}/active` | `{active: true\|false}`. A task is never deleted, only deactivated. Audit `RECURRING_TASK_ACTIVATED/DEACTIVATED`. |

## House guide, online check-in and FAQ

Owner endpoints (owner only, another owner's id is a `404`, every change is audited without copying the text):

| Method | Endpoint | Purpose |
|---|---|---|
| GET/POST | `/api/house-guide` | List or create sections of the digital house guide. Body `{ "cabinId": null or uuid, "title" (max 120), "body" (max 4000), "sortOrder" 0..1000 }`; a null `cabinId` means the whole property, a cabin of another owner is a `404`. |
| PUT/DELETE | `/api/house-guide/{id}` | Edit or delete a section. Audit actions `HOUSE_GUIDE_SECTION_CREATED`, `_UPDATED` (field names only), `_DELETED`. |
| GET/POST | `/api/faq` | List or create FAQ items. Body `{ "question" (max 200), "answer" (max 2000), "sortOrder" }`. |
| PUT/DELETE | `/api/faq/{id}` | Edit or delete an item. Audit actions `FAQ_ITEM_CREATED`, `_UPDATED`, `_DELETED`. Every change also moves `properties.updated_at`. |
| GET | `/api/reservations/{id}/check-in` | The online check-in of the guest: `200` with `{estimatedArrivalTime, vehiclePlate, completedAt}`, `204` when the guest did not complete it, `404` for a reservation of another owner. |

Public endpoints:

| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/api/public/properties` | Visible properties for the sitemap: only `slug` and `updatedAt`. |
| GET | `/api/public/properties/{slug}` | Now also returns `faq: [{question, answer}]` in the owner order. |
| GET | `/api/public/reservations/{token}` | Now also returns `houseRules`, `houseGuide: [{title, body}]` (sections of the property and of the reserved cabin, only for `CONFIRMED`, `CHECKED_IN` and `OVERDUE`, empty otherwise), `checkInAllowed` and `onlineCheckIn` (null until completed). The guide is never part of a public property or cabin response and the page never contains PINs. |
| POST | `/api/public/reservations/{token}/check-in` | Online check-in. Body `{ "estimatedArrivalTime": "HH:mm", "vehiclePlate": optional, max 16 of letters, digits, space and dash, "rulesAccepted": true }`. `200` with the saved data, a second call updates the same row. `400` for invalid input or `rulesAccepted` false, `422` unless the reservation is `CONFIRMED` and not past check-out, `404` for an invalid or revoked link. `no-store`, `no-referrer`, rate limited per IP with the stay-time request limit (`SMARTKEY_RATE_LIMIT_GUEST_LINK_STAY_REQUEST_IP`). |

Anonymization also deletes the `reservation_checkins` row of the reservation.

## Guest data anonymization

`POST /api/reservations/{id}/anonymize` (owner only, no body) removes the guest data of a finished reservation (`CHECKED_OUT`, `CANCELLED` or `REJECTED`) at once, without waiting for the retention period. It returns `200` with the reservation (`guestName` `Anonimizat`, `guestEmail` `anonymized@invalid`, `anonymized` `true`), `404` for an unknown or foreign reservation, `422` for an active reservation (`PENDING`, `CONFIRMED`, `CHECKED_IN`, `OVERDUE`). A second call changes nothing and writes no second audit entry.

Scrubbed: guest name and email, guest notes, owner note, stay-time request notes, guest message recipients and unsent payloads, the guest link, the guest name in owner notification texts. Kept: dates, cabin, status, prices, payments, refunds, penalty, decision reason, consent proof, audit log. Audit action `RESERVATION_ANONYMIZED`, detail `trigger=OWNER` or `trigger=RETENTION`.

A daily job (03:30 server time, only when `smartkey.scheduling.enabled`) does the same for finished reservations whose `check_out_at` is older than `smartkey.privacy.guest-retention-days` (default 365, a placeholder until the legal review).

## Public property and booking APIs

Public reads are available without authentication. Public writes require explicit terms and cancellation-policy acceptance and use the property's configured offline payment methods.

| Method | Endpoint | Purpose |
|---|---|---|
| GET | `/api/public/properties/{slug}` | Public property content, policies, enabled offline payment choices, and featured cabins. |
| GET | `/api/public/properties/{slug}/cabins` | Active cabins for a visible property. Each cabin (here, in the single-cabin route and in the search answer) carries the additive fields `startingPricePerNight` and `startingPriceCurrency`: the lowest nightly price the cabin can have now, taken from the base price, the weekend price and every season whose end date is not in the past, in the currency of the pricing. Discounts, fees and extras are not applied. Both are `null` while the cabin has no pricing; the guest site then shows no price. |
| GET | `/api/public/properties/{slug}/cabins/{cabinId}` | One public cabin with ordered image metadata and the starting price fields above. |
| GET | `/api/public/properties/{slug}/cabins/{cabinId}/availability?from=YYYY-MM-DD&to=YYYY-MM-DD` | Blocking reservation periods in property timezone. |
| GET | `/api/public/properties/{slug}/search?checkIn=YYYY-MM-DD&checkOut=YYYY-MM-DD&guests=2` | Active, available cabins with sufficient capacity. |
| GET | `/api/public/cabins/{cabinId}/quote?checkIn=...&checkOut=...&guests=2&extras=id,id&coupon=CODE` | Existing backend pricing breakdown, with ISO-8601 instants. `extras` (comma separated ids of active extras of this cabin or property) and `coupon` are optional; the answer adds `couponDiscount`, `couponCode`, `extras` (`id`, `name`, `mode`, `unitPrice`, `units`, `lineTotal`) and `extrasTotal`. An extra that is unknown, switched off or of another cabin or property returns `422` `a selected extra is not available`. Every coupon that cannot be used (unknown, other property or cabin, expired, not started yet, switched off, used up) returns the same `422` `the coupon is not valid`. A quote with a coupon is rate limited per IP like a booking. The coupon works on the accommodation left after the best automatic discount and never makes it negative; extras are added after and are not discounted. Besides `longStayDiscount` it returns `lastMinuteDiscount` and `gapDiscount`; at most one of the three is non-zero, the best one. A stay that fills a short gap between two bookings or blocks ignores the minimum nights. |
| POST | `/api/public/properties/{slug}/reservations` | Property-scoped public booking request. The `201` body is the reservation plus `guestReservationUrl`, the opaque guest link (`null` if it cannot be issued). The response is `no-store`. A replay with the same `Idempotency-Key` returns the same link and creates no second token or email. The link stays valid until the retention period after check-out and opens the guest page for a `PENDING` request (no PINs). |
| POST | `/api/reservations` | Compatibility route for public booking; body must include `propertySlug`. Same response and idempotency as the property-scoped route. |
| GET | `/api/public/cabins/{cabinId}/extras` | Active extras a guest can add to this public cabin: `id`, `name`, `description`, `price`, `mode` (`PER_STAY` or `PER_NIGHT`), `currency`. |
| GET | `/api/public/cabin-images/{photoId}` | Public image for an active cabin under a visible property. |
| GET | `/api/public/reservations/{token}` | Guest-safe details for a valid opaque link. It also returns the amounts of the stay: `totalPrice`, `amountPaid` (payments minus refunds, never below 0), `amountDue` (`totalPrice - amountPaid`, never below 0) and `priceCurrency` (3 letters). All four are `null` while the reservation has no price. They are the same net amounts the owner sees and the payment reminders use; they never contain a PIN or the owner's payment notes. |
| POST | `/api/public/reservations/{token}/cancel` | Cancellation only if accepted policy permits it and the reservation is still eligible. |
| POST | `/api/public/reservations/{token}/stay-time-requests` | Early check-in or late check-out request. Body `{ "kind": "EARLY_CHECK_IN" \| "LATE_CHECK_OUT", "time": "HH:mm", "note": "optional, max 500" }`; `time` is a local time of the property on the day of the standard check-in or check-out. `201` with `{kind, status, requestedAt, decisionReason}`; `422` when the time is on the wrong side of the standard time, farther than `SMARTKEY_RESERVATION_STAY_TIME_MAX_SHIFT` (default `PT6H`) or the reservation cannot ask (not confirmed, already arrived or past check-out); `409` when a request of the same kind is already pending; `404` for an invalid link. Rate limited per IP (`SMARTKEY_RATE_LIMIT_GUEST_LINK_STAY_REQUEST_IP`, default 10). The guest `GET` adds `earlyCheckInRequestAllowed`, `lateCheckOutRequestAllowed` and `stayTimeRequests`; it never contains PINs. |
| PUT | `/api/cabins/{cabinId}` | Owner cabin update. The optional boolean `instantBooking` (default off; omitted keeps the current value) is audited in `CABIN_UPDATED` as `instantBooking false -> true`. `GET` cabin responses and the public cabin view include `instantBooking`. Another owner gets `404`. |
| GET/POST | `/api/extras` | Owner extras of the property. Body `{ name, description, price >= 0, mode, cabinId (optional, empty = all cabins), active (default true) }`. Audited as `EXTRA_CREATED` with the new values. A cabin of another owner returns `404`. |
| PUT | `/api/extras/{id}` | Edit or switch off an extra (`active: false`). Audited as `EXTRA_UPDATED` with `old -> new` values and no description text. Another owner gets `404`. A booking keeps the price it was made with. |
| GET/POST | `/api/coupons` | Owner coupons of the property. Body `{ code, type, value, validFrom, validTo, maxUses, cabinId, active }`: the code has 3 to 40 letters, digits, underscore or dash, is stored in capital letters and is unique per property; the type is `PERCENT` (up to 100) or `FIXED`; the value is above 0; the dates, `maxUses` and `cabinId` are optional. `409` for a code that exists, `422` for an end before the start. The answer has `usedCount`. Audited as `COUPON_CREATED`. |
| PUT | `/api/coupons/{id}` | Edit or switch off a coupon. `422` when `maxUses` is lower than `usedCount`. Audited as `COUPON_UPDATED` with `old -> new` values. Another owner gets `404`. |
| GET | `/api/reservations/{id}/extras` | The extras of a reservation as they were booked (`name`, `mode`, `unitPrice`, `units`, `lineTotal`). Another owner gets `404`. |
| PUT | `/api/cabins/{cabinId}/pricing` | Owner pricing, with the optional `lastMinuteDays` (0–365, null = off), `lastMinuteDiscountPercent`, `gapMaxNights` (1–30, null = off) and `gapDiscountPercent` (0–100); missing percents mean 0. Audited with old and new values in `PRICING_UPDATED`. |
| GET/PUT | `/api/properties/me/public-profile` | Authenticated owner's public property content, payment methods and cancellation settings. |
| POST/GET | `/api/cabins/{cabinId}/images` | Upload or list owner-managed JPEG/PNG images (5 MiB maximum, 8,000 pixels per dimension, 20 million pixels total, maximum 100 images per cabin). |
| PUT | `/api/cabins/{cabinId}/images/order` | Update the complete ordered photo ID list. |
| DELETE | `/api/cabins/{cabinId}/images/{photoId}` | Delete an image owned by the current property. |

`POST /api/reservations` accepts the same `PublicReservationRequest` as the property-scoped endpoint: `propertySlug`, `cabinId`, guest name/email/count, check-in/out instants, optional estimated arrival/notes, `paymentMethod`, current `termsVersion`, current `cancellationPolicyVersion`, and the three acceptance booleans (`termsAccepted`, `cancellationPolicyAccepted`, `privacyAccepted`) set to true. A missing or false `privacyAccepted` returns `400`; the consent time and the privacy notice version (`smartkey.privacy.notice-version`) are stored on the reservation. The route slug and body slug must match when both are supplied. The request is rate-limited and supports `Idempotency-Key`; the optional `extraIds` (at most 20) and `couponCode` are checked again inside the booking transaction, the price is calculated by the server, the extras are copied to the reservation and the coupon use is counted by one atomic update (a refused extra or coupon returns `422` and nothing is stored; the same extras in another order are the same request for `Idempotency-Key`); the reservation response adds `couponCode` and `couponDiscount`; the created reservation is `PENDING`, or `CONFIRMED` when the cabin has `instantBooking` enabled (the owner is notified with `RESERVATION_INSTANT_CONFIRMED`, the guest gets the confirmation email, and no PIN is issued: that stays the owner action). Prices are calculated by the existing backend engine and overlap protection remains transactional.

Public availability/search use PostgreSQL reservation statuses that block dates (`PENDING`, `CONFIRMED`, `CHECKED_IN`, `OVERDUE`); `CANCELLED`, `CHECKED_OUT` and `NO_SHOW` do not block. Date search uses the property timezone and configured check-in/check-out times. A search result is not a booking guarantee: the create endpoint locks the cabin and rechecks overlap.

## Public website

The Next.js site in `frontend/` shows live backend responses; no listing, price or availability is bundled in the frontend. Local setup is in [running-locally.md](running-locally.md); request examples are in [`../http/public-guest.http`](../http/public-guest.http).

| Route | Purpose |
|---|---|
| `/p/{propertySlug}` | Public property profile, featured cabins, policies and search. |
| `/p/{propertySlug}/cabins/{cabinId}` | Cabin detail, server availability calendar, backend quote and booking form. |
| `/p/{propertySlug}/search?checkIn=YYYY-MM-DD&checkOut=YYYY-MM-DD&guests=2` | Backend-filtered public cabin search. |
| `/reservations/{token}` | No-store guest reservation details and policy-allowed cancellation. |

- Reservation dates are converted from the property's local check-in and check-out times and timezone to instants before submission. The guest must accept the displayed current terms and cancellation policy; the API stores their version and text snapshots with the reservation. A new public request is `PENDING`, and the D2 confirmation is scheduled only when the owner confirms it.
- The guest reservation page receives only the opaque reservation token. It does not show owner or reservation ids, the guest email or access PINs, and it is marked `no-store`, `no-referrer` and `noindex`. The payment status is `NOT_RECORDED` until the owner records a payment, then `PARTIAL`, `DEPOSIT_PAID` or `PAID`; the page shows it in Romanian ("Neplătit", "Plătit parțial", "Avans plătit", "Achitat"). The deposit amount and the due dates are not shown on the guest page. No payment processor is part of the system.
- Browser API calls use the Next.js route handler `/api/[...path]`, which forwards them to `SMARTKEY_API_URL` (default `http://localhost:8080`; see [backend-modules.md](backend-modules.md#overview)).
- Cabin images are stored under `SMARTKEY_MEDIA_STORAGE_PATH` (default `./.smartkey-uploads`, ignored by git). The application checks dimensions before decoding, generates a UUID-based storage name and never uses the client filename as a path; metadata and ordering are stored in PostgreSQL. This local filesystem storage is meant for the prototype: production needs a persistent, backed-up volume at the configured path, and the image bytes are not part of the database backup.
- The browser end-to-end tests use an isolated local mock API. Backend and PostgreSQL integration tests cover the persisted booking behaviour, and automated mail delivery uses a test sender that never sends real SMTP mail.
