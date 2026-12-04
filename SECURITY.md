# Security

SmartKey is a prototype, not a hardened product. This page describes the security model in short and how to report a problem. The list of known weaknesses is in the [README](README.md#known-limitations).

## What is protected, and how

| Asset | Protection |
|---|---|
| Guest PINs | random 6-digit codes, shown once, stored only as an HMAC-SHA256 keyed with a secret from the environment (the pepper); the HMAC also covers the cabin and the box. Never written to logs, the audit log or notifications. |
| Offline (backup) codes | the box receives PBKDF2-HMAC-SHA256 verifiers with a random salt, not the codes; constant-time comparison; each code works once. |
| Staff RFID cards | only an HMAC of the card UID is stored. |
| Passwords and sessions | BCrypt hashes; JWT access tokens; refresh tokens stored as hashes, rotated on use with reuse detection; the browser gets the refresh token only in an `HttpOnly` cookie. |
| Owner data | owner data is scoped to the owner in every repository query; tests cover cross-owner access (another owner's resource answers `404`); staff see only the cabins granted to them. |
| Guest messages and iCal URLs | AES-GCM encryption with keys from the environment; message text is removed after the mail server accepts it. |
| Guest personal data | consent at booking; anonymization after a retention period (provisional value, legal review open). |
| Abuse | PostgreSQL-backed rate limits (login, registration, refresh, public booking, box scans); lockout after repeated wrong PINs on the backend and on the box. |
| Traceability | audit log of owner actions, without secrets. |
| Box channel (production setup) | TLS-only broker, no anonymous clients, one account per box, each box limited to its own topics; the backend refuses to start in production without TLS, credentials and a truststore. |
| Box commands | every command has an id and an expiry; duplicates and expired commands are ignored; the firmware is designed to stay locked in any uncertain state (see the known limitations). |
| Secrets in the repository | none: configuration comes from environment variables; `.env` files, keys and certificates are git-ignored. The backend refuses to start in production with missing or weak secrets and lists them by name only. |

## Not covered (prototype limits)

Flash on the box is not encrypted, the firmware does not use TLS yet, the development broker is anonymous, card UIDs can be cloned, there is no tamper sensor, and production deployment was only tried on a local throwaway stack. Details and the full list: [Known limitations](README.md#known-limitations).

## Reporting a problem

Please do not open a public issue with details of a vulnerability.

Report security problems privately through the Security tab of the GitHub repository ("Report a vulnerability"). Include: what you found, the steps to reproduce it, and which version or commit you used. Do not include real guest data, real PINs or real credentials in a report; use test data.

This is an educational prototype, so there is no bug bounty and no guaranteed response time.
