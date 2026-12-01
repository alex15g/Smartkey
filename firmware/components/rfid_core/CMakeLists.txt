idf_component_register(
    SRCS "src/card_filter.c" "src/iso14443a.c" "src/rc522.c" "src/scan_limiter.c"
    INCLUDE_DIRS "include"
    REQUIRES smartkey_core
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
