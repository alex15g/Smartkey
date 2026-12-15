# What was checked on the real board

The hardware summary and the parts list are in the [root README](../../../README.md#hardware). This page says what was checked on the one prototype box, and what exists only in tests or with the simulator.

The checks on the board were made by the author, by hand; no automated board run is recorded. The pytest suite for the real board (`tests/hil`) is written but has not been run on the board.

| Checked on the board | Only in tests or with the simulator | Not built yet |
|---|---|---|
| RC522 reader, keypad, OLED, buzzer, door sensor, key sensor, relay, lock (current and voltage measured) | the clock taken from the backend (`TIME`) and SNTP as a fallback | LM2596 supply and the battery |
| codes checked online, staff cards, door and key events, resets without a relay click | the 32-event journal and the conversion of the old journal | the enclosure |
| degraded mode with offline codes (about 4 s per PBKDF2 check, measured), lockout, the offline journal sent after reconnecting | power monitoring and the low battery alert (dividers mounted, `POWER_MAINS_ENABLED` and `POWER_BATTERY_ENABLED` are `true`, implemented and not tested on the board) | a tamper sensor |
| | TLS in the firmware (code present, switched off) | |
| | the pytest suite for the real board (written, not run) | |

Related documents: [FIRMWARE.md](FIRMWARE.md) (what the firmware does and its limits), [tests/hil/README.md](../../../tests/hil/README.md) (the board suite) and [tests/hil/MANUAL_ROUND.md](../../../tests/hil/MANUAL_ROUND.md) (the manual round).
