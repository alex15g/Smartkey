# SmartKey – firmware

Description of the ESP32 key box firmware, located in `firmware/` next to the backend. The MQTT contract is [mqtt-protocol.md](../mqtt-protocol.md); the hardware documentation is added after the final assembly; what was checked on the real board is in [BOARD_VERIFICATION.md](BOARD_VERIFICATION.md); the build commands and the design decisions are in the [firmware README](../../../firmware/README.md) (Romanian). Status words used below: IMPLEMENTED (written), TESTED LOCALLY (tests on the PC), TESTED ON THE BOARD or VERIFIED on the board (checked by hand on the board), NOT VERIFIED, PLANNED.

## Stack

- ESP-IDF 5.4 through PlatformIO, pinned by platform `espressif32 @ 6.10.0`, framework `espidf`, board `esp32dev` (30 pin DevKit).
- Language C, FreeRTOS. Only components bundled with ESP-IDF are used (esp_lcd, esp_wifi, esp_netif SNTP, esp-mqtt, nvs_flash, cJSON, mbedtls for SHA-256, HMAC, the reference PBKDF2 and base64). No external library and no component from the registry.
- CPU at 240 MHz (`sdkconfig.defaults`, since 2 December 2026; 160 MHz before), for the offline PBKDF2 check. See "PBKDF2 speed".
- Partition table `partitions_singleapp_large.csv` (1500 KB for the application); NVS keeps its usual place at `0x9000`.

## Structure

| Component | Depends on ESP-IDF | Content |
|---|---|---|
| `smartkey_core` | no | `box_fsm`, `cmd_guard`, `iso8601` (parse and format), `debounce`, `secure_wipe`, `uuid`, `backoff`, `device_config` (validation), `cli_line` (serial command line), `offline_codes` (offline list, replace rule, validity window, constant-time compare, local check with an injected PBKDF2), `power_monitor` (divider conversion, sample filter, supply state with hysteresis and wait times), `wifi_select` (choice between the primary and the optional backup Wi-Fi network) |
| `smartkey_proto` | no (cJSON and mbedtls only) | `topics`, `messages` (JSON builders), `command_parser` (also the `SYNC_CODES` list), `command_handler` (decides what a command may do), `event_outbox` (bounded event queue, code reports never dropped), `event_drain` (when the next event may be published), `offline_journal` (event queue plus used marks of offline codes, one blob), `offline_crypto` (PBKDF2-HMAC-SHA256 in three variants that give the same bytes, base64 from mbedtls) |
| `ui_core` | no | `font5x7`, `canvas` (128x64 frame buffer), `screen_view` (text and layout of each screen) |
| `rfid_core` | no | `iso14443a` (CRC_A, frames, BCC, uid of 4, 7 and 10 bytes), `rc522` (registers of the chip over a read/write interface), `card_filter` (same card while it stays in the field), `scan_limiter` |
| `rfid` | yes | `rc522_spi` (VSPI and RST pin, `spi_master`), `rfid_service` (the polling task) |
| `board` | yes | `lock`, `buzzer`, `digital_input`, `keypad`, `power_adc` (ADC1 oneshot reads with line fitting calibration), pin map |
| `display` | yes | SSD1306 over I2C with the esp_lcd driver |
| `config_store` | yes | `config_store` (settings in NVS), `guard_store` (handled command ids in NVS), `codes_store` (offline code list in NVS), `journal_store` (the offline journal in NVS, behind a mutex for the `app` and `net` tasks), `serial_console` |
| `net` | yes | `wifi_link` (primary and backup network, change for a missing broker), `clock_sync` (SNTP), `mqtt_link` (esp-mqtt), `net_service` (the network task) |
| `src/main.c`, `src/offline_check.c`, `src/offline_bench.c`, `src/power_task.c` | yes | tasks and the links between the parts; the offline check task; the dev-only PBKDF2 benchmark; the power monitor task |

`smartkey_core`, `smartkey_proto`, `ui_core` and `rfid_core` include no ESP-IDF header, so they are tested on the PC.

## Tasks

| Task | Priority | Watchdog | Work |
|---|---|---|---|
| `input` | 6 | yes | keypad and sensors, polled every 10 ms |
| `app` | 5 | yes | the only owner of the state machine and of the lock; runs commands and a tick every 50 ms |
| esp-mqtt | 5 | no | connection, receives and parses commands |
| `net` | 3 | no | Wi-Fi retries, sessions, event outbox, status |
| `display` | 2 | no | draws the newest view |
| `power` | 2 | no | supply voltage, one reading per second; out of the watchdog on purpose, a stuck measurement must never reboot the box |
| `rfid` | 1 | no | card reader, polled every 100 ms |
| `console` | 1 | no | serial commands |
| `offline` | 1, pinned to core 1 | no | PBKDF2 check of a code typed in `DEGRADED` mode; pauses one tick every 1000 iterations, so the idle task of core 1 still runs and feeds the watchdog during a check that lasts seconds |

The `app` task never calls the network or the I2C bus. esp-mqtt holds its internal lock while it connects (up to 10 s) and the esp_lcd I2C driver waits without a timeout, so both live in their own tasks and are reached only through queues that never block. A failure of the display, Wi-Fi or MQTT leaves the box locked and degraded.

## State machine

- States: `BOX_LOCKED`, `INPUT`, `VALIDATING`, `UNLOCKING`, `WAITING_DOOR_OPEN`, `WAITING_KEY_EVENT`, `WAITING_DOOR_CLOSE`, `LOCKOUT`, `ERROR`.
- The mode (`ONLINE` / `DEGRADED`) is kept separate from the state. `ONLINE` needs Wi-Fi, an MQTT session and a valid clock (SNTP, or the backend `TIME` message, see "Clock sources").
- Codes: `ONLINE` takes exactly 6 digits (guest codes, checked by the backend). `DEGRADED` takes 6 or 8 digits (backup codes have 8) and the code is checked on the box; the wait for that check has its own timeout of 60 s instead of 15 s. Eight digits typed offline are refused if the link comes back before `#`.
- Cards are not checked locally. A card is taken into account only in `LOCKED` and `INPUT`; in `INPUT` it wipes the typed digits.
- A refused card does not count toward the local lockout, because the contract says it must not block guests. A `DENY` with `LOCKED_OUT` is still obeyed.

## Display

- SSD1306 128x64, I2C address `0x3C`. Top bar: mode, Wi-Fi and MQTT state. The input screen shows asterisks and `n/6` (`n/8` once a 7th digit is typed offline), never digits (the display code receives only the number of digits).
- A missing OLED is logged once and the box runs without it. A panel that stops answering later is set up again in the background.
- **Lockout countdown:** the `LOCKED_OUT` screen shows `BLOCAT`, the line `ASTEAPTA mm:ss` (for example `ASTEAPTA 04:32`, the title line is too narrow for 12 large characters) and `PREA MULTE INCERCARI`. The seconds are rounded up (`box_fsm_lockout_left_s`), so it shows `05:00` at the start and `00:01` in the last second; the display redraws once a second. Same in `ONLINE` and `DEGRADED`; the lockout rules are unchanged (5 refusals, 5 minutes, counter in RAM).
- **Startup screen:** while there is no time since the boot (SNTP or backend), the idle screen shows `SMARTKEY` / `SE PORNESTE...`; after 30 s still without a time it shows `FARA ORA` / `CODURI OFFLINE OPRITE`. Both disappear by themselves at the first sync. Only the idle screen changes: the keypad works as before and offline codes are still refused without a time.
- **Supply:** the small line of the idle screen shows `FARA CURENT` while the mains is lost, `BATERIE SLABA` while the battery is low, `FARA CURENT BAT SLABA` for both. It has priority over `CITITOR CARD ABSENT`. No battery line exists while `POWER_BATTERY_ENABLED` is `false`. Other screens are unchanged.

