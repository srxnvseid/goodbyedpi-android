#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "quic.h"

static void answers_initial(void) {
    uint8_t in[1250];
    memset(in, 0, sizeof(in));
    in[0] = 0xc3;
    in[1] = 0x00; in[2] = 0x00; in[3] = 0x00; in[4] = 0x01; /* QUIC v1 */
    in[5] = 8;
    memcpy(in + 6, "DDDDDDDD", 8);
    in[14] = 4;
    memcpy(in + 15, "SSSS", 4);

    uint8_t out[128];
    size_t n = quic_build_version_negotiation(in, sizeof(in), out, sizeof(out));
    assert(n == 1 + 4 + 1 + 4 + 1 + 8 + 4);
    assert(out[0] & 0x80);
    assert(out[1] == 0 && out[2] == 0 && out[3] == 0 && out[4] == 0);
    assert(out[5] == 4 && memcmp(out + 6, "SSSS", 4) == 0);
    assert(out[10] == 8 && memcmp(out + 11, "DDDDDDDD", 8) == 0);
    /* The only offered version must not be QUIC v1 */
    assert(!(out[19] == 0 && out[20] == 0 && out[21] == 0 && out[22] == 1));
}

static void ignores_other_packets(void) {
    uint8_t in[1250];
    memset(in, 0, sizeof(in));
    uint8_t out[128];
    in[0] = 0x40; /* short header */
    assert(quic_build_version_negotiation(in, sizeof(in), out, sizeof(out)) == 0);
    in[0] = 0xc0; /* long header, version 0 (already a VN) */
    assert(quic_build_version_negotiation(in, sizeof(in), out, sizeof(out)) == 0);
    in[4] = 1;
    in[5] = 25; /* connection id too long */
    assert(quic_build_version_negotiation(in, sizeof(in), out, sizeof(out)) == 0);
    in[5] = 8;
    assert(quic_build_version_negotiation(in, 600, out, sizeof(out)) == 0); /* not padded */
}

int main(void) {
    answers_initial();
    ignores_other_packets();
    printf("test_quic: all 2 tests passed\n");
    return 0;
}
