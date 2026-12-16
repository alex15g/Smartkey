#include <stdlib.h>
#include <string.h>

#include "esp_log.h"
#include "esp_random.h"
#include "esp_system.h"
#include "esp_task_wdt.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"

#include "app_config.h"
#include "board_pins.h"
#include "box_fsm.h"
#include "buzzer.h"
#include "clock_sync.h"
#include "codes_store.h"
#include "command_handler.h"
#include "config_store.h"
#include "digital_input.h"
#include "display.h"
#include "guard_store.h"
#include "journal_store.h"
#include "keypad.h"
#include "lock.h"
#include "net_service.h"
#include "offline_check.h"
#include "power_task.h"
#include "rfid_service.h"
#include "scan_limiter.h"
#include "screen_view.h"
#include "secure_wipe.h"
#include "serial_console.h"
#include "uuid.h"

static const char *TAG = "app";

typedef enum {
    APP_MSG_EVENT,
    APP_MSG_COMMAND,
    APP_MSG_OFFLINE_RESULT
} app_msg_kind_t;

typedef struct {
    app_msg_kind_t kind;
    union {
        box_event_t event;
        device_command_t command;
        offline_result_t offline;
    };
} app_msg_t;

static QueueHandle_t app_queue;
//used only in the app task after the start
static box_fsm_t fsm;
static digital_input_t door;
static digital_input_t key;
static command_handler_t commands;
static scan_limiter_t card_limiter;
//the tapped card while its event is handled, empty otherwise
static rfid_uid_t card;
//offline code list, replaced only by the command handler after it was saved
static offline_list_t codes;
//the device id is part of the pbkdf2 password, it is not a secret
static char device_id[CONFIG_DEVICE_ID_MAX + 1];
static int32_t own_slot;
//the local check whose answer the fsm waits for
static uint32_t offline_seq;
//a started pulse whose end is not logged yet
static bool pulse_running;
//longest offline check, a little shorter than the wait of the fsm for it
static uint32_t offline_budget_ms;

static uint32_t now_ms(void) {
    return (uint32_t)(esp_timer_get_time() / 1000);
}

static bool post(box_event_type_t type, char key_char) {
    const app_msg_t msg = {.kind = APP_MSG_EVENT, .event = {.type = type, .key = key_char}};
    if (xQueueSend(app_queue, &msg, 0) != pdTRUE) {
        ESP_LOGW(TAG, "event queue full, event dropped");
        return false;
    }
    return true;
}

//called from the network tasks, the fsm itself stays in the app task
static bool post_command(const device_command_t *command) {
    const app_msg_t msg = {.kind = APP_MSG_COMMAND, .command = *command};
    return xQueueSend(app_queue, &msg, 0) == pdTRUE;
}

//called from the offline check task
static bool post_offline_result(const offline_result_t *result) {
    app_msg_t msg = {.kind = APP_MSG_OFFLINE_RESULT, .offline = *result};
    return xQueueSend(app_queue, &msg, 0) == pdTRUE;
}

static bool post_card(void) {
    return post(BOX_EV_CARD, 0);
}

static bool post_mode(bool online) {
    return post(online ? BOX_EV_LINK_UP : BOX_EV_LINK_DOWN, 0);
}

static void report(device_event_type_t type, const char *name) {
    ESP_LOGI(TAG, "event %s", name);
    if (!net_service_report(type)) {
        ESP_LOGW(TAG, "event %s not saved in the journal", name);
    }
}

static void report_physical_event(box_event_type_t type) {
    switch (type) {
    case BOX_EV_DOOR_OPENED:
        report(DEVICE_EVENT_DOOR_OPENED, "DOOR_OPENED");
        break;
    case BOX_EV_DOOR_CLOSED:
        report(DEVICE_EVENT_DOOR_CLOSED, "DOOR_CLOSED");
        break;
    case BOX_EV_KEY_REMOVED:
        report(DEVICE_EVENT_KEY_REMOVED, "KEY_REMOVED");
        break;
    case BOX_EV_KEY_RETURNED:
        report(DEVICE_EVENT_KEY_RETURNED, "KEY_RETURNED");
        break;
    default:
        break;
    }
}

