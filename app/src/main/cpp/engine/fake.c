#include "fake.h"
#include "rnd.h"

#include <stdbool.h>
#include <stdio.h>

#include <string.h>

/*
 * Minimal valid TLS ClientHello with SNI = "www.google.com" (77 bytes base):
 *   [0..4]   TLS record header: 16 03 01 <rec_len:2>
 *   [5..8]   Handshake header:  01 <hs_len:3>
 *   [9..10]  Client version:    03 03 (TLS 1.2)
 *   [11..42] Random (32 bytes)
 *   [43]     Session ID len:    00
 *   [44..49] Cipher suites:     00 04 13 01 c0 2f
 *   [50..51] Compression:       01 00
 *   [52..53] Extensions len:    <ext_len:2>
 *   [54..76] SNI extension:     00 00 00 13 00 11 00 00 0e "www.google.com"
 */
static const uint8_t FAKE_TLS_BASE[77] = {
    0x16, 0x03, 0x01, 0x00, 0x48,
    0x01, 0x00, 0x00, 0x44,
    0x03, 0x03,
    0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48,
    0x49, 0x4a, 0x4b, 0x4c, 0x4d, 0x4e, 0x4f, 0x50,
    0x51, 0x52, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58,
    0x59, 0x5a, 0x5b, 0x5c, 0x5d, 0x5e, 0x5f, 0x60,
    0x00,
    0x00, 0x04, 0x13, 0x01, 0xc0, 0x2f,
    0x01, 0x00,
    0x00, 0x17,
    0x00, 0x00, 0x00, 0x13, 0x00, 0x11, 0x00, 0x00, 0x0e,
    'w', 'w', 'w', '.', 'g', 'o', 'o', 'g', 'l', 'e', '.', 'c', 'o', 'm'
};

size_t fake_tls(uint8_t *out, size_t cap, size_t want_len) {
    if (!out || cap == 0 || want_len == 0) {
        return 0;
    }

    size_t target = (want_len < cap) ? want_len : cap;
    size_t base_len = sizeof(FAKE_TLS_BASE);

    if (target <= base_len) {
        memcpy(out, FAKE_TLS_BASE, target);
        return target;
    }

    memcpy(out, FAKE_TLS_BASE, base_len);
    memset(out + base_len, 0, target - base_len);

    /* Add RFC 7685 TLS padding extension (0x0015) when >= 4 bytes available */
    size_t tls_len = target;
    if (tls_len > 16389) {
        tls_len = 16389; /* Max single TLS plaintext record: 5 + 16384 */
    }
    if (tls_len >= base_len + 4) {
        size_t pad_data_len = tls_len - base_len - 4;
        out[base_len + 0] = 0x00;
        out[base_len + 1] = 0x15;
        out[base_len + 2] = (uint8_t)((pad_data_len >> 8) & 0xff);
        out[base_len + 3] = (uint8_t)(pad_data_len & 0xff);

        size_t rec_len = tls_len - 5;
        size_t hs_len = tls_len - 9;
        size_t ext_len = 23 + 4 + pad_data_len;

        out[3] = (uint8_t)((rec_len >> 8) & 0xff);
        out[4] = (uint8_t)(rec_len & 0xff);
        out[6] = (uint8_t)((hs_len >> 16) & 0xff);
        out[7] = (uint8_t)((hs_len >> 8) & 0xff);
        out[8] = (uint8_t)(hs_len & 0xff);
        out[52] = (uint8_t)((ext_len >> 8) & 0xff);
        out[53] = (uint8_t)(ext_len & 0xff);
    }

    return target;
}

size_t fake_http(uint8_t *out, size_t cap, size_t want_len) {
    static const char head[] = "GET / HTTP/1.1\r\nHost: www.google.com\r\n";
    static const char tail[] = "\r\n";
    static const char full_min[] = "GET / HTTP/1.1\r\nHost: www.google.com\r\n\r\n";
    static const char pad_hdr[] = "X-Pad: ";

    if (!out || cap == 0 || want_len == 0) {
        return 0;
    }

    size_t target = (want_len < cap) ? want_len : cap;
    size_t min_len = sizeof(full_min) - 1;

    if (target <= min_len) {
        memcpy(out, full_min, target);
        return target;
    }

    size_t head_len = sizeof(head) - 1;
    size_t tail_len = sizeof(tail) - 1;
    size_t pad_hdr_len = sizeof(pad_hdr) - 1;

    /* Need room for "X-Pad: " + "\r\n" + final "\r\n" */
    if (target >= head_len + pad_hdr_len + 4) {
        size_t pos = 0;
        memcpy(out + pos, head, head_len);
        pos += head_len;
        memcpy(out + pos, pad_hdr, pad_hdr_len);
        pos += pad_hdr_len;
        size_t fill = target - pos - 4;
        memset(out + pos, 'a', fill);
        pos += fill;
        memcpy(out + pos, "\r\n\r\n", 4);
        return target;
    }

    /* Between 41 and head_len + pad_hdr_len + 3: pad Host line with spaces before CRLFCRLF */
    size_t base_no_crlf = head_len - 2;
    size_t spaces = target - base_no_crlf - 4;
    memcpy(out, head, base_no_crlf);
    memset(out + base_no_crlf, ' ', spaces);
    memcpy(out + base_no_crlf + spaces, "\r\n", 2);
    memcpy(out + base_no_crlf + spaces + 2, tail, tail_len);
    return target;
}

/* Large sites that networks do not block. */
static const char *const DECOY_HOSTS[] = {
    "www.google.com", "www.microsoft.com", "www.apple.com",
    "www.samsung.com", "www.bing.com", "play.google.com",
    "www.adobe.com", "www.oracle.com"
};

