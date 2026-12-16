# Images

The [root README](../../../README.md) shows six screenshots and the five hardware photos; the other screenshots are in the gallery below. All screenshots use demo data only (1440 x 900, English interface, `.png`). The `.gitkeep` files only keep the folders in git.

## Gallery

### Hardware photos

Photos of the bench prototype, taken on 16 Dec 2026, also shown in the root README. They are `.jpg` with all metadata (EXIF, including the location) removed: the labelled photo is 2400 px wide so the labels stay readable, the others are 1600 px wide and under 400 KB each.

![SmartKey prototype with labelled parts](hardware/00_prototip_adnotat.jpg)
*The SmartKey prototype on the bench, with the main parts labelled.*

![Bench prototype](hardware/01_prototip.jpg)
*The bench prototype: ESP32 and breadboard, RC522 reader, OLED, keypad, relay and lock, door and key sensors, the two buck converters and the 12 V battery. The OLED shows the power-lost screen (`FARA CURENT`).*

![Code entry on the keypad](hardware/02_cod_pe_tastatura.jpg)
*A code being typed on the keypad; the OLED shows only asterisks for the digits.*

![Registered card accepted](hardware/03_card_acceptat.jpg)
*A registered card on the reader; the OLED shows `OK` and `DESCHIDE USA` (open the door).*

![Unregistered fob refused](hardware/04_card_refuzat.jpg)
*An unregistered fob on the reader; the OLED shows `REFUZAT` and `CARD NEINREGISTRAT` (refused, card not registered).*

### Screenshots

Screenshots that are not in the root README.

![Staff portal](screenshots/15-staff-portal.png)
*Staff portal (`/staff`) of a cleaning account: the tasks and cabins the staff member sees.*

![Message templates](screenshots/16-message-templates.png)
*Owner portal, Devices & messages: the key boxes of the property (the main one with its compartments, remote unlock and backup codes) next to the guest message templates, with the preview of the arrival instructions template made with sample values.*

## Hardware photos to add later

Photos of the box in its enclosure come after the enclosure is built. They go in `hardware/`, numbered after the existing ones, as `.jpg` of at most 1600 px wide, under 400 KB each, with all metadata removed (including the EXIF location of phone photos). Before adding a photo, check that it shows no code, card number, name, Wi-Fi name or password, or laptop screen.

## Regenerating the screenshots

[frontend/scripts/capture-screenshots.mjs](../../frontend/scripts/capture-screenshots.mjs) fills a fresh test stack with demo data through the REST API and takes screenshots 10 and 12 to 18 with Playwright (1440 x 900, English interface). The check-in, the check-out and the device alerts come from the Java key-box simulator, not from database edits. Before each screenshot the script replaces emails, 6 to 8 digit codes and long tokens with `•••` and refuses to save a screen where one is still visible.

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
- `16-message-templates.png`: the Devices page has two columns and the templates are far down the right one, so before this screenshot the script adds four more demo key boxes (offline, through the API, only the missing ones) and opens all the boxes; their panels fill the left column next to the templates.
- In `13-owner-devices.png` the right edge of the guest message log (the "Last error" column) is cut: the table needs about 555 to 630 px and its card is 518 px wide at 1440 px, whatever the messages are, so it only fits with a change of the page layout, which the screenshots do not do.
- `13-owner-devices.png` shows the box state only. The event history is a full-width card under the two columns of the Devices page (about 4000 px lower with the demo data, under the guest message log and the templates), so the state and the history do not fit in one 1440 x 900 frame without changing the page layout.
- `15-staff-portal.png` uses the cleaning account of the seed, with its task started, two checklist items done and one photo. An invitation gives one permission, so that account has no reservation list; the script refuses the screenshot if that empty list is still in the frame.
- `capture-state.json` holds the guest link path and the password of the demo staff account made by the seed; it stays outside the repository and is deleted in step 5.
- `next build` rewrites `frontend/next-env.d.ts`; do not commit that change.
- Some text stays in Romanian whatever the language: the owner notification messages (written by the backend), the staff portal headings and buttons, and the demo property and cabin descriptions.
