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

Related documents: [FIRMWARE.md](FIRMWARE.md) (what the firmware does and its limits), [tests/hil/README.md](../../../tests/hil/README.md) (the board suite) and [tests/hil/MANUAL_ROUND.md](../../../tests/hil/MANUAL_ROUND.md) (the manual round).
