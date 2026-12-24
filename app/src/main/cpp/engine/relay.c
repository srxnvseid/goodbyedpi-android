#include "relay.h"
#include "config.h"
#include "desync.h"
#include "dnsfb.h"
#include "guard.h"
#include "loop.h"
#include "quic.h"
#include "redirect.h"
#include "shape.h"
#include "socks5.h"
#include "tls.h"

#include <errno.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/socket.h>
#include <unistd.h>
#ifdef __linux__
#include <sys/utsname.h>
#endif

#define RELAY_BUF_SIZE       32768
#define UDP_MAX_FLOWS        32
#define UDP_PKT_MAX          65536
#define HANDSHAKE_TIMEOUT_MS 15000ULL
#define CONNECT_TIMEOUT_MS   15000ULL
#define TCP_IDLE_TIMEOUT_MS  300000ULL
#define UDP_IDLE_TIMEOUT_MS  60000ULL
#define DNS_PEND_MAX         8
#define DNS_QUERY_MAX        512
#define DNS_PEND_TTL_MS      5000ULL

/* Fake-guard probe of one TLS connection that used the decoy. */
enum fake_probe {
    PROBE_NONE = 0,
    PROBE_WAIT_SERVER,  /* decoy sent, waiting for the server's first bytes */
    PROBE_WAIT_CLIENT   /* server answered, waiting for the client's next flight */
};

/* A DNS query waiting for an answer, kept so it can be re-sent to fallbacks. */
struct dns_pend {
    bool used;
    bool fb_sent;
    bool sys_sent;
    uint64_t fb_ms;
    uint16_t id;
    uint16_t len;
    uint64_t sent_ms;
    uint8_t q[DNS_QUERY_MAX];
};

enum conn_state {
    ST_GREET = 0,
    ST_REQ,
    ST_CONNECTING,
    ST_RELAY,
    ST_UDP_ASSOC
};

struct tcp_conn;

struct udp_flow {
    struct ev_node ev;
    struct tcp_conn *owner;
    union addr client_dst;
    union addr remote_dst;
    uint64_t last_active_ms;
    bool active;
    bool is_dns;
    struct dns_pend *pend; /* DNS_PEND_MAX entries, allocated on first query */
};

struct tcp_conn {
    struct tcp_conn *prev;
    struct tcp_conn *next;

    enum conn_state state;
    bool closed;
    bool client_eof;
    bool remote_eof;
    bool desync_done;
    uint8_t fake_probe;
    bool shape_wait;    /* hello sent, server has not answered yet */
    bool shape_classic; /* it was sent in v0.1's shape */
    uint64_t hello_ms;
    union addr remote_addr;
    int remote_family;
    uint64_t last_active_ms;

    struct ev_node client_ev;
    struct ev_node remote_ev;

    uint8_t c2s[RELAY_BUF_SIZE];
    size_t c2s_off;
    size_t c2s_len;

    uint8_t s2c[RELAY_BUF_SIZE];
    size_t s2c_off;
    size_t s2c_len;

    /* UDP ASSOCIATE state */
    struct ev_node udp_local_ev;
    union addr client_udp_addr;
    bool has_client_udp_addr;
    struct udp_flow flows[UDP_MAX_FLOWS];
};

static struct tcp_conn *g_conns = NULL;
static struct engine_cfg g_cfg = {
    .split_pos = GDPI_SPLIT_POS,
    .fake_on = GDPI_FAKE,
    .fake_ttl = GDPI_FAKE_TTL,
    .ipv6 = true,
    .disorder = GDPI_DISORDER,
    .tlsrec = false,
    .host_split = false
};

static bool kernel_supports_fake(void) {
#ifdef __linux__
    struct utsname u;
    if (uname(&u) == 0) {
        return guard_kernel_release_ok(u.release);
    }
#endif
    return true;
}

void relay_set_config(const struct engine_cfg *cfg) {
    dnsfb_reset();
    shape_reset();
    guard_reset(cfg ? cfg->fake_on : GDPI_FAKE, kernel_supports_fake());
    if (!cfg) {
        g_cfg.split_pos = GDPI_SPLIT_POS;
        g_cfg.fake_on = GDPI_FAKE;
        g_cfg.fake_ttl = GDPI_FAKE_TTL;
        g_cfg.ipv6 = true;
        g_cfg.disorder = GDPI_DISORDER;
        g_cfg.tlsrec = false;
        g_cfg.host_split = false;
        redirect_set_dns(NULL, 0, NULL, 0);
        return;
    }
    g_cfg.split_pos = (cfg->split_pos > 0 && cfg->split_pos <= 64)
                          ? cfg->split_pos
                          : GDPI_SPLIT_POS;
    g_cfg.fake_on = cfg->fake_on;
    g_cfg.fake_ttl = (cfg->fake_ttl > 0 && cfg->fake_ttl <= 255)
                         ? cfg->fake_ttl
                         : GDPI_FAKE_TTL;
    g_cfg.ipv6 = cfg->ipv6;
    g_cfg.disorder = cfg->disorder;
    g_cfg.tlsrec = cfg->tlsrec;
    g_cfg.host_split = cfg->host_split;
    redirect_set_dns(cfg->dns4, cfg->dns4_port, cfg->dns6, cfg->dns6_port);
}

