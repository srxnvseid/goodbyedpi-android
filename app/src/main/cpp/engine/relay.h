#ifndef GDPI_RELAY_H
#define GDPI_RELAY_H

#include <stdint.h>

#include "config.h"

void relay_set_config(const struct engine_cfg *cfg);
/* Switch the bypass method while running (applied on the loop thread; DNS and
 * IPv6 settings are not changed). The decoy guard starts over. */
void relay_update_profile(const struct engine_cfg *cfg);

/* Counters for the diagnostic report: numbers only, never addresses or names. */
enum relay_stat {
    RS_CONNECTED = 0,
    RS_CONNECT_FAILED,
    RS_HANDSHAKES,
    RS_REFUSED,
    RS_SILENT,
    RS_DNS,
    RS_DNS_FALLBACK,
    RS_COUNT
};
void relay_stats(int out[RS_COUNT]);

void relay_accept_client(int client_fd);
void relay_sweep(uint64_t now_ms);
/* Frequent timer (every ~250 ms): DNS failover. */
void relay_tick(uint64_t now_ms);
void relay_close_all(void);

#endif /* GDPI_RELAY_H */
