#ifndef GDPI_DNSFB_H
#define GDPI_DNSFB_H

#include <stdbool.h>

#include "socks5.h"

/*
 * DNS failover.
 *
 * Queries go to the chosen upstream (Yandex on port 1253 by default). Some
 * mobile and home networks drop that port or that server, and then nothing
 * resolves and the phone looks offline. When the upstream does not answer in
 * time, the same query is also sent to fallback resolvers (public DNS on port
 * 53 and the resolvers of the phone's real network). After a few timeouts in
 * a row the upstream is treated as unreachable and every query goes to the
 * fallbacks at once, until the upstream answers again.
 */

#define DNSFB_MAX_TARGETS    8
#define DNSFB_TIMEOUT_MS     700ULL
#define DNSFB_SUSPECT_AFTER  3
/* The network's own resolvers are asked this long after the public ones. They
 * answer fastest but are where blocked names get a wrong address, so they must
 * not win the race against a resolver that works. */
#define DNSFB_SYSTEM_DELAY_MS 300ULL

/* New session: forget upstream health (the system list is kept). */
void dnsfb_reset(void);
/* Comma or space separated IPv4/IPv6 resolvers of the real network (port 53). */
void dnsfb_set_system(const char *list);
/* Fallback resolvers for one address family: public ones, or the network's own. */
int dnsfb_targets(int family, bool system, union addr *out, int max);

void dnsfb_primary_reply(void);
void dnsfb_primary_timeout(void);
/* The app checked the upstream before starting and it did not answer. */
void dnsfb_hint_primary_dead(void);
bool dnsfb_primary_suspect(void);

#endif /* GDPI_DNSFB_H */
