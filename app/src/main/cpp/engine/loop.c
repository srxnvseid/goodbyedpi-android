#include "loop.h"
#include "relay.h"

#include <errno.h>
#include <netinet/in.h>
#include <pthread.h>
#include <signal.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/eventfd.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#ifdef __ANDROID__
#include <android/log.h>
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "gdpi-engine", __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "gdpi-engine", __VA_ARGS__)
#else
#include <stdio.h>
#define LOGE(...) fprintf(stderr, __VA_ARGS__)
#define LOGI(...) fprintf(stdout, __VA_ARGS__)
#endif

#define MAX_EVENTS 128

struct defer_item {
    void *ptr;
    void (*free_fn)(void *);
    struct defer_item *next;
};

static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_wake_fd = -1;
static bool g_stop_requested = false;

static int g_epoll_fd = -1;
static struct defer_item *g_defer_head = NULL;

uint64_t loop_now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000L);
}

int loop_add_fd(struct ev_node *node, uint32_t events) {
    if (g_epoll_fd < 0 || !node || node->fd < 0) {
        return -1;
    }
    struct epoll_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.events = events;
    ev.data.ptr = node;
    return epoll_ctl(g_epoll_fd, EPOLL_CTL_ADD, node->fd, &ev);
}

int loop_mod_fd(struct ev_node *node, uint32_t events) {
    if (g_epoll_fd < 0 || !node || node->fd < 0) {
        return -1;
    }
    struct epoll_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.events = events;
    ev.data.ptr = node;
    return epoll_ctl(g_epoll_fd, EPOLL_CTL_MOD, node->fd, &ev);
}

void loop_del_fd(int fd) {
    if (g_epoll_fd >= 0 && fd >= 0) {
        epoll_ctl(g_epoll_fd, EPOLL_CTL_DEL, fd, NULL);
    }
}

void loop_defer_free(void *ptr, void (*free_fn)(void *)) {
    if (!ptr) {
        return;
    }
    struct defer_item *item = malloc(sizeof(*item));
    if (!item) {
        if (free_fn) {
            free_fn(ptr);
        } else {
            free(ptr);
        }
        return;
    }
    item->ptr = ptr;
    item->free_fn = free_fn;
    item->next = g_defer_head;
    g_defer_head = item;
}

static void flush_deferred(void) {
    struct defer_item *cur = g_defer_head;
    g_defer_head = NULL;
    while (cur) {
        struct defer_item *next = cur->next;
        if (cur->free_fn) {
            cur->free_fn(cur->ptr);
        } else {
            free(cur->ptr);
        }
        free(cur);
        cur = next;
    }
}

static void on_listen_event(struct ev_node *node, uint32_t events) {
    (void)events;
    for (;;) {
        int cfd = accept4(node->fd, NULL, NULL, SOCK_NONBLOCK | SOCK_CLOEXEC);
        if (cfd < 0) {
            if (errno == EAGAIN || errno == EWOULDBLOCK) {
                break;
            }
            if (errno == EINTR) {
                continue;
            }
            LOGE("accept4 failed: errno=%d", errno);
            break;
        }
        relay_accept_client(cfd);
    }
}

static void on_wake_event(struct ev_node *node, uint32_t events) {
    (void)events;
    uint64_t val = 0;
    ssize_t n = read(node->fd, &val, sizeof(val));
    (void)n;
}

void engine_stop(void) {
    pthread_mutex_lock(&g_lock);
    g_stop_requested = true;
    if (g_wake_fd >= 0) {
        uint64_t one = 1;
        ssize_t n = write(g_wake_fd, &one, sizeof(one));
        (void)n;
    }
    pthread_mutex_unlock(&g_lock);
}

