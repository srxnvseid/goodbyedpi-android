package io.github.srxnvseid.goodbyedpi

import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** One address of a DNS-over-HTTPS service. */
data class DohEndpoint(val ip: String, val host: String)

/** End of the first question in a DNS message, or -1 when it is malformed. */
internal fun dnsQuestionEnd(m: ByteArray): Int {
    var p = 12
    while (p < m.size) {
        val n = m[p].toInt() and 0xFF
        if (n == 0) return if (p + 5 <= m.size) p + 5 else -1
        if (n > 63) return -1
        p += n + 1
    }
    return -1
}

/** Largest UDP reply the client accepts (EDNS size, otherwise 512). */
internal fun dnsUdpLimit(query: ByteArray): Int {
    val p = dnsQuestionEnd(query)
    if (p < 0 || p + 5 > query.size || query[p].toInt() != 0) return 512
    val type = ((query[p + 1].toInt() and 0xFF) shl 8) or (query[p + 2].toInt() and 0xFF)
    if (type != 41) return 512
    val size = ((query[p + 3].toInt() and 0xFF) shl 8) or (query[p + 4].toInt() and 0xFF)
    return size.coerceAtLeast(512)
}

/** [reply] as is, or an empty "truncated, ask over TCP" reply when it is too big. */
internal fun fitDnsReply(reply: ByteArray, limit: Int): ByteArray {
    if (reply.size <= limit) return reply
    val end = dnsQuestionEnd(reply)
    if (end < 0) return reply
    val out = reply.copyOf(end)
    out[2] = (out[2].toInt() or 0x02).toByte()
    for (i in 6..11) out[i] = 0
    return out
}

/** IPv4 addresses in the answer section of a DNS reply. */
internal fun dnsAddresses(m: ByteArray): List<InetAddress> {
    val out = ArrayList<InetAddress>()
    fun u16(p: Int) = ((m[p].toInt() and 0xFF) shl 8) or (m[p + 1].toInt() and 0xFF)
    try {
        var p = dnsQuestionEnd(m)
        if (p < 0) return out
        repeat(u16(6)) {
            while (true) {
                val n = m[p].toInt() and 0xFF
                if (n == 0) { p += 1; break }
                if (n >= 0xC0) { p += 2; break }
                p += n + 1
            }
            val len = u16(p + 8)
            if (u16(p) == 1 && len == 4) {
                out.add(InetAddress.getByAddress(m.copyOfRange(p + 10, p + 14)))
            }
            p += 10 + len
        }
    } catch (_: IndexOutOfBoundsException) {
    }
    return out
}

/** Body of a 200 reply with a length or in chunks. */
internal fun readHttpBody(inp: InputStream): ByteArray {
    fun line(): String {
        val b = StringBuilder()
        while (true) {
            val c = inp.read()
            if (c < 0) throw IOException("closed")
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            if (b.length > 8192) throw IOException("header too long")
            b.append(c.toChar())
        }
    }

    fun take(n: Int): ByteArray {
        if (n !in 0..65535) throw IOException("bad length")
        return ByteArray(n).also { DataInputStream(inp).readFully(it) }
    }

    val status = line().split(' ').getOrNull(1)
    var length = -1
    var chunked = false
    while (true) {
        val h = line()
        if (h.isEmpty()) break
        val value = h.substringAfter(':').trim()
        when (h.substringBefore(':').lowercase()) {
            "content-length" -> length = value.toIntOrNull() ?: -1
            "transfer-encoding" -> chunked = value.contains("chunked", ignoreCase = true)
        }
    }
    val body = if (chunked) {
        val all = ByteArrayOutputStream()
        while (true) {
            val n = line().substringBefore(';').trim().toIntOrNull(16) ?: throw IOException("bad chunk")
            all.write(take(n))
            line()
            if (n == 0) break
            if (all.size() > 65535) throw IOException("too long")
        }
        all.toByteArray()
    } else {
        take(length)
    }
    if (status != "200") throw IOException("HTTP $status")
    return body
}

/**
 * DNS over HTTPS with kept-alive connections. The usual addresses (1.1.1.1,
 * 8.8.8.8) are blocked on some networks while Cloudflare's other ones work, so
 * all are tried at once and the first to finish a TLS handshake is used. They
 * go through the engine, which hides the service's name like any other site's.
 */
open class DohClient(private val socksPort: Int) {

    private class Conn(val socket: Socket, val host: String) {
        val input = BufferedInputStream(socket.inputStream)
        var idleSince = 0L
    }

    private val idle = LinkedBlockingDeque<Conn>()
    private val connectLock = Any()
    @Volatile private var preferred: Pair<DohEndpoint, Boolean>? = null
    @Volatile private var downUntil = 0L
    @Volatile private var closed = false

