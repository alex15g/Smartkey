#ifndef CLI_LINE_H
#define CLI_LINE_H

#include <stdbool.h>

//splits in place, double quotes keep spaces and a backslash escapes the next character
//returns the number of arguments, -1 for an open quote or too many arguments
int cli_split(char *line, char **argv, int max_args);

//true when the next character typed after this text belongs to a password
bool cli_types_secret(const char *typed);

#endif
