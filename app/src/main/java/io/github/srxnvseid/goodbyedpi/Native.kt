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
        dns6Port: Int
    ): Int

    external fun engineStop()
    external fun tunnelRun(configYaml: String, tunFd: Int): Int
    external fun tunnelStop()
}
