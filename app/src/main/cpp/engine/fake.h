#ifndef GDPI_FAKE_H
#define GDPI_FAKE_H

#include <stddef.h>
#include <stdint.h>

size_t fake_tls(uint8_t *out, size_t cap, size_t want_len);
size_t fake_http(uint8_t *out, size_t cap, size_t want_len);

/*
 * A different decoy on every call: site name, random values, cipher order,
 * extensions and padding all change, so a filter cannot learn one pattern.
 * Falls back to the fixed decoy when want_len is too small for it.
 */
size_t fake_tls_varied(uint8_t *out, size_t cap, size_t want_len);
size_t fake_http_varied(uint8_t *out, size_t cap, size_t want_len);

#endif /* GDPI_FAKE_H */
