#include "quic.h"

#include <string.h>

#define QUIC_GREASE_VERSION 0x1a2a3a4aU

size_t quic_build_version_negotiation(const uint8_t *in, size_t in_len, uint8_t *out, size_t out_cap) {
    /* Long header: flags(1) version(4) dcid_len(1) dcid scid_len(1) scid ... */
    if (!in || !out || in_len < 7 || (in[0] & 0x80) == 0) {
        return 0;
    }
    uint32_t version = ((uint32_t)in[1] << 24) | ((uint32_t)in[2] << 16) |
                       ((uint32_t)in[3] << 8) | (uint32_t)in[4];
    if (version == 0) {
        return 0; /* never answer a Version Negotiation packet */
    }
    /* RFC 9000 §14.1: clients pad Initial packets to 1200 bytes; answering
     * smaller datagrams could be abused for amplification. */
    if (in_len < 1200) {
        return 0;
    }
    size_t dcid_len = in[5];
    if (dcid_len > 20 || 6 + dcid_len + 1 > in_len) {
        return 0;
    }
    const uint8_t *dcid = in + 6;
    size_t scid_len = in[6 + dcid_len];
    if (scid_len > 20 || 7 + dcid_len + scid_len > in_len) {
        return 0;
    }
    const uint8_t *scid = in + 7 + dcid_len;

    size_t need = 1 + 4 + 1 + scid_len + 1 + dcid_len + 4;
    if (need > out_cap) {
        return 0;
    }
    size_t p = 0;
    out[p++] = (uint8_t)(0x80 | 0x40 | (in[0] & 0x0f)); /* form=1, rest arbitrary */
    out[p++] = 0;
    out[p++] = 0;
    out[p++] = 0;
    out[p++] = 0; /* version 0 = Version Negotiation */
    /* Our DCID is the client's SCID and vice versa. */
    out[p++] = (uint8_t)scid_len;
    memcpy(out + p, scid, scid_len);
    p += scid_len;
    out[p++] = (uint8_t)dcid_len;
    memcpy(out + p, dcid, dcid_len);
    p += dcid_len;
    out[p++] = (uint8_t)((QUIC_GREASE_VERSION >> 24) & 0xff);
    out[p++] = (uint8_t)((QUIC_GREASE_VERSION >> 16) & 0xff);
    out[p++] = (uint8_t)((QUIC_GREASE_VERSION >> 8) & 0xff);
    out[p++] = (uint8_t)(QUIC_GREASE_VERSION & 0xff);
    return p;
}
