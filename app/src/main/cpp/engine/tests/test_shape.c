#include <assert.h>
#include <stdio.h>
#include <string.h>

#include "shape.h"

static union addr v4(const char *ip, int port) {
    union addr a;
    memset(&a, 0, sizeof(a));
    a.in.sin_family = AF_INET;
    inet_pton(AF_INET, ip, &a.in.sin_addr);
    a.in.sin_port = htons((uint16_t)port);
    return a;
}

static void game_ports_keep_v01_shape(void) {
    shape_reset();
    union addr web = v4("192.0.2.1", 443);
    union addr http = v4("192.0.2.1", 80);
    union addr game = v4("192.0.2.1", 17500);
    assert(!shape_use_classic(&web));
    assert(!shape_use_classic(&http));
    assert(shape_use_classic(&game));
}

static void failing_server_toggles(void) {
    shape_reset();
    union addr a = v4("192.0.2.1", 443);
    union addr b = v4("192.0.2.2", 443);
    shape_failed(&a, false);
    assert(shape_use_classic(&a));
    assert(!shape_use_classic(&b));
    shape_failed(&a, false); /* a parallel connection reporting late */
    assert(shape_use_classic(&a));
    shape_failed(&a, true);
    assert(!shape_use_classic(&a));
}

static void ipv6_and_eviction(void) {
    shape_reset();
    union addr s;
    memset(&s, 0, sizeof(s));
    s.in6.sin6_family = AF_INET6;
    s.in6.sin6_port = htons(443);
    inet_pton(AF_INET6, "2001:db8::1", &s.in6.sin6_addr);
    shape_failed(&s, false);
    assert(shape_use_classic(&s));
    for (int i = 0; i < 128; i++) {
        char ip[32];
        snprintf(ip, sizeof(ip), "198.51.100.%d", i);
        union addr a = v4(ip, 443);
        shape_failed(&a, false);
        assert(shape_use_classic(&a));
    }
    assert(!shape_use_classic(&s));
}

int main(void) {
    game_ports_keep_v01_shape();
    failing_server_toggles();
    ipv6_and_eviction();
    printf("test_shape: OK\n");
    return 0;
}
