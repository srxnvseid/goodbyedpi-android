#include "socks5.h"

#include <string.h>

int s5_parse_request(const uint8_t *buf, size_t len, struct s5_req *out) {
    if (!buf || !out) {
        return -1;
    }
    if (len == 0) {
        return 0;
    }
    if (buf[0] != S5_VER) {
        return -1;
    }
    if (len < 4) {
        return 0;
    }
    if (buf[2] != 0x00) {
        return -1;
    }

    uint8_t cmd = buf[1];
    uint8_t atyp = buf[3];

    memset(out, 0, sizeof(*out));
    out->cmd = cmd;

    switch (atyp) {
    case S5_ATYP_IPV4: {
        if (len < 10) {
            return 0;
        }
        out->dst.in.sin_family = AF_INET;
        memcpy(&out->dst.in.sin_addr, buf + 4, 4);
        memcpy(&out->dst.in.sin_port, buf + 8, 2);
        return 10;
    }
    case S5_ATYP_IPV6: {
        if (len < 22) {
            return 0;
        }
        out->dst.in6.sin6_family = AF_INET6;
        memcpy(&out->dst.in6.sin6_addr, buf + 4, 16);
        memcpy(&out->dst.in6.sin6_port, buf + 20, 2);
        return 22;
    }
    case S5_ATYP_DOMAIN: {
        if (len < 5) {
            return 0;
        }
        size_t dlen = buf[4];
        size_t total = 5 + dlen + 2;
        if (len < total) {
            return 0;
        }
        memcpy(out->host, buf + 5, dlen);
        out->host[dlen] = '\0';
        out->dst.sa.sa_family = AF_UNSPEC;
        memcpy(&out->dst.in.sin_port, buf + 5 + dlen, 2);
        return (int)total;
    }
    default:
        return -1;
    }
}

int s5_parse_udp(const uint8_t *buf, size_t len, union addr *dst) {
    if (!buf || !dst || len < 4) {
        return -1;
    }
    if (buf[0] != 0x00 || buf[1] != 0x00 || buf[2] != 0x00) {
        return -1;
    }

    uint8_t atyp = buf[3];
    memset(dst, 0, sizeof(*dst));

    switch (atyp) {
    case S5_ATYP_IPV4: {
        if (len < 10) {
            return -1;
        }
        dst->in.sin_family = AF_INET;
        memcpy(&dst->in.sin_addr, buf + 4, 4);
        memcpy(&dst->in.sin_port, buf + 8, 2);
        return 10;
    }
    case S5_ATYP_IPV6: {
        if (len < 22) {
            return -1;
        }
        dst->in6.sin6_family = AF_INET6;
        memcpy(&dst->in6.sin6_addr, buf + 4, 16);
        memcpy(&dst->in6.sin6_port, buf + 20, 2);
        return 22;
    }
    case S5_ATYP_DOMAIN: {
        if (len < 5) {
            return -1;
        }
        size_t dlen = buf[4];
        size_t total = 5 + dlen + 2;
        if (len < total) {
            return -1;
        }
        dst->sa.sa_family = AF_UNSPEC;
        memcpy(&dst->in.sin_port, buf + 5 + dlen, 2);
        return (int)total;
    }
    default:
        return -1;
    }
}

int s5_build_udp(uint8_t *buf, size_t cap, const union addr *src) {
    if (!buf || !src) {
        return -1;
    }

    if (src->sa.sa_family == AF_INET) {
        if (cap < 10) {
            return -1;
        }
        buf[0] = 0x00;
        buf[1] = 0x00;
        buf[2] = 0x00;
        buf[3] = S5_ATYP_IPV4;
        memcpy(buf + 4, &src->in.sin_addr, 4);
        memcpy(buf + 8, &src->in.sin_port, 2);
        return 10;
    }

    if (src->sa.sa_family == AF_INET6) {
        if (cap < 22) {
            return -1;
        }
        buf[0] = 0x00;
        buf[1] = 0x00;
        buf[2] = 0x00;
        buf[3] = S5_ATYP_IPV6;
        memcpy(buf + 4, &src->in6.sin6_addr, 16);
        memcpy(buf + 20, &src->in6.sin6_port, 2);
        return 22;
    }

    return -1;
}
