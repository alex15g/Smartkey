idf_component_register(
    SRCS "src/canvas.c" "src/font5x7.c" "src/screen_view.c"
    INCLUDE_DIRS "include"
    REQUIRES smartkey_core
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
