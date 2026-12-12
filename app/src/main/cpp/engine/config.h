#ifndef GDPI_CONFIG_H
#define GDPI_CONFIG_H

#include <stdbool.h>
#include <stdint.h>

#define GDPI_SOCKS_PORT   10808
#define GDPI_SPLIT_POS    2
#define GDPI_DISORDER     true
#define GDPI_FAKE         true
#define GDPI_FAKE_TTL     8
#define GDPI_BLOCK_QUIC   true

#define GDPI_DNS4         "77.88.8.8"
#define GDPI_DNS6         "2a02:6b8::feed:0ff"
#define GDPI_DNS_PORT     1253

#define GDPI_VDNS4        "10.10.10.53"
#define GDPI_VDNS6        "fd00::53"
#define GDPI_VDNS_PORT    53

struct engine_cfg {
    int split_pos;
    bool fake_on;
    int fake_ttl;
    bool ipv6;
};

#endif /* GDPI_CONFIG_H */