## Card reader (RC522)

- VSPI at 1 MHz, IRQ not connected. The hardware documentation is added after the final assembly.
- Every poll sends WUPA, resolves 1 to 3 cascade levels (BCC and SAK CRC checked), then HLTA. Only the uid is read: no MIFARE authentication, no crypto. Two cards together give a collision and none is chosen.
- The same card counts again only after it was gone for `RFID_LEAVE_MS` (1 s). `RFID_REPEAT_MS` (0, off) can accept a card that never leaves after a pause.
- At most 5 card scans in 60 s and one in 2 s reach the backend (`scan_limiter`); above that a card gives only the error beep. The backend accepts 10 scans a minute per cabin, so codes keep at least half.
- `ONLINE`: the scan goes through the same queue as a code, with the same waiting screen and the same 15 s timeout. `DEGRADED`: nothing is sent, the screen says `OFFLINE` / `FOLOSESTE UN COD` and the buzzer gives the error beep.
- Module missing or bad version register (`0x00` or `0xFF`; other values are accepted because clones differ): one warning, `CITITOR CARD ABSENT` on the idle screen, the rest of the box is not affected. The task tries again every 10 s without logging. Every 2 s it also checks the version and the antenna, so a chip that reset itself is set up again.
- The uid is a secret: it is never logged or printed, only its length. It does not travel through the event queue, and its buffers are wiped after use.

## Serial configuration

USB serial, 115200 baud (`pio device monitor`). Nothing is compiled in and there are no defaults; the network stays off until the configuration is complete.

| Command | Effect |
|---|---|
| `wifi <ssid> <password>` | Wi-Fi network (WPA2 or newer); `""` as password means an open network |
| `mqtt <host> <port> [user] [password]` | broker, host name or IPv4 address without `mqtt://` |
| `wifi2 <ssid> <password> <host>` | optional backup network and the broker host as seen from it (IPv4 or a name such as `<laptop>.local`); port, user and password come from `mqtt`. See "Backup Wi-Fi network" |
| `wifi2 clear` | removes the backup network, the box then behaves exactly as before the backup existed |
| `net [primary \| backup \| auto]` | test only, not saved: forces a network or goes back to the automatic choice; `net` alone shows the mode, the network and MQTT |
| `device <deviceId> <slot>` | `deviceId` only `[A-Za-z0-9_-]`, at most 64; slot an integer of at least 1 |
| `show` | the settings; passwords only as `set` / `not set` |
| `clear` | removes the settings (the handled command ids stay) |
| `reboot` | restarts; saved changes take effect only now |

A value with spaces goes in double quotes, a backslash escapes the next character. Passwords are echoed as `*`, there is no command history, and the line is wiped from memory after use.

Settings are in the NVS namespace `smartkey` (the backup network in the keys `wifi2_ssid`, `wifi2_pass`, `mqtt2_host`; a board configured before them simply has no backup), handled command ids in `smartkey_cmd`. **NVS is not encrypted** (no flash encryption yet), so a person with physical access to the board can read the passwords. The partition is never erased automatically; only `clear` may erase one that cannot be opened.

### Provisioning script

`firmware/tools/provision.ps1` (Windows PowerShell 5.1, no dependency) sends `wifi`, `mqtt`, `device`, `show` and `reboot` for you. Close the serial monitor first (the port must be free), then from the repository root:

```powershell
powershell -ExecutionPolicy Bypass -File firmware\tools\provision.ps1
```

- It finds the USB serial port (asks if there are several) and detects the Wi-Fi IPv4 of the laptop, which you confirm; the broker port defaults to 1883.
- It asks for the SSID, the Wi-Fi password (hidden, never printed, logged or saved), the `deviceId` (default `box-esp-01`) and the slot (default `1`).
- An SSID or password with spaces, `"` or `\` is sent with the console quoting described above. Only printable ASCII fits the console; anything else is refused with a message.
- It stops before `reboot` if a command is not saved or `show` does not report `configuration: complete`. Echoed `wifi`/`mqtt` lines and any password value are hidden in its output.
- The detected IPv4 is the one of the network the laptop is on now, so run the script on the primary network.
- The broker of the primary network may be the detected IPv4 or a host name such as `<computername>.local`.
- Optional step: the backup network (SSID, password read hidden, broker host with the laptop's `<computername>.local` as default). Answering `n` leaves the backup stored on the board unchanged.
- It checks for an inbound Windows Firewall rule for the broker TCP port. If there is none it prints the command to run as administrator; it never runs it.
- At the end it prints the `docker exec smartkey-mosquitto mosquitto_sub` command for `smartkey/devices/<deviceId>/#`.

Opening the port can restart the board on some USB adapters; the script waits for that. Not run against a board yet: NOT VERIFIED on the board.

### Backup Wi-Fi network (test and development aid)

Status: IMPLEMENTED, TESTED LOCALLY (`test_wifi_select`, `test_device_config`, `test_cli_line`), VERIFIED on the board for the main flow with IPv4 hosts (16 Dec 2026, see [BOARD_VERIFICATION.md](BOARD_VERIFICATION.md)); hotspot turned off, `net` and `.local` NOT TESTED on the board.

This is a facility for testing the prototype away from the primary network (the laptop with the backend, the portal and the broker on a phone hotspot). It is **not** a requirement of the Master Plan or of the feature list v4; the only network alternative those list is a cellular (4G) link, which is not built.

