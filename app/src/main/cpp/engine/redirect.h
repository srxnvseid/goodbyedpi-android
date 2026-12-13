#ifndef GDPI_REDIRECT_H
#define GDPI_REDIRECT_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "socks5.h"

/* Choose the upstream DNS servers; NULL/empty/invalid values keep the defaults. */
void redirect_set_dns(const char *dns4, int port4, const char *dns6, int port6);
bool redirect_dns(const union addr *dst, union addr *out);
bool quic_blocked(int proto, const union addr *dst);
void redirect_tcp_target(const union addr *requested, union addr *out);
int redirect_build_udp_reply(const union addr *client_dst,
                             const union addr *from_upstream,
                             const uint8_t *payload,
                             size_t payload_len,
                             uint8_t *out,
                             size_t out_cap);

#endif /* GDPI_REDIRECT_H */
