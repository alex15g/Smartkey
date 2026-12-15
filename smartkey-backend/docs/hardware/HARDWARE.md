# SmartKey – hardware

Description of the prototype key box hardware (H-4). Status words: VERIFIED (checked on the board), NOT VERIFIED (built or written, not checked on the board), PLANNED (not built). Values below come from the project owner's bench work. Verified on the board by the owner: the RC522 reader, keypad, OLED, buzzer, door sensor, key sensor, relay and lock. The power assembly (XL4015, D1, battery, LM2596, dividers) is mounted and measured with a multimeter by the owner. Not verified: the firmware reading of GPIO34 and GPIO35 (`POWER_*_ENABLED` are still `false`), see "Status".

[WIRING.md](WIRING.md) is the single source for every connection, pin, wago node and measured voltage. This page keeps the status of each part, the behaviour of the lock and the relay, the rules for the voltage measurement and the tests still to do.

## Pin map

All pins (ESP32 DevKit, 30 pins) are in the table "all esp32 pins" of [WIRING.md](WIRING.md); they match `firmware/components/board/include/board_pins.h`.

## Power

Connections, wago nodes and measured voltages: [WIRING.md](WIRING.md). Summary:

- 19.5 V adapter → XL4015 (CV about 14.05 V, CC 1.16 A) → diode D1 → `sina+` rail, about 13.3–13.47 V with the adapter and about 12.8 V on the battery alone.
- Battery 12 V 5 Ah lead acid with a 5 A fuse, directly on `sina+`. The adapter alone cannot open the lock (CC 1.16 A against about 2.1 A in a pulse), so without the battery the lock does not work.
- `sina+` is at the lower edge of the battery float range (13.5–13.8 V). After about one hour of charging it is checked and the XL4015 is adjusted to about 13.45–13.5 V measured on `sina+` (NOT done yet).
- LM2596 at 5.0 V from `sina+` feeds the ESP32 VIN and the relay module, measured 4.96–5.01 V with the adapter and 4.97 V with `sina+` at 12.8 V. Its OUT- joins the ESP32 GND (common ground).
- Do not connect USB and VIN at the same time.
- Stop order: first the adapter from the wall, then the battery fuse or the red lug. Start order: the reverse.

## Lock

- COMRESI 12 V electromagnetic lock, fail-secure (locked without current); a pulse of 1–2 s at most releases it.
- Coil no polarity. Resistance 5.7–5.8 ohm measured directly on the coil, 6.1 ohm measured in the circuit (between `inc+` and `minus`, wires and wago nodes included).
- Measured at the old 12 V supply: 11.8 V on the coil during a pulse, about 2.1 A, no heating after 10 pulses of 1 s, stays locked after power is removed and restored.
- New supply: the coil now sees the `sina+` voltage, about 13.3–13.5 V with the adapter and about 12.8 V on the battery alone, more than the old 11.8 V. The heating test (10 pulses of 1 s) at the new voltage is NOT done yet. If the coil gets warm, a 1N5402 in series between the relay and the lock stays an option.
- Status: verified manually by the user at 12 V; to check again at the new voltage.

## Relay

- Kit module 5 V (Tongling JQC-3FF-S-Z, pins S / + / -, transistor on the board), active HIGH, driven directly from 3.3 V (firmware config `RELAY_ACTIVE_LOW false`).
- The HW-307 module (active LOW) was rejected: 3.3 V does not switch it off, and its input left floating measures 4.07 V, above the 3.6 V limit of the ESP32. At power-up or reset it could have opened the lock.
- Power-up and reset without a relay click: tested by the user with a test sketch, and verified on the board with the firmware (resets) by the owner.

## Voltage measurement (stage 8)

Firmware side: [FIRMWARE.md](../firmware/FIRMWARE.md), "Power monitoring". Status: both dividers are mounted and measured with a multimeter by the owner. The firmware reading is NOT VERIFIED (`POWER_MAINS_ENABLED` and `POWER_BATTERY_ENABLED` are still `false`, no log yet).

### Rules

1. **Never connect 12 V (or the 19.5 V adapter) directly to an ESP32 pin.** The pin may see at most 3.3 V; the divider brings 14 V down to about 0.6 V.
2. The pin gets connected **last**, only after the multimeter shows about 0.6 V on the middle point of the divider.
3. If the two resistors are swapped (10 kohm on top, 220 kohm at the bottom), the middle point is about **13 V** and the ESP32 pin is destroyed. The multimeter check catches this.
4. The 12 V side and the ESP32 share one ground: `minus` is joined to the ESP32 GND through the LM2596. The lock current does not flow through the ESP32 GND pins. This replaces the old WIRING.md rule that the 12 V side was not connected to the ESP32 GND.

