package io.github.srxnvseid.goodbyedpi

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Engine-side decoy state, mirrors engine/guard.h. */
enum class FakeState {
    ACTIVE,
    OFF_KERNEL,
    OFF_AUTO,
    OFF_USER;

    /** True when the app switched the decoy off by itself to keep sites working. */
    val isCompatibilityMode: Boolean
        get() = this == OFF_KERNEL || this == OFF_AUTO

    companion object {
        fun fromCode(code: Int): FakeState = when (code) {
            1 -> OFF_KERNEL
            2 -> OFF_AUTO
            3 -> OFF_USER
            else -> ACTIVE
        }
    }
}

/** A minimal DNS query (A record, recursion desired) for [host] with [id]. */
fun buildDnsQuery(host: String, id: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    out.write((id shr 8) and 0xFF)
    out.write(id and 0xFF)
    out.write(0x01) // RD
    out.write(0x00)
    out.write(0x00); out.write(0x01) // QDCOUNT
    repeat(6) { out.write(0x00) } // AN, NS, AR
    for (label in host.trimEnd('.').split('.')) {
        val bytes = label.toByteArray(Charsets.US_ASCII)
        out.write(bytes.size)
        out.write(bytes)
    }
    out.write(0x00)
    out.write(0x00); out.write(0x01) // QTYPE A
    out.write(0x00); out.write(0x01) // QCLASS IN
    return out.toByteArray()
}

/** True when [reply] is a DNS response to the query with [id]. */
fun isDnsReplyFor(reply: ByteArray, length: Int, id: Int): Boolean {
    if (length < 12) return false
    val rid = ((reply[0].toInt() and 0xFF) shl 8) or (reply[1].toInt() and 0xFF)
    val isResponse = (reply[2].toInt() and 0x80) != 0
    return rid == (id and 0xFFFF) && isResponse
}

/** Keep only resolvers the engine can use as a fallback (no loopback, no our own). */
fun usableSystemDns(addresses: List<InetAddress>): List<String> {
    val own = listOf(LaptopConfig.VDNS4, LaptopConfig.VDNS6).mapNotNull {
        try {
            InetAddress.getByName(it)
        } catch (_: Exception) {
            null
        }
    }
    return addresses.asSequence()
        .filter { !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isLinkLocalAddress }
        .filter { addr -> own.none { it == addr } }
        .mapNotNull { it.hostAddress?.substringBefore('%') }
        .distinct()
        .toList()
}

object NetworkHealth {
    private const val TAG = "NetworkHealth"

    /** DNS resolvers of the real (non-VPN) networks, comma separated. */
    fun systemDnsList(context: Context): String {
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return ""
            val all = mutableListOf<InetAddress>()
            val active = cm.activeNetwork
            @Suppress("DEPRECATION")
            val networks = listOfNotNull(active) + cm.allNetworks.filter { it != active }
            for (n in networks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                cm.getLinkProperties(n)?.dnsServers?.let { all.addAll(it) }
            }
            usableSystemDns(all).take(4).joinToString(",")
        } catch (e: Exception) {
            Log.w(TAG, "cannot read system DNS", e)
            ""
        }
    }

    /**
     * Ask the chosen upstream DNS directly (this app is outside the tunnel).
     * False means it did not answer: the network probably drops that port.
     */
    fun dnsReachable(server: String, port: Int, timeoutMs: Int = 1500, tries: Int = 2): Boolean {
        repeat(tries) { attempt ->
            try {
                DatagramSocket().use { sock ->
                    sock.soTimeout = timeoutMs
                    val id = (0x4000 + attempt * 7919 + (System.nanoTime() and 0x3FFF).toInt()) and 0xFFFF
                    val q = buildDnsQuery("www.google.com", id)
                    val addr = InetSocketAddress(InetAddress.getByName(server), port)
                    sock.send(DatagramPacket(q, q.size, addr))
                    val buf = ByteArray(1500)
                    val deadline = System.currentTimeMillis() + timeoutMs
                    while (System.currentTimeMillis() < deadline) {
                        val p = DatagramPacket(buf, buf.size)
                        sock.receive(p)
                        if (isDnsReplyFor(buf, p.length, id)) return true
                    }
                }
            } catch (_: Exception) {
            }
        }
        return false
    }

    /**
     * One TLS handshake through the engine (SOCKS5 on 127.0.0.1:[socksPort]).
     * It exercises the same split/decoy path a browser uses, so a broken decoy
     * is noticed by the engine's guard before the user opens a page.
     */
    fun tlsThroughEngine(socksPort: Int, host: String, timeoutMs: Int = 6000): Boolean {
        return try {
            val target = InetAddress.getAllByName(host).firstOrNull { it.address.size == 4 }
                ?: InetAddress.getByName(host)
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
            Socket(proxy).use { raw ->
                raw.soTimeout = timeoutMs
                raw.connect(InetSocketAddress(target, 443), timeoutMs)
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(raw, host, 443, true) as SSLSocket).use { tls ->
                    tls.soTimeout = timeoutMs
                    tls.startHandshake()
                    true
                }
            }
        } catch (e: Exception) {
            Log.i(TAG, "self-test $host failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }
}
