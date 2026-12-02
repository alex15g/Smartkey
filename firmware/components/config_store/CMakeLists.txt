idf_component_register(
    SRCS "src/codes_store.c" "src/config_store.c" "src/guard_store.c" "src/journal_store.c"
         "src/serial_console.c"
    INCLUDE_DIRS "include"
    REQUIRES smartkey_core smartkey_proto
    PRIV_REQUIRES nvs_flash esp_driver_uart
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
