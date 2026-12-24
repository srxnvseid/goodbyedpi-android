package io.github.srxnvseid.goodbyedpi

object Native {
    init {
        System.loadLibrary("goodbyedpi")
    }

    external fun engineRun(
        port: Int,
        splitPos: Int,
        fakeOn: Boolean,
        fakeTtl: Int,
        ipv6: Boolean,
        disorder: Boolean,
        tlsrec: Boolean,
        hostSplit: Boolean,
        dns4: String,
        dns4Port: Int,
        dns6: String,
        dns6Port: Int,
        vary: Boolean,
        encDnsPort: Int
    ): Int

    /** Change the bypass methods of the running engine. The decoy check starts over. */
    external fun setProfile(
        splitPos: Int,
        fakeOn: Boolean,
        fakeTtl: Int,
        disorder: Boolean,
        tlsrec: Boolean,
        hostSplit: Boolean,
        vary: Boolean
    )

    /** New network: forget that the upstream DNS did or did not answer. */
    external fun dnsForgetHealth()

    /** Counters in the order of [Diagnostics.statLines]. */
    external fun stats(): IntArray

    external fun engineStop()

    /** Resolvers of the real network, comma separated: DNS fallback targets. */
    external fun setSystemDns(list: String)

    /** The upstream DNS did not answer a direct check: use fallbacks at once. */
    external fun dnsPrimaryUnreachable()

    /** Decoy state, see [FakeState.fromCode]. */
    external fun fakeState(): Int

    /** Old kernel, and no handshake has shown yet whether the decoy works on it. */
    external fun fakeOnTrial(): Boolean

    /** True while DNS goes to the fallback resolvers. */
    external fun dnsFallbackActive(): Boolean
    external fun tunnelRun(configYaml: String, tunFd: Int): Int
    external fun tunnelStop()
}
