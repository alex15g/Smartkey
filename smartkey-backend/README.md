# SmartKey Backend — Pasul 1 + Pasul 2 (patch incremental)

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
- Rate limiting, email verification, resetarea parolei, refresh token cookie HttpOnly și invalidarea imediată a access tokenului la logout sunt etape ulterioare.
- Pentru frontend web, refresh tokenul ar trebui mutat într-un cookie `HttpOnly`, `Secure`, `SameSite`; implementarea actuală returnează tokenurile în JSON pentru API și testare.

## Documentare

Consultă `PATCH_README.md` pentru inventarul exact ADD/MODIFY/TEST și `http/requests.http` pentru request-uri de verificare.
