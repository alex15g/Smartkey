# smartkey wiring reference

full wiring of the key box prototype (esp32 devkit, 30 pins). pins match `firmware/components/board/include/board_pins.h`. status of each part is in `HARDWARE.md`. values below were measured on the real assembly.

## safety rules

1. unplug the 19.5 v adapter from the wall before wires are moved or added. then remove the battery fuse or the red battery lug. to start again, do the reverse: battery first, adapter last.
2. never connect usb and vin at the same time. with the "5v lm" wire on vin, unplug usb. with usb connected, take the "5v lm" wire off vin.
3. the 12 v side and the esp32 share one ground: `minus` is joined to the esp32 gnd through the lm2596 (out- to the esp32 gnd). the lock current goes from `inc+` through the lock to `minus` and does not use the esp32 gnd pins.
4. the rc522 runs on 3.3 v only. 5 v damages it.
5. every wire in the 12 v circuit is clamped in a wago or a screw terminal, never twisted around a pin.
6. never connect a divider middle point to a gpio before the multimeter shows about 0.6 v on it. the pin accepts 3.3 v at most.
7. the lock does not work without the battery: the adapter alone cannot give the pulse current (see "adapter limit").

## power circuit

```
adapter 19.5 v -> xl4015 (cv 14.05 v, cc 1.16 a) -> node xl+ -> d1 1n5402 -> node sina+
node sina+ -> 5 a fuse (battery, 10-15 cm from the battery) -> battery +
node sina+ -> 5 a fuse (lock) -> relay com
relay no -> node inc+ -> lock red wire
lock black wire -> node minus
node sina+ -> lm2596 in+ , node minus -> lm2596 in-
battery - -> node minus
```

### wago nodes

| node | what is clamped in it |
|:--|:--|
| xl+ | xl4015 out+, d1 anode, wire of the mains divider |
| sina+ | d1 cathode (band), lock fuse holder (toward relay com), lm2596 in+, wire of the battery divider, battery fuse holder |
| inc+ | relay no, lock red wire, 1n5408 cathode (band) |
| minus | xl4015 out-, lock black wire, 1n5408 anode, lm2596 in-, battery - |

### connections

| from | to | notes |
|:--|:--|:--|
| adapter + | xl4015 in+ | stripped cut cable, clamped |
| adapter - | xl4015 in- | |
| xl4015 out+ | node xl+ | |
| xl4015 out- | node minus | |
| node xl+ | d1 anode | d1 = 1n5402, band toward sina+. measured drop 0.3-0.6 v |
| d1 cathode | node sina+ | |
| node sina+ | lock fuse (5 a), then relay com | |
| relay no | node inc+ | nc stays empty |
| node inc+ | lock red wire | |
| lock black wire | node minus | |
| 1n5408 (flyback) | across inc+ and minus | band toward inc+. mandatory, protects the relay contacts and the circuit |
| battery + | 5 a standard car fuse, then node sina+ | fuse 10-15 cm from the battery. no diode in series |
| battery - | node minus | |

### xl4015 settings

| setting | value | why |
|:--|:--|:--|
| output voltage (cv) | about 14.05 v, set with a multimeter | sina+ ends at about 13.3-13.5 v after the d1 drop. this is at the lower edge of the float range of the battery (13.5-13.8 v) and well below the cycle charge (14.4-15 v). after about one hour of charging it is checked and adjusted from the xl4015 to about 13.45-13.5 v measured on sina+ (not done yet) |
| current limit (cc) | 1.16 a | limits the charging current of the battery. the battery label asks for an initial current below 1.5 a |

### battery

lead acid 12 v 5 ah (BAT-LEAD-12V5AH-WL). float 13.5-13.8 v, cycle 14.4-15 v. lugs 4.8 mm.

### measured voltages

| point | with adapter | battery only |
|:--|:--|:--|
| node xl+ | 14.05 v | 0 v (falls slowly, the xl4015 capacitors discharge through the mains divider) |
| node sina+ | about 13.3-13.47 v | about 12.8 v |
| lm2596 out (vin) | 4.96-5.01 v | 4.97 v (sina+ at 12.8 v) |

### adapter limit

the lock coil measures 6.1 ohm in circuit (about 2.1 a during a pulse). with cc at 1.16 a, the adapter alone cannot open the lock: the pulse current also comes from the battery. without the battery the lock does not work. the battery is charged between pulses.

### lock

the lock is fail-secure: without power it stays locked. a pulse of at most 1-2 s releases it. the lock now sees the sina+ voltage (about 13.3-13.5 v with adapter, about 12.8 v on battery), more than the 11.8 v of the old measurement. heating test with the new voltage (15 dec 2026): 10 openings in a row, coil only slightly warm. if the coil ever gets hot, a 1n5402 in series from the relay to the lock stays an option.

## relay module (kit relay, pins s / + / -)

