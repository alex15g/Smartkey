# What was checked on the real board

The hardware summary and the parts list are in the [root README](../../../README.md#hardware). This page says what was checked on the one prototype box, and what exists only in tests or with the simulator.

The checks on the board were made by the author, by hand; no automated board run is recorded. The pytest suite for the real board (`tests/hil`) is written but has not been run on the board.

| Checked on the board | Only in tests or with the simulator | Not built yet |
|---|---|---|
| RC522 reader, keypad, OLED, buzzer, door sensor, key sensor, relay, lock (current and voltage measured) | the clock taken from the backend (`TIME`) and SNTP as a fallback | the enclosure |
| codes checked online, staff cards, door and key events, resets without a relay click | the 32-event journal and the conversion of the old journal | a tamper sensor |
| degraded mode with offline codes (about 4 s per PBKDF2 check, measured), lockout, the offline journal sent after reconnecting | the low battery alert (`BATTERY_LOW`, `BATERIE SLABA`): not tested on the board, covered by the automated tests | |
| power monitoring (stage 8): calibration, `POWER_LOST` / `POWER_RESTORED`, opening and boot on the battery alone (15 Dec 2026, details below) | TLS in the firmware (code present, switched off) | |
| | the pytest suite for the real board (written, not run) | |
| backup Wi-Fi network (stage dev, 16 Dec 2026, details below): the box follows the laptop to the phone hotspot and back, with the router on | the backup network parts not run on the board: hotspot turned off, the `net` command, `.local` hosts | |

## Power monitoring (stage 8), 15 Dec 2026

Checked by the owner, by hand, with the final supply (adapter, XL4015, D1, battery, LM2596 on VIN) and `POWER_DEBUG_LOG` on during the test (back to `false` afterwards). The mounted values are in [WIRING.md](../hardware/WIRING.md).

| Check | Result |
|---|---|
| calibration, mains line | log about 14.0 V, multimeter 14.06 V |
| calibration, battery line | log about 13.55 V (moves between 13.3 and 13.8 V), multimeter 13.42 V |
| calibration decision | gain stays 1.0 on both lines, offset 0; no 100 nF capacitors (optional later, if the battery reading must be steadier) |
| adapter unplugged | `POWER_LOST` about 7 s after unplugging (3 s wait plus about 4 s for `xl+` to fall), so no discharge resistor is needed; `FARA CURENT` on the OLED; the alert reached the portal |
| adapter plugged back | `POWER_RESTORED` about 5 s after; the alert reached the portal |
| opening with a card on the battery alone | works, no battery low, no reset |
| boot on the battery alone (VIN, no USB) | `FARA CURENT` after about 3 s, opening works, the return to the adapter works |
| 10 openings in a row | coil, lugs, D1 and XL4015 only slightly warm |
| low battery with an adjustable bench supply | NOT TESTED on the board, covered by the automated tests (`test_power_monitor`) |

## Backup Wi-Fi network (test and development aid), 16 Dec 2026

Checked by the owner with the assistant reading the serial log, USB power only. Laptop (backend, portal, Mosquitto in Docker) moved between the home Wi-Fi and an iPhone hotspot (2.4 GHz compatibility on); the home router stayed on the whole time. Broker hosts were IPv4 addresses, see the open points.

| Check | Result |
|---|---|
| home, new firmware, no backup yet | `ONLINE` about 4 s after boot (about 20 s on the first boot after the upload, one handshake retry at rssi -78); portal, card and code open |
| boot with the laptop on the hotspot | home Wi-Fi up, no broker; `no broker for 60 s, trying the backup network` at 63.7 s, `connected to the backup network` at 67.7 s, `mqtt: connected` and `ONLINE` at 67.8 s |
| openings on the hotspot | portal, card and an arrival code open (`UNLOCK command: ok`); the refused codes of the session were backend decisions (cancelled reservation, arrival window not open yet, departure code before check-in), not network faults |
| laptop back home, hotspot left on | `No PING_RESP` 576 s, `mode ONLINE -> DEGRADED`; `no broker for 60 s, trying the primary network` 60 s later, `connected to the primary network` and `ONLINE` 63 s after the session was lost; a portal opening works right after |
| not run on the board | laptop moved to the hotspot while the box was running (only after a boot, same 60 s rule), hotspot turned off, `net primary / backup / auto`, `.local` hosts |

Open points:

- the laptop name `alex_g` has an underscore, which the firmware refuses in a host name (and DNS does not allow), and the Windows mDNS responder was not seen on UDP 5353; `.local` needs a laptop name without `_` and a check of the mDNS responder.
- after the console `reboot` (software reset) the OLED once did not answer (`no oled (ESP_ERR_TIMEOUT)`); unplugging the USB cable fixed it. Not related to the backup network, not investigated.

Related documents: [FIRMWARE.md](FIRMWARE.md) (what the firmware does and its limits), [tests/hil/README.md](../../../tests/hil/README.md) (the board suite) and [tests/hil/MANUAL_ROUND.md](../../../tests/hil/MANUAL_ROUND.md) (the manual round).
