#include "guard.h"

#include <stdlib.h>

#ifdef __ANDROID__
#include <android/log.h>
#define GLOGW(...) __android_log_print(ANDROID_LOG_WARN, "gdpi-guard", __VA_ARGS__)
#else
#define GLOGW(...) ((void)0)
#endif

static int g_state = GUARD_FAKE_ACTIVE;
static int g_successes = 0;
static int g_failures = 0;
static int g_streak = 0;
static bool g_old_kernel = false;

bool guard_kernel_release_ok(const char *release) {
    if (!release || !release[0]) {
        return true; /* unknown: let the runtime check decide */
    }
    char *end = NULL;
    long major = strtol(release, &end, 10);
    if (end == release) {
        return true;
    }
    long minor = 0;
    if (*end == '.') {
        const char *p = end + 1;
        minor = strtol(p, &end, 10);
        if (end == p) {
            minor = 0;
        }
    }
    /* Linux 4.17 made TCP always GSO/SG-capable, so splice()d pages are
     * referenced, not copied. Older kernels may copy and break the trick. */
    if (major > 4) {
        return true;
    }
    return major == 4 && minor >= 17;
}

void guard_reset(bool user_fake_on, bool kernel_ok) {
    __atomic_store_n(&g_successes, 0, __ATOMIC_RELAXED);
    __atomic_store_n(&g_failures, 0, __ATOMIC_RELAXED);
    g_streak = 0;
    int st = GUARD_FAKE_ACTIVE;
    if (!user_fake_on) {
        st = GUARD_FAKE_OFF_USER;
    }
    __atomic_store_n(&g_old_kernel, !kernel_ok, __ATOMIC_RELAXED);
    __atomic_store_n(&g_state, st, __ATOMIC_RELAXED);
}

bool guard_fake_allowed(void) {
    return __atomic_load_n(&g_state, __ATOMIC_RELAXED) == GUARD_FAKE_ACTIVE;
}

bool guard_on_trial(void) {
    return guard_fake_allowed() && __atomic_load_n(&g_old_kernel, __ATOMIC_RELAXED) &&
           guard_successes() == 0;
}

void guard_report(bool success) {
    if (__atomic_load_n(&g_state, __ATOMIC_RELAXED) != GUARD_FAKE_ACTIVE) {
        return;
    }
    if (success) {
        __atomic_add_fetch(&g_successes, 1, __ATOMIC_RELAXED);
        g_streak = 0;
        return;
    }
    __atomic_add_fetch(&g_failures, 1, __ATOMIC_RELAXED);
    g_streak++;
    bool none_ok = __atomic_load_n(&g_successes, __ATOMIC_RELAXED) == 0;
    bool trial = guard_on_trial();
    int first = trial ? GUARD_FAIL_TRIAL : GUARD_FAIL_FIRST;
    if ((none_ok && g_streak >= first) || g_streak >= GUARD_FAIL_STREAK) {
        __atomic_store_n(&g_state, trial ? GUARD_FAKE_OFF_KERNEL : GUARD_FAKE_OFF_AUTO,
                         __ATOMIC_RELAXED);
        GLOGW("decoy disabled: %d TLS handshakes in a row failed with it", g_streak);
    }
}

int guard_state(void) {
    return __atomic_load_n(&g_state, __ATOMIC_RELAXED);
}

int guard_successes(void) {
    return __atomic_load_n(&g_successes, __ATOMIC_RELAXED);
}

int guard_failures(void) {
    return __atomic_load_n(&g_failures, __ATOMIC_RELAXED);
}
