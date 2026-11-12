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