//sends the view only when something visible changed
static void refresh_display(void) {
    static screen_view_t shown;
    static bool first = true;
    uint32_t now = now_ms();
    const screen_view_t view = {
        .screen = box_fsm_screen(&fsm),
        .code_len = box_fsm_code_len(&fsm),
        .mode = box_fsm_mode(&fsm),
        .wifi_up = net_service_wifi_up(),
        .mqtt_up = net_service_mqtt_up(),
        .rfid_missing = rfid_service_missing(),
        .clock = screen_clock_state(clock_synced(), now),
        .lockout_left_s = box_fsm_lockout_left_s(&fsm, now),
        .power_lost = power_task_mains_lost(),
        .battery_low = power_task_battery_low(),
    };
    if (first || !screen_view_equal(&view, &shown)) {
        first = false;
        shown = view;
        display_show(&view);
    }
}

static int64_t now_s(void) {
    return clock_now_ms() / 1000;
}

//without a time from sntp or the backend since this boot the validity window cannot be checked, so the box stays locked
static void check_offline(const char *code) {
    offline_seq++;
    if (!clock_synced()) {
        ESP_LOGW(TAG, "offline code refused, the box has no valid time since the boot");
        post(BOX_EV_DENIED, 0);
    } else if (!journal_store_has_room()) {
        //a use that cannot be logged must not open the box
        ESP_LOGW(TAG, "offline code refused, the offline log is full");
        post(BOX_EV_DENIED, 0);
    } else if (!offline_check_submit(offline_seq, &codes, device_id, own_slot, code, now_s())) {
        ESP_LOGW(TAG, "offline check not started, code refused");
        post(BOX_EV_DENIED, 0);
    }
}

static void validate_code(void) {
    char code[BOX_CODE_MAX + 1];
    bool local = box_fsm_checks_locally(&fsm);
    size_t len = box_fsm_take_code(&fsm, code, sizeof(code));
    //the code itself is never logged
    ESP_LOGI(TAG, "code submitted, %u digits", (unsigned)len);
    if (local) {
        check_offline(code);
    } else if (!net_service_send_scan(code)) {
        //the fsm shows no response after its timeout
        ESP_LOGW(TAG, "scan not queued");
    }
    secure_wipe(code, sizeof(code));
}

//the backend decides about the card, the box never compares it with anything
static void submit_card(void) {
    char uid[RFID_UID_HEX_MAX + 1];
    ESP_LOGI(TAG, "card submitted, uid of %u bytes", (unsigned)card.len);
    if (!rfid_uid_hex(&card, uid, sizeof(uid)) || !net_service_send_card_scan(uid)) {
        //the fsm shows no response after its timeout
        ESP_LOGW(TAG, "card scan not queued");
    }
    secure_wipe(uid, sizeof(uid));
}

//returns true when the lock pulse started
static bool run_actions(const box_actions_t *a) {
    bool pulsed = false;
    if (a->pulse_lock) {
        esp_err_t err = lock_pulse(LOCK_PULSE_MS);
        pulsed = err == ESP_OK;
        if (pulsed) {
            //test point of the hardware tests: one on and one off line for every click of the relay
            ESP_LOGI(TAG, "lock pulse on, %d ms", LOCK_PULSE_MS);
            pulse_running = true;
        } else {
            ESP_LOGE(TAG, "lock pulse refused: %s", esp_err_to_name(err));
        }
    }
    if (a->submit_code) {
        validate_code();
    }
    if (a->submit_card) {
        submit_card();
    }
    if (a->unlock_rejected) {
        ESP_LOGW(TAG, "unlock rejected, box busy");
    }
    if (a->beep_error) {
        buzzer_beep(BEEP_ERROR_MS);
    } else if (a->beep_ok) {
        buzzer_beep(BEEP_OK_MS);
    }
    if (a->screen_changed) {
        ESP_LOGI(TAG, "screen %s (%u/%d)", box_screen_name(a->screen),
                 (unsigned)box_fsm_code_len(&fsm), BOX_CODE_LEN);
    }
    return pulsed;
}

static bool handle(box_event_t ev) {
    box_state_t before = box_fsm_state(&fsm);
    box_actions_t actions = box_fsm_handle(&fsm, ev, now_ms());
    box_state_t after = box_fsm_state(&fsm);
    if (after != before) {
        ESP_LOGI(TAG, "state %s -> %s", box_state_name(before), box_state_name(after));
    }
    return run_actions(&actions);
}

static bool card_scan_allowed(void) {
    //nothing is sent in degraded mode or when the fsm ignores the card
    bool sends = box_fsm_mode(&fsm) == BOX_MODE_ONLINE && box_fsm_accepts_card(&fsm);
    return !sends || scan_limiter_allow(&card_limiter, now_ms());
}

