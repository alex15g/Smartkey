#ifndef ISO8601_H
#define ISO8601_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

//"yyyy-mm-ddThh:mm:ssZ" without the terminator
#define ISO8601_LEN 20

//parses "yyyy-mm-ddThh:mm:ss[.fff]Z" into unix seconds, only utc is accepted
bool iso8601_parse_utc(const char *text, int64_t *epoch_s);

//years 1970 to 9999, the output needs ISO8601_LEN + 1 bytes
bool iso8601_format_utc(int64_t epoch_s, char *out, size_t out_size);

#endif
