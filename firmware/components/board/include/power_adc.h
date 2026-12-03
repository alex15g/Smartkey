#ifndef POWER_ADC_H
#define POWER_ADC_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "driver/gpio.h"
#include "esp_err.h"
#include "hal/adc_types.h"

//one input pin of adc1, oneshot reads with line fitting calibration
typedef struct {
    adc_channel_t channel;
    bool ready;
} power_adc_input_t;

//sets up adc1 and its calibration, called once before power_adc_add
esp_err_t power_adc_init(void);

//only adc1 pins are accepted, adc2 is used by the wifi driver
esp_err_t power_adc_add(gpio_num_t pin, power_adc_input_t *input);

//raw adc code and calibrated voltage on the pin in mv for each sample, false at the first read error
bool power_adc_sample(const power_adc_input_t *input, uint32_t *raw, uint32_t *pin_mv, size_t count);

#endif
