/*
 * The real engine over a routed network (see run.sh): does the server get the
 * real hello, and how long does each bypass method make a new connection wait?
 *
 *   netcheck server IP [strict]     strict: refuse a hello split into two records
 *   netcheck client FAR STRICT NEAR RTT_MS
 */
#include <arpa/inet.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#include "loop.h"

#define SOCKS_PORT 10999
#define HOST "www.example-shop.com"
#define HELLO_MAX 1024

static double now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1e3 + t.tv_nsec / 1e6;
}

/* ClientHello with HOST and enough padding to look like a browser's. */
static size_t make_hello(uint8_t *b) {
    size_t hn = strlen(HOST), total = 517, p = 0;
    memset(b, 0, total);
    const uint8_t head[] = {0x16, 3, 1, (uint8_t)((total - 5) >> 8), (uint8_t)(total - 5), 1, 0,
                            (uint8_t)((total - 9) >> 8), (uint8_t)(total - 9), 3, 3};
    memcpy(b, head, sizeof(head));
    p = sizeof(head) + 32 + 1; /* random, empty session id */
    const uint8_t mid[] = {0, 2, 0xc0, 0x2f, 1, 0};
    memcpy(b + p, mid, sizeof(mid));
    p += sizeof(mid);
    size_t ext = total - p - 2;
    b[p++] = (uint8_t)(ext >> 8);
    b[p++] = (uint8_t)ext;
    const uint8_t sni[] = {0, 0, 0, (uint8_t)(hn + 5), 0, (uint8_t)(hn + 3), 0, 0, (uint8_t)hn};
    memcpy(b + p, sni, sizeof(sni));
    p += sizeof(sni);
    memcpy(b + p, HOST, hn);
    p += hn;
    size_t pad = total - p - 4;
    b[p++] = 0;
    b[p++] = 21;
    b[p++] = (uint8_t)(pad >> 8);
    b[p++] = (uint8_t)pad;
    return total;
}

static int server(const char *ip, int strict) {
    signal(SIGCHLD, SIG_IGN);
    int one = 1, ls = socket(AF_INET, SOCK_STREAM, 0);
    struct sockaddr_in a = {.sin_family = AF_INET, .sin_port = htons(443)};
    inet_pton(AF_INET, ip, &a.sin_addr);
    setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));
    if (bind(ls, (void *)&a, sizeof(a)) || listen(ls, 64)) {
        perror("server");
        return 1;
    }
    uint8_t want[HELLO_MAX];
    size_t want_len = make_hello(want) - 5;
    for (;;) {
        int s = accept(ls, NULL, NULL);
        if (s < 0 || fork() > 0) {
            close(s);
            continue;
        }
        uint8_t in[4096], hello[4096];
        size_t n = 0, x = 0, m = 0, records = 0;
        while (m < want_len) {
            ssize_t k = recv(s, in + n, sizeof(in) - n, 0);
            if (k <= 0) {
                _exit(0);
            }
            n += (size_t)k;
            while (x + 5 <= n) {
                size_t rl = ((size_t)in[x + 3] << 8) | in[x + 4];
                if (x + 5 + rl > n || m + rl > sizeof(hello)) {
                    break;
                }
                memcpy(hello + m, in + x + 5, rl);
                m += rl;
                x += 5 + rl;
                records++;
            }
        }
        int real = m == want_len && memcmp(hello, want + 5, m) == 0;
        const char *answer = real && !(strict && records > 1) ? "\x16\x03\x03\x00\x01\x02"
                                                               : "\x15\x03\x03\x00\x02\x02\x2f";
        send(s, answer, answer[0] == 0x16 ? 6 : 7, 0);
        usleep(300000);
        _exit(0);
    }
}

static struct engine_cfg cfg = {
    .split_pos = 2, .fake_on = true, .fake_ttl = 2, .ipv6 = false, .disorder = true,
    .tlsrec = true, .host_split = true, .vary = true,
};

static void *engine(void *arg) {
    (void)arg;
    engine_run(SOCKS_PORT, &cfg);
    return NULL;
}

/* Milliseconds from hello to answer; -1 refused, -2 no answer. */
static double once(const char *ip, int method) {
    struct sockaddr_in a = {.sin_family = AF_INET, .sin_port = htons(SOCKS_PORT)};
    a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    int s = socket(AF_INET, SOCK_STREAM, 0);
    struct timeval t = {5, 0};
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &t, sizeof(t));
    uint8_t b[64], greet[4] = {5, 2, 0, (uint8_t)method}, req[10] = {5, 1, 0, 1, 0, 0, 0, 0, 1, 187};
    inet_pton(AF_INET, ip, req + 4);
    double ms = -2;
    if (connect(s, (void *)&a, sizeof(a)) == 0) {
        send(s, greet, 4, 0);
        recv(s, b, 2, MSG_WAITALL);
        send(s, req, 10, 0);
        if (recv(s, b, 10, MSG_WAITALL) == 10 && b[1] == 0) {
            uint8_t h[HELLO_MAX];
            size_t n = make_hello(h);
            double t0 = now_ms();
            send(s, h, n, 0);
            if (recv(s, b, 1, 0) == 1) {
                ms = b[0] == 0x16 ? now_ms() - t0 : -1;
            }
        }
    }
    close(s);
    return ms;
}

static int cmp(const void *a, const void *b) {
    double x = *(const double *)a, y = *(const double *)b;
    return (x > y) - (x < y);
}

int main(int argc, char **argv) {
    if (argc >= 3 && strcmp(argv[1], "server") == 0) {
        return server(argv[2], argc > 3);
    }
    if (argc != 6) {
        return 2;
    }
    const char *far = argv[2], *strict = argv[3], *near = argv[4];
    double rtt = atof(argv[5]);
    pthread_t t;
    pthread_create(&t, NULL, engine, NULL);
    usleep(500000);
    int bad = 0;

    /* 0 = what apps get; 0x80 | methods = one combination. */
    /* A part that dies on the way costs a round trip to notice, a quarter of one
     * that the kernel waits for reordering, and a round trip to resend: 2.25. */
    static const struct { const char *name; const char *what; int method; int server; double rtts; } rows[] = {
        {"plain", "far server", 0x80, 0, 1.3},
        {"standard", "far server", 0x9f, 0, 2.25},
        {"alternative", "far server", 0x9e, 0, 2.25},
        {"classic", "far server", 0x83, 0, 2.25},
        {"fast", "far server", 0x9c, 0, 1.3},
        {"standard", "far, as apps", 0, 0, 2.25},
        {"standard", "refuses split", 0, 1, 5.0},
        {"standard", "decoy reaches it", 0, 2, 5.0},
    };
    for (size_t i = 0; i < sizeof(rows) / sizeof(rows[0]); i++) {
        const char *ip = rows[i].server == 0 ? far : rows[i].server == 1 ? strict : near;
        double ms[9];
        int failed = 0;
        for (int k = 0; k < 9; k++) {
            ms[k] = once(ip, rows[i].method);
            failed += ms[k] < 0;
        }
        qsort(ms, 9, sizeof(ms[0]), cmp);
        int ok = failed == 0 && ms[4] <= rows[i].rtts * rtt + 15;
        bad += !ok;
        printf("%-12s %-18s failed %d/9  median %6.1f ms  worst %6.1f ms  %s\n", rows[i].name,
               rows[i].what, failed, ms[4], ms[8], ok ? "ok" : "TOO SLOW OR FAILED");
    }
    engine_stop();
    pthread_join(t, NULL);
    return bad ? 1 : 0;
}
