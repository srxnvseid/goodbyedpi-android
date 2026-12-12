package io.github.srxnvseid.goodbyedpi

object LaptopConfig {
    const val SOCKS_PORT = 10808
    const val SPLIT_POS = 2
    const val DISORDER = true
    const val FAKE = true
    const val FAKE_TTL = 8
    const val BLOCK_QUIC = true

    const val DNS4 = "77.88.8.8"
    const val DNS6 = "2a02:6b8::feed:0ff"
    const val DNS_PORT = 1253

    const val VPN_ADDR4 = "10.10.10.10"
    const val VPN_PREFIX4 = 32
    const val VPN_ADDR6 = "fd00::1"
    const val VPN_PREFIX6 = 128

    const val VDNS4 = "10.10.10.53"
    const val VDNS6 = "fd00::53"

    const val VPN_MTU = 8500
}
