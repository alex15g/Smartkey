#ifndef POWER_TASK_H
#define POWER_TASK_H

#include <stdbool.h>

#include "esp_err.h"
#include "messages.h"

//saves an event in the offline journal, called from the power task
typedef void (*power_report_fn)(device_event_type_t type, const char *name);

//measures the supply in its own low priority task; it never touches the lock, the keypad or the offline check
//ESP_ERR_NOT_SUPPORTED when POWER_MAINS_ENABLED is false
esp_err_t power_task_start(power_report_fn report);

//last known state, false while nothing is known or the task did not start
bool power_task_mains_lost(void);
bool power_task_battery_low(void);

#endif