- **Configuration:** `wifi2 <ssid> <password> <host>`, kept only in NVS. Nothing is compiled in and no local file is used. The host is the broker as seen from the backup network: on a hotspot the laptop has another address than at home, so each network has its own host. Port, user, password, TLS and the MQTT session are shared.
- **Without a backup** (`wifi2` never set, or `wifi2 clear`) the behaviour is the one from before: only the primary network, retried forever with the 1 s to 60 s backoff, no change for a missing broker, no host change, `net backup` refused. Covered by `test_without_backup_*`.
- **The box follows the broker** (the laptop with the backend and the broker): the network is chosen by where the broker answers, not only by which Wi-Fi works. The primary is always tried first after a boot.
- **Wi-Fi failures** (`wifi_select`, pure logic): after 3 failed attempts in a row (`WIFI_SELECT_ATTEMPTS`) the next attempt goes to the other network 1 s later; 3 failures there and it goes back, and so on. The loss of a working link is not counted, so a router that restarts gets 3 attempts before the box changes network. The backoff between attempts is the existing one (1 s doubled up to 60 s, reset at every connection).
- **Missing broker:** with Wi-Fi connected but no MQTT session for 60 s (`WIFI_SELECT_BROKER_WAIT_MS`), the box leaves that network for the other one. The wait starts when the Wi-Fi connects or the session is lost and restarts with every session. 60 s are about 3 failed esp-mqtt cycles (up to 10 s per attempt plus the 10 s reconnect wait) and longer than a restart of the Mosquitto container. Leaving on purpose is not a failed Wi-Fi attempt.
- **No periodic return:** the box stays on the backup network as long as the broker answers there; there is no scan for the primary. It goes back when the broker disappears from the backup (60 s) or the backup Wi-Fi is lost (3 failures). With a broker reachable from both networks (not the case with the laptop) the box would stay on the backup while it works.
- **Laptop off:** with the broker nowhere, the box keeps changing network (about 60 s on a working Wi-Fi, about 10 s for 3 failures on a missing one). The mode stays `DEGRADED` the whole time, so no `MODE_CHANGED` is written and the journal does not fill; codes, keypad and lock work as usual.
- **Times** (estimated from the esp-mqtt and Wi-Fi timeouts, NOT measured): the box notices a broker that left in 30 to 45 s (keepalive 30 s: ping after 15 s of silence, the link dropped 30 s after it). Then 60 s, 3 to 5 s for the other Wi-Fi and 0 to 20 s for MQTT. Laptop home to hotspot, or hotspot to home with the hotspot left on: about 1.5 to 2 minutes. Hotspot turned off after the laptop went home: about 20 to 40 s. Boot with the laptop on the hotspot: about 1.1 to 1.5 minutes. If the box reaches the other network before the laptop, each extra round adds about 65 to 80 s.
- **Forcing for tests:** `net primary`, `net backup`, `net auto`, `net` alone shows the mode, the network and the MQTT state. Kept in RAM only, a reboot is back to `auto`. A forced network ignores the Wi-Fi failures and the missing broker; `auto` continues from the current network with a full 60 s wait. `net backup` is refused without a backup network. The console only posts the request, the `net` task applies it.
- **Broker host:** the MQTT client starts with the host of the network it first connects to. When the network changes, the `net` task calls `esp_mqtt_client_set_uri` with the other host and drops a session to the old one; the automatic reconnect (10 s) then uses the new host. A name ending in `.local` is resolved by lwIP with an mDNS query (`CONFIG_LWIP_DNS_SUPPORT_MDNS_QUERIES=y`, fixed in `sdkconfig.defaults`, part of ESP-IDF, no extra component), at every connect attempt. The same `<laptop>.local` can be used for both networks (`mqtt` and `wifi2`), so the addresses given by the router or the phone do not matter.
- **DNS cache:** the lwIP cache is shared by both networks and would keep the address of the laptop on the other network, so it is cleared (`dns_clear_cache` in the lwIP task) at every change of network.
- **Nothing else waits for the search:** the Wi-Fi calls (`esp_wifi_connect`, `esp_wifi_disconnect`) do not block, and everything runs in the `net` task. `esp_mqtt_client_set_uri` can wait up to about 10 s while esp-mqtt holds its lock during a connect attempt; only the `net` task waits then. The lock, the keypad, the reader, the display and the offline check run in other tasks and never touch the network. During a change the box is `DEGRADED` with all its rules (offline codes with a valid clock, cards refused).
- **Journal:** every change of network shows up as `MODE_CHANGED` to `DEGRADED` and back to `ONLINE`, kept in the journal and sent afterwards, like any loss of the broker.
- **Passwords in RAM:** to change network without a reboot, `wifi_link` keeps both Wi-Fi passwords in RAM (its two `wifi_config_t`) for as long as the box runs. Before, the password was wiped right after the Wi-Fi start. The copy in the `net` task is still wiped. NVS is not encrypted anyway, so physical access already reveals them; the extra exposure is a RAM dump through the debug port.
- **Logs:** the firmware's own lines name only `primary` or `backup`, never an SSID or a password; esp-mqtt may print the broker host on a DNS error (a host is not a secret). `show` prints the backup SSID and host and the password only as `set` / `not set`.
- The step-by-step guide for the laptop and the phone (IP and `.local` name, `.local` for both networks, Private network profile, firewall rule for 1883, mDNS check, test with a phone MQTT client, board checklist with the router always on) is in [firmware/HOTSPOT_SETUP.md](../../../firmware/HOTSPOT_SETUP.md).

## MQTT flow

- `clientId` = `deviceId`, `cleanSession=false`, keepalive 30 s, QoS 1, Last Will `{"online":false}` retained on `status`. Transport `mqtt://`; the code for TLS is ready but off (`MQTT_USE_TLS` in `net_service.c`) and refuses to start without the CA of the broker.
- **After each connection:** subscribe to `commands` only; send the kept events, one at a time, each removed only after its PUBACK and the next published right after it; then the retained status with the sensor snapshot. Heartbeat every 30 s without `slots`.
- **Connected without a clock:** a retained status with mode `DEGRADED` and without `at` and `slots`; events and snapshot wait for a time. The backend answers that status with `TIME`, so on a network without internet the box gets its time from the backend a moment after it connects.
- **Missing PUBACK:** esp-mqtt repeats the message every second for at most 10 s; after 15 s the event is published again with the same `messageId`. A failed publish is tried again after 1 s. The 15 s apply only to the event in flight.
- **Snapshot consistency:** `at` is taken before the event queue is emptied, so no event older than the snapshot can still be missing.
- **Events:** `DOOR_OPENED`, `DOOR_CLOSED`, `KEY_REMOVED`, `KEY_RETURNED` (with slot), `MODE_CHANGED` (with `previousMode`) and `OFFLINE_CODE_USED`, each with `late`. They are kept in the NVS journal (see "Offline journal"), not only in RAM. An event recorded before the first synchronisation keeps its monotonic time and gets its real time as soon as the clock is synced (and is saved again then).
- **Status mode:** a heartbeat says `ONLINE` only when no `MODE_CHANGED` waits in the journal, so the backend does not switch to `ONLINE` (from the status) before it got the late events and the mode change in their order.
- **Scan:** only in `ONLINE` mode. Not sent if it is older than 10 s or the link is down; esp-mqtt drops an unconfirmed message after 10 s. The code is never logged and its buffers in our code are wiped. A card is sent as `type` = `RFID` with `uid` in upper case hex and follows the same rules.
- The reset reason (`esp_reset_reason`) is logged once at boot, for example `reset reason BROWNOUT (9)`.
- `messageId` is a version 4 UUID from the hardware generator, new for each message (a retransmission keeps it).

### Commands

| Command | Handling |
|---|---|
| `UNLOCK` | refused with `expired`, `no_clock`, `wrong_slot`, `busy` (lock cooldown, pulse running, door flow in progress) or `storage` (the id could not be saved); otherwise one pulse and ack `OK` |
| `DENY` | same checks; the state machine shows the reason and stays locked, ack `OK` |
| `SYNC_CODES` | refused with `expired`, `no_clock`, `invalid` (any bad entry, too many codes for the slot) or `storage` (the list could not be saved, the old list stays); otherwise ack `OK` after the list is in NVS. An older or equal `version` changes nothing and gets `OK` |
| `TIME` | handled in the `net` task, never acknowledged and never stored in the command history; the value goes to the clock (see "Clock sources"). A missing or wrong `epochSeconds` counts as 0 and is refused by the clock |
| `CAPTURE`, unknown type | ack `REJECTED`, reason `unsupported` |
| known `commandId` with invalid fields | ack `REJECTED`, reason `invalid` |
| no usable `commandId`, invalid JSON, more than 16 KB | ignored, only the size is logged |

- The id of an `UNLOCK` is saved in NVS **before** the pulse, so a reset during the pulse cannot lead to a second opening. A repeated command only repeats its ack, also after a reboot. A refused command stays refused, because the backend may already have made the code usable again.
- A `SYNC_CODES` that is refused is sent again by the backend at the next heartbeat, so a list the box cannot take (see the limits below) is refused every 30 s until it changes.

## Degraded mode: offline codes

