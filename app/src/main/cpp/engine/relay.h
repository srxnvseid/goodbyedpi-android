#ifndef GDPI_RELAY_H
#define GDPI_RELAY_H

#include <stdint.h>

void relay_accept_client(int client_fd);
void relay_sweep(uint64_t now_ms);
void relay_close_all(void);

#endif /* GDPI_RELAY_H */
