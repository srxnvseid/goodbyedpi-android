#ifndef GDPI_LOOP_H
#define GDPI_LOOP_H

#include <stdint.h>

#include "config.h"

struct ev_node {
    int fd;
    void (*on_event)(struct ev_node *node, uint32_t events);
};

int engine_run(int port, const struct engine_cfg *cfg);
void engine_stop(void);

int loop_add_fd(struct ev_node *node, uint32_t events);
int loop_mod_fd(struct ev_node *node, uint32_t events);
void loop_del_fd(int fd);
void loop_defer_free(void *ptr, void (*free_fn)(void *));
uint64_t loop_now_ms(void);

#endif /* GDPI_LOOP_H */