- **Storage:** NVS namespace `smartkey_codes`, one blob with the version and the codes of this box's slot (at most 16). Entries for other slots are checked like the rest but not kept, the firmware serves one slot. Only `codeRef`, slot, iterations, salt, hash, the validity window and a "used here" mark are stored; the PIN never reaches the box.
- **Replace rule** (contract): the list is replaced all or nothing. Order: parse and check every entry, save to NVS, only then ack `OK`. A failed save gives `REJECTED` / `storage` and keeps the old list. A code used on the box keeps its mark while later lists still contain its `codeRef` and forgets it when a list drops it.
- **Checks on each entry:** `codeRef` (letters, digits, `-`, at most 40), `slot` at least 1, `kind` `BACKUP`, `ARRIVAL` or `DEPARTURE`, `algorithm` exactly `PBKDF2-HMAC-SHA256`, `iterations` 1 to 1,000,000, `salt` base64 of 1 to 32 bytes, `hash` base64 of exactly 32 bytes, `validFrom` before `validUntil`, no repeated `codeRef`.
- **Local check:** in `DEGRADED` the typed code goes to the `offline` task. It derives `PBKDF2-HMAC-SHA256(deviceId:slot:pin, salt, iterations)` for every code of the slot that is not used and whose window holds `validFrom <= now < validUntil` (codes of other slots, used codes and codes outside their window are never derived), and compares the 32 bytes in constant time. The first match wins. The check has a time limit, see "PBKDF2 speed". The PIN, the password and the derived bytes are wiped after use; the salt and hash texts are wiped from the parsed JSON before it is freed.
- **Result:** a match is logged and marked used in NVS **before** the lock pulse (through the offline journal, see below); if that write fails, or the lock is busy, or a newer list no longer has the code, the box stays locked. No match counts as a refusal, so the existing rule applies: 5 refusals lead to `LOCKOUT` for 5 minutes. An answer that arrives after the 60 s timeout, or for an older code, is dropped and never opens the box.
- **Clock:** the window is checked only with a valid time since this boot, from SNTP or from the backend (`TIME`), see "Clock sources". After a reboot without internet **and** without the broker the box has no time and refuses every offline code (it stays locked). See the limits.

## Clock sources

Status: IMPLEMENTED, TESTED LOCALLY, NOT VERIFIED on the board.

- **SNTP first:** `pool.ntp.org`, started at the first IP address, as before. While SNTP has given a valid time (2026 or later) the box uses the system clock it sets and ignores every `TIME` message.
- **Backend second:** without SNTP, a `TIME` message (`epochSeconds`, sent by the backend with every heartbeat answer, QoS 0) sets the clock. The box keeps only the difference to the monotonic clock (`esp_timer`), so the time keeps running between messages and after the link is lost, until the next reboot. The system clock is not changed.
- **Checks on a backend time:** refused when it is older than the build date of `clock_sync.c` (`__DATE__`, never earlier than 2026-01-01), later than 2100-01-01, or more than 5 minutes behind the newest backend time accepted since the boot (many small steps back cannot add up to a large one). A step forward and a correction back of up to 5 minutes are accepted. A refused value leaves the time as it was.
- **Logs:** `clock source sntp` or `clock source backend, sntp has not answered`, each once per boot; a refusal once per reason (`backend time refused: older than the firmware build date`, `out of range`, `a large jump back`). The time itself is never logged.
- **Who uses it:** everything that used the SNTP time: the validity window of offline codes, `expiresAt` of commands, `occurredAt` of events (the `late` flag does not depend on the clock), `scannedAt`, the status `at` and the mode (`ONLINE` needs a valid clock). Pure logic in `smartkey_core/time_source.c`, the locking and logs in `net/clock_sync.c`.
- **Cards** stay refused in `DEGRADED` (screen `OFFLINE` / `FOLOSESTE UN COD`).
- **Logs:** only the list version, the number of codes, the number of derivations and the time they took, the measured PBKDF2 cost, a refusal over the time limit, and `accepted` / `refused`. Never a PIN, a salt or a hash.
- The `OFFLINE_CODE_USED` report and the event journal in NVS are described in "Offline journal" below.

## Offline journal

Status: IMPLEMENTED, TESTED LOCALLY. The offline journal flow (events kept offline and reported after reconnecting) was checked by hand on the board. The journal of 32 events and the conversion of the layout 1 blob are NOT VERIFIED on the board.

- **Storage:** NVS namespace `smartkey_log`, key `journal`, one blob (`offline_journal_t`, 4528 bytes, layout 2) with a layout number, the event queue (at most 32 events, oldest first, with a sequence number that keeps growing across reboots) and the used marks (at most 16 `codeRef`s). A layout 1 blob (24 events, 3560 bytes, written by an older firmware) is converted at boot without losing events, counters or used marks, and saved again in layout 2 (`journal of layout 1 converted, room for 32 events now`). A blob of another layout or a damaged one counts as empty and is logged as an error.
- **Why 32 and not 64:** the NVS partition is 24 KB (6 pages of 4 KB, one kept free, about 630 entries of 32 bytes). While the journal is written the old and the new copy are both in the flash. With 64 events the journal is about 8.4 KB (about 266 entries), the two copies plus the code list (2320 bytes), the command history (1380 bytes), the configuration, the PHY calibration and the Wi-Fi data need more than 630 entries. With 32 the journal is 4528 bytes (about 145 entries) and the peak stays under the limit even with the Wi-Fi data counted. At boot the box logs `nvs entries: U used, F free, a journal write needs about N`; a larger journal needs a larger NVS partition (a partition table change, not done). `journal_store` keeps a RAM copy and a mutex, so the `app` task (codes, door and key events) and the `net` task (mode changes, PUBACKs) can both use it.
- **What one entry holds:** type, slot, sequence number, `messageId` (kept, so a resend after a reboot has the same id), the real time if known (`has_time`, `occurredAt`), the monotonic time, `late`, and for `OFFLINE_CODE_USED` the `codeRef` from `SYNC_CODES` and the list version (`syncVersion`). Never a PIN, a salt or a hash.
- **Accepting an offline code:** after the PBKDF2 match the app checks that the code is still listed, not used, the lock is ready and the clock is valid, then `offline_journal_grant` builds a copy of the journal with the report **and** the used mark and saves that copy in **one** `nvs_set_blob`. Only after that write succeeded does the RAM journal change and the relay open. A failed write leaves RAM and NVS as they were and the box stays locked (`offline code use not logged, box stays locked`). The code list blob is not written any more when a code is used.
- **Used mark guarantee:** a code is refused when its `consumed` flag is set **or** its `codeRef` is in the used marks **or** a report for it still waits. After a reboot the marks are read from the journal and applied to the list loaded from `smartkey_codes`. When a `SYNC_CODES` with a higher version is stored, the existing replace rule copies the marks of codes that are still listed, then `offline_journal_prune` forgets a mark only if the new list no longer has that `codeRef` **and** no report for it waits. A resent list (same or higher version, still with the code) therefore never clears the mark; a list with an equal or lower version changes nothing at all. This is the contract rule (`docs/mqtt-protocol.md`: the box forgets the mark only when a later list no longer contains the code; the backend drops the code only after processing the report). At boot nothing is pruned: a list that could not be read must not erase marks.
- **Full queue:** a door, key, mode or power event that finds the queue full pushes out the oldest event that is not a code report (counted in `dropped`, logged); if all 32 are code reports the new event is the one dropped. A code report never pushes out another code report. An offline code is refused at once (before the PBKDF2 check, `offline code refused, the offline log is full`) when 32 code reports wait or 16 used marks are held; the box never opens a code it cannot log. In practice at most 16 reports can wait (16 used marks), so there is always room for other events.
- **Lost events counter:** `dropped` is saved with the journal and also counts the events dropped at boot because they had no time. The first door, key, mode or power event sent while it is above 0 carries `"droppedEvents": n` (a code report never carries it, it is the longest message). The counter goes down by `n` only after the PUBACK of that message, so a lost message or a reboot sends it again; events lost meanwhile stay counted. Logged as `n events were lost (full journal or no time at a reboot), reported to the backend`.
- **Events without a time:** an event from before the first time of this boot (SNTP or backend) is stored with its monotonic time and gets its real time when the clock is valid. At boot, events that still have no real time came from the previous boot and are dropped (logged with their count, added to `dropped`); the status snapshot at the next connection corrects the sensor state. A code report always has a real time (offline codes need one).
- **Sending:** after a connection, with a valid clock, the existing drain publishes the oldest event, waits for its PUBACK and only then deletes it from RAM and NVS. `occurredAt` is the stored real time, never the sending time. A failed NVS save after a PUBACK only means the event is sent again after a reboot with the same `messageId`; the backend drops the duplicate.
- **Mode changes:** when the broker is lost and when it comes back, `MODE_CHANGED` is written to the journal (`detail` new mode, `previousMode` old mode, `late` = `true` for `DEGRADED`, `false` for `ONLINE`). So after a reconnect the order is: `DEGRADED` change, events of the offline period (code report, door, key), `ONLINE` change, then the status with the snapshot.
- **Late flag:** `late` = the event was recorded while the box was not `ONLINE`. A code report is always late.
- **Logs:** `event seq N saved` / `kept in ram only`, `offline code use saved as seq N`, `N events waiting, M used offline codes, next seq S` at boot. Never a code, a `codeRef` value or a PIN.