int engine_run(int port, const struct engine_cfg *cfg) {
    signal(SIGPIPE, SIG_IGN);

    pthread_mutex_lock(&g_lock);
    if (g_stop_requested) {
        g_stop_requested = false;
        pthread_mutex_unlock(&g_lock);
        return 0;
    }
    pthread_mutex_unlock(&g_lock);

    relay_set_config(cfg);

    int listen_fd = socket(AF_INET, SOCK_STREAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    if (listen_fd < 0) {
        LOGE("socket() failed: errno=%d", errno);
        return -1;
    }

    int one = 1;
    setsockopt(listen_fd, SOL_SOCKET, SO_REUSEADDR, &one, sizeof(one));

    struct sockaddr_in bind_addr;
    memset(&bind_addr, 0, sizeof(bind_addr));
    bind_addr.sin_family = AF_INET;
    bind_addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    bind_addr.sin_port = htons((uint16_t)port);

    if (bind(listen_fd, (struct sockaddr *)&bind_addr, sizeof(bind_addr)) < 0) {
        LOGE("bind(127.0.0.1:%d) failed: errno=%d", port, errno);
        close(listen_fd);
        return -1;
    }

    if (listen(listen_fd, 128) < 0) {
        LOGE("listen() failed: errno=%d", errno);
        close(listen_fd);
        return -1;
    }

    int epfd = epoll_create1(EPOLL_CLOEXEC);
    if (epfd < 0) {
        LOGE("epoll_create1() failed: errno=%d", errno);
        close(listen_fd);
        return -1;
    }

    int wfd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    if (wfd < 0) {
        LOGE("eventfd() failed: errno=%d", errno);
        close(epfd);
        close(listen_fd);
        return -1;
    }

    pthread_mutex_lock(&g_lock);
    if (g_stop_requested) {
        g_stop_requested = false;
        pthread_mutex_unlock(&g_lock);
        close(wfd);
        close(epfd);
        close(listen_fd);
        return 0;
    }
    g_epoll_fd = epfd;
    g_wake_fd = wfd;
    pthread_mutex_unlock(&g_lock);

    struct ev_node listen_node = {.fd = listen_fd, .on_event = on_listen_event};
    struct ev_node wake_node = {.fd = wfd, .on_event = on_wake_event};

    if (loop_add_fd(&listen_node, EPOLLIN) < 0 || loop_add_fd(&wake_node, EPOLLIN) < 0) {
        LOGE("epoll_ctl add listen/wake failed");
        pthread_mutex_lock(&g_lock);
        g_wake_fd = -1;
        g_epoll_fd = -1;
        pthread_mutex_unlock(&g_lock);
        close(wfd);
        close(epfd);
        close(listen_fd);
        return -1;
    }

    LOGI("engine listening on 127.0.0.1:%d", port);

    struct epoll_event events[MAX_EVENTS];
    uint64_t last_sweep = loop_now_ms();
    uint64_t last_tick = last_sweep;

    for (;;) {
        pthread_mutex_lock(&g_lock);
        bool stop = g_stop_requested;
        pthread_mutex_unlock(&g_lock);
        if (stop) {
            break;
        }

        int nfds = epoll_wait(epfd, events, MAX_EVENTS, 250);
        if (nfds < 0) {
            if (errno == EINTR) {
                continue;
            }
            LOGE("epoll_wait failed: errno=%d", errno);
            break;
        }

        for (int i = 0; i < nfds; i++) {
            struct ev_node *node = (struct ev_node *)events[i].data.ptr;
            if (node && node->on_event) {
                node->on_event(node, events[i].events);
            }
        }
        flush_deferred();

        uint64_t now = loop_now_ms();
        if (now - last_tick >= 200) {
            relay_tick(now);
            last_tick = now;
        }
        if (now - last_sweep >= 1000) {
            relay_sweep(now);
            flush_deferred();
            last_sweep = now;
        }
    }

    relay_close_all();
    flush_deferred();

    pthread_mutex_lock(&g_lock);
    g_wake_fd = -1;
    g_epoll_fd = -1;
    g_stop_requested = false;
    pthread_mutex_unlock(&g_lock);

    close(wfd);
    close(epfd);
    close(listen_fd);
    LOGI("engine stopped");
    return 0;
}
