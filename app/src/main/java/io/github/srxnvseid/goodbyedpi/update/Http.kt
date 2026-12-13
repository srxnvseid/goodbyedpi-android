package io.github.srxnvseid.goodbyedpi.update

import io.github.srxnvseid.goodbyedpi.DpiVpnService
import io.github.srxnvseid.goodbyedpi.LaptopConfig
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Our own app is excluded from the VPN (the engine must reach the internet
 * directly), so update downloads would not get the DPI bypass. When protection
 * is on, this factory re-opens each TLS connection through the local engine
 * (SOCKS5 on 127.0.0.1) so update checks work on networks that filter GitHub.
 */
internal class EngineSocketFactory(
    private val delegate: SSLSocketFactory
) : SSLSocketFactory() {

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
        val target = s.inetAddress ?: InetAddress.getByName(host)
        try {
            s.close()
        } catch (_: IOException) {
        }
        val proxied = Socket(
            Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", LaptopConfig.SOCKS_PORT))
        )
        proxied.connect(InetSocketAddress(target, port), CONNECT_TIMEOUT_MS)
        proxied.soTimeout = READ_TIMEOUT_MS
        return delegate.createSocket(proxied, host, port, true)
    }

    override fun createSocket(host: String, port: Int): Socket = delegate.createSocket(host, port)
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        delegate.createSocket(host, port, localHost, localPort)
    override fun createSocket(host: InetAddress, port: Int): Socket = delegate.createSocket(host, port)
    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        delegate.createSocket(address, port, localAddress, localPort)

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}

/** Thrown when the user cancels a download; never retried. */
internal class DownloadCancelledException : IOException("cancelled")

internal object Http {

    const val CONNECT_TIMEOUT_MS = 15_000
    const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 5

    /**
     * Opens [url] following up to 5 redirects. [throughEngine] routes TLS via the
     * local bypass engine (only meaningful while protection is on).
     */
    fun open(
        url: String,
        userAgent: String,
        headers: Map<String, String> = emptyMap(),
        throughEngine: Boolean = DpiVpnService.isRunning
    ): HttpURLConnection {
        var current = URL(url)
        var redirects = 0
        while (true) {
            val conn = current.openConnection() as HttpURLConnection
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", userAgent)
            for ((k, v) in headers) {
                conn.setRequestProperty(k, v)
            }
            if (throughEngine && conn is HttpsURLConnection) {
                conn.sslSocketFactory = EngineSocketFactory(HttpsURLConnection.getDefaultSSLSocketFactory())
            }
            val code = conn.responseCode
            if (code in 300..399 && code != HttpURLConnection.HTTP_NOT_MODIFIED) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrEmpty() || ++redirects > MAX_REDIRECTS) {
                    throw IOException("Too many redirects")
                }
                current = URL(current, location)
                if (current.protocol != "https") {
                    throw IOException("Refusing non-HTTPS redirect")
                }
                continue
            }
            return conn
        }
    }

    /** Tries through the engine first (when on), then directly. */
    fun <T> withFallback(block: (throughEngine: Boolean) -> T): T {
        if (DpiVpnService.isRunning) {
            try {
                return block(true)
            } catch (e: IOException) {
                if (e is DownloadCancelledException) throw e
            }
        }
        return block(false)
    }
}
