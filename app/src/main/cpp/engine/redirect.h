#ifndef GDPI_REDIRECT_H
#define GDPI_REDIRECT_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "socks5.h"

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
