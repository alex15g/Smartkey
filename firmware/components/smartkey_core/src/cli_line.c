#include "cli_line.h"

#include <stddef.h>
#include <string.h>

static bool is_space(char c) {
    return c == ' ' || c == '\t';
}

//copies one argument over itself without quotes and escapes, null when a quote stays open
static char *read_arg(char *in, char **next) {
    char *out = in;
    bool quoted = false;
    while (*in != '\0' && (quoted || !is_space(*in))) {
        if (*in == '\\' && in[1] != '\0') {
            in++;
            *out++ = *in++;
        } else if (*in == '"') {
            quoted = !quoted;
            in++;
        } else {
            *out++ = *in++;
        }
    }
    if (quoted) {
        return NULL;
    }
    *next = *in == '\0' ? in : in + 1;
    *out = '\0';
    return out;
}

int cli_split(char *line, char **argv, int max_args) {
    int count = 0;
    char *p = line;
    for (;;) {
        while (is_space(*p)) {
            p++;
        }
        if (*p == '\0') {
            return count;
        }
        if (count == max_args) {
            return -1;
        }
        argv[count++] = p;
        if (read_arg(p, &p) == NULL) {
            return -1;
        }
    }
}

static bool starts_with_word(const char *text, const char *word) {
    size_t len = strlen(word);
    return strncmp(text, word, len) == 0 && is_space(text[len]);
}

//index of the argument that the next character belongs to
static int current_arg(const char *typed) {
    int index = 0;
    bool quoted = false;
    bool in_arg = false;
    for (const char *p = typed; *p != '\0'; p++) {
        if (!quoted && is_space(*p)) {
            index += in_arg;
            in_arg = false;
            continue;
        }
        in_arg = true;
        if (*p == '\\' && p[1] != '\0') {
            p++;
        } else if (*p == '"') {
            quoted = !quoted;
        }
    }
    return index;
}

bool cli_types_secret(const char *typed) {
    while (is_space(*typed)) {
        typed++;
    }
    if (starts_with_word(typed, "wifi")) {
        return current_arg(typed) >= 2;
    }
    if (starts_with_word(typed, "wifi2")) {
        //the host after the password is shown again
        return current_arg(typed) == 2;
    }
    if (starts_with_word(typed, "mqtt")) {
        return current_arg(typed) >= 4;
    }
    return false;
}
