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
        ipv6: Boolean
    ): Int

    external fun engineStop()
    external fun tunnelRun(configYaml: String, tunFd: Int): Int
    external fun tunnelStop()
}
