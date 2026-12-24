package io.github.srxnvseid.goodbyedpi

import android.content.Context
import android.content.ContextWrapper
import io.github.srxnvseid.goodbyedpi.update.ApkDownloader
import io.github.srxnvseid.goodbyedpi.update.ReleaseAsset
import io.github.srxnvseid.goodbyedpi.update.splitRanges
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

class ApkDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val content = Random(1).nextBytes(1_000_003)
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val dropsLeft = AtomicInteger(0)
    private val requests = AtomicInteger(0)
    private var ranges = true
    private var sums = "${sha(content)}  app.apk"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) { try { s.use(::serve) } catch (_: Exception) { } }
            }
        }
    }

    @After
    fun stop() = server.close()

    private fun serve(s: Socket) {
        val head = s.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
        val out = s.getOutputStream()
        if ("SHA256SUMS" in head.first()) {
            out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: ${sums.length}\r\n\r\n$sums".toByteArray())
            return
        }
        requests.incrementAndGet()
        val range = head.firstOrNull { it.startsWith("Range: bytes=") }?.substringAfter('=')
        val body = if (ranges && range != null) {
            val (a, b) = range.split('-').map { it.toInt() }
            out.write("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $a-$b/${content.size}\r\n".toByteArray())
            content.copyOfRange(a, b + 1)
        } else {
            out.write("HTTP/1.1 200 OK\r\n".toByteArray())
            content
        }
        out.write("Connection: close\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
        val drop = body.size > 1 && dropsLeft.getAndDecrement() > 0
        out.write(body, 0, if (drop) body.size / 2 else body.size)
        out.flush()
    }

    private fun sha(b: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun download(
        size: Long = content.size.toLong(),
        cancel: AtomicBoolean = AtomicBoolean(false),
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): ApkDownloader.Result {
        val context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File = tmp.root
        }
        val base = "http://127.0.0.1:${server.localPort}"
        return ApkDownloader(context, "test").download(
            ReleaseAsset("app.apk", "$base/app.apk", size),
            ReleaseAsset("SHA256SUMS.txt", "$base/SHA256SUMS.txt", 0),
            cancel,
            onProgress
        )
    }

    private fun assertDownloaded(result: ApkDownloader.Result) {
        assertTrue("$result", result is ApkDownloader.Result.Success && result.verified)
        assertArrayEquals(content, (result as ApkDownloader.Result.Success).file.readBytes())
    }

    private fun leftovers() = File(tmp.root, ApkDownloader.UPDATES_DIR).list()!!.toList()

    @Test
    fun parts_cover_every_byte_once() {
        for (total in listOf(1L, 7L, 8L, 9L, 5_383_171L)) {
            var next = 0L
            for (range in splitRanges(total, 8)) {
                assertEquals(next, range.first)
                next = range.last + 1
            }
            assertEquals(total, next)
        }
        assertEquals(8, splitRanges(5_383_171L, 8).size)
    }

    @Test
    fun parts_are_joined_and_progress_reaches_the_end() {
        val seen = mutableListOf<Long>()
        assertDownloaded(download { read, _ -> seen.add(read) })
        assertEquals(8, requests.get())
        assertEquals(seen.sorted(), seen)
        assertEquals(content.size.toLong(), seen.last())
    }

    @Test
    fun dropped_parts_resume() {
        dropsLeft.set(3)
        assertDownloaded(download())
        assertEquals(8 + 3, requests.get())
    }

    @Test
    fun unknown_size_is_asked_from_the_server() = assertDownloaded(download(size = 0))

    @Test
    fun wrong_size_or_no_ranges_falls_back_to_one_download() {
        assertDownloaded(download(size = 999_999))
        File(tmp.root, ApkDownloader.UPDATES_DIR).deleteRecursively()
        ranges = false
        assertDownloaded(download())
    }

    @Test
    fun finished_file_is_used_again_unless_it_changed() {
        val file = (download() as ApkDownloader.Result.Success).file
        val before = requests.get()
        assertDownloaded(download())
        assertEquals(before, requests.get())
        file.writeBytes(ByteArray(content.size))
        assertDownloaded(download())
        assertTrue(requests.get() > before)
    }

    @Test
    fun damaged_file_is_refused_and_deleted() {
        sums = "${"0".repeat(64)}  app.apk"
        val result = download() as ApkDownloader.Result.Failed
        assertEquals(ApkDownloader.Failure.CHECKSUM_MISMATCH, result.reason)
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun cancel_stops_and_leaves_nothing() {
        val cancel = AtomicBoolean(false)
        assertEquals(ApkDownloader.Result.Cancelled, download(cancel = cancel) { _, _ -> cancel.set(true) })
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun lost_connection_is_a_network_failure() {
        dropsLeft.set(Int.MAX_VALUE)
        val result = download() as ApkDownloader.Result.Failed
        assertEquals(ApkDownloader.Failure.NETWORK, result.reason)
        assertEquals(emptyList<String>(), leftovers())
    }
}