### PBKDF2 speed

**Measured baseline (on the board, 2 December 2026):** `offline check: 1 derivations in 28657 ms` at 120,000 iterations (backend default), first version: `mbedtls_pkcs5_pbkdf2_hmac_ext` with the SHA accelerator, 160 MHz, task priority 0 and not pinned. That is about 239 µs, or about 38,200 CPU cycles, per iteration. Two codes would need about 57 s of the 60 s wait; 16 would not fit.

**Where the time went** (from the ESP-IDF 5.4 sources and the firmware ELF, not measured one by one on the board):

1. **mbedtls hashes both HMAC pads again in every iteration.** `pkcs5_pbkdf2_hmac` calls `mbedtls_md_hmac_update`/`_finish`/`_reset` per iteration; `_finish` restarts the outer hash with the 64 byte opad block and `_reset` restarts the inner one with the ipad block. That is 4 SHA-256 blocks per iteration where 2 are enough once the pad states are kept.
2. **The ESP32 accelerator is expensive for single blocks, and it cannot resume a saved state.** `port/sha/parallel_engine/esp_sha256.c`: every hash start takes the engine (FreeRTOS semaphore, critical section, bus clock on and peripheral reset when it was off), and every `finish` releases it (clock off again), about 3 times per iteration. Every `update` and `finish` also reads the digest back (`sha_ll_load`, busy wait, 8 DPORT reads with the ESP32 DPORT workaround), about 10 times per iteration, and every block writes 16 words over the DPORT bus. The classic ESP32 has no `SOC_SHA_SUPPORT_RESUME`, so a precomputed pad state can only be continued in software: `mbedtls_sha256_clone` of an accelerator context turns the copy into a software context.
3. **Priority 0 shares the CPU with the idle task.** ESP-IDF builds FreeRTOS with `configIDLE_SHOULD_YIELD 0` and time slicing on, so the idle task of a core does not give way to another task of priority 0. It gets its turn of up to 1 ms (one tick at `CONFIG_FREERTOS_HZ=1000`) and spends it in `esp_cpu_wait_for_intr()` (`esp_vApplicationIdleHook`, no power management). A priority 0 task can therefore lose up to about half of the time on a core. This is a cost of the configuration, not of Wi-Fi.
4. **Wi-Fi and MQTT** run at higher priority (Wi-Fi 23 on core 0, lwIP 18, esp-mqtt 5, `net` 3) and preempt the check while they work, but during reconnect attempts they mostly wait on timers and sockets. Their share was not measured; the benchmark below shows it.
5. **CPU frequency** was 160 MHz (`CONFIG_ESP_DEFAULT_CPU_FREQ_MHZ_160`, the ESP-IDF default); the hot loop is CPU bound, so 240 MHz is 1.5 times faster.
6. The whole firmware is built with `-Og` (`CONFIG_COMPILER_OPTIMIZATION_DEBUG`). The mbedtls software SHA-256 block (`mbedtls_sha256_software_process`) runs about 4,370 instructions per 64 byte block in this build (counted in the disassembly).

**Variants** (`OFFLINE_PBKDF2_VARIANT` in `firmware/src/app_config.h`, all three return the same bytes):

| Value | What it does | Hashes per iteration |
|---|---|---|
| `OFFLINE_VARIANT_MBEDTLS` | the first version, `mbedtls_pkcs5_pbkdf2_hmac_ext`; cannot pause or stop, so it requires `OFFLINE_TASK_PRIORITY 0` (a compile error says so) | 4 blocks with the accelerator |
| `OFFLINE_VARIANT_CLONED` | (a) the HMAC pad states are hashed once, every iteration clones two mbedtls SHA-256 contexts; on the ESP32 these clones run in software (point 2) | 2 software blocks through mbedtls (`-Og`) |
| `OFFLINE_VARIANT_WORDS` (default) | (a) and (b): the pad states are hashed once, every iteration runs two blocks of a small FIPS 180-4 SHA-256 on 32-bit words, without byte packing or padding calls; `offline_crypto.c` is built with `-O2` (only this file) | 2 software blocks, about 3,500 instructions each |

The first HMAC (salt and block index) and a password longer than 64 bytes still go through mbedtls. Software instead of the accelerator (b) is not an assumption for the default variant: the ESP32 accelerator cannot start from a saved state, so it would need 4 blocks plus the overhead of point 2. The benchmark measures `mbedtls md, software sha` against `mbedtls md, sha accelerator` to show the difference for the same loop.

**Task (d):** `OFFLINE_TASK_PRIORITY 1`, pinned to core 1 (`OFFLINE_TASK_CORE`, the core without the Wi-Fi task). Above the idle priority the idle task of core 1 would never run during a check, so the cloned and word variants call a step function every 1000 iterations (`OFFLINE_PBKDF2_STEP`) that waits one tick (`vTaskDelay(1)`, at most about 3 % of the time); the idle task runs then and feeds the task watchdog (5 s). The `rfid` and `console` tasks have the same priority and keep their time slices.

**CPU (c):** 240 MHz. Power cost for the battery stage: with the radio off the ESP32 datasheet gives a higher active current at 240 MHz than at 160 MHz (roughly 30–68 mA against 27–44 mA, depending on the load), and the radio dominates while Wi-Fi is on. Before running on battery, the better option is power management with frequency scaling (`CONFIG_PM_ENABLE`, for example 80 to 240 MHz) and a CPU frequency lock held only during a check. NOT IMPLEMENTED.

**Expected times at 120,000 iterations** (estimate from the instruction counts of the ELF, assuming 1.1 to 1.3 cycles per instruction; NOT MEASURED on the board):

| Configuration | Per derivation |
|---|---|
| baseline (mbedtls, accelerator, 160 MHz, priority 0) | 28.7 s measured |
| word loop, priority 1, 240 MHz (default) | about 4.0–4.9 s |
| word loop, priority 1, 160 MHz | about 6.0–7.3 s |
| cloned contexts, priority 1, 240 MHz | about 5.5–6.5 s |

The default is the only combination expected under about 5 s. The word loop and the priority cost nothing at run time; the 240 MHz setting costs current. If the benchmark at 160 MHz shows the word loop under 5 s, 240 MHz can be turned off again.

**Time limit:** a check may run for the state machine timeout minus `OFFLINE_CHECK_MARGIN_MS` (60 s − 5 s = 55 s), counted from the `#`. At the start the `offline` task measures the cost of 2000 iterations of a fixed fake input and logs `pbkdf2 variant 2: N us per 1000 iterations`. Before a check it adds the iterations of the codes it would derive (only usable codes of the slot) and, if they cannot finish in the time left, refuses at once with `check refused: N usable codes need about X ms, only Y ms left of the 55000 ms limit`. During a check the step function stops the derivation at the limit (`check stopped at the time limit`). Both cases are refusals: the box never opens, and the app logs `offline check: ... over the time limit` and `offline code refused`. A code typed later also stops the running check within 1000 iterations.

