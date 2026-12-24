package io.github.srxnvseid.goodbyedpi

/**
 * A named set of engine knobs. Presets let people switch the bypass behaviour
 * with one tap instead of editing values by hand.
 *
 * - [hostSplit]: cut the first packet in the middle of the site name, so no
 *   single packet carries the whole name.
 * - [tlsrec]: also split the encrypted handshake into two TLS records inside the
 *   site name (defeats filters that reassemble TCP but read one record).
 * - [disorder]: first part is sent so it arrives after the rest.
 * - [fakeOn]/[fakeTtl]: send a decoy handshake that expires before the server.
 * - [vary]: a new decoy and a new cut on every connection, so there is no fixed
 *   pattern a provider could block.
 */
data class BypassProfile(
    val mode: String,
    val splitPos: Int,
    val fakeOn: Boolean,
    val fakeTtl: Int,
    val disorder: Boolean = true,
    val tlsrec: Boolean = false,
    val hostSplit: Boolean = false,
    val vary: Boolean = true
) {
    companion object {
        /** Finds the best of the other presets for each network, see [AutoMode]. */
        const val AUTO = "auto"
        const val STANDARD = "standard"
        const val FAST = "fast"
        const val ALTERNATIVE = "alternative"
        const val CLASSIC = "classic"
        const val CUSTOM = "custom"

        val MODES = listOf(AUTO, STANDARD, FAST, ALTERNATIVE, CLASSIC, CUSTOM)

        /** Hides the site name three ways, plus the decoy from `-9`. */
        val STANDARD_PROFILE = BypassProfile(
            STANDARD, LaptopConfig.SPLIT_POS, LaptopConfig.FAKE, LaptopConfig.FAKE_TTL,
            disorder = true, tlsrec = true, hostSplit = true
        )

        /** No decoy and no reordering: nothing waits for a resend, least packet loss. */
        val FAST_PROFILE = BypassProfile(
            FAST, LaptopConfig.SPLIT_POS, false, LaptopConfig.FAKE_TTL,
            disorder = false, tlsrec = true, hostSplit = true
        )

        /**
         * Like Standard without the decoy. Use when the decoy reaches a nearby
         * server or proxy and breaks the page (search apps, video, CDNs).
         */
        val ALTERNATIVE_PROFILE = BypassProfile(
            ALTERNATIVE, LaptopConfig.SPLIT_POS, false, LaptopConfig.FAKE_TTL,
            disorder = true, tlsrec = true, hostSplit = true
        )

        /** Exactly what v0.1 did (desktop `-9`). */
        val CLASSIC_PROFILE = BypassProfile(
            CLASSIC, LaptopConfig.SPLIT_POS, LaptopConfig.FAKE, LaptopConfig.FAKE_TTL,
            disorder = true, tlsrec = false, hostSplit = false, vary = false
        )

        fun resolve(
            mode: String?,
            customSplitPos: Int,
            customFakeOn: Boolean,
            customFakeTtl: Int,
            customDisorder: Boolean = true,
            customTlsrec: Boolean = true,
            customHostSplit: Boolean = true
        ): BypassProfile = when (mode) {
            FAST -> FAST_PROFILE
            ALTERNATIVE -> ALTERNATIVE_PROFILE
            CLASSIC -> CLASSIC_PROFILE
            CUSTOM -> BypassProfile(
                CUSTOM, customSplitPos, customFakeOn, customFakeTtl,
                customDisorder, customTlsrec, customHostSplit
            )
            else -> STANDARD_PROFILE
        }
    }
}

/** Upstream DNS reached on a non-standard port so it is not intercepted. */
data class DnsServer(
    val id: String,
    val ipv4: String,
    val ipv6: String,
    val port: Int
) {
    val label: String
        get() = "$ipv4:$port"

    companion object {
        const val YANDEX = "yandex"
        const val QUAD9 = "quad9"
        const val OPENDNS = "opendns"

        val ALL = listOf(
            DnsServer(YANDEX, LaptopConfig.DNS4, LaptopConfig.DNS6, LaptopConfig.DNS_PORT),
            DnsServer(QUAD9, "9.9.9.9", "2620:fe::fe", 9953),
            DnsServer(OPENDNS, "208.67.222.222", "2620:119:35::35", 5353)
        )

        fun byId(id: String?): DnsServer = ALL.firstOrNull { it.id == id } ?: ALL.first()
    }
}
