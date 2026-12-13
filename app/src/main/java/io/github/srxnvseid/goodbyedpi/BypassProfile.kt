package io.github.srxnvseid.goodbyedpi

/**
 * A named set of engine knobs. Presets let people switch the bypass behaviour
 * with one tap instead of editing split / fake values by hand.
 */
data class BypassProfile(
    val mode: String,
    val splitPos: Int,
    val fakeOn: Boolean,
    val fakeTtl: Int
) {
    companion object {
        const val STANDARD = "standard"
        const val FAST = "fast"
        const val ALTERNATIVE = "alternative"
        const val CUSTOM = "custom"

        val MODES = listOf(STANDARD, FAST, ALTERNATIVE, CUSTOM)

        /** Same as the desktop `-9` setup this app started from. */
        val STANDARD_PROFILE = BypassProfile(
            STANDARD,
            LaptopConfig.SPLIT_POS,
            LaptopConfig.FAKE,
            LaptopConfig.FAKE_TTL
        )

        /**
         * No fake packet: the real first packet is not delayed waiting for a
         * retransmission, so pages start loading sooner on lossy networks.
         */
        val FAST_PROFILE = BypassProfile(FAST, LaptopConfig.SPLIT_POS, false, LaptopConfig.FAKE_TTL)

        /**
         * Split after the first byte and send a fake that expires closer to the
         * phone. Helps on networks where the filter sits only a few hops away.
         */
        val ALTERNATIVE_PROFILE = BypassProfile(ALTERNATIVE, 1, true, 5)

        fun resolve(
            mode: String?,
            customSplitPos: Int,
            customFakeOn: Boolean,
            customFakeTtl: Int
        ): BypassProfile = when (mode) {
            FAST -> FAST_PROFILE
            ALTERNATIVE -> ALTERNATIVE_PROFILE
            CUSTOM -> BypassProfile(CUSTOM, customSplitPos, customFakeOn, customFakeTtl)
            else -> STANDARD_PROFILE
        }
    }
}
