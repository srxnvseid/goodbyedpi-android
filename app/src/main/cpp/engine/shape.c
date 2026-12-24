#include "shape.h"

#include <string.h>

#define SHAPE_MAX 128 /* oldest entry is replaced when full */

static union addr g_classic[SHAPE_MAX];
static bool g_no_decoy[SHAPE_MAX];
static int g_next = 0;

static uint16_t port_of(const union addr *a) {
    return ntohs(a->sa.sa_family == AF_INET6 ? a->in6.sin6_port : a->in.sin_port);
}

static bool same_server(const union addr *a, const union addr *b) {
    if (a->sa.sa_family != b->sa.sa_family || port_of(a) != port_of(b)) {
        return false;
    }
    if (a->sa.sa_family == AF_INET) {
        return a->in.sin_addr.s_addr == b->in.sin_addr.s_addr;
    }
    return a->sa.sa_family == AF_INET6 &&
           memcmp(&a->in6.sin6_addr, &b->in6.sin6_addr, 16) == 0;
}

static int find(const union addr *server) {
    for (int i = 0; i < SHAPE_MAX; i++) {
        if (same_server(&g_classic[i], server)) {
            return i;
        }
    }
    return -1;
}

void shape_reset(void) {
    memset(g_classic, 0, sizeof(g_classic));
    memset(g_no_decoy, 0, sizeof(g_no_decoy));
    g_next = 0;
}

bool shape_use_classic(const union addr *server) {
    uint16_t port = port_of(server);
    return (port != 80 && port != 443) || find(server) >= 0;
}

bool shape_no_decoy(const union addr *server) {
    int i = find(server);
    return i >= 0 && g_no_decoy[i];
}

void shape_failed(const union addr *server, bool was_classic, bool alert) {
    int i = find(server);
    if (i >= 0 && (!was_classic || (alert && !g_no_decoy[i]))) {
        g_no_decoy[i] = g_no_decoy[i] || alert;
    } else if (i >= 0) {
        memset(&g_classic[i], 0, sizeof(g_classic[i]));
        g_no_decoy[i] = false;
    } else if (!was_classic || alert) {
        g_classic[g_next] = *server;
        g_no_decoy[g_next] = alert;
        g_next = (g_next + 1) % SHAPE_MAX;
    }
}
