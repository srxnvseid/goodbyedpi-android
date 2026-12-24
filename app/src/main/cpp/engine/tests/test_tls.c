#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "tls.h"

/* Build a minimal TLS 1.2-style ClientHello carrying SNI = host. Returns length. */
static size_t make_hello(uint8_t *out, const char *host, int with_alpn) {
    size_t hl = strlen(host);
    uint8_t ext[512];
    size_t e = 0;
    if (with_alpn) { /* an extension before SNI to test skipping */
        const uint8_t alpn[] = {0x00, 0x10, 0x00, 0x05, 0x00, 0x03, 0x02, 'h', '2'};
        memcpy(ext + e, alpn, sizeof(alpn));
        e += sizeof(alpn);
    }
    ext[e++] = 0x00; ext[e++] = 0x00;                       /* type SNI */
    ext[e++] = (uint8_t)((hl + 5) >> 8); ext[e++] = (uint8_t)(hl + 5);
    ext[e++] = (uint8_t)((hl + 3) >> 8); ext[e++] = (uint8_t)(hl + 3);
    ext[e++] = 0x00;
    ext[e++] = (uint8_t)(hl >> 8); ext[e++] = (uint8_t)hl;
    memcpy(ext + e, host, hl); e += hl;

    size_t p = 0;
    uint8_t body[1024];
    body[p++] = 0x03; body[p++] = 0x03;
    memset(body + p, 0x11, 32); p += 32;
    body[p++] = 0x00;                                       /* session id */
    body[p++] = 0x00; body[p++] = 0x02; body[p++] = 0x13; body[p++] = 0x01;
    body[p++] = 0x01; body[p++] = 0x00;                     /* compression */
    body[p++] = (uint8_t)(e >> 8); body[p++] = (uint8_t)e;
    memcpy(body + p, ext, e); p += e;

    size_t n = 0;
    out[n++] = 0x16; out[n++] = 0x03; out[n++] = 0x01;
    out[n++] = (uint8_t)((p + 4) >> 8); out[n++] = (uint8_t)(p + 4);
    out[n++] = 0x01; out[n++] = 0x00;
    out[n++] = (uint8_t)(p >> 8); out[n++] = (uint8_t)p;
    memcpy(out + n, body, p);
    return n + p;
}

static void finds_sni(void) {
    uint8_t buf[1024];
    size_t len = make_hello(buf, "www.example.com", 1);
    size_t off = 0, hl = 0;
    assert(tls_find_sni(buf, len, &off, &hl));
    assert(hl == 15);
    assert(memcmp(buf + off, "www.example.com", 15) == 0);
    /* Truncated before the end of the hostname -> not found */
    assert(!tls_find_sni(buf, off + 5, &off, &hl));
    /* Not a ClientHello */
    buf[5] = 0x02;
    assert(!tls_find_sni(buf, len, &off, &hl));
}

static void splits_record_inside_host(void) {
    uint8_t buf[1024];
    size_t len = make_hello(buf, "blocked.example", 0);
    size_t off = 0, hl = 0;
    assert(tls_find_sni(buf, len, &off, &hl));
    size_t rec = (size_t)((buf[3] << 8) | buf[4]);
    uint8_t orig[1024];
    memcpy(orig, buf, len);

    size_t nl = tls_split_record(buf, len, sizeof(buf), off + 1);
    assert(nl == len + 5);
    size_t first = (size_t)((buf[3] << 8) | buf[4]);
    assert(first == off + 1 - 5);
    const uint8_t *h2 = buf + off + 1;
    assert(h2[0] == 0x16 && h2[1] == 0x03 && h2[2] == 0x01);
    size_t second = (size_t)((h2[3] << 8) | h2[4]);
    assert(first + second == rec);
    /* Payload bytes are unchanged apart from the inserted header */
    assert(memcmp(buf + 5, orig + 5, off + 1 - 5) == 0);
    assert(memcmp(buf + off + 1 + 5, orig + off + 1, len - off - 1) == 0);

    /* Refuses positions outside the record and a full buffer */
    uint8_t small[1024];
    memcpy(small, orig, len);
    assert(tls_split_record(small, len, len + 4, off + 1) == 0);
    assert(tls_split_record(small, len, sizeof(small), 5) == 0);
    assert(tls_split_record(small, len, sizeof(small), 5 + rec) == 0);
    assert(memcmp(small, orig, len) == 0);
}

static void finds_http_host(void) {
    const char *req = "GET / HTTP/1.1\r\nUser-Agent: x\r\nhOsT:  site.example:8080\r\n\r\n";
    size_t off = 0, hl = 0;
    assert(http_find_host((const uint8_t *)req, strlen(req), &off, &hl));
    assert(hl == strlen("site.example"));
    assert(memcmp(req + off, "site.example", hl) == 0);
    const char *partial = "GET / HTTP/1.1\r\nHost: site.exa";
    assert(!http_find_host((const uint8_t *)partial, strlen(partial), &off, &hl));
}

static void split_pos_is_mid_host(void) {
    assert(host_split_pos(100, 10) == 105);
    assert(host_split_pos(100, 1) == 101);
    assert(host_split_pos(100, 0) == 0);
}

static void main_label(void) {
    static const struct { const char *host, *label; } t[] = {
        {"www.youtube.com", "youtube"}, {"discord.com", "discord"}, {"x.com", "x"}, {"www.x.com", "x"}, {"m.vk.com", "vk"},
        {"www.example.co.uk", "example"}, {"co.uk", "co"}, {"localhost", "localhost"},
        {"a.b.example.org", "example"}, {"i.instagram.com", "instagram"}, {".", ""}
    };
    for (size_t i = 0; i < sizeof(t) / sizeof(t[0]); i++) {
        size_t off = 99, n = 99;
        host_main_label((const uint8_t *)t[i].host, strlen(t[i].host), &off, &n);
        assert(n == strlen(t[i].label));
        assert(memcmp(t[i].host + off, t[i].label, n) == 0);
    }
}

int main(void) {
    main_label();
    finds_sni();
    splits_record_inside_host();
    finds_http_host();
    split_pos_is_mid_host();
    printf("test_tls: all 4 tests passed\n");
    return 0;
}