**Codes per slot:** the box stores at most 16 codes per slot (unchanged, part of the accepted list). At about 4.5 s per derivation, at most about 12 usable codes fit in 55 s (about 8 at 160 MHz); the limit above enforces whatever the measured cost allows. The backend keeps at most 3 live backup codes per slot (`smartkey.offline.max-backup-codes-per-slot`, default 3), which is about 14 s in the worst case (no match). The box stores 16 and the backend creates at most 3 (at most 4 would keep the wait at the door acceptable); this is unchanged.

**Benchmark (dev only):** set `OFFLINE_BENCH_ITERATIONS` in `app_config.h` to 2000 (at most 5000, a compile error above), build and upload. Before the calibration, the `offline` task times each variant on a fixed fake input, once at priority 0 and once at its own priority, and logs lines like `bench: priority 1, word loop: N us per 1000 iterations, about M ms at 120000`, then `bench: all outputs identical: yes`. The `mbedtls md, software sha` run holds the SHA-256 accelerator so mbedtls falls back to software. The value is 0 in normal builds and the benchmark code is then not compiled.

## Power monitoring

Status: implemented and enabled (`POWER_MAINS_ENABLED` and `POWER_BATTERY_ENABLED` are `true`, `POWER_DEBUG_LOG` is back to `false` after the calibration), TESTED LOCALLY (host tests and build), VERIFIED on the board (owner, 15 Dec 2026): calibration against a multimeter (gain stays 1.0 on both lines), `POWER_LOST` / `POWER_RESTORED` with `FARA CURENT` and the alerts in the portal, opening on the battery alone, boot on the battery alone. The low battery alert (`BATTERY_LOW` with an adjustable bench supply) is NOT TESTED on the board, covered by the automated tests only. Results: [BOARD_VERIFICATION.md](BOARD_VERIFICATION.md).

**Two lines, two pins (ADC1 only, input-only pins, no conflict in `board_pins.h`; ADC2 belongs to Wi-Fi):**

| Line | Pin | What is measured | Config |
|---|---|---|---|
| mains | GPIO34 (ADC1 channel 6) | node `xl+` (XL4015 output), on the adapter side: before diode D1 that joins it to the battery rail | `POWER_MAINS_ENABLED` |
| battery | GPIO35 (ADC1 channel 7) | node `sina+` (rail after D1, battery side, battery connected directly with its fuse and no diode in series) | `POWER_BATTERY_ENABLED`; with the adapter connected it shows the charging voltage of the rail, the real battery level only without the adapter |

Each line has its own resistor divider (values, ratio and measured voltages: [WIRING.md](../hardware/WIRING.md)). Losing the adapter drops the mains line to 0 V (D1 keeps the battery away from it), while the battery line keeps showing the battery level; with the adapter connected, the battery line shows the charging voltage on `sina+`, not the real battery voltage.

**Parts:**

- `power_monitor` (`smartkey_core`, no ESP-IDF call, host tested): `power_rail_mv` (pin voltage × (top + bottom) / bottom, 64-bit, rounded, clamped), `power_calibrated_mv` (that result × gain + offset), `power_filter_mv` (sorts the samples, drops the lowest and the highest quarter, averages the middle half), and the state of each line with hysteresis and a wait time. A line changes only when **every** valid reading stays on the other side of its threshold for the whole wait; one reading back on the current side cancels the change, so a short dip never fires.
- `power_adc` (`board`): ADC1 oneshot, attenuation 2.5 dB (about 0.1 to 1.25 V on the pin, so up to about 28 V on the rail; 9 V = 0.39 V and the 19.5 V adapter = 0.85 V sit in the linear part), line fitting calibration from the eFuses (default Vref 1100 mV when the chip has none), 16 samples per reading. Any failed read or conversion makes the whole reading invalid.
- `power_task` (`src/`): task `power`, priority 2, not pinned, one reading per second (`vTaskDelayUntil`), logs and reports every change, and with `POWER_DEBUG_LOG` writes the measured voltages every `POWER_DEBUG_LOG_MS`. The state for the screen is kept in two atomics that the `app` task reads in `refresh_display`.

**Thresholds (`firmware/src/app_config.h`):**

| Constant | Value | Why |
|---|---|---|
| `POWER_MAINS_LOST_MV` / `POWER_MAINS_RESTORED_MV` | 9000 / 10500 | with the adapter the XL4015 output and `sina+` stay far above 9 V (voltages in [WIRING.md](../hardware/WIRING.md)), so 9 V happens only when the adapter is gone; the 1.5 V gap stops flapping around a threshold |
| `POWER_MAINS_LOST_MS` / `POWER_MAINS_RESTORED_MS` | 3000 / 5000 | a loose plug or a dip during the lock pulse does not count; the restore waits longer so a plug that is still moving gives one event, not many |
| `POWER_BATTERY_LOW_MV` / `POWER_BATTERY_OK_MV` | 11800 / 12600 | 12 V lead acid battery: below 11.8 V only about a quarter is left; a full battery alone reads above 12.6 V, a rest after a discharge does not climb back to 12.6 V, so only the adapter charging (rail voltage in [WIRING.md](../hardware/WIRING.md)) clears the state |
| `POWER_BATTERY_LOW_MS` / `POWER_BATTERY_OK_MS` | 30000 / 30000 | a battery sags for a moment during every lock pulse (about 2 A) |
| `POWER_SAMPLE_MS`, `POWER_SAMPLES` | 1000, 16 | 16 reads take well under 1 ms; the middle-half average rejects spikes from the lock coil and the radio |
| `POWER_MAINS_DIVIDER_TOP_OHM`, `POWER_MAINS_DIVIDER_BOTTOM_OHM`, `POWER_BATTERY_DIVIDER_TOP_OHM`, `POWER_BATTERY_DIVIDER_BOTTOM_OHM` | see `app_config.h` | the mounted resistors of each divider, in ohm (measured values if they differ from the nominal ones by more than 1 %); the values are in [WIRING.md](../hardware/WIRING.md) |
| `POWER_MAINS_GAIN`, `POWER_BATTERY_GAIN`, `POWER_MAINS_OFFSET_MV`, `POWER_BATTERY_OFFSET_MV` | `1.0f`, `0` | correction after comparing the log with a multimeter (resistor tolerance, ADC error): volts on the rail = divider volts × gain + offset; how to find them: [POWER_CALIBRATION.md](../../../firmware/POWER_CALIBRATION.md) |
| `POWER_SENSORS_OFF_MV` | 3000 | both lines below this (3 V on the rail, about 0.13 V on the pin) mean the dividers are not wired or the board runs from USB only: no power event is produced and the log says `power sensors look disconnected`, then `power sensors read again`. It needs `POWER_BATTERY_ENABLED` |
| `POWER_ERROR_LIMIT` | 5 | consecutive read errors after which the log says the measurement is failing |
| `POWER_BATTERY_ENABLED` | `true` | on because the battery and its divider on GPIO35 are mounted; needs `POWER_MAINS_ENABLED`. `false` means no battery line, no `BATTERY_LOW` and no sensor check |
| `POWER_DEBUG_LOG`, `POWER_DEBUG_LOG_MS` | `false`, 10000 | development only: `true` writes the measured voltages every 10 s for the multimeter comparison and a warning at start. Back to `false` after the calibration of 15 Dec 2026 |
| `POWER_MAINS_ENABLED` | `true` | on because the divider on GPIO34 is mounted; a board without the divider must set it `false`, a floating pin would report a false `POWER_LOST`. `false` means no `power` task, no power events, no `FARA CURENT` / battery line, and one log line at start (`power monitoring is off`) |