### Dividers

Two dividers, 220 kohm on top and 10 kohm at the bottom, ratio 23, one per line: mains from `xl+` (before D1) to GPIO34 and battery from `sina+` to GPIO35. Measured values (0.60 V on GPIO34 at 14.05 V, 0.58 V on GPIO35 at 13.47 V), the 100 nF note and what the battery divider shows with the adapter connected are in the "voltage dividers" section of [WIRING.md](WIRING.md).

```
rail + ---[ 220 kohm ]---+--- M (middle point) ---> GPIO34 (mains) / GPIO35 (battery)
                         |
                     [ 10 kohm ]
                         |
rail - (G) --------------+---------------------> ESP32 GND
```

- Current through a divider: 14 V / 230 kohm ≈ 61 µA.
- Resistors of 1 % if available; with 5 % parts use the firmware trim after comparing with the multimeter.
- With the adapter unplugged the XL4015 output capacitors discharge only through the mains divider (230 kohm), so the mains value falls slowly. If that takes more than about 5 s, see the discharge resistor note in [POWER_CALIBRATION.md](../../../firmware/POWER_CALIBRATION.md).

### Tests still to do on the board (NOT VERIFIED)

1. Multimeter: M to G about 0.60 V on the mains divider and about 0.58 V on the battery divider (already done by the owner), then connect M to GPIO34 / GPIO35 with the adapter unplugged.
2. Set `POWER_MAINS_ENABLED true` and `POWER_BATTERY_ENABLED true` in `app_config.h`, and `POWER_DEBUG_LOG true` for calibration. Rebuild, upload (USB and VIN never together), follow [POWER_CALIBRATION.md](../../../firmware/POWER_CALIBRATION.md).
3. Compare the log with the multimeter and set the trim if they differ by more than about 2 %.
4. Unplug the adapter: `POWER_LOST` within a few seconds after the mains value falls under 9 V, `FARA CURENT` on the OLED, the box stays locked, the battery value stays near 12.8 V. If the mains value stays near the battery level, the measuring point is wrong (it must be before D1).
5. Plug the adapter back: `POWER_RESTORED` after about 5 s. A dip shorter than about 1 s gives no event.
6. Low battery without discharging a real battery: replace the battery with an adjustable bench supply, lower it to 10.8 V: after 30 s `BATTERY_LOW` and `BATERIE SLABA` on the OLED. Raise it to 12.0 V: the line disappears, no event.
7. Lock pulses on battery: no `BATTERY_LOW` from the short sag.
8. Measure the current of the whole box from the battery (idle, during an offline check) to estimate the hours on battery.

## Later

- 100 nF capacitors on the divider middle points (optional).
- Tamper sensor (not identified yet).
- The box: wooden prototype, lock on the body and strike plate on the lid.

## Status

| Item | Status |
|---|---|
| Lock behaviour and current | VERIFIED on the board (owner); current measured manually |
| Relay module at 3.3 V | VERIFIED on the board (owner; test sketch and firmware) |
| Relay behaviour at power-up and reset with the firmware | VERIFIED on the board (owner) |
| Door sensor, key sensor, keypad, buzzer with the firmware | VERIFIED on the board (owner) |
| RC522 reader | VERIFIED on the board (owner) |
| XL4015 (CV about 14.05 V, CC 1.16 A), D1, `sina+` rail | mounted and measured with a multimeter (owner) |
| Battery 12 V 5 Ah with its 5 A fuse | mounted and measured with a multimeter (owner) |
| LM2596 at 5.0 V, common ground | mounted and measured with a multimeter (owner) |
| Mains voltage divider on GPIO34 | mounted and measured with a multimeter (owner); firmware reading NOT VERIFIED in firmware (flag `false`, no log) |
| Battery voltage divider on GPIO35 | mounted and measured with a multimeter (owner); firmware reading NOT VERIFIED in firmware (flag `false`, no log) |
| Lock heating at the new voltage (about 13.3–13.5 V) | NOT VERIFIED, test of 10 pulses of 1 s not done yet |
| XL4015 adjustment to about 13.45–13.5 V on `sina+` after one hour of charging | NOT done yet |
| OLED | VERIFIED on the board (owner) |
| Tamper sensor | PLANNED, sensor not identified |
