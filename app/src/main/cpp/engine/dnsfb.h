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

/* Fallbacks are asked tier by tier. */
enum dnsfb_tier {
    DNSFB_CHOSEN = 0, /* the plain server from Settings; only with encrypted DNS */
    DNSFB_PUBLIC,     /* public resolvers */
    DNSFB_SYSTEM,     /* the network's own resolvers */
    DNSFB_TIERS
};

#define DNSFB_MAX_TARGETS    8
#define DNSFB_TIMEOUT_MS     700ULL
/* An encrypted lookup may need a new TLS connection first, and a second try on
 * another one. Plain DNS is where blocked names get a wrong address. */
#define DNSFB_TIMEOUT_ENC_MS 2500ULL
#define DNSFB_SUSPECT_AFTER  3
/* Each tier is asked this long after the previous one. The network's resolvers
 * answer fastest but are where blocked names get a wrong address, so they must
 * not win the race against a resolver that works. */
#define DNSFB_TIER_DELAY_MS 300ULL

/* New session: forget upstream health (the system list is kept). */
void dnsfb_reset(void);
/* Comma or space separated IPv4/IPv6 resolvers of the real network (port 53). */
void dnsfb_set_system(const char *list);
/* Encrypted DNS is the upstream: these plain servers are the first fallback.
 * NULL turns it off. */
void dnsfb_set_chosen(const char *dns4, int port4, const char *dns6, int port6);
uint64_t dnsfb_timeout_ms(void);
/* Fallback resolvers of one tier for one address family. */
int dnsfb_targets(int family, enum dnsfb_tier tier, union addr *out, int max);

void dnsfb_primary_reply(void);
void dnsfb_primary_timeout(void);
/* The app checked the upstream before starting and it did not answer. */
void dnsfb_hint_primary_dead(void);
bool dnsfb_primary_suspect(void);

#endif /* GDPI_DNSFB_H */