**Events:** `POWER_LOST` and `POWER_RESTORED` on every change of the mains line, `BATTERY_LOW` when the battery becomes low. Each change gives exactly one event, never one per reading. They are new `device_event_type_t` values at the end of the enum, so the NVS journal layout is unchanged (old journals stay valid) and they go through `net_service_report` → `journal_store_add` → the existing drain, exactly like door events: saved in NVS, real time of the change (or the monotonic time, converted at the first sync), `late` when the box is not `ONLINE`, sent in order after a broker outage and deleted only after the PUBACK. JSON (box-wide, no slot, no voltage, contract unchanged): `{"messageId":"…","type":"POWER_LOST","occurredAt":"…","detail":null,"late":false}`. A full journal may drop a power event like a door event; it never pushes out an `OFFLINE_CODE_USED` report. The battery coming back above 12.6 V changes the screen and the log only: the contract has no event for it.

**Safety:**

- The power code has no access to the lock, the state machine, the keypad or the offline check. Lock decisions do not depend on the voltage. In any uncertain state the box stays locked, as before.
- A read error never creates `POWER_LOST` or `POWER_RESTORED`: the last state is kept and a pending change restarts its wait. Each error is logged (`mains reading failed, the power state stays as it was`) and after 5 in a row once as an error (`... failed 5 times in a row ...`); `readings are back` when it recovers.
- The task runs at priority 2, below `input` (6) and `app` (5); a reading takes well under 1 ms. The NVS write of an event happens in the `power` task, not in the `app` task. The task is not in the watchdog: if the ADC ever hung, only the measurement would stop.
- If the ADC or the calibration cannot be set up, the log says `power monitor not started` and the box works without power monitoring.
- At boot the state is "mains present"; a box that starts without mains reports `POWER_LOST` after the wait.

**Logs:** `power: calibration: mains 13.95 V (divider 13.95 V, pin 607 mV, adc 1712); battery 13.38 V (...)` every 10 s, only with `POWER_DEBUG_LOG` (example values, not the mounted ones); `power: mains lost, 0.21 V` then `app: event POWER_LOST` and `journal: event seq N saved`; `power: mains restored, 12.03 V`; `power: battery low, 11.50 V`; `power: battery good again, 13.30 V`.

**Power cost of 240 MHz (not implemented, for the battery stage):** the offline PBKDF2 check needs 240 MHz (about 4 s per code). With Wi-Fi on, the radio dominates the current; the CPU at 240 MHz instead of 160 MHz adds very roughly 10–25 mA at 3.3 V (ESP32 datasheet ranges, NOT MEASURED), a few percent of the box's total draw from the battery. To avoid it, dynamic frequency scaling would need: `CONFIG_PM_ENABLE=y` in `sdkconfig.defaults`; `esp_pm_configure` with `max_freq_mhz = 240`, `min_freq_mhz = 80`, `light_sleep_enable = false` (the keypad is polled every 10 ms, light sleep would add latency); one `esp_pm_lock_create(ESP_PM_CPU_FREQ_MAX, …)` lock in `offline_check.c`, acquired before the boot calibration and every check and released after the result is posted (otherwise the boot cost would be measured at 80 MHz and every check would be refused early); checking that I2C (OLED), SPI (RC522) and the ADC keep working when the APB clock changes (the ESP-IDF drivers take their own locks); and measuring the current on the board before and after. Not done in this stage.

## Tests

`pio test -e native` runs 363 Unity tests in 23 suites on the PC (it needs `gcc`); the last run, on 4 December 2026, passed all of them. The host tests compile the same cJSON and mbedtls sources as the firmware, taken from the pinned ESP-IDF package by `test/native_cjson.py` and `test/native_mbedtls.py` (only base64, PBKDF2, SHA-256 and their helpers, with the small config `test/host_mbedtls_config.h`); the first run on a machine without that package downloads it. The PBKDF2 tests check the RFC 7914 vectors; the test verifiers are derived at run time, no hash is written in the tests.

`pio run -e esp32dev` builds the firmware. After adding a source file to a component, PlatformIO may keep the old CMake configuration (`undefined reference` or `No such file or directory`): run `pio run -e esp32dev -t clean` once.

CI: `.github/workflows/firmware.yml` runs the host tests and the build on every change under `firmware/`. What was checked on the real board is in [BOARD_VERIFICATION.md](BOARD_VERIFICATION.md).

## Status

| Stage | Item | Status |
|---|---|---|
| 1–3 | build, state machine, command guard, drivers, two tasks | IMPLEMENTED; pure logic TESTED LOCALLY; uploaded and checked by hand on the board (state machine, keypad, sensors, relay, lock, `DEGRADED` without network) |
| 4 | OLED | IMPLEMENTED; text and drawing TESTED LOCALLY; VERIFIED on the board (by hand) |
| 5 | serial configuration, Wi-Fi, SNTP, MQTT | IMPLEMENTED; validation, messages, parsing, command decisions, outbox and event pacing TESTED LOCALLY. Run on the board against Mosquitto (1 Dec 2026): scan, status and events arrive, events were late because of a firmware bug. The fix is IMPLEMENTED, TESTED LOCALLY; the flows up to the power monitoring (cards, door events, degraded mode, offline codes, offline journal, resets) were VERIFIED on the board by hand. SNTP as a fallback clock is NOT VERIFIED on the board |
| 5 | TLS to the broker | PLANNED (code path ready, off, no CA provisioning); NOT VERIFIED on the board |
| 6 | RFID (RC522) | IMPLEMENTED; CRC, frames, uid, chip registers (against a simulated chip), debounce, rate limit, message and screens TESTED LOCALLY; SPI, the real module and the card scan flow VERIFIED on the board (by hand) |
| 7a | degraded mode: `SYNC_CODES` stored in NVS, PBKDF2-HMAC-SHA256, constant-time comparison, validity window, local consumption, 8 digit backup codes on the keypad | IMPLEMENTED; parsing, replace rule, save order, verification with the real mbedtls PBKDF2, state machine and screens TESTED LOCALLY; NVS, the offline task, the PBKDF2 time and the whole flow VERIFIED on the board (by hand) |
| 7a | PBKDF2 speed: pad states hashed once, word SHA-256 loop at `-O2`, task priority 1 on core 1 with a pause every 1000 iterations, 240 MHz, time limit and early refusal, dev benchmark | IMPLEMENTED; equality with mbedtls (RFC 7914 and 120,000 iterations), steps, stop, work estimate TESTED LOCALLY; the time on the board (baseline 28.7 s measured, about 3.96 s per derivation measured afterwards) and the watchdog behaviour VERIFIED on the board (by hand); the dev benchmark was not part of the verified flows |
| 7a | 5 offline derivations measured on the board: about 3.96 s each, lockout and lock opening work | VERIFIED on the board (by hand, 2 Dec 2026) |
| 7b | lockout countdown, startup screen `SE PORNESTE...` / `FARA ORA` | IMPLEMENTED; TESTED LOCALLY; VERIFIED on the board (by hand) |
| 7b | offline journal in NVS (`OFFLINE_CODE_USED`, door/key/mode events, used marks), send in order after reconnect, `late` and `previousMode`, status mode held until the mode change is sent | IMPLEMENTED; TESTED LOCALLY; VERIFIED on the board (by hand) |
| 8 | power monitoring, mains line on GPIO34: `POWER_LOST` / `POWER_RESTORED` through the journal, `FARA CURENT` on the idle screen | IMPLEMENTED and enabled (`POWER_MAINS_ENABLED true`, `POWER_DEBUG_LOG false`); TESTED LOCALLY; VERIFIED on the board (owner, 15 Dec 2026), alerts seen in the portal |
| 8 | battery line on GPIO35: `BATTERY_LOW`, `BATERIE SLABA` | IMPLEMENTED and enabled (`POWER_BATTERY_ENABLED true`, limits 11.8 / 12.6 V); logic TESTED LOCALLY; reading and calibration VERIFIED on the board (owner, 15 Dec 2026); the low battery alert NOT TESTED on the board, covered by the automated tests |
| 8 | dynamic frequency scaling for battery operation | PLANNED (described, not implemented) |
| 9.7 | clock from the backend (`TIME`) when SNTP has not answered, kept on the monotonic clock, build date / 2100 / jump back checks; journal of 32 events with conversion of the layout 1 blob; `droppedEvents` on the first event after a loss; NVS space log at boot | IMPLEMENTED; TESTED LOCALLY; NOT VERIFIED on the board; NOT VERIFIED END-TO-END |
| 8 | tamper | PLANNED, sensor not identified |
| dev | backup Wi-Fi network (`wifi2`), the box follows the broker: change after 3 Wi-Fi failures or 60 s without a broker, no periodic return, broker host per network, `.local` through lwIP with the DNS cache cleared at a change, `net primary \| backup \| auto` in RAM; test and development aid | IMPLEMENTED; TESTED LOCALLY; VERIFIED on the board (16 Dec 2026, by hand, IPv4 hosts): boot with the laptop on the hotspot (`ONLINE` at 68 s), openings on the hotspot, laptop back home with the hotspot on (`ONLINE` 63 s after the session was lost). NOT TESTED on the board: hotspot turned off, `net`, `.local` |

