#include "rc522_spi.h"

#include "driver/spi_master.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"

//vspi
#define SPI_HOST_ID SPI3_HOST
//far below the 10 mhz limit, the wires are long and the lock coil is close
#define SPI_CLOCK_HZ 1000000
#define RESET_LOW_MS 2
#define RESET_START_MS 50

static gpio_num_t rst_pin;
static spi_device_handle_t spi;

static esp_err_t start_reset_pin(gpio_num_t pin) {
    rst_pin = pin;
    gpio_set_level(pin, 1);
    const gpio_config_t io = {
        .pin_bit_mask = 1ULL << pin,
        .mode = GPIO_MODE_OUTPUT,
        .pull_up_en = GPIO_PULLUP_DISABLE,
        .pull_down_en = GPIO_PULLDOWN_DISABLE,
        .intr_type = GPIO_INTR_DISABLE,
    };
    return gpio_config(&io);
}

esp_err_t rc522_spi_start(const rc522_pins_t *pins) {
    esp_err_t err = start_reset_pin(pins->rst);
    if (err != ESP_OK) {
        return err;
    }
    const spi_bus_config_t bus_cfg = {
        .mosi_io_num = pins->mosi,
        .miso_io_num = pins->miso,
        .sclk_io_num = pins->sck,
        .quadwp_io_num = -1,
        .quadhd_io_num = -1,
    };
    err = spi_bus_initialize(SPI_HOST_ID, &bus_cfg, SPI_DMA_DISABLED);
    if (err != ESP_OK) {
        return err;
    }
    const spi_device_interface_config_t dev_cfg = {
        .mode = 0,
        .clock_speed_hz = SPI_CLOCK_HZ,
        .spics_io_num = pins->ss,
        .queue_size = 1,
    };
    return spi_bus_add_device(SPI_HOST_ID, &dev_cfg, &spi);
}

void rc522_spi_hard_reset(void) {
    gpio_set_level(rst_pin, 0);
    vTaskDelay(pdMS_TO_TICKS(RESET_LOW_MS));
    gpio_set_level(rst_pin, 1);
    vTaskDelay(pdMS_TO_TICKS(RESET_START_MS));
}

//address byte and one data byte
static bool transfer(uint8_t address, uint8_t value, uint8_t *received) {
    spi_transaction_t t = {
        .flags = SPI_TRANS_USE_TXDATA | SPI_TRANS_USE_RXDATA,
        .length = 16,
        .tx_data = {address, value},
    };
    if (spi_device_polling_transmit(spi, &t) != ESP_OK) {
        return false;
    }
    if (received != NULL) {
        *received = t.rx_data[1];
    }
    return true;
}

static bool bus_write(uint8_t address, uint8_t value) {
    return transfer(address, value, NULL);
}

static bool bus_read(uint8_t address, uint8_t *value) {
    return transfer(address, 0, value);
}

static void bus_delay_ms(uint32_t ms) {
    vTaskDelay(pdMS_TO_TICKS(ms));
}

const rc522_bus_t *rc522_spi_bus(void) {
    static const rc522_bus_t bus = {.write = bus_write, .read = bus_read, .delay_ms = bus_delay_ms};
    return &bus;
}
