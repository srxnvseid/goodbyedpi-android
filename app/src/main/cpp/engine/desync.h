#ifndef GDPI_DESYNC_H
#define GDPI_DESYNC_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <sys/types.h>

enum kind {
    K_OTHER = 0,
    K_TLS_HELLO,
    K_HTTP
};

struct dcfg {
    size_t split_pos;
    bool disorder;
    bool fake;
    uint8_t fake_ttl;
    bool vary; /* a new decoy every time instead of the fixed one */
};

enum step_op {
    S_FAKE = 0,
    S_SEND_LOWTTL,
    S_SEND
};

struct step {
    enum step_op op;
    size_t off;
    size_t len;
    uint8_t ttl;
    bool vary;
};

struct desync_ops {
    size_t (*send_fake)(void *ctx, size_t off, size_t len, uint8_t ttl, bool vary,
                        const uint8_t *buf);
    ssize_t (*send_lowttl)(void *ctx, size_t off, size_t len, uint8_t ttl, const uint8_t *buf);
    ssize_t (*send_plain)(void *ctx, size_t off, size_t len, const uint8_t *buf);
};

enum kind classify(const uint8_t *buf, size_t len);
int desync_plan(enum kind k, size_t len, const struct dcfg *c, struct step *out, int max);
int desync_exec(const uint8_t *buf, size_t len, const struct step *plan, int n,
                const struct desync_ops *ops, void *ctx);
/* fake_used (may be NULL) is set to true when the decoy was really sent. */
int desync_send(int fd, int family, const uint8_t *buf, size_t len, const struct step *plan, int n,
                bool *fake_used);

#endif /* GDPI_DESYNC_H */
