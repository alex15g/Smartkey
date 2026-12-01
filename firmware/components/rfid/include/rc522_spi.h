#ifndef RC522_SPI_H
#define RC522_SPI_H

#include "driver/gpio.h"
#include "esp_err.h"
#include "rc522.h"

typedef struct {
    gpio_num_t ss;
    gpio_num_t rst;
    gpio_num_t sck;
    gpio_num_t miso;
    gpio_num_t mosi;
} rc522_pins_t;

//prepares vspi and the reset pin, succeeds without a module too
esp_err_t rc522_spi_start(const rc522_pins_t *pins);

//pulse on the rst pin, works even when the chip lost its state
void rc522_spi_hard_reset(void);

const rc522_bus_t *rc522_spi_bus(void);

#endif
