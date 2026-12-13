#include <assert.h>
#include <stdbool.h>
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

#include "redirect.h"
#include "socks5.h"

static union addr make_v4(const char *ip, uint16_t port) {
    union addr a;
    memset(&a, 0, sizeof(a));
    a.in.sin_family = AF_INET;
    assert(inet_pton(AF_INET, ip, &a.in.sin_addr) == 1);
    a.in.sin_port = htons(port);
    return a;
}

static union addr make_v6(const char *ip, uint16_t port) {
    union addr a;
    memset(&a, 0, sizeof(a));
    a.in6.sin6_family = AF_INET6;
    assert(inet_pton(AF_INET6, ip, &a.in6.sin6_addr) == 1);
    a.in6.sin6_port = htons(port);
    return a;
}

static void redirect_vdns4(void) {
    union addr dst = make_v4("10.10.10.53", 53);
    union addr out;
    memset(&out, 0, sizeof(out));

    assert(redirect_dns(&dst, &out) == true);
    assert(out.sa.sa_family == AF_INET);
    assert(ntohs(out.in.sin_port) == 1253);

    char ip[INET_ADDRSTRLEN];
    assert(inet_ntop(AF_INET, &out.in.sin_addr, ip, sizeof(ip)) != NULL);
    assert(strcmp(ip, "77.88.8.8") == 0);
}

static void redirect_vdns6(void) {
    union addr dst = make_v6("fd00::53", 53);
    union addr out;
    memset(&out, 0, sizeof(out));

    assert(redirect_dns(&dst, &out) == true);
    assert(out.sa.sa_family == AF_INET6);
    assert(ntohs(out.in6.sin6_port) == 1253);

    struct in6_addr expected;
    assert(inet_pton(AF_INET6, "2a02:6b8::feed:0ff", &expected) == 1);
    assert(memcmp(&out.in6.sin6_addr, &expected, sizeof(expected)) == 0);
}

static void redirect_ignores_port_54(void) {
    union addr dst4 = make_v4("10.10.10.53", 54);
    union addr dst6 = make_v6("fd00::53", 54);
    union addr out;
    assert(redirect_dns(&dst4, &out) == false);
    assert(redirect_dns(&dst6, &out) == false);
}

static void redirect_ignores_other_ip(void) {
    union addr dst4 = make_v4("8.8.8.8", 53);
    union addr dst6 = make_v6("2001:4860:4860::8888", 53);
    union addr out;
    assert(redirect_dns(&dst4, &out) == false);
    assert(redirect_dns(&dst6, &out) == false);
}

static void quic_udp_443_blocked(void) {
    union addr dst4 = make_v4("142.250.74.78", 443);
    union addr dst6 = make_v6("2a00:1450:4001:81e::200e", 443);
    union addr dst53 = make_v4("77.88.8.8", 1253);

    assert(quic_blocked(IPPROTO_UDP, &dst4) == true);
    assert(quic_blocked(IPPROTO_UDP, &dst6) == true);
    assert(quic_blocked(IPPROTO_UDP, &dst53) == false);
}

static void quic_tcp_443_allowed(void) {
    union addr dst4 = make_v4("142.250.74.78", 443);
    union addr dst6 = make_v6("2a00:1450:4001:81e::200e", 443);

    assert(quic_blocked(IPPROTO_TCP, &dst4) == false);
    assert(quic_blocked(IPPROTO_TCP, &dst6) == false);
}

static void udp_reply_source_restored(void) {
    union addr client_dst = make_v4("10.10.10.53", 53);
    union addr real_upstream = make_v4("77.88.8.8", 1253);
    const uint8_t dns_answer[] = {0x12, 0x34, 0x81, 0x80, 0x00, 0x01};
    uint8_t pkt[128];

    int total = redirect_build_udp_reply(&client_dst, &real_upstream,
                                         dns_answer, sizeof(dns_answer),
                                         pkt, sizeof(pkt));
    assert(total == 10 + (int)sizeof(dns_answer));

    union addr src_in_hdr;
    memset(&src_in_hdr, 0, sizeof(src_in_hdr));
    int hdr = s5_parse_udp(pkt, (size_t)total, &src_in_hdr);
    assert(hdr == 10);
    assert(src_in_hdr.sa.sa_family == AF_INET);
    assert(src_in_hdr.in.sin_addr.s_addr == client_dst.in.sin_addr.s_addr);
    assert(ntohs(src_in_hdr.in.sin_port) == 53);
    assert(memcmp(pkt + hdr, dns_answer, sizeof(dns_answer)) == 0);
}

static void tcp_dns_redirected(void) {
    union addr requested4 = make_v4("10.10.10.53", 53);
    union addr target4;
    redirect_tcp_target(&requested4, &target4);
    assert(target4.sa.sa_family == AF_INET);
    assert(ntohs(target4.in.sin_port) == 1253);
    char ip[INET_ADDRSTRLEN];
    assert(inet_ntop(AF_INET, &target4.in.sin_addr, ip, sizeof(ip)) != NULL);
    assert(strcmp(ip, "77.88.8.8") == 0);

    union addr normal = make_v4("93.184.216.34", 443);
    union addr target_norm;
    redirect_tcp_target(&normal, &target_norm);
    assert(target_norm.sa.sa_family == AF_INET);
    assert(target_norm.in.sin_addr.s_addr == normal.in.sin_addr.s_addr);
    assert(ntohs(target_norm.in.sin_port) == 443);
}

static void redirect_custom_dns(void) {
    union addr out;
    redirect_set_dns("9.9.9.9", 9953, "2620:fe::fe", 9953);
    union addr dst4 = make_v4("10.10.10.53", 53);
    assert(redirect_dns(&dst4, &out) == true);
    union addr want4 = make_v4("9.9.9.9", 9953);
    assert(out.in.sin_addr.s_addr == want4.in.sin_addr.s_addr);
    assert(out.in.sin_port == want4.in.sin_port);
    union addr dst6 = make_v6("fd00::53", 53);
    assert(redirect_dns(&dst6, &out) == true);
    assert(ntohs(out.in6.sin6_port) == 9953);

    /* Invalid values fall back to the built-in Yandex defaults */
    redirect_set_dns("not-an-ip", 9953, NULL, 0);
    assert(redirect_dns(&dst4, &out) == true);
    union addr yandex = make_v4("77.88.8.8", 1253);
    assert(out.in.sin_addr.s_addr == yandex.in.sin_addr.s_addr);
    assert(out.in.sin_port == yandex.in.sin_port);
}

int main(void) {
    redirect_custom_dns();
    redirect_set_dns(NULL, 0, NULL, 0);
    redirect_vdns4();
    redirect_vdns6();
    redirect_ignores_port_54();
    redirect_ignores_other_ip();
    quic_udp_443_blocked();
    quic_tcp_443_allowed();
    udp_reply_source_restored();
    tcp_dns_redirected();
    printf("test_redirect: all 8 tests passed\n");
    return 0;
}
