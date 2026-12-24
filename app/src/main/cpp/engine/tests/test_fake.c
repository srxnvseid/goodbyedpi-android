#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "desync.h"
#include "fake.h"
#include "tls.h"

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

/* Every length and every draw must stay a well-formed hello with a readable name. */
static void varied_decoys_are_valid_and_differ(void) {
    static uint8_t a[20000], b[20000];
    size_t lens[] = {40, 81, 200, 259, 260, 261, 300, 517, 1800, 16389, 17000};
    bool names_differ = false;
    for (size_t l = 0; l < sizeof(lens) / sizeof(lens[0]); l++) {
        for (int i = 0; i < 300; i++) {
            size_t n = lens[l];
            memset(a, 0xaa, sizeof(a));
            assert(fake_tls_varied(a, sizeof(a), n) == n);
            assert(a[n] == 0xaa);
            if (n < 81) {
                continue;
            }
            size_t off, hl, off2, hl2;
            assert(classify(a, n) == K_TLS_HELLO);
            assert(tls_find_sni(a, n, &off, &hl));
            if (n < 260) {
                continue;
            }
            size_t rec = ((size_t)a[3] << 8) | a[4];
            size_t hs = ((size_t)a[6] << 16) | ((size_t)a[7] << 8) | a[8];
            assert(rec == (n > 16389 ? 16384 : n - 5) && hs == rec - 4);
            /* The extensions end exactly at the end of the record. */
            size_t p = 43 + 1 + a[43];
            p += 2 + (((size_t)a[p] << 8) | a[p + 1]);
            p += 1 + a[p];
            size_t end = p + 2 + (((size_t)a[p] << 8) | a[p + 1]);
            assert(end == rec + 5);
            p += 2;
            while (p + 4 <= end) {
                p += 4 + (((size_t)a[p + 2] << 8) | a[p + 3]);
            }
            assert(p == end || end - p < 4);
            fake_tls_varied(b, sizeof(b), n);
            assert(memcmp(a, b, n) != 0);
            assert(tls_find_sni(b, n, &off2, &hl2));
            names_differ = names_differ || hl != hl2 || memcmp(a + off, b + off2, hl) != 0;
        }
    }
    assert(names_differ);
    for (size_t n = 1; n < 400; n++) {
        memset(a, 0xaa, sizeof(a));
        assert(fake_http_varied(a, sizeof(a), n) == n && a[n] == 0xaa);
        if (n >= 100) {
            size_t off, hl;
            assert(classify(a, n) == K_HTTP && http_find_host(a, n, &off, &hl));
            assert(memcmp(a + n - 4, "\r\n\r\n", 4) == 0);
        }
    }
}

int main(void) {
    fake_tls_is_client_hello();
    fake_tls_has_sni_google();
    fake_http_is_http();
    varied_decoys_are_valid_and_differ();
    printf("test_fake: all 4 tests passed\n");
    return 0;
}
