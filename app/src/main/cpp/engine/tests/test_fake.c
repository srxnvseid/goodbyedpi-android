#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "desync.h"
#include "fake.h"

static bool contains_bytes(const uint8_t *hay, size_t hlen, const char *needle) {
    size_t nlen = strlen(needle);
    if (nlen == 0 || hlen < nlen) {
        return false;
    }
    for (size_t i = 0; i <= hlen - nlen; i++) {
        if (memcmp(hay + i, needle, nlen) == 0) {
            return true;
        }
    }
    return false;
}

static void fake_tls_is_client_hello(void) {
    uint8_t buf[1024];
    memset(buf, 0xaa, sizeof(buf));

    size_t n = fake_tls(buf, sizeof(buf), 517);
    assert(n == 517);
    assert(classify(buf, n) == K_TLS_HELLO);

    /* Verify TLS record length matches total payload - 5 */
    uint16_t rec_len = (uint16_t)((buf[3] << 8) | buf[4]);
    assert(rec_len == 517 - 5);

    /* Verify handshake length matches rec_len - 4 */
    uint32_t hs_len = ((uint32_t)buf[6] << 16) | ((uint32_t)buf[7] << 8) | (uint32_t)buf[8];
    assert(hs_len == 517 - 9);
}

static void fake_tls_has_sni_google(void) {
    uint8_t buf[1024];
    size_t n = fake_tls(buf, sizeof(buf), 517);
    assert(n == 517);
    assert(contains_bytes(buf, n, "www.google.com"));

    /* Also works at compact length (81 bytes) */
    size_t small = fake_tls(buf, sizeof(buf), 81);
    assert(small == 81);
    assert(classify(buf, small) == K_TLS_HELLO);
    assert(contains_bytes(buf, small, "www.google.com"));
}

static void fake_http_is_http(void) {
    uint8_t buf[512];
    memset(buf, 0xaa, sizeof(buf));

    size_t n = fake_http(buf, sizeof(buf), 200);
    assert(n == 200);
    assert(classify(buf, n) == K_HTTP);
    assert(contains_bytes(buf, n, "Host: www.google.com"));
    assert(buf[n - 4] == '\r' && buf[n - 3] == '\n' && buf[n - 2] == '\r' && buf[n - 1] == '\n');
}

int main(void) {
    fake_tls_is_client_hello();
    fake_tls_has_sni_google();
    fake_http_is_http();
    printf("test_fake: all 3 tests passed\n");
    return 0;
}
