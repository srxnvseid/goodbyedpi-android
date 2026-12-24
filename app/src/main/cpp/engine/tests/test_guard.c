#include <assert.h>
#include <stdio.h>

#include "guard.h"

static void kernel_versions(void) {
    assert(!guard_kernel_release_ok("3.18.140-perf"));
    assert(!guard_kernel_release_ok("4.4.302-g1234"));
    assert(!guard_kernel_release_ok("4.9.337"));
    assert(!guard_kernel_release_ok("4.14.186-perf+"));
    assert(guard_kernel_release_ok("4.17.0"));
    assert(guard_kernel_release_ok("4.19.191-gabcdef"));
    assert(guard_kernel_release_ok("5.10.168-android12-9"));
    assert(guard_kernel_release_ok("6.1.75"));
    assert(guard_kernel_release_ok(""));
    assert(guard_kernel_release_ok(NULL));
    assert(guard_kernel_release_ok("weird"));
}

static void off_by_user_or_old_kernel(void) {
    guard_reset(false, true);
    assert(!guard_fake_allowed());
    assert(guard_state() == GUARD_FAKE_OFF_USER);
    guard_reset(true, false);
    assert(guard_on_trial());
    for (int i = 0; i < GUARD_FAIL_TRIAL; i++) {
        assert(guard_fake_allowed());
        guard_report(false);
    }
    assert(!guard_fake_allowed());
    assert(!guard_on_trial());
    assert(guard_state() == GUARD_FAKE_OFF_KERNEL);
    guard_reset(true, true);
    assert(guard_fake_allowed());
}

/* v0.1 used the decoy on these phones; v0.3.0 took it away from all of them. */
static void old_kernel_with_working_decoy(void) {
    guard_reset(true, false);
    guard_report(true);
    assert(guard_fake_allowed());
    assert(!guard_on_trial());
    for (int i = 0; i < GUARD_FAIL_STREAK - 1; i++) {
        guard_report(false);
    }
    assert(guard_fake_allowed());
}

static void disables_after_first_failures(void) {
    guard_reset(true, true);
    for (int i = 0; i < GUARD_FAIL_FIRST - 1; i++) {
        guard_report(false);
        assert(guard_fake_allowed());
    }
    guard_report(false);
    assert(!guard_fake_allowed());
    assert(guard_state() == GUARD_FAKE_OFF_AUTO);
    /* Reports after it is off change nothing. */
    guard_report(true);
    assert(guard_state() == GUARD_FAKE_OFF_AUTO);
}

static void success_resets_streak(void) {
    guard_reset(true, true);
    guard_report(true);
    for (int i = 0; i < GUARD_FAIL_STREAK - 1; i++) {
        guard_report(false);
    }
    assert(guard_fake_allowed());
    guard_report(true);
    for (int i = 0; i < GUARD_FAIL_STREAK - 1; i++) {
        guard_report(false);
    }
    assert(guard_fake_allowed());
    guard_report(false);
    assert(!guard_fake_allowed());
    assert(guard_successes() == 2);
}

int main(void) {
    kernel_versions();
    off_by_user_or_old_kernel();
    old_kernel_with_working_decoy();
    disables_after_first_failures();
    success_resets_streak();
    printf("test_guard: OK\n");
    return 0;
}