static void compact_c2s(struct tcp_conn *c);

/*
 * Prepare the first client payload of a connection: optionally split the TLS
 * ClientHello into two records inside the hostname (rewrites c2s in place,
 * +5 bytes) and pick the TCP split position. Returns the split position.
 */
static size_t prepare_first_payload(struct tcp_conn *c, enum kind k) {
    size_t split = (size_t)g_cfg.split_pos;
    if (k == K_OTHER || (!g_cfg.tlsrec && !g_cfg.host_split)) {
        return split;
    }
    c->shape_classic = shape_use_classic(&c->remote_addr);
    if (k == K_TLS_HELLO) {
        c->shape_wait = true;
        c->hello_ms = loop_now_ms();
    }
    if (c->shape_classic) {
        return split;
    }
    compact_c2s(c);
    size_t avail = c->c2s_len;
    size_t host_off = 0;
    size_t host_len = 0;
    bool found = (k == K_TLS_HELLO)
                     ? tls_find_sni(c->c2s, avail, &host_off, &host_len)
                     : http_find_host(c->c2s, avail, &host_off, &host_len);
    if (!found) {
        return split;
    }
    size_t rec_pos = 0;
    if (k == K_TLS_HELLO && g_cfg.tlsrec) {
        rec_pos = host_off + 1;
        size_t nl = tls_split_record(c->c2s, avail, RELAY_BUF_SIZE, rec_pos);
        if (nl > 0) {
            c->c2s_len = nl;
        } else {
            rec_pos = 0;
        }
    }
    if (g_cfg.host_split) {
        split = host_split_pos(host_off, host_len);
        if (rec_pos > 0 && split >= rec_pos) {
            split += 5;
        }
    } else if (rec_pos > 0 && split >= rec_pos) {
        split += 5;
    }
    return split;
}

static socklen_t addr_socklen(const union addr *a) {
    if (a->sa.sa_family == AF_INET) {
        return sizeof(struct sockaddr_in);
    }
    if (a->sa.sa_family == AF_INET6) {
        return sizeof(struct sockaddr_in6);
    }
    return 0;
}

static bool addr_equal(const union addr *a, const union addr *b) {
    if (a->sa.sa_family != b->sa.sa_family) {
        return false;
    }
    if (a->sa.sa_family == AF_INET) {
        return a->in.sin_port == b->in.sin_port &&
               a->in.sin_addr.s_addr == b->in.sin_addr.s_addr;
    }
    if (a->sa.sa_family == AF_INET6) {
        return a->in6.sin6_port == b->in6.sin6_port &&
               memcmp(&a->in6.sin6_addr, &b->in6.sin6_addr, 16) == 0;
    }
    return false;
}

static void conn_list_add(struct tcp_conn *c) {
    c->prev = NULL;
    c->next = g_conns;
    if (g_conns) {
        g_conns->prev = c;
    }
    g_conns = c;
}

static void conn_list_remove(struct tcp_conn *c) {
    if (c->prev) {
        c->prev->next = c->next;
    } else if (g_conns == c) {
        g_conns = c->next;
    }
    if (c->next) {
        c->next->prev = c->prev;
    }
    c->prev = NULL;
    c->next = NULL;
}

static void close_udp_flow(struct udp_flow *f) {
    if (!f->active) {
        return;
    }
    if (f->ev.fd >= 0) {
        loop_del_fd(f->ev.fd);
        close(f->ev.fd);
        f->ev.fd = -1;
    }
    free(f->pend);
    f->pend = NULL;
    f->is_dns = false;
    f->active = false;
}

static void close_conn(struct tcp_conn *c) {
    if (!c || c->closed) {
        return;
    }
    c->closed = true;
    conn_list_remove(c);
    if (c->shape_wait && loop_now_ms() - c->hello_ms >= SHAPE_SILENT_MS) {
        shape_failed(&c->remote_addr, c->shape_classic);
    }

    if (c->client_ev.fd >= 0) {
        loop_del_fd(c->client_ev.fd);
        close(c->client_ev.fd);
        c->client_ev.fd = -1;
    }
    if (c->remote_ev.fd >= 0) {
        loop_del_fd(c->remote_ev.fd);
        close(c->remote_ev.fd);
        c->remote_ev.fd = -1;
    }
    if (c->udp_local_ev.fd >= 0) {
        loop_del_fd(c->udp_local_ev.fd);
        close(c->udp_local_ev.fd);
        c->udp_local_ev.fd = -1;
    }
    for (int i = 0; i < UDP_MAX_FLOWS; i++) {
        close_udp_flow(&c->flows[i]);
    }
    loop_defer_free(c, NULL);
}

