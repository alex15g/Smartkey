idf_component_register(
    SRCS "src/command_handler.c" "src/command_parser.c" "src/event_drain.c" "src/event_outbox.c" "src/messages.c"
         "src/offline_crypto.c" "src/offline_journal.c" "src/topics.c"
    INCLUDE_DIRS "include"
    REQUIRES smartkey_core
    PRIV_REQUIRES json mbedtls
)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Werror)
#the pbkdf2 loop is the hot path of an offline check, the rest of the project keeps the debug level -Og
set_source_files_properties(src/offline_crypto.c PROPERTIES COMPILE_OPTIONS "-O2")
