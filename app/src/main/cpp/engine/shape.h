#ifndef GDPI_SHAPE_H
#define GDPI_SHAPE_H

#include <stdbool.h>

#include "socks5.h"

/*
 * Handshake compatibility.
 *
 * The hostname split and the TLS-record split change the first packet more than
 * v0.1 did, and some servers do not accept that. A server that closes, rejects
 * or ignores the handshake gets the plain v0.1 shape on its next connection
 * (and the new shape again if v0.1's fails too).
 *
 * A TLS alert means the server itself read something it did not like: the split
 * hello, or the decoy when the server is so near that the decoy reaches it. Such
 * a server gets no decoy either.
 *
 * Ports other than 80/443 (game gateways, voice, chat) always use v0.1's shape.
 */

/* A client giving up this long after its hello counts as "server ignored it". */
#define SHAPE_SILENT_MS 3000ULL

void shape_reset(void);
bool shape_use_classic(const union addr *server);
/* True when the server must not get the decoy. */
bool shape_no_decoy(const union addr *server);
void shape_failed(const union addr *server, bool was_classic, bool alert);

#endif /* GDPI_SHAPE_H */