    /** Called with false when no address can be reached. */
    @Volatile var onUnreachable: () -> Unit = {}

    val answered = AtomicInteger()
    val failed = AtomicInteger()

    /** Host in use, or null while none has been reached. */
    val server: String?
        get() = preferred?.first?.let { "${it.host} (${it.ip})" }

    fun query(q: ByteArray): ByteArray? {
        if (q.size < 12) return null
        // RFC 8484: id 0 on the wire, the caller's id is put back afterwards.
        val wire = q.copyOf().also { it[0] = 0; it[1] = 0 }
        // A failed lookup would go to plain DNS, where blocked names get a wrong
        // address, so it gets a second new connection first.
        var newTries = 0
        try {
            while (newTries < 2) {
                val reused = if (newTries == 0) takeIdle() else null
                val conn = reused ?: connect() ?: break
                try {
                    // A kept connection may be dead without a word; do not wait long for it.
                    conn.socket.soTimeout = when {
                        reused != null -> REUSED_MS
                        newTries == 0 -> FIRST_MS
                        else -> CONNECT_MS
                    }
                    val reply = exchange(conn, wire)
                    if (reply.size < 12) throw IOException("short reply")
                    conn.idleSince = System.nanoTime()
                    if (closed) conn.socket.close() else idle.addFirst(conn)
                    reply[0] = q[0]
                    reply[1] = q[1]
                    answered.incrementAndGet()
                    return reply
                } catch (e: IOException) {
                    close(conn.socket)
                    if (reused == null) {
                        preferred = null
                        newTries++
                    } // else: a kept connection went stale, try the next one
                }
            }
        } catch (e: Exception) {
            Log.i(TAG, "query failed: ${e.javaClass.simpleName}")
        }
        failed.incrementAndGet()
        return null
    }

    /** Make sure a server is reachable now. */
    fun warmUp(): Boolean = query(buildDnsQuery("www.google.com", 1)) != null

    fun lookup(host: String): List<InetAddress> =
        query(buildDnsQuery(host, 1))?.let(::dnsAddresses).orEmpty()

    /** The network changed: old connections and the last verdict mean nothing. */
    fun reset() {
        preferred = null
        downUntil = 0L
        while (true) close((idle.poll() ?: break).socket)
    }

    /** The bypass mode changed: if only a direct connection worked, try the engine again. */
    fun retryEngine() {
        if (preferred?.second == false) reset()
    }

    fun shutdown() {
        closed = true
        reset()
    }

    private fun takeIdle(): Conn? {
        while (true) {
            val c = idle.pollFirst() ?: return null
            if (System.nanoTime() - c.idleSince < TimeUnit.SECONDS.toNanos(IDLE_S)) return c
            close(c.socket)
        }
    }

    private fun exchange(c: Conn, wire: ByteArray): ByteArray {
        c.socket.outputStream.write(
            ("GET /dns-query?dns=${base64Url(wire)} HTTP/1.1\r\nHost: ${c.host}\r\n" +
                "Accept: application/dns-message\r\n\r\n").toByteArray(Charsets.US_ASCII)
        )
        return readHttpBody(c.input)
    }

    private fun open(e: DohEndpoint, viaEngine: Boolean) = Conn(openTls(e, viaEngine), e.host)

    protected open fun openTls(e: DohEndpoint, viaEngine: Boolean): Socket {
        val ip = InetAddress.getByName(e.ip)
        val raw = if (viaEngine) {
            EngineSocket.connect(socksPort, ip, 443, CONNECT_MS)
        } else {
            Socket().apply {
                try {
                    soTimeout = CONNECT_MS
                    connect(InetSocketAddress(ip, 443), CONNECT_MS)
                } catch (x: Exception) {
                    close()
                    throw x
                }
            }
        }
        return EngineSocket.tls(raw, e.host)
    }

    private fun connect(): Conn? {
        preferred?.let { (e, via) ->
            try {
                return open(e, via)
            } catch (_: Exception) {
                preferred = null
            }
        }
        synchronized(connectLock) {
            // Someone else may have finished the search while we waited.
            preferred?.let { (e, via) ->
                try {
                    return open(e, via)
                } catch (_: Exception) {
                    preferred = null
                }
            }
            if (closed || System.nanoTime() < downUntil) return null
            for (via in listOf(true, false)) {
                race(via)?.let { (e, c) ->
                    preferred = e to via
                    DiagLog.add("encrypted DNS: ${e.host} ${e.ip}" + if (via) "" else " (direct)")
                    return c
                }
            }
            downUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(RETRY_S)
        }
        DiagLog.add("encrypted DNS: no server reachable, using plain DNS")
        onUnreachable()
        return null
    }