static void handle_card(void) {
    if (!rfid_service_take(&card)) {
        return;
    }
    if (card_scan_allowed()) {
        handle((box_event_t){.type = BOX_EV_CARD});
    } else {
        ESP_LOGW(TAG, "card ignored, too many card scans");
        buzzer_beep(BEEP_ERROR_MS);
    }
    secure_wipe(&card, sizeof(card));
}

static bool unlock(void) {
    return handle((box_event_t){.type = BOX_EV_GRANTED});
}

static void deny(bool locked_out) {
    handle((box_event_t){.type = locked_out ? BOX_EV_LOCKED_OUT : BOX_EV_DENIED});
}

static bool save_guard(const cmd_guard_t *guard) {
    esp_err_t err = guard_store_save(guard);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "command history not saved: %s", esp_err_to_name(err));
    }
    return err == ESP_OK;
}

//the list holds verifiers, so only its version and size are logged
static bool save_codes(const offline_list_t *list) {
    esp_err_t err = codes_store_save(list);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "code list not saved, the previous one stays: %s", esp_err_to_name(err));
        return false;
    }
    ESP_LOGI(TAG, "code list version %lld saved, %u codes for this slot", (long long)list->version,
             (unsigned)list->count);
    return true;
}

static void run_command(device_command_t *command) {
    static const char *names[] = {"UNLOCK", "DENY", "unsupported", "invalid", "SYNC_CODES", "TIME"};
    const char *reason = cmd_reason_text(command_handler_run(&commands, command));
    command_release(command);
    if (command->type == COMMAND_SYNC_CODES) {
        //a resent list never clears a used mark, only a list without the code after its report was sent
        journal_store_prune(&codes);
        journal_store_mark_list(&codes);
    }
    ESP_LOGI(TAG, "%s command: %s", names[command->type], reason == NULL ? "ok" : reason);
    if (!net_service_send_ack(command->command_id, reason)) {
        ESP_LOGW(TAG, "ack not queued, the backend will ask again");
    }
}

//the report carries the code id from SYNC_CODES, never the pin
static device_event_t make_code_report(const char *code_ref) {
    device_event_t report = {
        .type = DEVICE_EVENT_OFFLINE_CODE_USED,
        .slot = own_slot,
        .mono_ms = clock_mono_ms(),
        .has_time = true,
        .occurred_s = now_s(),
        .sync_version = codes.version,
        //an offline code works only while the box is not online
        .late = true,
    };
    uint8_t random[16];
    esp_fill_random(random, sizeof(random));
    uuid_v4_format(random, report.message_id);
    strcpy(report.code_ref, code_ref);
    return report;
}

//the report and the used mark are saved in one write before the pulse, a reset cannot make the code usable again
static bool consume_offline_code(const char *code_ref) {
    int index = offline_list_find(&codes, code_ref);
    if (index < 0 || codes.codes[index].consumed) {
        //a newer list without this code arrived during the check
        ESP_LOGW(TAG, "matched code is no longer in the list, box stays locked");
        return false;
    }
    if (!lock_is_ready()) {
        ESP_LOGW(TAG, "lock busy, offline code kept");
        return false;
    }
    if (!clock_synced()) {
        ESP_LOGW(TAG, "no valid time for the offline log, box stays locked");
        return false;
    }
    const device_event_t report = make_code_report(code_ref);
    if (!journal_store_grant(&codes, index, &report)) {
        ESP_LOGE(TAG, "offline code use not logged, box stays locked");
        return false;
    }
    return true;
}

//an answer for an older code or after the fsm gave up is dropped, it must not open the box late
static void apply_offline_result(const offline_result_t *result) {
    if (result->seq != offline_seq || !box_fsm_checks_locally(&fsm)) {
        ESP_LOGW(TAG, "late offline check result ignored");
        return;
    }
    const char *why = result->over_budget ? ", over the time limit" : result->error ? ", stopped by an error" : "";
    ESP_LOGI(TAG, "offline check: %lu derivations in %lu ms%s", (unsigned long)result->derivations,
             (unsigned long)result->elapsed_ms, why);
    bool granted = result->index >= 0 && !result->error && consume_offline_code(result->code_ref);
    ESP_LOGI(TAG, "offline code %s", granted ? "accepted" : "refused");
    handle((box_event_t){.type = granted ? BOX_EV_GRANTED : BOX_EV_DENIED});
}

//the relay is switched off by a timer, the app task notices it within one tick
static void log_pulse_end(void) {
    if (pulse_running && !lock_is_energized()) {
        pulse_running = false;
        ESP_LOGI(TAG, "lock pulse off");
    }
}