static const char *decoy_host(void) {
    return DECOY_HOSTS[rnd_below(sizeof(DECOY_HOSTS) / sizeof(DECOY_HOSTS[0]))];
}

struct wbuf {
    uint8_t *p;
    size_t n;
};

static void w8(struct wbuf *w, unsigned v) {
    w->p[w->n++] = (uint8_t)v;
}

static void w16(struct wbuf *w, size_t v) {
    w8(w, (unsigned)(v >> 8) & 0xff);
    w8(w, (unsigned)v & 0xff);
}

static void wrnd(struct wbuf *w, size_t n) {
    rnd_fill(w->p + w->n, n);
    w->n += n;
}

static void put16(uint8_t *p, size_t v) {
    p[0] = (uint8_t)(v >> 8);
    p[1] = (uint8_t)v;
}

static void shuffle(uint16_t *v, uint32_t n) {
    for (uint32_t i = n; i > 1; i--) {
        uint32_t j = rnd_below(i);
        uint16_t t = v[i - 1];
        v[i - 1] = v[j];
        v[j] = t;
    }
}

enum { X_SNI = 0, X_GROUPS = 10, X_SIGS = 13, X_VERSIONS = 43, X_KEYSHARE = 51 };

static void put_ext(struct wbuf *w, uint16_t type, const char *host) {
    size_t hn = strlen(host);
    w16(w, type);
    size_t at = w->n;
    w16(w, 0);
    switch (type) {
    case X_SNI:
        w16(w, hn + 3);
        w8(w, 0);
        w16(w, hn);
        memcpy(w->p + w->n, host, hn);
        w->n += hn;
        break;
    case X_GROUPS:
        w16(w, 6);
        w16(w, 0x001d);
        w16(w, 0x0017);
        w16(w, 0x0018);
        break;
    case X_SIGS:
        w16(w, 8);
        w16(w, 0x0403);
        w16(w, 0x0804);
        w16(w, 0x0401);
        w16(w, 0x0806);
        break;
    case X_VERSIONS:
        w8(w, 4);
        w16(w, 0x0304);
        w16(w, 0x0303);
        break;
    default: /* X_KEYSHARE */
        w16(w, 36);
        w16(w, 0x001d);
        w16(w, 32);
        wrnd(w, 32);
        break;
    }
    put16(w->p + at, w->n - at - 2);
}

size_t fake_tls_varied(uint8_t *out, size_t cap, size_t want_len) {
    enum { VARIED_MIN = 260, RECORD_MAX = 5 + 16384 };
    if (!out || cap < want_len || want_len < VARIED_MIN) {
        return fake_tls(out, cap, want_len);
    }
    const char *host = decoy_host();
    size_t tls_len = want_len > RECORD_MAX ? RECORD_MAX : want_len;
    memset(out, 0, want_len);

    struct wbuf w = {.p = out, .n = 0};
    w8(&w, 0x16);
    w16(&w, 0x0301);
    w16(&w, tls_len - 5);
    w8(&w, 0x01);
    w8(&w, 0);
    w16(&w, tls_len - 9);
    w16(&w, 0x0303);
    wrnd(&w, 32);
    w8(&w, 32);
    wrnd(&w, 32);

    uint16_t ciphers[] = {0x1301, 0x1302, 0x1303, 0xc02b, 0xc02f, 0xc02c, 0xc030, 0xcca9, 0xcca8};
    uint32_t total = sizeof(ciphers) / sizeof(ciphers[0]);
    uint32_t use = 5 + rnd_below(total - 4);
    shuffle(ciphers, total);
    w16(&w, use * 2);
    for (uint32_t i = 0; i < use; i++) {
        w16(&w, ciphers[i]);
    }
    w16(&w, 0x0100); /* compression: null */

    size_t ext_at = w.n;
    w16(&w, 0);
    uint16_t exts[] = {X_SNI, X_GROUPS, X_SIGS, X_VERSIONS, X_KEYSHARE};
    uint32_t nexts = sizeof(exts) / sizeof(exts[0]);
    shuffle(exts, nexts);
    for (uint32_t i = 0; i < nexts; i++) {
        put_ext(&w, exts[i], host);
    }

    /* Fill up to the real hello's length: zero padding (RFC 7685) or random
     * bytes in an encrypted_client_hello extension, as browsers send. */
    size_t fill = tls_len - w.n;
    if (fill >= 4) {
        bool random_fill = rnd_below(2) != 0;
        w16(&w, random_fill ? 0xfe0d : 0x0015);
        w16(&w, fill - 4);
        if (random_fill) {
            wrnd(&w, fill - 4);
        }
    }
    put16(out + ext_at, tls_len - ext_at - 2);
    return want_len;
}

size_t fake_http_varied(uint8_t *out, size_t cap, size_t want_len) {
    static const char *const names[] = {"Cookie: id=", "X-Request-Id: ", "If-None-Match: "};
    static const char abc[] = "abcdefghijklmnopqrstuvwxyz0123456789";
    char head[128];
    int hn = snprintf(head, sizeof(head), "GET / HTTP/1.1\r\nHost: %s\r\n%s", decoy_host(),
                      names[rnd_below(3)]);
    if (!out || cap < want_len || want_len < (size_t)hn + 5) {
        return fake_http(out, cap, want_len);
    }
    memcpy(out, head, (size_t)hn);
    for (size_t i = (size_t)hn; i < want_len - 4; i++) {
        out[i] = (uint8_t)abc[rnd_below(sizeof(abc) - 1)];
    }
    memcpy(out + want_len - 4, "\r\n\r\n", 4);
    return want_len;
}
