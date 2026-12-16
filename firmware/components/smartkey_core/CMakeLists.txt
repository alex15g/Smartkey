idf_component_register(
    SRCS "src/backoff.c" "src/box_fsm.c" "src/cli_line.c" "src/cmd_guard.c" "src/debounce.c"
         "src/device_config.c" "src/iso8601.c" "src/offline_codes.c" "src/power_monitor.c" "src/secure_wipe.c" "src/time_source.c"
         "src/uuid.c" "src/wifi_select.c"
    INCLUDE_DIRS "include"
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