static bool queue_s2c(struct tcp_conn *c, const uint8_t *data, size_t len) {
    if (c->s2c_off > 0 && c->s2c_len + len > RELAY_BUF_SIZE) {
        size_t rem = c->s2c_len - c->s2c_off;
        memmove(c->s2c, c->s2c + c->s2c_off, rem);
        c->s2c_off = 0;
        c->s2c_len = rem;
    }
    if (c->s2c_len + len > RELAY_BUF_SIZE) {
        return false;
    }
    memcpy(c->s2c + c->s2c_len, data, len);
    c->s2c_len += len;
    return true;
}

static void compact_c2s(struct tcp_conn *c) {
    if (c->c2s_off == 0) {
        return;
    }
    size_t rem = c->c2s_len - c->c2s_off;
    if (rem > 0) {
        memmove(c->c2s, c->c2s + c->c2s_off, rem);
    }
    c->c2s_off = 0;
    c->c2s_len = rem;
}

static void compact_s2c(struct tcp_conn *c) {
    if (c->s2c_off == 0) {
        return;
    }
    size_t rem = c->s2c_len - c->s2c_off;
    if (rem > 0) {
        memmove(c->s2c, c->s2c + c->s2c_off, rem);
    }
    c->s2c_off = 0;
    c->s2c_len = rem;
}

static void update_epoll(struct tcp_conn *c) {
    if (c->closed) {
        return;
    }

    if (c->client_ev.fd >= 0) {
        uint32_t cev = 0;
        if (!c->client_eof) {
            if (c->state == ST_UDP_ASSOC || c->c2s_len < RELAY_BUF_SIZE) {
                cev |= EPOLLIN;
            }
        }
        if (c->s2c_off < c->s2c_len) {
            cev |= EPOLLOUT;
        }
        loop_mod_fd(&c->client_ev, cev);
    }

    if (c->remote_ev.fd >= 0) {
        uint32_t rev = 0;
        if (c->state == ST_CONNECTING) {
            rev = EPOLLOUT;
        } else if (c->state == ST_RELAY) {
            if (!c->remote_eof && c->s2c_len < RELAY_BUF_SIZE) {
                rev |= EPOLLIN;
            }
            if (c->c2s_off < c->c2s_len) {
                rev |= EPOLLOUT;
            }
        }
        loop_mod_fd(&c->remote_ev, rev);
    }
}

static bool flush_s2c(struct tcp_conn *c) {
    while (c->s2c_off < c->s2c_len) {
        ssize_t n = send(c->client_ev.fd, c->s2c + c->s2c_off,
                         c->s2c_len - c->s2c_off, MSG_NOSIGNAL);
        if (n > 0) {
            c->s2c_off += (size_t)n;
            c->last_active_ms = loop_now_ms();
        } else if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            break;
        } else if (n < 0 && errno == EINTR) {
            continue;
        } else {
            return false;
        }
    }
    if (c->s2c_off == c->s2c_len) {
        c->s2c_off = 0;
        c->s2c_len = 0;
    }
    return true;
}

static bool flush_c2s(struct tcp_conn *c) {
    if (!c->desync_done && c->c2s_off < c->c2s_len) {
        enum kind k = classify(c->c2s + c->c2s_off, c->c2s_len - c->c2s_off);
        size_t split = prepare_first_payload(c, k);
        const uint8_t *p = c->c2s + c->c2s_off;
        size_t avail = c->c2s_len - c->c2s_off;
        struct dcfg cfg = {
            .split_pos = split,
            .disorder = g_cfg.disorder,
            .fake = g_cfg.fake_on && guard_fake_allowed(),
            .fake_ttl = (uint8_t)g_cfg.fake_ttl
        };
        struct step plan[4];
        int nsteps = desync_plan(k, avail, &cfg, plan, 4);
        bool fake_used = false;
        int sent = desync_send(c->remote_ev.fd, c->remote_family, p, avail, plan, nsteps,
                               &fake_used);
        if (sent < 0) {
            return false;
        }
        if (fake_used && k == K_TLS_HELLO) {
            c->fake_probe = PROBE_WAIT_SERVER;
        }
        c->c2s_off += (size_t)sent;
        c->desync_done = true;
        c->last_active_ms = loop_now_ms();
        if (c->c2s_off == c->c2s_len) {
            c->c2s_off = 0;
            c->c2s_len = 0;
            return true;
        }
    }

    while (c->c2s_off < c->c2s_len) {
        ssize_t n = send(c->remote_ev.fd, c->c2s + c->c2s_off,
                         c->c2s_len - c->c2s_off, MSG_NOSIGNAL);
        if (n > 0) {
            c->c2s_off += (size_t)n;
            c->last_active_ms = loop_now_ms();
        } else if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            break;
        } else if (n < 0 && errno == EINTR) {
            continue;
        } else {
            return false;
        }
    }
    if (c->c2s_off == c->c2s_len) {
        c->c2s_off = 0;
        c->c2s_len = 0;
    }
    return true;
}

