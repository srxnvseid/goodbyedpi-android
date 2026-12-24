#ifndef GDPI_TLS_H
#define GDPI_TLS_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/*
 * Locate the server_name (SNI) hostname inside a TLS ClientHello. Works on a
 * partial buffer as long as the hostname itself is fully present. On success
 * stores the hostname offset/length (relative to buf) and returns true.
 */
bool tls_find_sni(const uint8_t *buf, size_t len, size_t *host_off, size_t *host_len);

/*
 * Locate the value of the HTTP "Host:" header (case-insensitive, without the
 * port). Returns true and the offset/length on success.
 */
bool http_find_host(const uint8_t *buf, size_t len, size_t *host_off, size_t *host_len);

/*
 * Split the first TLS record of buf into two records at absolute offset pos
 * (5 < pos < 5 + record_len, pos <= len) by inserting a new 5-byte record
 * header at pos. Requires len + 5 <= cap. Returns the new length, or 0 when
 * the split is not possible (buffer left untouched).
 */
size_t tls_split_record(uint8_t *buf, size_t len, size_t cap, size_t pos);

/* Middle of the hostname, so neither TCP segment carries the whole name. */
size_t host_split_pos(size_t host_off, size_t host_len);

/*
 * The part of a hostname that identifies the site ("youtube" in
 * www.youtube.com, "example" in example.co.uk). Every cut inside it breaks the
 * name for a filter. Offsets are relative to host.
 */
void host_main_label(const uint8_t *host, size_t len, size_t *off, size_t *n);

#endif /* GDPI_TLS_H */
