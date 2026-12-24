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

#define GDPI_DNS_ADDR_MAX 64

struct engine_cfg {
    int split_pos;
    bool fake_on;
    int fake_ttl;
    bool ipv6;
    /* Send the first part with a short TTL so it arrives after the rest. */
    bool disorder;
    /* Split the TLS ClientHello into two TLS records inside the hostname. */
    bool tlsrec;
    /* Split TCP inside the hostname (TLS SNI / HTTP Host) instead of split_pos. */
    bool host_split;
    /* Different decoy and cut position on every connection. */
    bool vary;
    /* Local encrypted-DNS proxy on 127.0.0.1; 0 = off. When set it is asked
     * first and the servers below become the first fallback. */
    int enc_dns_port;
    /* Upstream DNS for the virtual resolver; empty string = built-in default. */
    char dns4[GDPI_DNS_ADDR_MAX];
    int dns4_port;
    char dns6[GDPI_DNS_ADDR_MAX];
    int dns6_port;
};

#endif /* GDPI_CONFIG_H */