    private fun race(viaEngine: Boolean): Pair<DohEndpoint, Conn>? {
        val pool = Executors.newFixedThreadPool(ENDPOINTS.size)
        val done = ExecutorCompletionService<Pair<DohEndpoint, Conn>?>(pool)
        val won = AtomicInteger()
        for (e in ENDPOINTS) {
            done.submit {
                try {
                    val c = open(e, viaEngine)
                    if (won.getAndIncrement() == 0) e to c else { close(c.socket); null }
                } catch (_: Exception) {
                    null
                }
            }
        }
        pool.shutdown()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CONNECT_MS.toLong())
        repeat(ENDPOINTS.size) {
            val left = deadline - System.nanoTime()
            val f = done.poll(left.coerceAtLeast(0), TimeUnit.NANOSECONDS)
            if (f == null) {
                // Too late for anyone still running, unless one has just won.
                if (won.getAndIncrement() == 0) return null
                while (true) done.take().get()?.let { return it }
            }
            f.get()?.let { return it }
        }
        return null
    }

    private fun close(s: Socket) {
        try {
            s.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "DohClient"
        private const val CONNECT_MS = 3000
        private const val FIRST_MS = 1000
        private const val REUSED_MS = 700
        private const val IDLE_S = 60L
        private const val RETRY_S = 30L

        val ENDPOINTS = listOf(
            DohEndpoint("104.16.248.249", "cloudflare-dns.com"),
            DohEndpoint("104.16.249.249", "cloudflare-dns.com"),
            DohEndpoint("162.159.61.4", "chrome.cloudflare-dns.com"),
            DohEndpoint("172.64.41.4", "chrome.cloudflare-dns.com"),
            DohEndpoint("1.1.1.1", "one.one.one.one"),
            DohEndpoint("8.8.8.8", "dns.google"),
            DohEndpoint("8.8.4.4", "dns.google")
        )

        internal fun base64Url(b: ByteArray): String {
            val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
            val out = StringBuilder()
            var i = 0
            while (i < b.size) {
                val n = minOf(3, b.size - i)
                var v = 0
                for (k in 0..2) v = (v shl 8) or (if (k < n) b[i + k].toInt() and 0xFF else 0)
                for (k in 0..n) out.append(abc[(v shr (18 - 6 * k)) and 63])
                i += 3
            }
            return out.toString()
        }
    }
}

/** Plain DNS on 127.0.0.1 (UDP and TCP) for the engine, answered by [client]. */
class DnsProxy(private val client: DohClient) {
    private val udp = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
    private val tcp: ServerSocket? = try {
        ServerSocket(udp.localPort, 16, InetAddress.getByName("127.0.0.1"))
    } catch (_: IOException) {
        null // that TCP port is taken; UDP still works
    }

    // Over the limit a lookup is dropped and the engine asks a fallback server.
    private val pool = ThreadPoolExecutor(
        0, 32, 10, TimeUnit.SECONDS, SynchronousQueue(), ThreadPoolExecutor.DiscardPolicy()
    )

    val port: Int
        get() = udp.localPort

    fun start() {
        Thread(::serveUdp, "gdpi-dns-udp").apply { isDaemon = true }.start()
        if (tcp != null) Thread({ serveTcp(tcp) }, "gdpi-dns-tcp").apply { isDaemon = true }.start()
    }

    fun stop() {
        udp.close()
        try {
            tcp?.close()
        } catch (_: IOException) {
        }
        pool.shutdownNow()
    }

    private fun serveUdp() {
        val buf = ByteArray(4096)
        while (!udp.isClosed) {
            try {
                val p = DatagramPacket(buf, buf.size)
                udp.receive(p)
                val q = buf.copyOf(p.length)
                val from = p.socketAddress
                pool.execute {
                    val r = client.query(q)?.let { fitDnsReply(it, dnsUdpLimit(q)) }
                    if (r != null) {
                        try {
                            udp.send(DatagramPacket(r, r.size, from))
                        } catch (_: IOException) {
                        }
                    }
                }
            } catch (_: IOException) {
            }
        }
    }

    private fun serveTcp(server: ServerSocket) {
        while (!server.isClosed) {
            try {
                val s = server.accept()
                s.soTimeout = 10_000 // also ends a connection the full pool dropped
                pool.execute {
                    try {
                        s.use {
                            val inp = DataInputStream(s.getInputStream())
                            while (true) {
                                val q = ByteArray(inp.readUnsignedShort()).also { inp.readFully(it) }
                                val r = client.query(q) ?: break
                                s.getOutputStream().write(
                                    byteArrayOf((r.size shr 8).toByte(), r.size.toByte()) + r
                                )
                            }
                        }
                    } catch (_: IOException) {
                    }
                }
            } catch (_: IOException) {
            }
        }
    }
}