static void on_remote_event(struct ev_node *node, uint32_t events);
static void on_udp_local_event(struct ev_node *node, uint32_t events);
static void on_udp_remote_event(struct ev_node *node, uint32_t events);

static void send_s5_reply(struct tcp_conn *c, uint8_t rep, uint32_t ip_net, uint16_t port_net) {
    uint8_t reply[10];
    reply[0] = S5_VER;
    reply[1] = rep;
    reply[2] = 0x00;
    reply[3] = S5_ATYP_IPV4;
    memcpy(reply + 4, &ip_net, 4);
    memcpy(reply + 8, &port_net, 2);
    queue_s2c(c, reply, sizeof(reply));
    flush_s2c(c);
}

static void enter_relay_state(struct tcp_conn *c) {
    c->state = ST_RELAY;
    send_s5_reply(c, 0x00, 0, 0);
    if (c->c2s_off < c->c2s_len) {
        if (!flush_c2s(c)) {
            close_conn(c);
            return;
        }
    }
    if (c->client_eof && c->c2s_off == c->c2s_len) {
        shutdown(c->remote_ev.fd, SHUT_WR);
    }
    update_epoll(c);
}

static void start_tcp_connect(struct tcp_conn *c, const union addr *requested) {
    union addr target;
    if (!redirect_dns(requested, &target)) {
        target = *requested;
    } else if (dnsfb_primary_suspect()) {
        /* DNS over TCP while the upstream is unreachable: use a fallback. */
        union addr fb[DNSFB_MAX_TARGETS];
        int nfb = dnsfb_targets(target.sa.sa_family, false, fb, DNSFB_MAX_TARGETS);
        if (nfb > 0) {
            target = fb[0];
        }
    }

    if (!g_cfg.ipv6 && target.sa.sa_family == AF_INET6) {
        send_s5_reply(c, 0x04, 0, 0);
        close_conn(c);
        return;
    }

    socklen_t slen = addr_socklen(&target);
    if (slen == 0) {
        send_s5_reply(c, 0x08, 0, 0);
        close_conn(c);
        return;
    }

    int fd = socket(target.sa.sa_family, SOCK_STREAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    if (fd < 0) {
        send_s5_reply(c, 0x01, 0, 0);
        close_conn(c);
        return;
    }

    int one = 1;
    setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));

    c->remote_family = target.sa.sa_family;
    c->remote_addr = target;
    c->remote_ev.fd = fd;
    c->remote_ev.on_event = on_remote_event;

    int rc = connect(fd, &target.sa, slen);
    if (rc == 0) {
        if (loop_add_fd(&c->remote_ev, EPOLLIN) < 0) {
            close_conn(c);
            return;
        }
        enter_relay_state(c);
        return;
    }

    if (errno == EINPROGRESS) {
        c->state = ST_CONNECTING;
        c->last_active_ms = loop_now_ms();
        if (loop_add_fd(&c->remote_ev, EPOLLOUT) < 0) {
            close_conn(c);
            return;
        }
        update_epoll(c);
        return;
    }

    send_s5_reply(c, 0x05, 0, 0);
    close_conn(c);
}

