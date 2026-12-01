idf_component_register(
    SRCS "main.c"
    INCLUDE_DIRS "."
    REQUIRES board config_store display net rfid rfid_core smartkey_core smartkey_proto esp_timer
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Werror)
