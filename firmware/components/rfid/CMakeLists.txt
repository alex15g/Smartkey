idf_component_register(
    SRCS "src/rc522_spi.c" "src/rfid_service.c"
    INCLUDE_DIRS "include"
    REQUIRES driver rfid_core
    PRIV_REQUIRES esp_driver_gpio esp_driver_spi esp_timer smartkey_core
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