static void app_task(void *arg) {
    (void)arg;
    ESP_ERROR_CHECK(esp_task_wdt_add(NULL));
    app_msg_t msg;
    for (;;) {
        if (xQueueReceive(app_queue, &msg, pdMS_TO_TICKS(APP_TICK_MS)) == pdTRUE) {
            if (msg.kind == APP_MSG_COMMAND) {
                run_command(&msg.command);
            } else if (msg.kind == APP_MSG_OFFLINE_RESULT) {
                apply_offline_result(&msg.offline);
            } else if (msg.event.type == BOX_EV_CARD) {
                handle_card();
            } else {
                report_physical_event(msg.event.type);
                handle(msg.event);
            }
        }
        handle((box_event_t){.type = BOX_EV_TICK});
        log_pulse_end();
        refresh_display();
        esp_task_wdt_reset();
    }
}

static void input_task(void *arg) {
    (void)arg;
    ESP_ERROR_CHECK(esp_task_wdt_add(NULL));
    for (;;) {
        uint32_t now = now_ms();
        char pressed = keypad_poll(now);
        if (pressed != 0) {
            post(BOX_EV_KEY, pressed);
        }
        //door switch closed means door closed, key switch pressed means key present
        if (digital_input_poll(&door, now)) {
            post(digital_input_active(&door) ? BOX_EV_DOOR_CLOSED : BOX_EV_DOOR_OPENED, 0);
        }
        if (digital_input_poll(&key, now)) {
            post(digital_input_active(&key) ? BOX_EV_KEY_RETURNED : BOX_EV_KEY_REMOVED, 0);
        }
        esp_task_wdt_reset();
        vTaskDelay(pdMS_TO_TICKS(INPUT_POLL_MS));
    }
}

static void start_commands(const device_config_t *device) {
    const command_port_t port = {
        .clock_synced = clock_synced,
        .now_s = now_s,
        .save = save_guard,
        .lock_ready = lock_is_ready,
        .unlock = unlock,
        .deny = deny,
    };
    //static, the main task stack is small
    static cmd_guard_t saved;
    guard_store_load(&saved);
    command_handler_init(&commands, &port, device->slot, &saved);

    strcpy(device_id, device->device_id);
    own_slot = device->slot;
    codes_store_load(&codes);
    ESP_LOGI(TAG, "offline code list version %lld, %u codes for this slot", (long long)codes.version,
             (unsigned)codes.count);
    if (journal_store_init() != ESP_OK) {
        //every grant then fails, so offline codes are refused
        ESP_LOGE(TAG, "offline log not started, offline codes are refused");
    }
    //marks are forgotten only after a new list is stored, never because the stored one could not be read
    journal_store_mark_list(&codes);
    if (offline_check_start(post_offline_result, offline_budget_ms) == ESP_OK) {
        command_handler_use_codes(&commands, &codes, save_codes);
    } else {
        //without the check task the list is useless, SYNC_CODES is answered unsupported
        ESP_LOGE(TAG, "offline check task not started, offline codes are refused");
    }
}

static void start_reader(void) {
    const rfid_service_config_t cfg = {
        .pins = {.ss = PIN_RFID_SS, .rst = PIN_RFID_RST, .sck = PIN_RFID_SCK, .miso = PIN_RFID_MISO,
                 .mosi = PIN_RFID_MOSI},
        .filter = {.leave_ms = RFID_LEAVE_MS, .repeat_ms = RFID_REPEAT_MS},
        .poll_ms = RFID_POLL_MS,
        .on_card = post_card,
    };
    if (rfid_service_start(&cfg) != ESP_OK) {
        ESP_LOGW(TAG, "rfid task not started, running with the keypad only");
    }
}

static void start_network(const device_config_t *device) {
    if (!device_config_complete(device)) {
        ESP_LOGW(TAG, "configuration incomplete, network off, type help in the serial console");
        return;
    }
    const net_service_config_t cfg = {
        .device = device,
        .firmware = FIRMWARE_VERSION,
        .door_open = !digital_input_active(&door),
        .key_present = digital_input_active(&key),
        .on_command = post_command,
        .on_mode = post_mode,
    };
    esp_err_t err = net_service_start(&cfg);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "network not started: %s", esp_err_to_name(err));
    }
}

