# SmartKey Backend API

## OpenAPI and Swagger UI

The running backend generates its OpenAPI schema at `GET /v3/api-docs`. Swagger UI is available at `/swagger-ui/index.html`. Both endpoints are unauthenticated so developers can inspect the contract; do not expose the development service directly to the public internet.

## Rate limits

Rate-limited endpoints return HTTP 429 with an RFC 9457 Problem Details response and a `Retry-After` header, in seconds. Limits and the fixed-window duration are configurable with `SMARTKEY_RATE_LIMIT_*` settings. The direct TCP peer is the client address unless it matches one of the CIDRs in `SMARTKEY_TRUSTED_PROXIES`; forwarded headers from any other peer are ignored.

## Idempotent reservation creation

`POST /api/reservations` and the owner route `POST /api/reservations/manual` accept an optional `Idempotency-Key` header containing 16–128 characters. A repeated key with the same request returns the previously created reservation. Reusing it with a different request returns 409. The key and request fingerprint are hashed in the database and expire after 24 hours.

The access-code issue endpoint deliberately does not replay the returned PINs. Replaying would show a one-time secret more than once; safe recovery for automated delivery requires a separate encrypted-delivery design.

## Owner device history and alerts

`GET /api/key-boxes/{keyBoxId}/events?limit=50` returns the latest events. To continue, pass both `beforeAt` and `beforeId` from the last item returned. `GET /api/key-boxes/{keyBoxId}/alerts` uses the same cursor and returns only alert event types. Both endpoints require the owning user's JWT. Scan history stores the result but never the scanned PIN.

## Guest messaging

Messaging endpoints require an owner JWT except for the opaque guest reservation link:

| Method | Endpoint | Contract |
|---|---|---|
| GET | `/api/message-templates` | Lists the owner's custom templates and defaults for D2–D6. |
| POST | `/api/message-templates` | Creates a custom template for one message type. |
| PUT | `/api/message-templates/{id}` | Updates an owned template; its message type is immutable. |
| PATCH | `/api/message-templates/{id}/enabled` | Enables or disables an owned template. |
| GET | `/api/messages?limit=50&beforeAt=...&beforeId=...` | Lists delivery metadata only; supports keyset pagination. |
| GET | `/api/messages/{id}` | Reads one message's metadata if it belongs to the owner. |
| POST | `/api/messages/{id}/cancel` | Cancels an owned message while it is scheduled, pending or retrying. |
| GET | `/api/public/reservations/{token}` | Returns limited reservation details for a valid, unexpired opaque token. |

Template bodies accept only documented variables and a limited set of HTML tags; values are escaped before substitution. The message history API does not return message bodies, reservation tokens or access PINs. The public reservation response is read-only and does not return access codes. It sets `Cache-Control: no-store` and `Referrer-Policy: no-referrer`.

The message statuses are `SCHEDULED`, `PENDING`, `PROCESSING`, `RETRYING`, `SENT`, `FAILED` and `CANCELLED`. `SENT` means the SMTP server accepted the send request; it does not prove delivery to the recipient's inbox. See [messaging operations](messaging.md) for schedule settings, retry/lease behavior, encryption and SMTP configuration.
