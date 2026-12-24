package io.github.srxnvseid.goodbyedpi

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Bypass methods of [p] as the bits engine/relay.c reads from the SOCKS greeting. */
fun trialMethod(p: BypassProfile): Int =
    0x80 or
        (if (p.fakeOn) 0x01 else 0) or
        (if (p.disorder) 0x02 else 0) or
        (if (p.tlsrec) 0x04 else 0) or
        (if (p.hostSplit) 0x08 else 0) or
        (if (p.vary) 0x10 else 0)

object EngineSocket {
    /**
     * Connect to [ip] through the local engine. With [trial], this one
     * connection uses that profile's methods and leaves everyone else's alone.
     */
    fun connect(
        socksPort: Int,
        ip: InetAddress,
        port: Int,
        timeoutMs: Int,
        trial: BypassProfile? = null
    ): Socket {
        val s = Socket()
        try {
            s.soTimeout = timeoutMs
            s.tcpNoDelay = true
            s.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
            val out = s.getOutputStream()
            val inp = DataInputStream(s.getInputStream())
            out.write(
                if (trial == null) byteArrayOf(5, 1, 0)
                else byteArrayOf(5, 2, 0, trialMethod(trial).toByte())
            )
            val hello = ByteArray(2).also { inp.readFully(it) }
            if (hello[0] != 5.toByte() || hello[1] != 0.toByte()) throw IOException("engine refused")
            val addr = ip.address
            out.write(
                byteArrayOf(5, 1, 0, if (addr.size == 4) 1 else 4) + addr +
                    byteArrayOf((port shr 8).toByte(), port.toByte())
            )
            val reply = ByteArray(10).also { inp.readFully(it) }
            if (reply[1] != 0.toByte()) throw IOException("connect failed (${reply[1]})")
            return s
        } catch (e: Exception) {
            s.close()
            throw e
        }
    }

    /** TLS on top of [raw]; the certificate must belong to [host]. */
    fun tls(raw: Socket, host: String): SSLSocket {
        try {
            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(raw, host, 443, true) as SSLSocket
            tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            tls.startHandshake()
            return tls
        } catch (e: Exception) {
            raw.close()
            throw e
        }
    }
}