## Known limits

- A uid is not a strong secret: many cards can be copied, and some cards and phones use a random uid that cannot be registered.
- Two cards in the field at once are refused, not resolved one by one.
- A bank card or a phone near the reader is read and sent like any card; the backend refuses it and alerts the owner.
- A tap while the box is busy or a tap over the rate limit is lost; the card must be lifted and tapped again.
- A card uid, like a code, sits in the esp-mqtt outbox until the PUBACK or for at most 10 s.
- The SNTP answer is not authenticated; a hostile network could shift the clock used for `expiresAt`.
- The backend `TIME` is as trusted as the broker: with the development broker (anonymous, no ACL) anyone on the network can send a time to a box without SNTP. The checks limit it (not before the build date, not more than 5 minutes back in total), a time pushed forward is accepted. With the production broker only the backend can publish on `commands`.
- An entered code sits in the esp-mqtt outbox until the PUBACK or for at most 10 s.
- SNTP starts once, at the first IP address (IMPLEMENTED 2 Dec 2026, build only, NOT VERIFIED on the board). lwIP still waits a random 0 to 5 s before the first request, and after a request without an answer it retries only after tens of seconds; until then the mode, the events and the snapshot wait.
- The cause of the restart seen in the physical test of 1 December 2026 (about 21:47:33Z) is unknown: NOT VERIFIED.
- `SNTP` uses `pool.ntp.org`. A box on a network without internet but with the broker takes the time from the backend and can become `ONLINE`.
- **Offline clock (decision open):** the ESP32 has no battery-backed clock. After a power loss or reboot without internet **and** without the broker the time is unknown, so every offline code is refused and the guest must wait for the network or the owner. A time from SNTP or from the backend received once since the boot keeps running while the link is down. The contract says the window is checked "after the box clock" but does not say what to do without one. A clock set once by SNTP keeps running from the crystal while the link is down and drifts a little; the backend allows 5 minutes on the reported time.
- **NVS is not encrypted:** the stored verifiers can be read with physical access to the flash, and an 8 digit PIN can then be found by brute force (10^8 PBKDF2 runs). Flash encryption is the fix (optional, not enabled).
- The lockout counter is in RAM: a reboot clears it, so 5 attempts per boot or per 5 minutes.
- The first match stops the search, so the time of a check shows how many codes were tried before the match (not which bytes differ).
- The backend learns about an offline use only when the box reconnects and sends `OFFLINE_CODE_USED`; until then the code stays active in the portal but used on the box.
- **Offline journal limits (32 events):** 32 events and 16 used marks. A long offline period with many door and key events drops the oldest of those (the snapshot at reconnect fixes the state, the history misses them; the box sends how many in `droppedEvents`, which the backend accepts but does not store yet). Events from before the first time of the boot are lost if the box reboots before it gets one. Every event is one NVS write of 4528 bytes (two with its PUBACK); NVS is 24 KB, so the free space must stay above about 9 KB (estimated, check the `nvs entries` line at boot). **Downgrade:** a firmware older than the 32-event journal does not know layout 2, treats the journal as damaged and starts empty, losing the waiting events and the used marks: do not go back to an older firmware while events or marks wait. A full NVS makes the write fail, which refuses offline codes (safe) and keeps door events in RAM only.
- **Timing of a refusal:** a code refused before the PBKDF2 check (no usable code in the window, no time, full log) answers in about 0 ms, a real check takes about 4 s per usable code. A person at the keypad can tell from the delay whether usable codes exist (not which). Not equalized.
- A `SYNC_CODES` with more than 16 codes for this slot or more than 1,000,000 iterations is refused as `invalid` and the backend repeats it at every heartbeat.
- `clear` in the serial console does not remove the code list (separate namespace); a new `device` id makes the stored verifiers useless (the id is part of the password).
- A code typed offline is checked against the list as it was at `#`; a list that arrives during the check is respected when the result comes back (a dropped code does not open).
- The early refusal uses the PBKDF2 cost measured once at boot. A boot measurement slowed down by Wi-Fi start makes it pessimistic (more refusals), never optimistic; the stop at the time limit holds in any case.
- The worst case is a code that matches nothing: every usable code is derived. With the backend default of 3 live backup codes per slot that is about 14 s at the expected speed.
- **Backup Wi-Fi network:** a test and development aid; the main flow was checked on the board with IPv4 hosts. A laptop name with `_` cannot be used as a `.local` host (refused by the validation, not valid in DNS). Both Wi-Fi passwords stay in RAM while the box runs. A change of network takes about 1.5 to 2 minutes when only the broker moved (estimated). Without any broker the box keeps changing network while staying `DEGRADED`. A `.local` host works only if the laptop answers mDNS on that network (Windows firewall, a hotspot that passes multicast); otherwise use the laptop's IPv4 on that network, which some phones change every time the hotspot is turned on. On a hotspot the development broker (anonymous) is open to every device on that hotspot.
- The SHA-256 block of the word variant is project code (about 60 lines, FIPS 180-4), not mbedtls; it is checked only by the host tests against mbedtls and the RFC 7914 vectors.
- 240 MHz raises the current draw; see "PBKDF2 speed" before the battery stage.
- **Power monitoring limits:** without a battery, a box powered from the 12 V chain dies with the adapter and cannot report anything; the backend then raises `DEVICE_OFFLINE` after 90 s, not `POWER_LOST`. The time to `POWER_LOST` is the 3 s wait plus the time the XL4015 output capacitors need to fall under 9 V (not measured). A blown 5 A fuse is not seen (the mains line is measured before it). If the XL4015 output is ever joined to the battery rail without its own diode, the battery holds the mains line up and `POWER_LOST` never comes. The ESP32 ADC is accurate to a few percent only; use the trim after comparing with a multimeter. No voltage is sent to the backend. No event when the battery recovers. A downgrade to an older firmware with a power event still in the journal makes that firmware treat the whole journal as damaged (it does not know the new types) and start empty, losing the used marks: do not downgrade while events wait.
- **Power monitoring, known limits (no contract change):** (1) there is no distinct alert for "running on battery" (FEATURE_AUDIT I6): the owner gets `POWER_LOST` and, later, `BATTERY_LOW`. (2) There is no event when the battery recovers: the screen and the log change, the backend learns nothing. (3) A power event recorded before the clock is known is kept with the monotonic time only; if the board restarts during the outage before SNTP or `TIME` gives it the time, that event is dropped (`event_outbox_drop_untimed`). The box then reports `POWER_LOST` again about 3 s after the restart, with the later time. (4) With the adapter connected the battery line shows the charging voltage of the rail, so a low battery under charge is not seen and a missing battery is not detected. (5) If the router loses power together with the mains, the box cannot send anything; the backend only sees `DEVICE_OFFLINE` with an unknown cause (Last Will or missing presence signal).
