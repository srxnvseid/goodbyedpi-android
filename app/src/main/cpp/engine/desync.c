#ifdef __linux__
#define _GNU_SOURCE
#endif

#include "desync.h"
#include "fake.h"

#include <string.h>

#ifdef __linux__
#include <errno.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>
#ifdef __ANDROID__
#include <android/log.h>
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "gdpi-desync", __VA_ARGS__)
#else
#include <stdio.h>
#define LOGW(...) fprintf(stderr, __VA_ARGS__)
#endif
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
        /* All but the last byte. That byte is then sent normally and reaches the
         * server, whose reply makes the kernel resend the rest at once. Without
         * it every connection waits for the resend timer (200 ms and more). */
        out[count].op = S_FAKE;
        out[count].off = 0;
        out[count].len = len - 1;
        out[count].ttl = c->fake_ttl;
        out[count].vary = c->vary;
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

int desync_exec(const uint8_t *buf, size_t len, const struct step *plan, int n,
                const struct desync_ops *ops, void *ctx) {
    if (!buf || !plan || n <= 0 || !ops || !ops->send_plain) {
        return -1;
    }

    size_t sent_end = 0;
    for (int i = 0; i < n; i++) {
        const struct step *s = &plan[i];
        if (s->off > len || s->len > len - s->off) {
            return -1;
        }
        if (s->off + s->len <= sent_end) {
            continue;
        }

        size_t start = (s->off < sent_end) ? sent_end : s->off;
        size_t count = (s->off + s->len) - start;

        if (s->op == S_FAKE) {
            if (ops->send_fake) {
                size_t committed = ops->send_fake(ctx, start, count, s->ttl, s->vary, buf);
                if (committed > 0) {
                    sent_end = start + committed;
                }
            }
            continue;
        }

        if (s->op == S_SEND_LOWTTL && ops->send_lowttl) {
            ssize_t w = ops->send_lowttl(ctx, start, count, s->ttl, buf);
            if (w < 0) {
                return -1;
            }
            sent_end = start + (size_t)w;
            if ((size_t)w < count) {
                break;
            }
        } else {
            ssize_t w = ops->send_plain(ctx, start, count, buf);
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

#ifdef __linux__

static bool g_fake_warned = false;

static void warn_fake_once(const char *reason, int err) {
    if (!g_fake_warned) {
        g_fake_warned = true;
        LOGW("S_FAKE skipped (%s, errno=%d); falling back to split/disorder", reason, err);
    }
}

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

static void sleep_us(long us) {
    struct timespec ts;
    ts.tv_sec = us / 1000000L;
    ts.tv_nsec = (us % 1000000L) * 1000L;
    nanosleep(&ts, NULL);
}

static void wait_notsent_zero(int fd, int max_ms) {
    int max_iters = max_ms * 4; /* 250 us per step */
    for (int i = 0; i < max_iters; i++) {
        struct tcp_info info;
        socklen_t ilen = sizeof(info);
        if (getsockopt(fd, IPPROTO_TCP, TCP_INFO, &info, &ilen) == 0) {
            if (info.tcpi_notsent_bytes == 0) {
                return;
            }
        } else {
            return;
        }
        sleep_us(250);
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
            int pr = poll(&pfd, 1, 15);
            if (pr <= 0) {
                break;
            }
        } else {
            return done > 0 ? (ssize_t)done : -1;
        }
    }
    return (ssize_t)done;
}

struct linux_send_ctx {
    int fd;
    int family;
    enum kind kind;
    int orig_ttl;
    bool fake_committed;
};

static size_t linux_send_fake(void *raw_ctx, size_t off, size_t len, uint8_t fake_ttl,
                              bool vary, const uint8_t *real_buf) {
    struct linux_send_ctx *c = (struct linux_send_ctx *)raw_ctx;
    if (len == 0 || len > 65536) {
        return 0;
    }

    long ps = sysconf(_SC_PAGESIZE);
    size_t page_size = (ps > 0) ? (size_t)ps : 4096;
    size_t map_len = ((len + page_size - 1) / page_size) * page_size;

    uint8_t *page = mmap(NULL, map_len, PROT_READ | PROT_WRITE,
                         MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (page == MAP_FAILED) {
        warn_fake_once("mmap", errno);
        return 0;
    }

    size_t flen;
    if (c->kind == K_TLS_HELLO) {
        flen = vary ? fake_tls_varied(page, map_len, len) : fake_tls(page, map_len, len);
    } else {
        flen = vary ? fake_http_varied(page, map_len, len) : fake_http(page, map_len, len);
    }
    if (flen == 0) {
        munmap(page, map_len);
        return 0;
    }

    int pfd[2] = {-1, -1};
    if (pipe2(pfd, O_NONBLOCK | O_CLOEXEC) < 0) {
        warn_fake_once("pipe2", errno);
        munmap(page, map_len);
        return 0;
    }

    struct iovec iov = {.iov_base = page, .iov_len = flen};
    ssize_t v = vmsplice(pfd[1], &iov, 1, SPLICE_F_GIFT | SPLICE_F_NONBLOCK);
    if (v <= 0) {
        warn_fake_once("vmsplice", errno);
        close(pfd[0]);
        close(pfd[1]);
        munmap(page, map_len);
        return 0;
    }

    if (set_ttl(c->fd, c->family, (int)fake_ttl) < 0) {
        warn_fake_once("setsockopt TTL", errno);
        close(pfd[0]);
        close(pfd[1]);
        munmap(page, map_len);
        return 0;
    }

    ssize_t sp = splice(pfd[0], NULL, c->fd, NULL, (size_t)v, SPLICE_F_NONBLOCK);
    if (sp <= 0) {
        int saved_err = errno;
        set_ttl(c->fd, c->family, c->orig_ttl);
        warn_fake_once("splice", saved_err);
        close(pfd[0]);
        close(pfd[1]);
        munmap(page, map_len);
        return 0;
    }

    wait_notsent_zero(c->fd, 15);
    sleep_us(1000);

    memcpy(page, real_buf + off, (size_t)sp);
    __sync_synchronize();

    set_ttl(c->fd, c->family, c->orig_ttl);
    close(pfd[0]);
    close(pfd[1]);
    munmap(page, map_len);

    c->fake_committed = true;
    return (size_t)sp;
}

static ssize_t linux_send_lowttl(void *raw_ctx, size_t off, size_t len, uint8_t ttl,
                                 const uint8_t *buf) {
    struct linux_send_ctx *c = (struct linux_send_ctx *)raw_ctx;
    bool ttl_changed = (set_ttl(c->fd, c->family, (int)ttl) == 0);
    ssize_t w = send_chunk(c->fd, buf + off, len);
    if (ttl_changed) {
        wait_notsent_zero(c->fd, 15);
        set_ttl(c->fd, c->family, c->orig_ttl);
    }
    return w;
}

static ssize_t linux_send_plain(void *raw_ctx, size_t off, size_t len, const uint8_t *buf) {
    struct linux_send_ctx *c = (struct linux_send_ctx *)raw_ctx;
    return send_chunk(c->fd, buf + off, len);
}

int desync_send(int fd, int family, const uint8_t *buf, size_t len, const struct step *plan, int n,
                bool *fake_used) {
    if (fake_used) {
        *fake_used = false;
    }
    if (fd < 0 || !buf || !plan || n <= 0) {
        return -1;
    }

    int one = 1;
    setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));

    struct linux_send_ctx ctx = {
        .fd = fd,
        .family = family,
        .kind = classify(buf, len),
        .orig_ttl = get_ttl(fd, family),
        .fake_committed = false
    };
    struct desync_ops ops = {
        .send_fake = linux_send_fake,
        .send_lowttl = linux_send_lowttl,
        .send_plain = linux_send_plain
    };
    int rc = desync_exec(buf, len, plan, n, &ops, &ctx);
    if (fake_used) {
        *fake_used = ctx.fake_committed;
    }
    return rc;
}

#else

int desync_send(int fd, int family, const uint8_t *buf, size_t len, const struct step *plan, int n,
                bool *fake_used) {
    if (fake_used) {
        *fake_used = false;
    }
    (void)fd;
    (void)family;
    (void)buf;
    (void)len;
    (void)plan;
    (void)n;
    return -1;
}

#endif
