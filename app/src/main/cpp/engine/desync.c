#include "desync.h"

#include <string.h>

#ifdef __linux__
#include <errno.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>
#endif

static bool starts_with(const uint8_t *buf, size_t len, const char *prefix) {
    size_t plen = strlen(prefix);
    return len >= plen && memcmp(buf, prefix, plen) == 0;
}

enum kind classify(const uint8_t *buf, size_t len) {
    if (!buf || len == 0) {
        return K_OTHER;
    }

    /* TLS Handshake record (0x16), TLS version major 0x03, ClientHello (0x01) */
    if (len >= 6 && buf[0] == 0x16 && buf[1] == 0x03 && buf[5] == 0x01) {
        return K_TLS_HELLO;
    }

    static const char *const methods[] = {
        "GET ", "POST ", "HEAD ", "PUT ",
        "DELETE ", "OPTIONS ", "PATCH ", "CONNECT "
    };
    for (size_t i = 0; i < sizeof(methods) / sizeof(methods[0]); i++) {
        if (starts_with(buf, len, methods[i])) {
            return K_HTTP;
        }
    }

    return K_OTHER;
}

int desync_plan(enum kind k, size_t len, const struct dcfg *c, struct step *out, int max) {
    if (!out || max <= 0 || len == 0) {
        return 0;
    }

    if (k == K_OTHER || !c || c->split_pos == 0 || len <= c->split_pos) {
        out[0].op = S_SEND;
        out[0].off = 0;
        out[0].len = len;
        out[0].ttl = 0;
        return 1;
    }

    int count = 0;
    if (c->fake && c->fake_ttl > 0 && count < max) {
        out[count].op = S_FAKE;
        out[count].off = 0;
        out[count].len = len;
        out[count].ttl = c->fake_ttl;
        count++;
    }

    if (count < max) {
        out[count].op = c->disorder ? S_SEND_LOWTTL : S_SEND;
        out[count].off = 0;
        out[count].len = c->split_pos;
        out[count].ttl = c->disorder ? 1 : 0;
        count++;
    }

    if (count < max) {
        out[count].op = S_SEND;
        out[count].off = c->split_pos;
        out[count].len = len - c->split_pos;
        out[count].ttl = 0;
        count++;
    }

    return count;
}

#ifdef __linux__

static int get_ttl(int fd, int family) {
    int val = 64;
    socklen_t vlen = sizeof(val);
    int level = (family == AF_INET6) ? IPPROTO_IPV6 : IPPROTO_IP;
    int opt = (family == AF_INET6) ? IPV6_UNICAST_HOPS : IP_TTL;
    if (getsockopt(fd, level, opt, &val, &vlen) < 0 || val <= 0) {
        return 64;
    }
    return val;
}

static int set_ttl(int fd, int family, int ttl) {
    int level = (family == AF_INET6) ? IPPROTO_IPV6 : IPPROTO_IP;
    int opt = (family == AF_INET6) ? IPV6_UNICAST_HOPS : IP_TTL;
    return setsockopt(fd, level, opt, &ttl, sizeof(ttl));
}

static void sleep_ms(int ms) {
    struct timespec ts;
    ts.tv_sec = ms / 1000;
    ts.tv_nsec = (long)(ms % 1000) * 1000000L;
    nanosleep(&ts, NULL);
}

static void wait_notsent_zero(int fd, int max_ms) {
    for (int elapsed = 0; elapsed < max_ms; elapsed++) {
        struct tcp_info info;
        socklen_t ilen = sizeof(info);
        if (getsockopt(fd, IPPROTO_TCP, TCP_INFO, &info, &ilen) == 0) {
            if (info.tcpi_notsent_bytes == 0) {
                return;
            }
        } else {
            return;
        }
        sleep_ms(1);
    }
}

static ssize_t send_chunk(int fd, const uint8_t *data, size_t len) {
    size_t done = 0;
    while (done < len) {
        ssize_t n = send(fd, data + done, len - done, MSG_NOSIGNAL);
        if (n > 0) {
            done += (size_t)n;
        } else if (n < 0 && errno == EINTR) {
            continue;
        } else if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            struct pollfd pfd = {.fd = fd, .events = POLLOUT, .revents = 0};
            int pr = poll(&pfd, 1, 50);
            if (pr <= 0) {
                break;
            }
        } else {
            return done > 0 ? (ssize_t)done : -1;
        }
    }
    return (ssize_t)done;
}

int desync_send(int fd, int family, const uint8_t *buf, size_t len, const struct step *plan, int n) {
    if (fd < 0 || !buf || !plan || n <= 0) {
        return -1;
    }

    int one = 1;
    setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));

    int orig_ttl = get_ttl(fd, family);
    size_t sent_end = 0;

    for (int i = 0; i < n; i++) {
        const struct step *s = &plan[i];
        if (s->off > len || s->len > len - s->off) {
            return -1;
        }
        if (s->op == S_FAKE) {
            /* Task 3 skips S_FAKE; Task 4 implements low-TTL fake send */
            continue;
        }
        if (s->off + s->len <= sent_end) {
            continue;
        }

        size_t start = (s->off < sent_end) ? sent_end : s->off;
        size_t count = (s->off + s->len) - start;

        if (s->op == S_SEND_LOWTTL) {
            bool ttl_changed = (set_ttl(fd, family, (int)s->ttl) == 0);
            ssize_t w = send_chunk(fd, buf + start, count);
            if (ttl_changed) {
                wait_notsent_zero(fd, 50);
                set_ttl(fd, family, orig_ttl);
            }
            if (w < 0) {
                return -1;
            }
            sent_end = start + (size_t)w;
            if ((size_t)w < count) {
                break;
            }
        } else {
            ssize_t w = send_chunk(fd, buf + start, count);
            if (w < 0) {
                return -1;
            }
            sent_end = start + (size_t)w;
            if ((size_t)w < count) {
                break;
            }
        }
    }

    return (int)sent_end;
}

#else

int desync_send(int fd, int family, const uint8_t *buf, size_t len, const struct step *plan, int n) {
    (void)fd;
    (void)family;
    (void)buf;
    (void)len;
    (void)plan;
    (void)n;
    return -1;
}

#endif