//everything here may fail, the box then works as a locked and degraded one
static void start_services(void) {
    const display_config_t display_cfg = {.sda = PIN_OLED_SDA, .scl = PIN_OLED_SCL};
    if (display_start(&display_cfg) != ESP_OK) {
        ESP_LOGW(TAG, "display task not started");
    }

    //static, the main task stack is small
    static device_config_t device;
    device_config_init(&device);
    esp_err_t err = config_store_init();
    if (err == ESP_OK) {
        err = config_store_load(&device);
    }
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "configuration not read: %s", esp_err_to_name(err));
    }
    start_commands(&device);
    //the net functions answer "network off" until start_network has run
    const serial_net_port_t console_net = {
        .force = net_service_force_network,
        .status = net_service_network,
        .wifi_up = net_service_wifi_up,
        .mqtt_up = net_service_mqtt_up,
    };
    if (serial_console_start(&device, &console_net) != ESP_OK) {
        ESP_LOGW(TAG, "serial console not started");
    }
    start_network(&device);
    start_reader();
    //after the network, its events go through the same journal; the lock never depends on the voltage
    err = power_task_start(report);
    if (err != ESP_OK && err != ESP_ERR_NOT_SUPPORTED) {
        ESP_LOGW(TAG, "power monitor not started: %s", esp_err_to_name(err));
    }
    secure_wipe(&device, sizeof(device));
}

static const char *reset_reason_name(esp_reset_reason_t reason) {
    switch (reason) {
    case ESP_RST_POWERON:
        return "POWERON";
    case ESP_RST_EXT:
        return "EXT";
    case ESP_RST_SW:
        return "SW";
    case ESP_RST_PANIC:
        return "PANIC";
    case ESP_RST_INT_WDT:
        return "INT_WDT";
    case ESP_RST_TASK_WDT:
        return "TASK_WDT";
    case ESP_RST_WDT:
        return "WDT";
    case ESP_RST_BROWNOUT:
        return "BROWNOUT";
    default:
        return "OTHER";
    }
}

static void log_reset_reason(void) {
    esp_reset_reason_t reason = esp_reset_reason();
    ESP_LOGI(TAG, "reset reason %s (%d)", reset_reason_name(reason), (int)reason);
}

void app_main(void) {
    //the relay goes first so the lock is off before anything else can fail
    const lock_config_t lock_cfg = {
        .pin = PIN_RELAY,
        .active_low = RELAY_ACTIVE_LOW,
        .max_pulse_ms = LOCK_MAX_PULSE_MS,
        .cooldown_ms = LOCK_COOLDOWN_MS,
    };
    ESP_ERROR_CHECK(lock_init(&lock_cfg));
    log_reset_reason();
    ESP_ERROR_CHECK(buzzer_init(PIN_BUZZER));

    const keypad_pins_t keypad_pins = {
        .rows = {PIN_KEYPAD_ROW_1, PIN_KEYPAD_ROW_2, PIN_KEYPAD_ROW_3, PIN_KEYPAD_ROW_4},
        .cols = {PIN_KEYPAD_COL_1, PIN_KEYPAD_COL_2, PIN_KEYPAD_COL_3},
    };
    ESP_ERROR_CHECK(keypad_init(&keypad_pins));
    ESP_ERROR_CHECK(digital_input_init(&door, PIN_DOOR, SENSOR_DEBOUNCE_MS, now_ms()));
    ESP_ERROR_CHECK(digital_input_init(&key, PIN_KEY, SENSOR_DEBOUNCE_MS, now_ms()));
    ESP_LOGI(TAG, "door %s, key %s", digital_input_active(&door) ? "closed" : "open",
             digital_input_active(&key) ? "present" : "absent");

    box_fsm_config_t cfg = box_fsm_default_config();
    cfg.pulse_ms = LOCK_PULSE_MS;
    box_fsm_init(&fsm, &cfg, now_ms());
    offline_budget_ms = cfg.offline_validate_timeout_ms - OFFLINE_CHECK_MARGIN_MS;

    const scan_limiter_config_t limiter_cfg = {
        .max_scans = RFID_MAX_SCANS,
        .window_ms = RFID_SCAN_WINDOW_MS,
        .min_gap_ms = RFID_MIN_GAP_MS,
    };
    scan_limiter_init(&card_limiter, &limiter_cfg);

    app_queue = xQueueCreate(APP_QUEUE_LEN, sizeof(app_msg_t));
    if (app_queue == NULL) {
        ESP_LOGE(TAG, "no memory for the event queue");
        abort();
    }
    start_services();
    xTaskCreate(input_task, "input", INPUT_TASK_STACK, NULL, 6, NULL);
    xTaskCreate(app_task, "app", APP_TASK_STACK, NULL, 5, NULL);
    ESP_LOGI(TAG, "smartkey firmware %s started, state LOCKED, mode DEGRADED", FIRMWARE_VERSION);
}
