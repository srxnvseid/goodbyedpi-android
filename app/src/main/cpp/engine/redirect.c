#include "redirect.h"
#include "config.h"

#include <string.h>

static char g_dns4[64] = GDPI_DNS4;
static int g_dns4_port = GDPI_DNS_PORT;
static char g_dns6[64] = GDPI_DNS6;
static int g_dns6_port = GDPI_DNS_PORT;

void redirect_set_dns(const char *dns4, int port4, const char *dns6, int port6) {
    struct in_addr a4;
    struct in6_addr a6;
    if (dns4 && dns4[0] && strlen(dns4) < sizeof(g_dns4) &&
        inet_pton(AF_INET, dns4, &a4) == 1 && port4 > 0 && port4 <= 65535) {
        strcpy(g_dns4, dns4);
        g_dns4_port = port4;
    } else {
        strcpy(g_dns4, GDPI_DNS4);
        g_dns4_port = GDPI_DNS_PORT;
    }
    if (dns6 && dns6[0] && strlen(dns6) < sizeof(g_dns6) &&
        inet_pton(AF_INET6, dns6, &a6) == 1 && port6 > 0 && port6 <= 65535) {
        strcpy(g_dns6, dns6);
        g_dns6_port = port6;
    } else {
        strcpy(g_dns6, GDPI_DNS6);
        g_dns6_port = GDPI_DNS_PORT;
    }
}

static uint16_t addr_port_host(const union addr *a) {
    if (!a) {
        return 0;
    }
    if (a->sa.sa_family == AF_INET) {
        return ntohs(a->in.sin_port);
    }
    if (a->sa.sa_family == AF_INET6) {
        return ntohs(a->in6.sin6_port);
    }
    return 0;
}

bool redirect_dns(const union addr *dst, union addr *out) {
    if (!dst || !out) {
        return false;
    }

    if (dst->sa.sa_family == AF_INET && ntohs(dst->in.sin_port) == GDPI_VDNS_PORT) {
        struct in_addr vdns4;
        if (inet_pton(AF_INET, GDPI_VDNS4, &vdns4) == 1 &&
            dst->in.sin_addr.s_addr == vdns4.s_addr) {
            memset(out, 0, sizeof(*out));
            out->in.sin_family = AF_INET;
            if (inet_pton(AF_INET, g_dns4, &out->in.sin_addr) != 1) {
                return false;
            }
            out->in.sin_port = htons((uint16_t)g_dns4_port);
            return true;
        }
    }

    if (dst->sa.sa_family == AF_INET6 && ntohs(dst->in6.sin6_port) == GDPI_VDNS_PORT) {
        struct in6_addr vdns6;
        if (inet_pton(AF_INET6, GDPI_VDNS6, &vdns6) == 1 &&
            memcmp(&dst->in6.sin6_addr, &vdns6, sizeof(vdns6)) == 0) {
            memset(out, 0, sizeof(*out));
            out->in6.sin6_family = AF_INET6;
            if (inet_pton(AF_INET6, g_dns6, &out->in6.sin6_addr) != 1) {
                return false;
            }
            out->in6.sin6_port = htons((uint16_t)g_dns6_port);
            return true;
        }
    }

    return false;
}

bool quic_blocked(int proto, const union addr *dst) {
    if (!GDPI_BLOCK_QUIC || proto != IPPROTO_UDP || !dst) {
        return false;
    }
    if (dst->sa.sa_family != AF_INET && dst->sa.sa_family != AF_INET6) {
        return false;
    }
    return addr_port_host(dst) == 443;
}

void redirect_tcp_target(const union addr *requested, union addr *out) {
    if (!requested || !out) {
        return;
    }
    if (!redirect_dns(requested, out)) {
        *out = *requested;
    }
}

int redirect_build_udp_reply(const union addr *client_dst,
                             const union addr *from_upstream,
                             const uint8_t *payload,
                             size_t payload_len,
                             uint8_t *out,
                             size_t out_cap) {
    (void)from_upstream;
    if (!client_dst || !out || (payload_len > 0 && !payload)) {
        return -1;
    }
    int hdr = s5_build_udp(out, out_cap, client_dst);
    if (hdr < 0 || (size_t)hdr + payload_len > out_cap) {
        return -1;
    }
    if (payload_len > 0) {
        memcpy(out + hdr, payload, payload_len);
    }
    return hdr + (int)payload_len;
}