static void start_udp_assoc(struct tcp_conn *c) {
    int ufd = socket(AF_INET, SOCK_DGRAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    if (ufd < 0) {
        send_s5_reply(c, 0x01, 0, 0);
        close_conn(c);
        return;
    }

    struct sockaddr_in baddr;
    memset(&baddr, 0, sizeof(baddr));
    baddr.sin_family = AF_INET;
    baddr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    baddr.sin_port = 0;

    if (bind(ufd, (struct sockaddr *)&baddr, sizeof(baddr)) < 0) {
        close(ufd);
        send_s5_reply(c, 0x01, 0, 0);
        close_conn(c);
        return;
    }

    socklen_t blen = sizeof(baddr);
    if (getsockname(ufd, (struct sockaddr *)&baddr, &blen) < 0) {
        close(ufd);
        send_s5_reply(c, 0x01, 0, 0);
        close_conn(c);
        return;
    }

    c->udp_local_ev.fd = ufd;
    c->udp_local_ev.on_event = on_udp_local_event;
    if (loop_add_fd(&c->udp_local_ev, EPOLLIN) < 0) {
        close(ufd);
        c->udp_local_ev.fd = -1;
        send_s5_reply(c, 0x01, 0, 0);
        close_conn(c);
        return;
    }

    c->state = ST_UDP_ASSOC;
    c->last_active_ms = loop_now_ms();
    send_s5_reply(c, 0x00, baddr.sin_addr.s_addr, baddr.sin_port);
    update_epoll(c);
}

static struct udp_flow *find_or_create_udp_flow(struct tcp_conn *c,
                                                const union addr *client_dst,
                                                const union addr *remote_dst) {
    uint64_t now = loop_now_ms();
    int free_idx = -1;
    int oldest_idx = 0;
    uint64_t oldest_ts = UINT64_MAX;

    for (int i = 0; i < UDP_MAX_FLOWS; i++) {
        if (c->flows[i].active) {
            if (addr_equal(&c->flows[i].client_dst, client_dst)) {
                c->flows[i].last_active_ms = now;
                return &c->flows[i];
            }
            if (c->flows[i].last_active_ms < oldest_ts) {
                oldest_ts = c->flows[i].last_active_ms;
                oldest_idx = i;
            }
        } else if (free_idx < 0) {
            free_idx = i;
        }
    }

    int slot = free_idx >= 0 ? free_idx : oldest_idx;
    if (c->flows[slot].active) {
        close_udp_flow(&c->flows[slot]);
    }

    int rfd = socket(remote_dst->sa.sa_family, SOCK_DGRAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    if (rfd < 0) {
        return NULL;
    }

    struct udp_flow *f = &c->flows[slot];
    f->ev.fd = rfd;
    f->ev.on_event = on_udp_remote_event;
    f->owner = c;
    f->client_dst = *client_dst;
    f->remote_dst = *remote_dst;
    f->last_active_ms = now;
    f->active = true;
    f->is_dns = false;
    f->pend = NULL;

    if (loop_add_fd(&f->ev, EPOLLIN) < 0) {
        close(rfd);
        f->ev.fd = -1;
        f->active = false;
        return NULL;
    }

    return f;
}

static void dns_send_fallbacks(struct udp_flow *f, bool system, const uint8_t *q, size_t len) {
    union addr fb[DNSFB_MAX_TARGETS];
    int n = dnsfb_targets(f->remote_dst.sa.sa_family, system, fb, DNSFB_MAX_TARGETS);
    for (int i = 0; i < n; i++) {
        sendto(f->ev.fd, q, len, MSG_NOSIGNAL, &fb[i].sa, addr_socklen(&fb[i]));
    }
}

/* Remember a DNS query so it can go to the fallbacks if the upstream is silent. */
static void dns_track(struct udp_flow *f, const uint8_t *q, size_t len) {
    if (len < 12 || len > DNS_QUERY_MAX) {
        return;
    }
    if (!f->pend) {
        f->pend = calloc(DNS_PEND_MAX, sizeof(struct dns_pend));
        if (!f->pend) {
            return;
        }
    }
    uint64_t now = loop_now_ms();
    int slot = 0;
    uint64_t oldest = UINT64_MAX;
    for (int i = 0; i < DNS_PEND_MAX; i++) {
        if (!f->pend[i].used) {
            slot = i;
            break;
        }
        if (f->pend[i].sent_ms < oldest) {
            oldest = f->pend[i].sent_ms;
            slot = i;
        }
    }
    struct dns_pend *p = &f->pend[slot];
    p->used = true;
    p->id = (uint16_t)((q[0] << 8) | q[1]);
    p->len = (uint16_t)len;
    p->sent_ms = now;
    memcpy(p->q, q, len);
    p->fb_sent = false;
    p->sys_sent = false;
    if (dnsfb_primary_suspect()) {
        /* Upstream is known to be unreachable: do not make every lookup wait. */
        dns_send_fallbacks(f, false, q, len);
        p->fb_sent = true;
        p->fb_ms = now;
    }
}

static void dns_untrack(struct udp_flow *f, uint16_t id) {
    if (!f->pend) {
        return;
    }
    for (int i = 0; i < DNS_PEND_MAX; i++) {
        if (f->pend[i].used && f->pend[i].id == id) {
            f->pend[i].used = false;
        }
    }
}

static void dns_tick_flow(struct udp_flow *f, uint64_t now) {
    if (!f->active || !f->is_dns || !f->pend || f->ev.fd < 0) {
        return;
    }
    for (int i = 0; i < DNS_PEND_MAX; i++) {
        struct dns_pend *p = &f->pend[i];
        if (!p->used) {
            continue;
        }
        uint64_t age = now - p->sent_ms;
        if (age > DNS_PEND_TTL_MS) {
            p->used = false;
        } else if (!p->fb_sent && age >= DNSFB_TIMEOUT_MS) {
            dnsfb_primary_timeout();
            dns_send_fallbacks(f, false, p->q, p->len);
            p->fb_sent = true;
            p->fb_ms = now;
        } else if (p->fb_sent && !p->sys_sent && now - p->fb_ms >= DNSFB_SYSTEM_DELAY_MS) {
            dns_send_fallbacks(f, true, p->q, p->len);
            p->sys_sent = true;
        }
    }
}

static void on_udp_local_event(struct ev_node *node, uint32_t events) {
    struct tcp_conn *c = (struct tcp_conn *)((char *)node - offsetof(struct tcp_conn, udp_local_ev));
    if (c->closed) {
        return;
    }
    if (events & (EPOLLERR | EPOLLHUP)) {
        close_conn(c);
        return;
    }

    uint8_t buf[UDP_PKT_MAX];
    for (;;) {
        union addr from;
        memset(&from, 0, sizeof(from));
        socklen_t from_len = sizeof(from);
        ssize_t n = recvfrom(node->fd, buf, sizeof(buf), 0, &from.sa, &from_len);
        if (n < 0) {
            if (errno == EAGAIN || errno == EWOULDBLOCK) {
                break;
            }
            if (errno == EINTR) {
                continue;
            }
            break;
        }

        c->client_udp_addr = from;
        c->has_client_udp_addr = true;
        c->last_active_ms = loop_now_ms();

        union addr client_dst;
        int hdr = s5_parse_udp(buf, (size_t)n, &client_dst);
        if (hdr < 0 || (client_dst.sa.sa_family != AF_INET && client_dst.sa.sa_family != AF_INET6)) {
            continue;
        }

        if (quic_blocked(IPPROTO_UDP, &client_dst)) {
            /* Tell the app right away that QUIC is unavailable so it switches
             * to TCP (which we can unblock) instead of waiting for a timeout. */
            uint8_t vn[128];
            size_t vlen = quic_build_version_negotiation(buf + hdr, (size_t)(n - hdr), vn, sizeof(vn));
            if (vlen > 0) {
                uint8_t reply[192];
                int total = redirect_build_udp_reply(&client_dst, &client_dst, vn, vlen,
                                                     reply, sizeof(reply));
                if (total > 0) {
                    sendto(c->udp_local_ev.fd, reply, (size_t)total, MSG_NOSIGNAL,
                           &c->client_udp_addr.sa, addr_socklen(&c->client_udp_addr));
                }
            }
            continue;
        }
        if (!g_cfg.ipv6 && client_dst.sa.sa_family == AF_INET6) {
            continue;
        }

        const uint8_t *payload = buf + hdr;
        size_t payload_len = (size_t)(n - hdr);

        union addr remote_dst;
        bool is_dns = redirect_dns(&client_dst, &remote_dst);
        if (!is_dns) {
            remote_dst = client_dst;
        }
        struct udp_flow *flow = find_or_create_udp_flow(c, &client_dst, &remote_dst);
        if (!flow) {
            continue;
        }
        flow->is_dns = is_dns;

        sendto(flow->ev.fd, payload, payload_len, MSG_NOSIGNAL,
               &flow->remote_dst.sa, addr_socklen(&flow->remote_dst));
        if (is_dns) {
            dns_track(flow, payload, payload_len);
        }
    }
}

static void on_udp_remote_event(struct ev_node *node, uint32_t events) {
    struct udp_flow *f = (struct udp_flow *)((char *)node - offsetof(struct udp_flow, ev));
    if (!f->active || !f->owner || f->owner->closed) {
        return;
    }
    if (events & (EPOLLERR | EPOLLHUP)) {
        close_udp_flow(f);
        return;
    }

    struct tcp_conn *c = f->owner;
    uint8_t payload[UDP_PKT_MAX - 32];
    uint8_t out[UDP_PKT_MAX];

    for (;;) {
        union addr from_upstream;
        memset(&from_upstream, 0, sizeof(from_upstream));
        socklen_t from_len = sizeof(from_upstream);
        ssize_t n = recvfrom(node->fd, payload, sizeof(payload), 0, &from_upstream.sa, &from_len);
        if (n < 0) {
            if (errno == EAGAIN || errno == EWOULDBLOCK) {
                break;
            }
            if (errno == EINTR) {
                continue;
            }
            break;
        }

        f->last_active_ms = loop_now_ms();
        c->last_active_ms = f->last_active_ms;

        if (f->is_dns) {
            if (addr_equal(&from_upstream, &f->remote_dst)) {
                dnsfb_primary_reply();
            }
            if (n >= 2) {
                dns_untrack(f, (uint16_t)((payload[0] << 8) | payload[1]));
            }
        }

        if (!c->has_client_udp_addr) {
            continue;
        }

        int total = redirect_build_udp_reply(&f->client_dst, &from_upstream,
                                             payload, (size_t)n, out, sizeof(out));
        if (total < 0) {
            continue;
        }

        sendto(c->udp_local_ev.fd, out, (size_t)total, MSG_NOSIGNAL,
               &c->client_udp_addr.sa, addr_socklen(&c->client_udp_addr));
    }
}

static void process_handshake(struct tcp_conn *c) {
    for (;;) {
        if (c->closed) {
            return;
        }
        size_t avail = c->c2s_len - c->c2s_off;
        const uint8_t *p = c->c2s + c->c2s_off;

        if (c->state == ST_GREET) {
            if (avail < 2) {
                return;
            }
            if (p[0] != S5_VER) {
                close_conn(c);
                return;
            }
            size_t need = 2 + (size_t)p[1];
            if (avail < need) {
                return;
            }
            c->c2s_off += need;
            compact_c2s(c);

            const uint8_t resp[2] = {S5_VER, 0x00};
            queue_s2c(c, resp, sizeof(resp));
            if (!flush_s2c(c)) {
                close_conn(c);
                return;
            }
            c->state = ST_REQ;
            continue;
        }

        if (c->state == ST_REQ) {
            struct s5_req req;
            int used = s5_parse_request(p, avail, &req);
            if (used == 0) {
                return;
            }
            if (used < 0) {
                close_conn(c);
                return;
            }
            c->c2s_off += (size_t)used;
            compact_c2s(c);

            if (req.cmd == S5_CMD_CONNECT) {
                start_tcp_connect(c, &req.dst);
            } else if (req.cmd == S5_CMD_UDP) {
                start_udp_assoc(c);
            } else {
                send_s5_reply(c, 0x07, 0, 0);
                close_conn(c);
            }
            return;
        }

        return;
    }
}

static void check_half_close(struct tcp_conn *c) {
    if (c->closed || c->state != ST_RELAY) {
        return;
    }
    if (c->client_eof && c->c2s_off == c->c2s_len && c->remote_ev.fd >= 0) {
        shutdown(c->remote_ev.fd, SHUT_WR);
    }
    if (c->remote_eof && c->s2c_off == c->s2c_len && c->client_ev.fd >= 0) {
        shutdown(c->client_ev.fd, SHUT_WR);
    }
    if (c->client_eof && c->remote_eof &&
        c->c2s_off == c->c2s_len && c->s2c_off == c->s2c_len) {
        close_conn(c);
    }
}

static void on_client_event(struct ev_node *node, uint32_t events) {
    struct tcp_conn *c = (struct tcp_conn *)((char *)node - offsetof(struct tcp_conn, client_ev));
    if (c->closed) {
        return;
    }
    if (events & EPOLLERR) {
        close_conn(c);
        return;
    }

    if (events & EPOLLOUT) {
        if (!flush_s2c(c)) {
            close_conn(c);
            return;
        }
        compact_s2c(c);
    }

    if (events & (EPOLLIN | EPOLLHUP)) {
        if (c->state == ST_UDP_ASSOC) {
            uint8_t drain[64];
            ssize_t n = recv(node->fd, drain, sizeof(drain), 0);
            if (n == 0 || (n < 0 && errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR)) {
                close_conn(c);
                return;
            }
            if (events & EPOLLHUP) {
                close_conn(c);
                return;
            }
        } else if (!c->client_eof) {
            compact_c2s(c);
            size_t c2s_before = c->c2s_len;
            bool did_read = false;
            while (c->c2s_len < RELAY_BUF_SIZE) {
                ssize_t n = recv(node->fd, c->c2s + c->c2s_len,
                                 RELAY_BUF_SIZE - c->c2s_len, 0);
                if (n > 0) {
                    did_read = true;
                    c->c2s_len += (size_t)n;
                    c->last_active_ms = loop_now_ms();
                } else if (n == 0) {
                    c->client_eof = true;
                    break;
                } else if (errno == EAGAIN || errno == EWOULDBLOCK) {
                    break;
                } else if (errno == EINTR) {
                    continue;
                } else {
                    close_conn(c);
                    return;
                }
            }

            if (c->fake_probe == PROBE_WAIT_CLIENT) {
                if (c->c2s_len > c2s_before) {
                    /* After the server's hello a working TLS client goes on with
                     * the handshake; a broken one sends an alert (0x15). */
                    guard_report(c->c2s[c2s_before] != 0x15);
                    c->fake_probe = PROBE_NONE;
                } else if (c->client_eof) {
                    guard_report(false);
                    c->fake_probe = PROBE_NONE;
                }
            }

            if ((events & EPOLLHUP) && !did_read) {
                /* Peer fully hung up (no read or write possible); avoid EPOLLHUP spin */
                close_conn(c);
                return;
            }

            if (c->state == ST_GREET || c->state == ST_REQ) {
                process_handshake(c);
                if (c->closed) {
                    return;
                }
                if (c->client_eof && (c->state == ST_GREET || c->state == ST_REQ)) {
                    close_conn(c);
                    return;
                }
            } else if (c->state == ST_RELAY) {
                if (!flush_c2s(c)) {
                    close_conn(c);
                    return;
                }
            }
        } else if (events & EPOLLHUP) {
            close_conn(c);
            return;
        }
    }

    check_half_close(c);
    update_epoll(c);
}

static void on_remote_event(struct ev_node *node, uint32_t events) {
    struct tcp_conn *c = (struct tcp_conn *)((char *)node - offsetof(struct tcp_conn, remote_ev));
    if (c->closed) {
        return;
    }

    if (c->state == ST_CONNECTING) {
        int err = 0;
        socklen_t errlen = sizeof(err);
        if (getsockopt(node->fd, SOL_SOCKET, SO_ERROR, &err, &errlen) < 0 || err != 0) {
            send_s5_reply(c, 0x05, 0, 0);
            close_conn(c);
            return;
        }
        enter_relay_state(c);
        return;
    }

    if (c->shape_wait && (events & (EPOLLIN | EPOLLHUP | EPOLLERR))) {
        uint8_t first = 0;
        ssize_t n = recv(node->fd, &first, 1, MSG_PEEK);
        bool retry = n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR);
        if (!retry) {
            c->shape_wait = false;
            if (n <= 0 || first == 0x15) {
                /* Closed, reset or TLS alert instead of a server hello. */
                shape_failed(&c->remote_addr, c->shape_classic);
            }
            if (n < 0) {
                close_conn(c);
                return;
            }
        }
    }

    if (events & EPOLLERR) {
        close_conn(c);
        return;
    }

    if (events & EPOLLOUT) {
        if (!flush_c2s(c)) {
            close_conn(c);
            return;
        }
        compact_c2s(c);
    }

    if (events & (EPOLLIN | EPOLLHUP)) {
        if (!c->remote_eof) {
            compact_s2c(c);
            size_t s2c_before = c->s2c_len;
            bool did_read = false;
            while (c->s2c_len < RELAY_BUF_SIZE) {
                ssize_t n = recv(node->fd, c->s2c + c->s2c_len,
                                 RELAY_BUF_SIZE - c->s2c_len, 0);
                if (n > 0) {
                    did_read = true;
                    c->s2c_len += (size_t)n;
                    c->last_active_ms = loop_now_ms();
                } else if (n == 0) {
                    c->remote_eof = true;
                    break;
                } else if (errno == EAGAIN || errno == EWOULDBLOCK) {
                    break;
                } else if (errno == EINTR) {
                    continue;
                } else {
                    close_conn(c);
                    return;
                }
            }
            if (c->fake_probe == PROBE_WAIT_SERVER && c->s2c_len > s2c_before) {
                if (c->s2c[s2c_before] == 0x15) {
                    /* Server rejected the hello it got: it saw the decoy. */
                    guard_report(false);
                    c->fake_probe = PROBE_NONE;
                } else {
                    c->fake_probe = PROBE_WAIT_CLIENT;
                }
            }
            if (!flush_s2c(c)) {
                close_conn(c);
                return;
            }
            if ((events & EPOLLHUP) && !did_read) {
                if (c->s2c_off == c->s2c_len) {
                    close_conn(c);
                    return;
                }
                c->remote_eof = true;
                loop_del_fd(c->remote_ev.fd);
                close(c->remote_ev.fd);
                c->remote_ev.fd = -1;
            }
        } else if (events & EPOLLHUP) {
            close_conn(c);
            return;
        }
    }

    check_half_close(c);
    update_epoll(c);
}

void relay_accept_client(int client_fd) {
    struct tcp_conn *c = calloc(1, sizeof(*c));
    if (!c) {
        close(client_fd);
        return;
    }

    int one = 1;
    setsockopt(client_fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));

    c->state = ST_GREET;
    c->last_active_ms = loop_now_ms();
    c->client_ev.fd = client_fd;
    c->client_ev.on_event = on_client_event;
    c->remote_ev.fd = -1;
    c->udp_local_ev.fd = -1;
    for (int i = 0; i < UDP_MAX_FLOWS; i++) {
        c->flows[i].ev.fd = -1;
    }

    conn_list_add(c);
    if (loop_add_fd(&c->client_ev, EPOLLIN) < 0) {
        close_conn(c);
    }
}

