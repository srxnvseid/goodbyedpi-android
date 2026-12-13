#ifndef GDPI_QUIC_H
#define GDPI_QUIC_H

#include <stddef.h>
#include <stdint.h>

/*
 * Build a QUIC Version Negotiation packet (RFC 9000 §17.2.1) answering a
 * client's long-header packet. It offers only a reserved "greased" version, so
 * the client knows at once that QUIC will not work here and falls back to TCP
 * instead of waiting for a handshake timeout. Returns the packet length, or 0
 * when `in` is not a long-header QUIC packet that may be answered.
 */
size_t quic_build_version_negotiation(const uint8_t *in, size_t in_len, uint8_t *out, size_t out_cap);

#endif /* GDPI_QUIC_H */
