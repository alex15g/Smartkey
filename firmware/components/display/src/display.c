#include "display.h"

#include "driver/i2c_master.h"
#include "esp_lcd_io_i2c.h"
#include "esp_lcd_panel_ops.h"
#include "esp_lcd_panel_ssd1306.h"
#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"

#define OLED_ADDRESS 0x3C
#define OLED_CLOCK_HZ 400000
#define PROBE_TIMEOUT_MS 100
#define RETRY_DELAY_MS 5000
#define DISPLAY_TASK_STACK 4096
//below the app and input tasks, drawing can always wait
#define DISPLAY_TASK_PRIORITY 2

static const char *TAG = "display";

static display_config_t config;
static QueueHandle_t view_queue;
static canvas_t canvas;

static esp_err_t panel_create(esp_lcd_panel_handle_t *panel) {
    const i2c_master_bus_config_t bus_cfg = {
        .i2c_port = I2C_NUM_0,
        .sda_io_num = config.sda,
        .scl_io_num = config.scl,
        .clk_source = I2C_CLK_SRC_DEFAULT,
        .glitch_ignore_cnt = 7,
        .flags.enable_internal_pullup = true,
    };
    i2c_master_bus_handle_t bus;
    esp_err_t err = i2c_new_master_bus(&bus_cfg, &bus);
    if (err != ESP_OK) {
        return err;
    }
    err = i2c_master_probe(bus, OLED_ADDRESS, PROBE_TIMEOUT_MS);
    if (err != ESP_OK) {
        return err;
    }

    const esp_lcd_panel_io_i2c_config_t io_cfg = {
        .dev_addr = OLED_ADDRESS,
        .scl_speed_hz = OLED_CLOCK_HZ,
        .control_phase_bytes = 1,
        .dc_bit_offset = 6,
        .lcd_cmd_bits = 8,
        .lcd_param_bits = 8,
    };
    esp_lcd_panel_io_handle_t io;
    err = esp_lcd_new_panel_io_i2c(bus, &io_cfg, &io);
    if (err != ESP_OK) {
        return err;
    }

    esp_lcd_panel_ssd1306_config_t ssd1306_cfg = {.height = CANVAS_HEIGHT};
    const esp_lcd_panel_dev_config_t panel_cfg = {
        .reset_gpio_num = -1,
        .bits_per_pixel = 1,
        .vendor_config = &ssd1306_cfg,
    };
    return esp_lcd_new_panel_ssd1306(io, &panel_cfg, panel);
}

static esp_err_t panel_draw(esp_lcd_panel_handle_t panel) {
    return esp_lcd_panel_draw_bitmap(panel, 0, 0, CANVAS_WIDTH, CANVAS_HEIGHT, canvas.data);
}

static esp_err_t panel_setup(esp_lcd_panel_handle_t panel) {
    esp_err_t err = esp_lcd_panel_init(panel);
    if (err == ESP_OK) {
        //usual orientation of the 0.96 inch modules, pins on top
        err = esp_lcd_panel_mirror(panel, true, true);
    }
    if (err == ESP_OK) {
        //the panel memory holds noise after power-up
        canvas_clear(&canvas);
        err = panel_draw(panel);
    }
    if (err == ESP_OK) {
        err = esp_lcd_panel_disp_on_off(panel, true);
    }
    return err;
}

//the drivers log every failed transfer, one warning of our own is enough
static void mute_driver_logs(void) {
    esp_log_level_set("i2c.master", ESP_LOG_NONE);
    esp_log_level_set("lcd_panel.io.i2c", ESP_LOG_NONE);
    esp_log_level_set("lcd_panel.ssd1306", ESP_LOG_NONE);
}

//noise from the lock coil can break one transfer, so a lost panel is set up again
static void panel_recover(esp_lcd_panel_handle_t panel) {
    ESP_LOGW(TAG, "oled stopped answering, retrying in the background");
    mute_driver_logs();
    while (panel_setup(panel) != ESP_OK) {
        vTaskDelay(pdMS_TO_TICKS(RETRY_DELAY_MS));
    }
    ESP_LOGI(TAG, "oled is back");
}

static void display_task(void *arg) {
    (void)arg;
    esp_lcd_panel_handle_t panel;
    esp_err_t err = panel_create(&panel);
    if (err == ESP_OK) {
        err = panel_setup(panel);
    }
    if (err != ESP_OK) {
        ESP_LOGW(TAG, "no oled (%s), running without display", esp_err_to_name(err));
        vTaskDelete(NULL);
        return;
    }
    ESP_LOGI(TAG, "oled ready");
    screen_view_t view;
    for (;;) {
        xQueueReceive(view_queue, &view, portMAX_DELAY);
        screen_view_render(&view, &canvas);
        while (panel_draw(panel) != ESP_OK) {
            panel_recover(panel);
            screen_view_render(&view, &canvas);
        }
    }
}

esp_err_t display_start(const display_config_t *cfg) {
    if (cfg == NULL) {
        return ESP_ERR_INVALID_ARG;
    }
    config = *cfg;
    view_queue = xQueueCreate(1, sizeof(screen_view_t));
    if (view_queue == NULL) {
        return ESP_ERR_NO_MEM;
    }
    if (xTaskCreate(display_task, "display", DISPLAY_TASK_STACK, NULL, DISPLAY_TASK_PRIORITY, NULL) != pdPASS) {
        return ESP_ERR_NO_MEM;
    }
    return ESP_OK;
}

void display_show(const screen_view_t *view) {
    if (view_queue != NULL) {
        xQueueOverwrite(view_queue, view);
    }
}
