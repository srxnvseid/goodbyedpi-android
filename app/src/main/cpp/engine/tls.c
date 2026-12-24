#include "tls.h"

#include <ctype.h>
#include <string.h>

static size_t rd16(const uint8_t *p) {
    return ((size_t)p[0] << 8) | (size_t)p[1];
}

bool tls_find_sni(const uint8_t *buf, size_t len, size_t *host_off, size_t *host_len) {
    if (!buf || len < 44 || buf[0] != 0x16 || buf[1] != 0x03 || buf[5] != 0x01) {
        return false;
    }
    /* 5 record header + 4 handshake header + 2 version + 32 random */
    size_t pos = 43;

    if (pos + 1 > len) {
        return false;
    }
    pos += 1 + (size_t)buf[pos]; /* session id */

    if (pos + 2 > len) {
        return false;
    }
    pos += 2 + rd16(buf + pos); /* cipher suites */

    if (pos + 1 > len) {
        return false;
    }
    pos += 1 + (size_t)buf[pos]; /* compression methods */

    if (pos + 2 > len) {
        return false;
    }
    size_t ext_end = pos + 2 + rd16(buf + pos);
    pos += 2;

    while (pos + 4 <= ext_end && pos + 4 <= len) {
        size_t type = rd16(buf + pos);
        size_t elen = rd16(buf + pos + 2);
        size_t data = pos + 4;
        if (type == 0x0000) {
            /* server_name_list: list_len(2) name_type(1) name_len(2) name */
            if (elen < 5 || data + 5 > len || buf[data + 2] != 0x00) {
                return false;
            }
            size_t nlen = rd16(buf + data + 3);
            size_t noff = data + 5;
            if (nlen == 0 || nlen > elen - 5 || noff + nlen > len) {
                return false;
            }
            if (host_off) {
                *host_off = noff;
            }
            if (host_len) {
                *host_len = nlen;
            }
            return true;
        }
        pos = data + elen;
    }
    return false;
}

bool http_find_host(const uint8_t *buf, size_t len, size_t *host_off, size_t *host_len) {
    if (!buf || len < 8) {
        return false;
    }
    for (size_t i = 0; i + 7 <= len; i++) {
        if (buf[i] != '\n') {
            continue;
        }
        const uint8_t *h = buf + i + 1;
        size_t rest = len - i - 1;
        if (rest < 5 || tolower(h[0]) != 'h' || tolower(h[1]) != 'o' ||
            tolower(h[2]) != 's' || tolower(h[3]) != 't' || h[4] != ':') {
            continue;
        }
        size_t off = i + 1 + 5;
        while (off < len && (buf[off] == ' ' || buf[off] == '\t')) {
            off++;
        }
        size_t end = off;
        while (end < len && buf[end] != '\r' && buf[end] != '\n' && buf[end] != ':') {
            end++;
        }
        if (end >= len || end == off) {
            return false; /* host not complete in this buffer */
        }
        if (host_off) {
            *host_off = off;
        }
        if (host_len) {
            *host_len = end - off;
        }
        return true;
    }
    return false;
}

size_t tls_split_record(uint8_t *buf, size_t len, size_t cap, size_t pos) {
    if (!buf || len < 6 || buf[0] != 0x16 || buf[1] != 0x03) {
        return 0;
    }
    size_t rec_len = rd16(buf + 3);
    if (pos <= 5 || pos >= 5 + rec_len || pos > len || len + 5 > cap) {
        return 0;
    }
    size_t first = pos - 5;
    size_t second = rec_len - first;

    memmove(buf + pos + 5, buf + pos, len - pos);
    buf[pos + 0] = 0x16;
    buf[pos + 1] = buf[1];
    buf[pos + 2] = buf[2];
    buf[pos + 3] = (uint8_t)((second >> 8) & 0xff);
    buf[pos + 4] = (uint8_t)(second & 0xff);
    buf[3] = (uint8_t)((first >> 8) & 0xff);
    buf[4] = (uint8_t)(first & 0xff);
    return len + 5;
}

size_t host_split_pos(size_t host_off, size_t host_len) {
    if (host_len == 0) {
        return 0;
    }
    if (host_len < 2) {
        return host_off + 1;
    }
    return host_off + host_len / 2;
}

/* "co" in example.co.uk: a registry label, not the site's own name. */
static bool registry_label(const uint8_t *l, size_t n, size_t tld_len) {
    static const char *const known[] = {"co", "com", "net", "org", "gov", "edu", "ac"};
    for (size_t i = 0; tld_len == 2 && i < sizeof(known) / sizeof(known[0]); i++) {
        if (strlen(known[i]) == n && memcmp(l, known[i], n) == 0) {
            return true;
        }
    }
    return false;
}

void host_main_label(const uint8_t *host, size_t len, size_t *off, size_t *n) {
    size_t end = len;
    size_t start = 0;
    size_t tld_len = 0;
    for (int label = 0;; label++) {
        start = end;
        while (start > 0 && host[start - 1] != '.') {
            start--;
        }
        if (start == 0 || label > 1 ||
            (label == 1 && !registry_label(host + start, end - start, tld_len))) {
            break;
        }
        if (label == 0) {
            tld_len = end - start;
        }
        end = start - 1;
    }
    *off = start;
    *n = end - start;
}
