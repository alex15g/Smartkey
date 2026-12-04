# Running SmartKey locally

The short version is in the [root README](../../README.md#running-locally). This page has the full steps. Commands start from the repository root unless a `cd` says otherwise.

Prerequisites: Java 21, Maven 3.9+, Node.js 22, Docker, PowerShell. For the firmware: PlatformIO, and `gcc` for the tests on the PC.

## 1. Database and broker

```powershell
cd smartkey-backend
docker compose up -d        # PostgreSQL 16 on localhost:5433, Mosquitto 2 on localhost:1883 (anonymous, development only)
```

## 2. Backend

In development the backend needs two secrets to start: `SMARTKEY_JWT_SECRET` and `SMARTKEY_ACCESS_PEPPER` (Base64, at least 32 bytes each). The keys for guest messages (`SMARTKEY_MESSAGE_ENCRYPTION_KEY`) and iCal feed URLs (`SMARTKEY_ICAL_ENCRYPTION_KEY`, Base64, exactly 32 bytes) are required at startup only in production, where `ProductionStartupValidator` refuses to start without them; in development, guest messages and iCal feeds need them when they are used, so the lines below set all four.

The lines generate fresh secrets for the current PowerShell session. Keep your own values in a local file that git ignores (for example `smartkey-backend/start-dev.local.ps1`), because new encryption keys make previously stored messages unreadable. [start-dev.ps1.example](../start-dev.ps1.example) lists the other variables, including the optional SMTP settings.

```powershell
function New-DevKey { $b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b) }
$env:SMARTKEY_JWT_SECRET = New-DevKey
$env:SMARTKEY_ACCESS_PEPPER = New-DevKey
$env:SMARTKEY_MESSAGE_ENCRYPTION_KEY = New-DevKey
$env:SMARTKEY_ICAL_ENCRYPTION_KEY = New-DevKey
$env:SMARTKEY_MQTT_ENABLED = "true"
$env:SPRING_PROFILES_ACTIVE = "development"
mvn spring-boot:run          # http://localhost:8080, Swagger UI at /swagger-ui/index.html (development profile only)
```

For a ready-made owner with a property, cabins and reservations, add the demo profile before `mvn spring-boot:run`, choose a password, and log in as `demo@smartkey.local`:

```powershell
$env:SPRING_PROFILES_ACTIVE = "development,demo"
$env:SMARTKEY_DEMO_ENABLED = "true"
$env:SMARTKEY_DEMO_PASSWORD = Read-Host "demo owner password"
```

Email stays off unless `SMARTKEY_SMTP_ENABLED` is `true`. Uploaded images go to `./.smartkey-uploads` (git-ignored); set `SMARTKEY_MEDIA_STORAGE_PATH` to use another folder.

## 3. Frontend

In a second terminal:

```powershell
cd smartkey-backend\frontend
npm ci
npm run dev                  # http://localhost:3000, calls the backend at http://localhost:8080
```

`SMARTKEY_API_URL` changes the backend address (see [frontend/.env.example](../frontend/.env.example), copy it to `.env.local`). It is an address, not a credential; never put secrets in `NEXT_PUBLIC_*` variables.

## 4. Simulator

A fake key box that needs the broker and a key box registered in the owner portal (the `deviceId` must match `--device`).

```powershell
cd smartkey-backend
mvn -q exec:java "-Dexec.mainClass=com.smartkey.simulator.KeyBoxSimulator" "-Dexec.args=--broker tcp://localhost:1883 --device box-1 --slots 2"
```

The Maven exec plugin is not declared in `pom.xml`; Maven resolves it by its prefix, or start the class from an IDE. Against a production-like broker add `--broker ssl://<host>:8883 --username <deviceId> --password <box password> --truststore <ca.p12> --truststore-password <store password>`.

After it connects, type commands in the same terminal (`help` prints the list):

| Command | What it does |
|---|---|
| `scan <slot> <code>` | type a code at a slot |
| `rfid <slot> <uid>` | tap a staff card (hex UID); the backend decides |
| `arrival <slot> <code>` | scan, wait for the unlock, open the door, take the key, close the door |
| `departure <slot> <code>` | scan, wait for the unlock, open the door, put the key back, close the door |
| `offline-scan <slot> <code>` | check a code against the stored offline list (link down or degraded mode) |
| `door-open <slot>`, `door-close <slot>` | open or close the door (an opening without an unlock is a forced one) |
| `key-removed <slot>`, `key-returned <slot>` | take the key out or put it back |
| `set-slot <slot> <open\|closed> <in\|out>` | change the sensors without an event (seen at the next connect) |
| `tamper`, `power-lost`, `power-restored`, `battery-low` | box-wide events |
| `mode <ONLINE\|DEGRADED>` | change the mode |
| `drop-acks <on\|off>` | do not answer commands, to test the retries |
| `crash`, `connect` | lose the link without goodbye (last will), and come back |
| `status`, `help`, `quit` | print the state, the help, or leave |

To try the real board against the development backend, `smartkey-backend/tools/dev-box-test.ps1` (development only) logs in as the owner, registers the box (`box-esp-01`, slot 1) and creates a manual reservation valid now with an arrival code. It asks for the owner email and password (not echoed, not saved) and prints the 6-digit code once, never to a file. Run `.\tools\dev-box-test.ps1` from `smartkey-backend` with the backend up; `-Status` shows the last events, commands and the reservation status, `-Cleanup` cancels the test reservation, and `-BaseUrl`, `-DeviceId` and `-SlotNumber` change the target.

## 5. Firmware

```powershell
cd firmware
pio test -e native           # logic tests on the PC
pio run -e esp32dev          # build
pio run -e esp32dev -t upload
pio device monitor           # 115200 baud; configure with the wifi, mqtt and device commands
```

Serial configuration and the provisioning script: [firmware/README.md](../../firmware/README.md). Voltage calibration: [firmware/POWER_CALIBRATION.md](../../firmware/POWER_CALIBRATION.md).

## 6. Tests

```powershell
cd smartkey-backend
mvn clean verify             # backend, Docker must be running
cd frontend
npm run lint; npm run typecheck
npm test                     # Vitest
npm run test:e2e             # Playwright against the mock API
npm run build
```

The backend integration tests use Testcontainers. Leave `SMARTKEY_TEST_DB_URL` unset so every run gets an isolated PostgreSQL 16 container; never point it at a development database. MQTT tests start their own Mosquitto containers, including a TLS broker built from the production configuration with certificates generated at test time.

The real-board suite and its separate test stack: [tests/hil/README.md](../../tests/hil/README.md).

## Docker images

```powershell
#backend image (multi-stage, JRE-only runtime, non-root user)
docker build -t smartkey-backend .

#frontend image (Next.js standalone server, non-root user)
docker build -t smartkey-frontend frontend
```

Run the backend with secrets from the environment, never baked into the image (the variables are in the table in [smartkey-backend/README.md](../README.md#environment-variables)):

```powershell
docker run -p 8080:8080 `
  -e SMARTKEY_DB_URL=jdbc:postgresql://db:5432/smartkey -e SMARTKEY_DB_USER=... -e SMARTKEY_DB_PASSWORD=... `
  -e SMARTKEY_JWT_SECRET=... -e SMARTKEY_ACCESS_PEPPER=... `
  -v smartkey-uploads:/app/data smartkey-backend
docker run -p 3000:3000 -e SMARTKEY_API_URL=http://backend:8080 smartkey-frontend
```

`docker-compose.yml` provides only the local development dependencies (PostgreSQL on port 5433 and an anonymous development Mosquitto on 1883). The production stack is described in [deploy/README.md](../deploy/README.md).
