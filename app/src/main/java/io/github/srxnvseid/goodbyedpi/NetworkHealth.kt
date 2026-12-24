package io.github.srxnvseid.goodbyedpi

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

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
    fun dnsReachable(server: String, port: Int, timeoutMs: Int = 1500, tries: Int = 2): Boolean =
        (1..tries).any { askUdp(server, port, "www.google.com", timeoutMs) != null }

    private fun askUdp(server: String, port: Int, host: String, timeoutMs: Int): ByteArray? {
        try {
            DatagramSocket().use { sock ->
                sock.soTimeout = timeoutMs
                val id = (System.nanoTime() and 0xFFFF).toInt()
                val q = buildDnsQuery(host, id)
                sock.send(DatagramPacket(q, q.size, InetSocketAddress(InetAddress.getByName(server), port)))
                val buf = ByteArray(1500)
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    if (isDnsReplyFor(buf, p.length, id)) return buf.copyOf(p.length)
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    /** Addresses of [host] from [doh] or the chosen [plain] server, not from the network. */
    fun resolve(host: String, doh: DohClient?, plain: DnsServer): List<InetAddress> {
        doh?.lookup(host)?.takeIf { it.isNotEmpty() }?.let { return it }
        askUdp(plain.ipv4, plain.port, host, 1500)?.let(::dnsAddresses)
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        return try {
            InetAddress.getAllByName(host).filter { it.address.size == 4 }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Open [host] through the engine: TLS handshake with a valid certificate and
     * the first byte of a page. With [trial] only that profile's methods are
     * used; without it the engine's decoy guard learns from the result.
     */
    fun opens(
        socksPort: Int,
        host: String,
        addresses: List<InetAddress>,
        timeoutMs: Int = 4000,
        trial: BypassProfile? = null
    ): Boolean {
        val ip = addresses.firstOrNull() ?: return false
        return try {
            EngineSocket.tls(EngineSocket.connect(socksPort, ip, 443, timeoutMs, trial), host).use { tls ->
                tls.outputStream.write(
                    "HEAD / HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray()
                )
                tls.inputStream.read() >= 0
            }
        } catch (e: Exception) {
            Log.i(TAG, "test $host (${trial?.mode ?: "live"}): ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }
}
