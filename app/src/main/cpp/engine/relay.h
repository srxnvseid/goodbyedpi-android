#ifndef GDPI_RELAY_H
#define GDPI_RELAY_H

#include <stdint.h>

#include "config.h"

void relay_set_config(const struct engine_cfg *cfg);
void relay_accept_client(int client_fd);
void relay_sweep(uint64_t now_ms);
/* Frequent timer (every ~250 ms): DNS failover. */
void relay_tick(uint64_t now_ms);
void relay_close_all(void);

#endif /* GDPI_RELAY_H */