void relay_sweep(uint64_t now_ms) {
    struct tcp_conn *cur = g_conns;
    while (cur) {
        struct tcp_conn *next = cur->next;
        if ((cur->state == ST_GREET || cur->state == ST_REQ) &&
            now_ms - cur->last_active_ms > HANDSHAKE_TIMEOUT_MS) {
            close_conn(cur);
        } else if (cur->state == ST_CONNECTING &&
                   now_ms - cur->last_active_ms > CONNECT_TIMEOUT_MS) {
            close_conn(cur);
        } else if (cur->state == ST_RELAY &&
                   now_ms - cur->last_active_ms > TCP_IDLE_TIMEOUT_MS) {
            close_conn(cur);
        } else if (cur->state == ST_UDP_ASSOC) {
            for (int i = 0; i < UDP_MAX_FLOWS; i++) {
                if (cur->flows[i].active &&
                    now_ms - cur->flows[i].last_active_ms > UDP_IDLE_TIMEOUT_MS) {
                    close_udp_flow(&cur->flows[i]);
                }
            }
        }
        cur = next;
    }
}

void relay_tick(uint64_t now_ms) {
    for (struct tcp_conn *cur = g_conns; cur; cur = cur->next) {
        if (cur->state != ST_UDP_ASSOC || cur->closed) {
            continue;
        }
        for (int i = 0; i < UDP_MAX_FLOWS; i++) {
            dns_tick_flow(&cur->flows[i], now_ms);
        }
    }
}

void relay_close_all(void) {
    while (g_conns) {
        close_conn(g_conns);
    }
}
