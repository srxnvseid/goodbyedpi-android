#include "dnsfb.h"
#include "config.h"

#include <pthread.h>
#include <string.h>

#define DNSFB_SYS_MAX 4

static const char *const PUBLIC4[] = {"1.1.1.1", "8.8.8.8"};
static const char *const PUBLIC6[] = {"2606:4700:4700::1111", "2001:4860:4860::8888"};

static pthread_mutex_t g_mu = PTHREAD_MUTEX_INITIALIZER;
static union addr g_sys[DNSFB_SYS_MAX];
static int g_sys_count = 0;
static int g_timeouts = 0;
static union addr g_chosen4;
static union addr g_chosen6;
static bool g_encrypted = false;

static bool make_addr(const char *ip, union addr *out) {
    memset(out, 0, sizeof(*out));
    if (inet_pton(AF_INET, ip, &out->in.sin_addr) == 1) {
        out->in.sin_family = AF_INET;
        out->in.sin_port = htons(53);
        return true;
    }
    if (inet_pton(AF_INET6, ip, &out->in6.sin6_addr) == 1) {
        out->in6.sin6_family = AF_INET6;
        out->in6.sin6_port = htons(53);
        return true;
    }
    return false;
}

static bool usable_system(const union addr *a) {
    if (a->sa.sa_family == AF_INET) {
        uint32_t ip = ntohl(a->in.sin_addr.s_addr);
        struct in_addr v;
        inet_pton(AF_INET, GDPI_VDNS4, &v);
        if (a->in.sin_addr.s_addr == v.s_addr) {
            return false; /* our own virtual resolver */
        }
        return (ip >> 24) != 127 && ip != 0;
    }
    struct in6_addr v6;
    inet_pton(AF_INET6, GDPI_VDNS6, &v6);
    if (memcmp(&a->in6.sin6_addr, &v6, 16) == 0) {
        return false;
    }
    if (IN6_IS_ADDR_LOOPBACK(&a->in6.sin6_addr) || IN6_IS_ADDR_UNSPECIFIED(&a->in6.sin6_addr) ||
        IN6_IS_ADDR_LINKLOCAL(&a->in6.sin6_addr)) {
        return false; /* link-local needs a scope id we do not have */
    }
    return true;
}

void dnsfb_reset(void) {
    __atomic_store_n(&g_timeouts, 0, __ATOMIC_RELAXED);
}

void dnsfb_set_system(const char *list) {
    pthread_mutex_lock(&g_mu);
    g_sys_count = 0;
    if (list) {
        char tok[64];
        size_t n = 0;
        for (const char *p = list;; p++) {
            char ch = *p;
            if (ch == ',' || ch == ' ' || ch == ';' || ch == '\0') {
                if (n > 0 && g_sys_count < DNSFB_SYS_MAX) {
                    tok[n] = '\0';
                    union addr a;
                    if (make_addr(tok, &a) && usable_system(&a)) {
                        g_sys[g_sys_count++] = a;
                    }
                }
                n = 0;
                if (ch == '\0') {
                    break;
                }
            } else if (n + 1 < sizeof(tok)) {
                tok[n++] = ch;
            }
        }
    }
    pthread_mutex_unlock(&g_mu);
}

static void set_port(union addr *a, int port) {
    if (a->sa.sa_family == AF_INET6) {
        a->in6.sin6_port = htons((uint16_t)port);
    } else {
        a->in.sin_port = htons((uint16_t)port);
    }
}

void dnsfb_set_chosen(const char *dns4, int port4, const char *dns6, int port6) {
    pthread_mutex_lock(&g_mu);
    memset(&g_chosen4, 0, sizeof(g_chosen4));
    memset(&g_chosen6, 0, sizeof(g_chosen6));
    if (dns4 && make_addr(dns4, &g_chosen4)) {
        set_port(&g_chosen4, port4);
    }
    if (dns6 && make_addr(dns6, &g_chosen6)) {
        set_port(&g_chosen6, port6);
    }
    g_encrypted = dns4 != NULL;
    pthread_mutex_unlock(&g_mu);
}

uint64_t dnsfb_timeout_ms(void) {
    pthread_mutex_lock(&g_mu);
    bool enc = g_encrypted;
    pthread_mutex_unlock(&g_mu);
    return enc ? DNSFB_TIMEOUT_ENC_MS : DNSFB_TIMEOUT_MS;
}

int dnsfb_targets(int family, enum dnsfb_tier tier, union addr *out, int max) {
    int count = 0;
    if (!out || max <= 0) {
        return 0;
    }
    const char *const *pub = (family == AF_INET6) ? PUBLIC6 : PUBLIC4;
    size_t npub = (family == AF_INET6) ? sizeof(PUBLIC6) / sizeof(PUBLIC6[0])
                                       : sizeof(PUBLIC4) / sizeof(PUBLIC4[0]);
    for (size_t i = 0; tier == DNSFB_PUBLIC && i < npub && count < max; i++) {
        if (make_addr(pub[i], &out[count])) {
            count++;
        }
    }
    pthread_mutex_lock(&g_mu);
    if (tier == DNSFB_CHOSEN) {
        const union addr *a = (family == AF_INET6) ? &g_chosen6 : &g_chosen4;
        if (a->sa.sa_family == family) {
            out[count++] = *a;
        }
    }
    for (int i = 0; tier == DNSFB_SYSTEM && i < g_sys_count && count < max; i++) {
        if (g_sys[i].sa.sa_family == family) {
            out[count++] = g_sys[i];
        }
    }
    pthread_mutex_unlock(&g_mu);
    return count;
}

void dnsfb_primary_reply(void) {
    __atomic_store_n(&g_timeouts, 0, __ATOMIC_RELAXED);
}

void dnsfb_primary_timeout(void) {
    int t = __atomic_load_n(&g_timeouts, __ATOMIC_RELAXED);
    if (t < 1000) {
        __atomic_store_n(&g_timeouts, t + 1, __ATOMIC_RELAXED);
    }
}

void dnsfb_hint_primary_dead(void) {
    __atomic_store_n(&g_timeouts, DNSFB_SUSPECT_AFTER, __ATOMIC_RELAXED);
}

bool dnsfb_primary_suspect(void) {
    return __atomic_load_n(&g_timeouts, __ATOMIC_RELAXED) >= DNSFB_SUSPECT_AFTER;
}
