idf_component_register(
    SRCS "src/display.c"
    INCLUDE_DIRS "include"
    REQUIRES ui_core driver
    PRIV_REQUIRES esp_lcd esp_driver_i2c
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
