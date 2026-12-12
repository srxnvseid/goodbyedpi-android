#ifndef GDPI_SOCKS5_H
#define GDPI_SOCKS5_H

#include <stddef.h>
#include <stdint.h>

#ifdef _WIN32
#include <winsock2.h>
#include <ws2tcpip.h>
#else
#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#endif

#define S5_VER          0x05
#define S5_CMD_CONNECT  0x01
#define S5_CMD_UDP      0x03
#define S5_ATYP_IPV4    0x01
#define S5_ATYP_DOMAIN  0x03
#define S5_ATYP_IPV6    0x04

union addr {
    struct sockaddr sa;
    struct sockaddr_in in;
    struct sockaddr_in6 in6;
};

struct s5_req {
    uint8_t cmd;
    union addr dst;
    char host[256];
};

int s5_parse_request(const uint8_t *buf, size_t len, struct s5_req *out);
int s5_parse_udp(const uint8_t *buf, size_t len, union addr *dst);
int s5_build_udp(uint8_t *buf, size_t cap, const union addr *src);

#endif /* GDPI_SOCKS5_H */
