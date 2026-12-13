#include <assert.h>
#include <stdio.h>
#include <string.h>

#include "dnsfb.h"

static void ip_of(const union addr *a, char *buf, size_t cap) {
    if (a->sa.sa_family == AF_INET) {
        inet_ntop(AF_INET, &a->in.sin_addr, buf, (socklen_t)cap);
    } else {
        inet_ntop(AF_INET6, &a->in6.sin6_addr, buf, (socklen_t)cap);
    }
}

static void public_first_then_system(void) {
    dnsfb_set_system("192.168.1.1, 10.10.10.53,127.0.0.1 2001:db8::1,fe80::1,fd00::53");
    union addr out[DNSFB_MAX_TARGETS];
    char ip[64];

    int n = dnsfb_targets(AF_INET, out, DNSFB_MAX_TARGETS);
    assert(n == 3);
    ip_of(&out[0], ip, sizeof(ip));
    assert(strcmp(ip, "1.1.1.1") == 0);
    ip_of(&out[2], ip, sizeof(ip));
    assert(strcmp(ip, "192.168.1.1") == 0);
    assert(ntohs(out[2].in.sin_port) == 53);

    n = dnsfb_targets(AF_INET6, out, DNSFB_MAX_TARGETS);
    assert(n == 3);
    ip_of(&out[2], ip, sizeof(ip));
    assert(strcmp(ip, "2001:db8::1") == 0);
    assert(ntohs(out[2].in6.sin6_port) == 53);

    dnsfb_set_system(NULL);
    assert(dnsfb_targets(AF_INET, out, DNSFB_MAX_TARGETS) == 2);
    assert(dnsfb_targets(AF_INET, out, 1) == 1);
}

static void suspect_after_timeouts(void) {
    dnsfb_reset();
    assert(!dnsfb_primary_suspect());
    for (int i = 0; i < DNSFB_SUSPECT_AFTER - 1; i++) {
        dnsfb_primary_timeout();
    }
    assert(!dnsfb_primary_suspect());
    dnsfb_primary_timeout();
    assert(dnsfb_primary_suspect());
    dnsfb_primary_reply();
    assert(!dnsfb_primary_suspect());
    dnsfb_hint_primary_dead();
    assert(dnsfb_primary_suspect());
    dnsfb_reset();
    assert(!dnsfb_primary_suspect());
}

int main(void) {
    public_first_then_system();
    suspect_after_timeouts();
    printf("test_dnsfb: OK\n");
    return 0;
}
