idf_component_register(
    SRCS "src/clock_sync.c" "src/mqtt_link.c" "src/net_service.c" "src/wifi_link.c"
    INCLUDE_DIRS "include"
    REQUIRES smartkey_core smartkey_proto
    PRIV_REQUIRES esp_event esp_netif esp_timer esp_wifi mqtt
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
