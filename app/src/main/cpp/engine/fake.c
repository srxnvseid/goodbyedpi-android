#include "fake.h"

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
