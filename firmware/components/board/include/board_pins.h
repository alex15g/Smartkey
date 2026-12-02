#ifndef BOARD_PINS_H
#define BOARD_PINS_H

#include "driver/gpio.h"

//esp32 devkit with 30 pins, same wiring as the bring-up project

#define PIN_DOOR GPIO_NUM_27
#define PIN_KEY GPIO_NUM_26

#define PIN_OLED_SDA GPIO_NUM_21
#define PIN_OLED_SCL GPIO_NUM_22

#define PIN_KEYPAD_ROW_1 GPIO_NUM_32
#define PIN_KEYPAD_ROW_2 GPIO_NUM_33
#define PIN_KEYPAD_ROW_3 GPIO_NUM_25
#define PIN_KEYPAD_ROW_4 GPIO_NUM_14
#define PIN_KEYPAD_COL_1 GPIO_NUM_13
#define PIN_KEYPAD_COL_2 GPIO_NUM_17
#define PIN_KEYPAD_COL_3 GPIO_NUM_16

//rc522 on vspi, irq not connected
#define PIN_RFID_SS GPIO_NUM_5
#define PIN_RFID_RST GPIO_NUM_15
#define PIN_RFID_SCK GPIO_NUM_18
#define PIN_RFID_MISO GPIO_NUM_19
#define PIN_RFID_MOSI GPIO_NUM_23

#define PIN_BUZZER GPIO_NUM_2
#define PIN_RELAY GPIO_NUM_4

//supply voltage through a 220 kohm / 10 kohm divider, input only pins of adc1 (adc2 belongs to wifi)
//never connect 12 v straight to these pins
#define PIN_POWER_MAINS GPIO_NUM_34
#define PIN_POWER_BATTERY GPIO_NUM_35

#endif
