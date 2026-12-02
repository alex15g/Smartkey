idf_component_register(
    SRCS "src/buzzer.c" "src/digital_input.c" "src/keypad.c" "src/lock.c" "src/power_adc.c"
    INCLUDE_DIRS "include"
    REQUIRES driver esp_adc esp_timer smartkey_core
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Werror)
