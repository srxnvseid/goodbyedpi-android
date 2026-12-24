package io.github.srxnvseid.goodbyedpi

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger

/** The server closes the first [bad] connections that ask something, without an answer. */
class DohClientTest {
    private val listener = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val asked = AtomicInteger()
    private val answer = ByteArray(20) { it.toByte() }
    private val open = CopyOnWriteArraySet<Socket>()
    @Volatile private var bad = 0
    @Volatile private var silent = false

    init {
        Thread {
            while (!listener.isClosed) {
                val s = try { listener.accept() } catch (_: Exception) { return@Thread }
                open.add(s)
                Thread { serve(s) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun serve(s: Socket) {
        try {
            val lines = s.getInputStream().bufferedReader()
            while (true) {
                lines.readLine() ?: return
                while (lines.readLine().isNotEmpty()) Unit
                if (asked.incrementAndGet() <= bad) {
                    if (!silent) s.close()
                    return
                }
                s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${answer.size}\r\n\r\n".toByteArray() + answer)
            }
        } catch (_: Exception) {
        }
    }

    private val client = object : DohClient(0) {
        override fun openTls(e: DohEndpoint, viaEngine: Boolean) =
            Socket(InetAddress.getByName("127.0.0.1"), listener.localPort)
    }

    private val query = buildDnsQuery("example.com", 0x0102)
    private val expected = byteArrayOf(1, 2) + answer.copyOfRange(2, answer.size)

    @After
    fun close() {
        client.shutdown()
        listener.close()
        open.forEach { it.close() }
    }

    @Test
    fun a_failed_lookup_is_asked_again_on_a_new_connection() {
        bad = 1
        assertArrayEquals(expected, client.query(query))
        assertEquals(2, asked.get())
        assertEquals(0, client.failed.get())
    }

    @Test
    fun a_silent_server_leaves_time_for_the_second_try() {
        bad = 1
        silent = true
        val start = System.nanoTime()
        assertArrayEquals(expected, client.query(query))
        // The engine turns to plain DNS after 2.5 seconds.
        assert((System.nanoTime() - start) / 1_000_000 < 2000)
    }

    @Test
    fun it_gives_up_after_the_second_try() {
        bad = 2
        assertNull(client.query(query))
        assertEquals(2, asked.get())
        assertEquals(1, client.failed.get())
    }
}
