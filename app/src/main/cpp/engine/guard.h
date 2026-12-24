#ifndef GDPI_GUARD_H
#define GDPI_GUARD_H

#include <stdbool.h>

/*
 * Fake-packet safety guard.
 *
 * The decoy ("fake") trick sends a decoy ClientHello with vmsplice()+splice()
 * and then rewrites the same memory page with the real bytes, so the kernel's
 * retransmission carries the real handshake. That only works when the kernel
 * keeps a reference to the page (zero-copy). Older kernels (before 4.17, and
 * some vendor kernels) copy the data instead whenever the route lacks
 * scatter-gather, so the *decoy* is retransmitted to the server and every
 * HTTPS connection breaks: the phone looks completely offline.
 *
 * Whether an old kernel copies depends on the phone's network driver, so the
 * version alone proves nothing: many 4.9/4.14 phones run the decoy fine and need
 * it. There the guard starts "on trial" and the app runs test handshakes before
 * it opens the tunnel, so no app traffic meets a broken decoy.
 *
 * The guard switches the decoy off for the rest of the session when TLS
 * handshakes that used it keep failing (the client answers the server with an
 * alert or hangs up instead of continuing the handshake).
 * Split, disorder and TLS-record split keep working without the decoy.
 */

enum guard_state {
    GUARD_FAKE_ACTIVE = 0,
    GUARD_FAKE_OFF_KERNEL = 1,
    GUARD_FAKE_OFF_AUTO = 2,
    GUARD_FAKE_OFF_USER = 3
};

/* Same, on an old kernel, where a copied decoy is likely. */
#define GUARD_FAIL_TRIAL  2
/* Failures in a row (with no success yet) that switch the decoy off. */
#define GUARD_FAIL_FIRST  3
/* Failures in a row that switch the decoy off even after earlier successes. */
#define GUARD_FAIL_STREAK 5

/* True when "major.minor[.patch...]" is new enough for zero-copy splice. */
bool guard_kernel_release_ok(const char *release);

/* Start a session. user_fake_on=false means the profile has no decoy. */
void guard_reset(bool user_fake_on, bool kernel_ok);
bool guard_fake_allowed(void);
/* Old kernel and no decoy handshake has succeeded or been ruled out yet. */
bool guard_on_trial(void);
void guard_report(bool success);
int guard_state(void);
int guard_successes(void);
int guard_failures(void);

#endif /* GDPI_GUARD_H */
