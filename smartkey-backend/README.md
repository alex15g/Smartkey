# SmartKey Backend — Pasul 1 + Pasul 2 (patch incremental)

## Public guest website — Stage 3 Batch 1

The public property site and booking flow are implemented in [`frontend/`](frontend/). Routes include `/p/{propertySlug}`, cabin details, backend search/availability and quote views, and the opaque `/reservations/{token}` guest page. Setup, API paths, image storage, environment variables, and validation commands are documented in [`docs/public-website.md`](docs/public-website.md).

Pasul 2 adaugă autentificare și autorizare pentru proprietar peste backend-ul existent:

- înregistrare proprietar cu BCrypt;
- access token JWT semnat HS256;
- refresh token aleator, stocat doar hash-uit SHA-256 și rotit la fiecare refresh;
- detectarea reutilizării unui refresh token rotit și revocarea familiei;
- rol OWNER pentru conturile create prin endpoint-ul public de înregistrare;
- proprietate inițială creată automat la înregistrare;
- asocierea cabanelor noi cu proprietatea proprietarului;
- izolarea citirii/modificării cabanelor și rezervărilor între proprietari.

Acesta este un patch: **nu recrea proiectul Maven**. Extrage fișierele din arhivă peste rădăcina proiectului existent, acceptând înlocuirea fișierelor marcate MODIFY în `PATCH_README.md`.

## Cerințe

- Java 21
- Maven 3.9+
- Docker Desktop / Docker Engine pentru PostgreSQL și Testcontainers
- VS Code REST Client (opțional, pentru `http/requests.http`)

## Configurare secret JWT

Aplicația nu pornește fără secret JWT configurat. Generează un secret nou (minimum 32 bytes) și setează-l în terminal înainte de `mvn spring-boot:run`.

Git Bash / WSL:

```bash
export SMARTKEY_JWT_SECRET="$(openssl rand -base64 32)"
```

