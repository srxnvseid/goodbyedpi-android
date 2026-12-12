#include <assert.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "desync.h"

static void classify_tls_client_hello(void) {
    /* TLS 1.0 record header (0x16 0x03 0x01, len 0x0200) + ClientHello handshake type 0x01 */
    const uint8_t hello[] = {
        0x16, 0x03, 0x01, 0x02, 0x00,
        0x01, 0x00, 0x01, 0xfc, 0x03, 0x03
    };
    assert(classify(hello, sizeof(hello)) == K_TLS_HELLO);
}

static void classify_http_get(void) {
    const char *req = "GET / HTTP/1.1\r\nHost: example.com\r\n\r\n";
    assert(classify((const uint8_t *)req, strlen(req)) == K_HTTP);

    const char *post = "POST /api HTTP/1.1\r\nHost: example.com\r\n\r\n";
    assert(classify((const uint8_t *)post, strlen(post)) == K_HTTP);

    const char *conn = "CONNECT example.com:443 HTTP/1.1\r\n\r\n";
    assert(classify((const uint8_t *)conn, strlen(conn)) == K_HTTP);
}

static void classify_other_binary(void) {
    const uint8_t bin[] = {0x00, 0x20, 0xab, 0xcd, 0x01, 0x00, 0x00, 0x01};
    assert(classify(bin, sizeof(bin)) == K_OTHER);

    /* TLS Application Data (0x17), not Handshake (0x16) */
    const uint8_t appdata[] = {0x17, 0x03, 0x03, 0x00, 0x10, 0x01};
    assert(classify(appdata, sizeof(appdata)) == K_OTHER);

    /* TLS Handshake ServerHello (0x02), not ClientHello (0x01) */
    const uint8_t srvhello[] = {0x16, 0x03, 0x03, 0x00, 0x40, 0x02};
    assert(classify(srvhello, sizeof(srvhello)) == K_OTHER);
}

static void classify_partial_client_hello(void) {
    /* Only the first 6 bytes of a ~1800-byte PQ ClientHello arrived in read #1 */
    const uint8_t partial[] = {0x16, 0x03, 0x01, 0x07, 0x08, 0x01};
    assert(classify(partial, sizeof(partial)) == K_TLS_HELLO);
    /* Fewer than 6 bytes cannot confirm handshake type 0x01 */
    assert(classify(partial, 5) == K_OTHER);
}

static void plan_minus9_tls(void) {
    struct dcfg cfg = {
        .split_pos = 2,
        .disorder = true,
        .fake = true,
        .fake_ttl = 8
    };
    struct step steps[8];
    int n = desync_plan(K_TLS_HELLO, 517, &cfg, steps, 8);
    assert(n == 3);

    assert(steps[0].op == S_FAKE);
    assert(steps[0].off == 0);
    assert(steps[0].len == 517);
    assert(steps[0].ttl == 8);

    assert(steps[1].op == S_SEND_LOWTTL);
    assert(steps[1].off == 0);
    assert(steps[1].len == 2);
    assert(steps[1].ttl == 1);

    assert(steps[2].op == S_SEND);
    assert(steps[2].off == 2);
    assert(steps[2].len == 515);
}

static void plan_other_passthrough(void) {
    struct dcfg cfg = {
        .split_pos = 2,
        .disorder = true,
        .fake = true,
        .fake_ttl = 8
    };
    struct step steps[8];
    int n = desync_plan(K_OTHER, 517, &cfg, steps, 8);
    assert(n == 1);
    assert(steps[0].op == S_SEND);
    assert(steps[0].off == 0);
    assert(steps[0].len == 517);
}

static void plan_too_short(void) {
    struct dcfg cfg = {
        .split_pos = 2,
        .disorder = true,
        .fake = true,
        .fake_ttl = 8
    };
    struct step steps[8];
    int n = desync_plan(K_TLS_HELLO, 2, &cfg, steps, 8);
    assert(n == 1);
    assert(steps[0].op == S_SEND);
    assert(steps[0].off == 0);
    assert(steps[0].len == 2);

    assert(desync_plan(K_TLS_HELLO, 1, &cfg, steps, 8) == 1);
    assert(desync_plan(K_TLS_HELLO, 0, &cfg, steps, 8) == 0);
}

int main(void) {
    classify_tls_client_hello();
    classify_http_get();
    classify_other_binary();
    classify_partial_client_hello();
    plan_minus9_tls();
    plan_other_passthrough();
    plan_too_short();
    printf("test_desync: all 7 tests passed\n");
    return 0;
}
