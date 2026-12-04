# Images for the README

The root [README](../../../README.md) already points to every file below. Save a file with exactly this name in this folder and it shows up in the README; nothing else has to change. Until then the README shows a broken image for it.

- Photos: `.jpg`, about 1600 px on the long side, under 500 KB each.
- Screenshots: `.png`, browser window at 1440 x 900, language of your choice, demo data only.
- The `.gitkeep` files only keep the empty folders in git; leave them.

## Never show in an image

- access codes (PINs), backup codes, the one-time MQTT password dialog, card UIDs, tokens, the guest link token in the address bar;
- real guest names, emails or phones (use the demo data: `Ana Demo`, `Mara Exemplu`, `Alex Oaspete`);
- a real address, a house number, the street, GPS data (remove EXIF location from phone photos);
- Wi-Fi names, the serial monitor with the `show` output, `.env` or `start-dev.local.ps1` on screen;
- browser tabs, bookmarks or notifications with personal information.

## Hardware (`hardware/`)

| File | What it must show | Avoid |
|---|---|---|
| `01-keybox-closed.jpg` | the box closed, from the front: keypad, OLED with the idle screen, the card reader area | the place where it is mounted if it shows an address |
| `02-keybox-inside.jpg` | the box open: key compartment, key micro-switch, lock and strike plate, door sensor | a real key with a readable tag |
| `03-wiring-diagram.png` | the schematic: ESP32 DevKit, RC522, 4x3 keypad, OLED, buzzer, relay, lock with flyback diode, door and key sensors, power chain (adapter, XL4015, fuse, LM2596, battery as "planned"), voltage divider on GPIO34 | — (drawn in KiCad, Fritzing or draw.io) |
| `04-bench-prototype.jpg` | the whole prototype on the bench with all modules wired, ideally with small labels | the laptop screen in the background |
| `05-keypad-and-oled.jpg` | close-up of the keypad and the OLED top bar (mode, Wi-Fi, MQTT) | a hand typing a real code |
| `06-oled-screens.jpg` | a collage of OLED screens: idle `ONLINE`, input with asterisks, `OFFLINE` / `FOLOSESTE UN COD`, `BLOCAT` with the countdown, `FARA ORA` | — |
| `07-lock-and-relay.jpg` | the 12 V lock, the relay module, the flyback diode and the 5 A fuse | — |
| `08-power-chain.jpg` | the 19.5 V adapter input, XL4015 set to 12 V, the fuse, the LM2596 when mounted; say in the caption what is not mounted yet | — |
| `09-sensors.jpg` | the magnetic door sensor and the key micro-switch in place | — |

## Software (`screenshots/`)

Start the backend with demo data and the frontend (see the root README, "Running locally"); log in as the demo owner.

| File | Where | What it must show | Avoid |
|---|---|---|---|
| `10-owner-calendar.png` | owner portal, Reservations, calendar timeline | several cabins and demo reservations over two or three weeks | — |
| `11-owner-reservations.png` | owner portal, Reservations, list | status badges (`PENDING`, `CONFIRMED`, `CHECKED_IN`, `CHECKED_OUT`) and payment state | guest emails in full: crop or use demo data only |
| `12-owner-alerts.png` | owner portal, Notifications | a few device alerts (for example door left open, device offline) and a check-in notice | — |
| `13-owner-devices.png` | owner portal, Devices | a key box with its mode (`ONLINE` / `DEGRADED`), slot door and key state, recent events | the MQTT password dialog, backup code values |
| `14-guest-reservation-page.png` | guest page opened from the guest link | stay details, online check-in form, early check-in / late check-out request | the token in the address bar (crop the address bar), the codes |
| `15-staff-portal.png` | staff portal (`/staff`), logged in as a staff member | the tasks and cabins a staff member sees | — |
| `16-message-templates.png` | owner portal, Devices, message templates | the list of guest messages (D2 to D7) and one template with its preview | — |
| `17-owner-reports.png` | owner portal, Reports | occupancy and income for a period, with the CSV / PDF export buttons | real amounts if you ever use real data |
| `18-public-property-page.png` | public site `/p/<slug>` | the property page with cabins, availability search and prices | — |

## Regenerating the screenshots

[frontend/scripts/capture-screenshots.mjs](../../frontend/scripts/capture-screenshots.mjs) fills a fresh test stack with demo data through the REST API and takes screenshots 10 to 18 with Playwright (1440 x 900, English interface). The check-in, the check-out and the device alerts come from the Java key-box simulator, not from database edits. Before each screenshot the script replaces emails, 6 to 8 digit codes and long tokens with `•••` and refuses to save a screen where one is still visible.

It needs the test stack of [tests/hil/stack](../../../tests/hil/stack/hil-stack.ps1) (backend on port 8090 with the `development,demo` profiles, broker on 1884), never the development containers. From the repository root, in PowerShell:

```powershell
#1. a fresh test stack (the seed refuses a stack that already has its data)
powershell -ExecutionPolicy Bypass -File tests\hil\stack\hil-stack.ps1 up
. .\tests\hil\stack\hil-stack.ps1 env

#2. the classpath of the simulator (compiles into target/, offline)
cd smartkey-backend
mvn -q -o compile dependency:build-classpath "-Dmdep.outputFile=$env:TEMP\smartkey-sim-cp.txt"

#3. the frontend, built against the test backend (second terminal, same variables)
cd frontend
$env:SMARTKEY_API_URL = "http://127.0.0.1:8090"
npx next build
npx next start -H 127.0.0.1 -p 3000

#4. demo data and screenshots (first terminal, in smartkey-backend\frontend)
$env:SMARTKEY_CAPTURE_PASSWORD = $env:HIL_OWNER_PASSWORD
$env:SMARTKEY_CAPTURE_SIM_CP = "$env:TEMP\smartkey-sim-cp.txt"
node scripts\capture-screenshots.mjs all

#5. clean up: stop next start (Ctrl+C), then
cd ..\..
powershell -ExecutionPolicy Bypass -File tests\hil\stack\hil-stack.ps1 down
Remove-Item "$env:LOCALAPPDATA\smartkey-hil\capture-state.json"
```

- `all` seeds and captures with one simulator session, so the key box stays online and keeps its real compartment state. `seed` and `capture` run the two halves separately; `capture` alone shows the box offline.
- A second argument saves only the listed screenshots, for example `node scripts\capture-screenshots.mjs all 12,13,15`; the other files stay as they are.
- The seed runs for about seven minutes: it waits two minutes after the last unlock (`smartkey.device.unlock-grace`) so that the forced door opening raises its alert, then leaves that door open until the backend watchdog raises `DOOR_LEFT_OPEN` (limit 60 s on the test stack, checked every 30 s).
- `13-owner-devices.png` shows the box state only. The event history is a full-width card under the two columns of the Devices page (about 4000 px lower with the demo data, under the guest message log and the templates), so the state and the history do not fit in one 1440 x 900 frame without changing the page layout.
- `15-staff-portal.png` uses the cleaning account of the seed, with its task started, two checklist items done and one photo. An invitation gives one permission, so that account has no reservation list; the script refuses the screenshot if that empty list is still in the frame.
- `capture-state.json` holds the guest link path and the password of the demo staff account made by the seed; it stays outside the repository and is deleted in step 5.
- `next build` rewrites `frontend/next-env.d.ts`; do not commit that change.
- Some text stays in Romanian whatever the language: the owner notification messages (written by the backend), the staff portal headings and buttons, and the demo property and cabin descriptions.