PowerShell (fără să fie necesar OpenSSL):

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$env:SMARTKEY_JWT_SECRET = [Convert]::ToBase64String($bytes)
$rng.Dispose()
```

Nu pune secretul în Git și nu folosi secretul de test din `src/test/resources/application.yml` în afara testelor.

Opțional:

- `SMARTKEY_ACCESS_TOKEN_TTL` — implicit `PT15M`;
- `SMARTKEY_REFRESH_TOKEN_TTL` — implicit `P30D`;
- `SMARTKEY_DB_URL`, `SMARTKEY_DB_USER`, `SMARTKEY_DB_PASSWORD` — configurarea bazei de date.

## Pornire locală

Din rădăcina proiectului:

```bash
docker compose up -d
mvn clean test
mvn spring-boot:run
```

Flyway va rula migrarea nouă `V4__add_authentication_and_property_ownership.sql`. V1–V3 nu sunt modificate.

## Endpoint-uri relevante

| Metodă | Endpoint | Acces |
|---|---|---|
| POST | `/api/auth/register` | Public |
| POST | `/api/auth/login` | Public |
| POST | `/api/auth/refresh` | Public, necesită refresh token |
| POST | `/api/auth/logout` | Public, revocă refresh tokenul primit |
| POST | `/api/cabins` | OWNER |
| GET | `/api/cabins` | OWNER — doar cabanele proprietarului |
| GET | `/api/cabins/{id}` | OWNER — doar resurse proprii |
| POST | `/api/cabins/{id}/deactivate` | OWNER — doar resurse proprii |
| POST | `/api/reservations` | Public — cerere directă, status PENDING |
| POST | `/api/reservations/manual` | OWNER — rezervare manuală, status CONFIRMED |
| GET | `/api/reservations` | OWNER — doar rezervările cabanelor proprii |
| GET | `/api/reservations/{id}` | OWNER — doar rezervări proprii |
| POST | `/api/reservations/{id}/cancel` | OWNER — doar rezervări proprii |

Pentru înregistrare, JSON-ul conține `email`, `password` (minimum 12 caractere) și `propertyName`. Înregistrarea returnează access și refresh token.

Access tokenul se trimite în header:

```http
Authorization: Bearer <accessToken>
```

La fiecare refresh, refresh tokenul vechi devine invalid. Clientul trebuie să înlocuiască ambele tokenuri cu valorile returnate. Dacă un token vechi rotit este reutilizat, toate tokenurile din familia respectivă sunt revocate.

Logout revocă refresh tokenul. Un access token deja emis rămâne valabil cel mult până la expirarea sa (implicit 15 minute); nu există încă blacklist pentru access tokenuri.

## Date existente înainte de Pasul 2

Migrarea V4 adaugă `cabins.property_id` nullable ca să nu șteargă sau să blocheze cabanele create în Pasul 1. Cabanele vechi rămân neasociate și nu apar în listele proprietarilor până când le atribui manual unei proprietăți.

După ce înregistrezi proprietarul care trebuie să preia cabanele vechi, poți adapta scriptul `docs/assign-legacy-cabins.sql.example`. Înlocuiește emailul exemplu și rulează comenzile interactiv în aceeași sesiune SQL: `BEGIN`, `UPDATE`, verifică rezultatul `SELECT`, apoi execută manual `COMMIT` sau `ROLLBACK`. Nu închide sesiunea cu tranzacția deschisă. Scriptul atribuie toate cabanele neasociate acelui proprietar.

## Teste incluse

- înregistrare și hash BCrypt;
- email duplicat;
- login cu parolă greșită;
- endpoint protejat fără token;
- expirarea JWT;
- refresh rotation;
- reutilizarea tokenului vechi și revocarea familiei;
- logout;
- proprietarul A nu poate citi/dezactiva cabana proprietarului B;
- proprietarul A nu poate citi/anula sau crea rezervări manuale pentru cabana proprietarului B;
- testele inițiale pentru rezervări și concurență sunt păstrate.

Testele de integrare folosesc Testcontainers (PostgreSQL 16). Dacă ai Docker Desktop/WSL configurat, `mvn clean test` trebuie rulat cu Docker pornit.

## Limitări asumate în Pasul 2

- Înregistrarea publică poate crea doar rolul OWNER; clientul nu poate alege rolul.
- Există o proprietate inițială per proprietar. Gestionarea mai multor proprietăți va fi extinsă separat.
- Rolurile STAFF și ADMIN sunt definite pentru evoluție, dar interfața de administrare a echipei și permisiunile granulare nu sunt încă implementate.
- Email verification, resetarea parolei, refresh token cookie HttpOnly și invalidarea imediată a access tokenului la logout sunt etape ulterioare.
- Pentru frontend web, refresh tokenul ar trebui mutat într-un cookie `HttpOnly`, `Secure`, `SameSite`; implementarea actuală returnează tokenurile în JSON pentru API și testare.

## Backend security and reliability

The backend now uses PostgreSQL-backed fixed-window rate limits for login, registration, refresh, public booking and access scans. Requests over a configured limit return HTTP 429 with an RFC 9457 Problem Details body and `Retry-After`. Login limits are applied by source IP and normalized account identifier. Public booking is limited by source IP and cabin. The existing failed-access lockout remains in place.

The caller address is taken from the TCP peer by default. Configure `SMARTKEY_TRUSTED_PROXIES` as a comma-separated list of proxy CIDRs before enabling proxy forwarding. `X-Forwarded-For` is ignored unless the direct peer is in that list; only the rightmost untrusted hop is used. Do not set this variable to broad networks that can also reach the application directly.

Public and owner reservation creation accepts an optional `Idempotency-Key` header. A repeated key and identical request returns the same reservation resource; a changed request returns 409. Keys and request fingerprints are stored as hashes, scoped to the normalized guest email for public requests or owner identity for manual requests, and retained for 24 hours. PIN issuance intentionally does not replay a successful response because that would display one-time PINs more than once; durable, recoverable PIN delivery needs a separate security decision.

Device commands use `device_commands` as the transactional outbox. Command rows commit with the business transaction; dispatch runs after commit and as a scheduled recovery path. PostgreSQL `FOR UPDATE SKIP LOCKED` claims command, overdue-reservation, and offline-device work across instances. ACK updates lock the command row, ignore duplicates, and cannot revive an expired command. See [the MQTT protocol](docs/mqtt-protocol.md) for the retry and TTL contract.

Owner device history is available at `/api/key-boxes/{id}/events` with a keyset cursor (`beforeAt` and `beforeId`); `/alerts` returns alert event types. Accepted scans are recorded without the submitted PIN. OpenAPI JSON is served at `/v3/api-docs` and Swagger UI at `/swagger-ui/index.html`.

GitHub Actions runs `docker compose config --quiet` and `mvn --batch-mode --no-transfer-progress clean test` on pushes and pull requests. PostgreSQL and MQTT integration tests require Docker and use isolated Testcontainers. Leave `SMARTKEY_TEST_DB_URL` unset so `PostgresTestBase` starts PostgreSQL 16; never point it at the development or manual test database.

The rate-limit counters are shared through PostgreSQL rather than an in-process cache, so limits apply consistently to multiple backend instances. Subject identifiers and idempotency fingerprints use domain-separated HMAC values derived from the existing access-code pepper; no new secret is introduced. Defaults are suitable for the prototype and should be reviewed against measured traffic before a public deployment. H7 guest-data retention and legal requirements remain outside this package.

## Documentare

Consultă `PATCH_README.md` pentru inventarul exact ADD/MODIFY/TEST și `http/requests.http` pentru request-uri de verificare.

## Guest messaging (Step 7)

The backend implements D1–D6 and D8–D9. See [the API contract](docs/api.md#guest-messaging) and [messaging operations](docs/messaging.md) for owner endpoints, scheduling, retry behavior, encryption, and operational limits. D10 provides an SMTP adapter, but real-provider configuration and inbox delivery have not been validated. `SENT` records SMTP server acceptance only.

For local email delivery, configure `SMARTKEY_SMTP_ENABLED`, `SMARTKEY_SMTP_HOST`, `SMARTKEY_SMTP_PORT`, `SMARTKEY_SMTP_USERNAME`, `SMARTKEY_SMTP_PASSWORD`, `SMARTKEY_SMTP_STARTTLS`, and `SMARTKEY_SMTP_FROM` through the process environment. Keep SMTP credentials out of `application.yml` and source control. SMTP defaults to disabled, so the application can start without an email service; pending messages become `FAILED` until configured.

The encrypted message payload requires a dedicated 32-byte AES key, Base64 encoded, in `SMARTKEY_MESSAGE_ENCRYPTION_KEY`. Generate a fresh key outside the repository, for example with a system cryptographic random generator; do not reuse the JWT secret, access-code pepper, or MQTT device key. Set `SMARTKEY_MESSAGE_ENCRYPTION_KEY_ID` to identify that key. The current implementation supports one active key ID and does not retain a keyring: before rotating the key, drain or cancel pending encrypted messages and rotate the guest-link records, or they will fail closed and need to be regenerated. Configure `SMARTKEY_PUBLIC_BASE_URL` for the guest-facing frontend route.

Scheduling defaults are D3 48 hours before check-in, D4 at 09:00 on check-in day, D5 24 hours before checkout, and D6 one hour after confirmed checkout. Set `SMARTKEY_MESSAGING_TIMEZONE` to the applicable IANA timezone and adjust `SMARTKEY_MESSAGING_INSTRUCTIONS_LEAD`, `SMARTKEY_MESSAGING_ARRIVAL_TIME`, `SMARTKEY_MESSAGING_DEPARTURE_LEAD`, and `SMARTKEY_MESSAGING_POST_CHECKOUT_DELAY` as needed. D6 uses the owner-customizable message template; there is currently no per-owner review URL setting. Retry uses exponential backoff from `SMARTKEY_MESSAGING_RETRY_BASE` and stops after `SMARTKEY_MESSAGING_MAX_ATTEMPTS`; a processing lease allows a later worker to recover a crashed attempt. The test suite leaves `SMARTKEY_TEST_DB_URL` unset and uses isolated PostgreSQL 16 Testcontainers. Do not point it at the development database.
