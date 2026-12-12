#ifndef GDPI_FAKE_H
#define GDPI_FAKE_H

#include <stddef.h>
#include <stdint.h>

size_t fake_tls(uint8_t *out, size_t cap, size_t want_len);
size_t fake_http(uint8_t *out, size_t cap, size_t want_len);

#endif /* GDPI_FAKE_H */
