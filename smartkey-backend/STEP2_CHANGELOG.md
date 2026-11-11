# Step 2 — Authentication & Owner Isolation

## Added
- Owner registration and login with BCrypt (strength 12).
- HS256 JWT access tokens (15-minute default TTL; issuer validation).
- Opaque 256-bit refresh tokens, SHA-256 stored hashes, 30-day default TTL.
- Refresh-token rotation and token-family revocation on reuse.
- Logout endpoint for refresh-token revocation.
- `User`, `Property`, and `RefreshToken` persistence models.
- Flyway V4 migration.
- Owner-scoped cabin and reservation queries.
- Separate public direct reservation and protected manual owner reservation endpoints.
- Integration tests for registration, login, token expiry, refresh rotation, logout, 401/403 and cross-owner isolation.

## Modified
- Cabin and reservation HTTP operations now use authenticated owner identity from JWT.
- Public reservation creation now correctly creates a DIRECT/PENDING request.
- Existing reservation overlap/locking implementation and database migrations V1–V3 are retained.

## Not implemented in this step
- Rate limiting, email verification, password reset, staff permission matrix, refresh-token HttpOnly cookie transport, immediate access-token revocation, and public cabin-read APIs.
