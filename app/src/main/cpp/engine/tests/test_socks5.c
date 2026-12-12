#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#ifdef _WIN32
#include <winsock2.h>
#include <ws2tcpip.h>
#else
#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#endif

#include "socks5.h"

static void socks5_parse_connect_ipv4(void) {
    /* VER=5 CMD=1(CONNECT) RSV=0 ATYP=1(IPv4) 93.184.216.34 : 443 */
    const uint8_t req[] = {
        0x05, 0x01, 0x00, 0x01,
        93, 184, 216, 34,
        0x01, 0xbb
    };
    struct s5_req out;
    memset(&out, 0, sizeof(out));

    int used = s5_parse_request(req, sizeof(req), &out);
    assert(used == 10);
    assert(out.cmd == 0x01);
    assert(out.dst.sa.sa_family == AF_INET);
    assert(ntohs(out.dst.in.sin_port) == 443);

    char ip[INET_ADDRSTRLEN];
    assert(inet_ntop(AF_INET, &out.dst.in.sin_addr, ip, sizeof(ip)) != NULL);
    assert(strcmp(ip, "93.184.216.34") == 0);
}

static void socks5_parse_connect_ipv6(void) {
    /* VER=5 CMD=1(CONNECT) RSV=0 ATYP=4(IPv6) 2a02:6b8::feed:0ff : 1253 (0x04e5) */
    const uint8_t req[] = {
        0x05, 0x01, 0x00, 0x04,
        0x2a, 0x02, 0x06, 0xb8, 0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00, 0xfe, 0xed, 0x00, 0xff,
        0x04, 0xe5
    };
    struct s5_req out;
    memset(&out, 0, sizeof(out));

    int used = s5_parse_request(req, sizeof(req), &out);
    assert(used == 22);
    assert(out.cmd == 0x01);
    assert(out.dst.sa.sa_family == AF_INET6);
    assert(ntohs(out.dst.in6.sin6_port) == 1253);

    struct in6_addr expected;
    assert(inet_pton(AF_INET6, "2a02:6b8::feed:0ff", &expected) == 1);
    assert(memcmp(&out.dst.in6.sin6_addr, &expected, sizeof(expected)) == 0);
}

static void socks5_needs_more_data(void) {
    /* Half of an IPv4 CONNECT request */
    const uint8_t partial[] = {0x05, 0x01, 0x00, 0x01, 93, 184};
    struct s5_req out;
    memset(&out, 0, sizeof(out));

    assert(s5_parse_request(partial, sizeof(partial), &out) == 0);
    assert(s5_parse_request(partial, 2, &out) == 0);
}

static void socks5_rejects_bad_version(void) {
    const uint8_t bad[] = {0x04, 0x01, 0x00, 0x01, 1, 2, 3, 4, 0x00, 0x50};
    struct s5_req out;
    memset(&out, 0, sizeof(out));

    assert(s5_parse_request(bad, sizeof(bad), &out) == -1);
}

static void udp_header_roundtrip(void) {
    /* IPv4 roundtrip */
    union addr src4;
    memset(&src4, 0, sizeof(src4));
    src4.in.sin_family = AF_INET;
    assert(inet_pton(AF_INET, "10.10.10.53", &src4.in.sin_addr) == 1);
    src4.in.sin_port = htons(53);

    uint8_t buf[64];
    int built = s5_build_udp(buf, sizeof(buf), &src4);
    assert(built == 10);

    union addr parsed4;
    memset(&parsed4, 0, sizeof(parsed4));
    int parsed = s5_parse_udp(buf, (size_t)built, &parsed4);
    assert(parsed == 10);
    assert(parsed4.sa.sa_family == AF_INET);
    assert(parsed4.in.sin_addr.s_addr == src4.in.sin_addr.s_addr);
    assert(parsed4.in.sin_port == src4.in.sin_port);

    /* IPv6 roundtrip */
    union addr src6;
    memset(&src6, 0, sizeof(src6));
    src6.in6.sin6_family = AF_INET6;
    assert(inet_pton(AF_INET6, "fd00::53", &src6.in6.sin6_addr) == 1);
    src6.in6.sin6_port = htons(53);

    built = s5_build_udp(buf, sizeof(buf), &src6);
    assert(built == 22);

    union addr parsed6;
    memset(&parsed6, 0, sizeof(parsed6));
    parsed = s5_parse_udp(buf, (size_t)built, &parsed6);
    assert(parsed == 22);
    assert(parsed6.sa.sa_family == AF_INET6);
    assert(memcmp(&parsed6.in6.sin6_addr, &src6.in6.sin6_addr, 16) == 0);
    assert(parsed6.in6.sin6_port == src6.in6.sin6_port);
}

int main(void) {
    socks5_parse_connect_ipv4();
    socks5_parse_connect_ipv6();
    socks5_needs_more_data();
    socks5_rejects_bad_version();
    udp_header_roundtrip();
    printf("test_socks5: all 5 tests passed\n");
    return 0;
}