| relay pin | connects to | notes |
|:--|:--|:--|
| s | esp32 gpio4 | plus a 10 kohm resistor from s to gnd, keeps the relay off during boot and reset |
| + | esp32 vin (5 v) | same 5 v as the "5v lm" wire |
| - | esp32 gnd | |
| com / no / nc | see the power circuit | com from the lock fuse, no to node inc+, nc stays empty |

the module is active high (on-board transistor). firmware: `RELAY_ACTIVE_LOW false`. the older hw-307 relay (active low) is not used: 3.3 v does not switch it off and its floating input measures 4.07 v, above the esp32 limit.

## esp32 power

| stage | how |
|:--|:--|
| development | usb cable from the laptop, "5v lm" wire off vin. the relay takes 5 v from vin, which gets it from usb |
| final box | lm2596 in+ from node sina+, in- from node minus, set to 5.0 v (measured 4.96-5.01 v). out- to esp32 gnd (common ground). out+ to vin on a separate wire, called "5v lm". usb unplugged |

usb and vin are never connected at the same time. the "5v lm" wire is removed when usb is connected.

## voltage dividers

each divider: 220 kohm from the line to the middle point, 10 kohm from the middle point to gnd. ratio (220 + 10) / 10 = 23. no 100 nf capacitor mounted: not needed after the board test of 15 dec 2026 (gain 1.0 kept on both lines); optional later, only if the battery reading must be steadier.

no discharge resistor on the xl4015 output: not needed after the board test of 15 dec 2026, xl+ falls under 9 v in about 4 s after the adapter is unplugged (`POWER_LOST` about 7 s after).

| divider | top wire from | middle point to | measured |
|:--|:--|:--|:--|
| mains | node xl+ (before d1, so it sees the missing adapter) | gpio34 | 0.60 v at 14.05 v |
| battery | node sina+ | gpio35 | 0.58 v at 13.47 v |

with the adapter connected, the battery divider shows the charging voltage on sina+, not the real battery voltage. the real battery level shows only on battery power.

## keypad 4x3

| wire (left to right) | function | esp32 | note |
|:--|:--|:--|:--|
| 1 | row 1 | gpio32 | |
| 2 | row 2 | gpio33 | |
| 3 | row 3 | gpio25 | |
| 4 | row 4 | gpio14 | |
| 5 | column 1 | gpio13 | |
| 6 | column 2 | gpio17 | printed tx2 on the board |
| 7 | column 3 | gpio16 | printed rx2 on the board |

layout: `1 2 3 / 4 5 6 / 7 8 9 / * 0 #`. wires 1-7 are counted from left to right, with the keypad facing you and the connector at the bottom.

the order was found with multimeter continuity measurements. wire 4 (row 4) was identified by elimination, so check it before connecting: key `*` must give continuity between wires 4 and 5, key `#` between wires 4 and 7.

safety: connect the keypad with the adapter unplugged and the esp32 powered only through usb.

## oled (i2c)

| oled pin | esp32 |
|:--|:--|
| vcc | 3v3 |
| gnd | gnd |
| sda | gpio21 |
| scl | gpio22 |

## rfid rc522 (spi)

| rc522 pin | esp32 |
|:--|:--|
| 3.3v | 3v3 (not 5 v) |
| gnd | gnd |
| sda (ss) | gpio5 |
| sck | gpio18 |
| mosi | gpio23 |
| miso | gpio19 |
| rst | gpio15 |
| irq | not connected |

## sensors and buzzer

| part | wire 1 | wire 2 | reading |
|:--|:--|:--|:--|
| door sensor | gpio27 | gnd | closed contact (low) = door closed |
| key sensor (micro-switch) | gpio26 (no) | gnd (com) | pressed (low) = key in the box. nc stays empty |
| active buzzer | + to gpio2 | - to gnd | high = on. gpio2 must not be pulled high at boot |
| tamper | undecided | | not connected yet, the black cylinders from the kit are unidentified |

sensors need no external resistor: the pins use the internal pull-up.

## all esp32 pins

| gpio | use | gpio | use |
|:--|:--|:--|:--|
| 2 | buzzer | 22 | oled scl |
| 4 | relay (s) | 23 | rfid mosi |
| 5 | rfid ss | 25 | keypad row 3 |
| 13 | keypad column 1 | 26 | key sensor |
| 14 | keypad row 4 | 27 | door sensor |
| 15 | rfid rst | 32 | keypad row 1 |
| 16 | keypad column 3 (rx2) | 33 | keypad row 2 |
| 17 | keypad column 2 (tx2) | 34 | mains voltage (divider from xl+) |
| 18 | rfid sck | 35 | battery voltage (divider from sina+) |
| 19 | rfid miso | vin | 5 v from lm2596 ("5v lm"), relay + |
| 21 | oled sda | 3v3 | oled and rc522 |
|  |  | gnd | common ground, joined to node minus through the lm2596 |

## still to add

| part | how it connects |
|:--|:--|
| enclosure | wooden prototype: lock body on the fixed part, striker plate on the lid |
| 100 nf capacitors | optional, not needed after the board test of 15 dec 2026; if ever added: from each divider middle point to gnd, close to the esp32 pin |
| tamper sensor | undecided |
