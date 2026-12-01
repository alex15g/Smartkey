idf_component_register(
    SRCS "src/command_handler.c" "src/command_parser.c" "src/event_drain.c" "src/event_outbox.c" "src/messages.c" "src/topics.c"
    INCLUDE_DIRS "include"
    REQUIRES smartkey_core
    PRIV_REQUIRES json
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
