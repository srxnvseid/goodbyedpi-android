#ifndef GDPI_RND_H
#define GDPI_RND_H

#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>

/* Uniform number in [0, n); 0 when n is 0. */
static inline uint32_t rnd_below(uint32_t n) {
#ifdef _WIN32
    return n ? (uint32_t)rand() % n : 0; /* host unit tests only */
#else
    return n ? arc4random_uniform(n) : 0;
#endif
}

static inline void rnd_fill(uint8_t *p, size_t n) {
#ifdef _WIN32
    for (size_t i = 0; i < n; i++) {
        p[i] = (uint8_t)rand();
    }
#else
    arc4random_buf(p, n);
#endif
}

#endif /* GDPI_RND_H */
