#include "power_adc.h"

#include "esp_adc/adc_cali.h"
#include "esp_adc/adc_cali_scheme.h"
#include "esp_adc/adc_oneshot.h"

//2.5 db reads about 0.1 to 1.25 v: 0.39 v (9 v) to 0.85 v (19.5 v adapter) sit in its most linear part
#define POWER_ADC_ATTEN ADC_ATTEN_DB_2_5
//used only when the chip has no calibration in its efuses
#define POWER_ADC_DEFAULT_VREF_MV 1100

static adc_oneshot_unit_handle_t unit;
static adc_cali_handle_t cali;

esp_err_t power_adc_init(void) {
    const adc_oneshot_unit_init_cfg_t unit_cfg = {
        .unit_id = ADC_UNIT_1,
        .ulp_mode = ADC_ULP_MODE_DISABLE,
    };
    esp_err_t err = adc_oneshot_new_unit(&unit_cfg, &unit);
    if (err != ESP_OK) {
        return err;
    }
    const adc_cali_line_fitting_config_t cali_cfg = {
        .unit_id = ADC_UNIT_1,
        .atten = POWER_ADC_ATTEN,
        .bitwidth = ADC_BITWIDTH_DEFAULT,
        .default_vref = POWER_ADC_DEFAULT_VREF_MV,
    };
    err = adc_cali_create_scheme_line_fitting(&cali_cfg, &cali);
    if (err != ESP_OK) {
        adc_oneshot_del_unit(unit);
        unit = NULL;
    }
    return err;
}

esp_err_t power_adc_add(gpio_num_t pin, power_adc_input_t *input) {
    input->ready = false;
    if (unit == NULL) {
        return ESP_ERR_INVALID_STATE;
    }
    adc_unit_t pin_unit;
    esp_err_t err = adc_oneshot_io_to_channel(pin, &pin_unit, &input->channel);
    if (err != ESP_OK) {
        return err;
    }
    if (pin_unit != ADC_UNIT_1) {
        return ESP_ERR_NOT_SUPPORTED;
    }
    const adc_oneshot_chan_cfg_t chan_cfg = {
        .atten = POWER_ADC_ATTEN,
        .bitwidth = ADC_BITWIDTH_DEFAULT,
    };
    err = adc_oneshot_config_channel(unit, input->channel, &chan_cfg);
    input->ready = err == ESP_OK;
    return err;
}

bool power_adc_sample(const power_adc_input_t *input, uint32_t *raw_codes, uint32_t *pin_mv, size_t count) {
    if (!input->ready) {
        return false;
    }
    for (size_t i = 0; i < count; i++) {
        int raw;
        int mv;
        if (adc_oneshot_read(unit, input->channel, &raw) != ESP_OK ||
            adc_cali_raw_to_voltage(cali, raw, &mv) != ESP_OK || raw < 0 || mv < 0) {
            return false;
        }
        raw_codes[i] = (uint32_t)raw;
        pin_mv[i] = (uint32_t)mv;
    }
    return true;
}
