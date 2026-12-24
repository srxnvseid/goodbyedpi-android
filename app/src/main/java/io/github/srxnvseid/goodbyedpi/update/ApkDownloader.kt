package io.github.srxnvseid.goodbyedpi.update

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

/** Splits [total] bytes into at most [parts] back-to-back inclusive ranges. */
internal fun splitRanges(total: Long, parts: Int): List<LongRange> {
    val size = (total + parts - 1) / parts
    return (0L until total step size).map { it..(minOf(it + size, total) - 1) }
}

/**
 * Downloads a release APK into `cacheDir/updates/` and verifies it against the
 * release's SHA256SUMS.txt when one is published. GitHub can be slow per
 * connection, so the file is fetched in [PARTS] parts at once. A verified APK
 * keeps its hash next to it and is used again instead of a second download.
 */
class ApkDownloader(context: Context, private val userAgent: String) {

    private val updatesDir = File(context.applicationContext.cacheDir, UPDATES_DIR)

    enum class Failure { NETWORK, CHECKSUM_MISMATCH, STORAGE }

    sealed class Result {
        /** [verified] is true when a published SHA-256 matched; false when none was published. */
        data class Success(val file: File, val verified: Boolean, val sha256: String) : Result()
        object Cancelled : Result()
        data class Failed(val reason: Failure, val message: String) : Result()
    }

    /** The server ignored the byte range, or its file is not the size we expected. */
    private class RangesUnsupportedException(message: String) : IOException(message)

    fun download(
        apk: ReleaseAsset,
        checksums: ReleaseAsset?,
        cancel: AtomicBoolean,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result {
        // The background download and a tap on "Update" share one folder. Whoever
        // comes second waits, and then finds the finished file.
        while (!lock.tryLock(200L, TimeUnit.MILLISECONDS)) {
            if (cancel.get()) return Result.Cancelled
        }
        try {
            return verifiedCopy(apk) ?: fetch(apk, checksums, cancel, onProgress)
        } finally {
            lock.unlock()
        }
    }

    private fun targetFor(apk: ReleaseAsset): File {
        val safeName = apk.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(updatesDir, if (safeName.endsWith(".apk")) safeName else "$safeName.apk")
    }

    private fun hashFileFor(target: File) = File(updatesDir, target.name + HASH_SUFFIX)

    /** The APK from an earlier download, if it is complete and still matches its hash. */
    private fun verifiedCopy(apk: ReleaseAsset): Result.Success? {
        val target = targetFor(apk)
        if (!target.exists() || (apk.size > 0 && target.length() != apk.size)) return null
        return try {
            val sha = hashFileFor(target).readText()
            if (sha256(target) == sha) Result.Success(target, verified = true, sha256 = sha) else null
        } catch (_: IOException) {
            null
        }
    }

    private fun fetch(
        apk: ReleaseAsset,
        checksums: ReleaseAsset?,
        cancel: AtomicBoolean,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result {
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return Result.Failed(Failure.STORAGE, "Cannot create ${updatesDir.path}")
        }
        cleanStale()
        val target = targetFor(apk)
        val partial = File(updatesDir, "${target.name}.part")

        val expected: String? = try {
            checksums?.let { fetchExpectedSha(it, apk.name) }
        } catch (_: IOException) {
            null
        }

        val actual = try {
            try {
                fetchInParts(apk, partial, cancel, onProgress)
            } catch (_: RangesUnsupportedException) {
                Http.withFallback { throughEngine ->
                    streamTo(apk, partial, cancel, onProgress, throughEngine)
                }
            }
            sha256(partial)
        } catch (_: DownloadCancelledException) {
            partial.delete()
            return Result.Cancelled
        } catch (e: IOException) {
            partial.delete()
            return Result.Failed(Failure.NETWORK, e.message ?: "Download failed")
        }

        if (expected != null && !expected.equals(actual, ignoreCase = true)) {
            partial.delete()
            return Result.Failed(Failure.CHECKSUM_MISMATCH, "SHA-256 mismatch")
        }
        target.delete()
        if (!partial.renameTo(target)) {
            partial.delete()
            return Result.Failed(Failure.STORAGE, "Cannot save APK")
        }
        if (expected != null) {
            try {
                hashFileFor(target).writeText(actual)
            } catch (_: IOException) {
                // Only means the next tap downloads it again.
            }
        }
        return Result.Success(target, verified = expected != null, sha256 = actual)
    }

    private fun fetchInParts(
        apk: ReleaseAsset,
        out: File,
        cancel: AtomicBoolean,
        onProgress: (Long, Long) -> Unit
    ) {
        // Releases built from the Atom feed carry no size.
        val total = if (apk.size > 0) apk.size else fetchSize(apk)
        val stop = AtomicBoolean(false)
        val lock = Any()
        var read = 0L
        var lastReport = 0L
        val onBytes = { n: Int ->
            synchronized(lock) {
                read += n
                val now = System.currentTimeMillis()
                // No report after stop: it would overwrite the final state in the UI.
                if (!stop.get() && (now - lastReport >= 100L || read == total)) {
                    lastReport = now
                    onProgress(read, total)
                }
            }
        }

        val pool = Executors.newFixedThreadPool(PARTS)
        try {
            // One shared channel: once it closes, a late part cannot write to a newer file.
            RandomAccessFile(out, "rw").use { file ->
                val jobs = ExecutorCompletionService<Unit>(pool)
                val ranges = splitRanges(total, PARTS)
                for (range in ranges) {
                    jobs.submit(Callable {
                        fetchPart(apk, range, total, file.channel, { cancel.get() || stop.get() }, onBytes)
                    })
                }
                repeat(ranges.size) { jobs.take().get() }
                file.fd.sync()
            }
        } catch (e: ExecutionException) {
            throw e.cause as? IOException ?: IOException(e.cause)
        } finally {
            synchronized(lock) { stop.set(true) }
            pool.shutdown()
        }
        if (cancel.get()) throw DownloadCancelledException()
    }

    /** Fetches one range; after a dropped connection it continues from the last byte. */
    private fun fetchPart(
        apk: ReleaseAsset,
        range: LongRange,
        total: Long,
        out: FileChannel,
        stopped: () -> Boolean,
        onBytes: (Int) -> Unit
    ) {
        var pos = range.first
        var attempt = 1
        while (pos <= range.last) {
            try {
                Http.withFallback { throughEngine ->
                    val conn = openRange(apk, pos, range.last, throughEngine)
                    try {
                        if (sizeFromContentRange(conn) != total) {
                            throw RangesUnsupportedException("Unexpected file size")
                        }
                        conn.inputStream.use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (pos <= range.last) {
                                if (stopped()) throw DownloadCancelledException()
                                val n = input.read(buf, 0, minOf(buf.size.toLong(), range.last - pos + 1).toInt())
                                if (n < 0) throw IOException("Connection closed early")
                                val chunk = ByteBuffer.wrap(buf, 0, n)
                                while (chunk.hasRemaining()) {
                                    pos += out.write(chunk, pos)
                                }
                                onBytes(n)
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            } catch (e: IOException) {
                if (e is RangesUnsupportedException || stopped()) throw e
                if (attempt == PART_ATTEMPTS) throw e
                Thread.sleep(1000L * attempt++)
            }
        }
    }

    private fun fetchSize(apk: ReleaseAsset): Long = Http.withFallback { throughEngine ->
        val conn = openRange(apk, 0, 0, throughEngine)
        try {
            sizeFromContentRange(conn) ?: throw RangesUnsupportedException("Unknown file size")
        } finally {
            conn.disconnect()
        }
    }

    private fun openRange(apk: ReleaseAsset, first: Long, last: Long, throughEngine: Boolean): HttpURLConnection {
        val conn = Http.open(
            apk.downloadUrl,
            userAgent,
            mapOf(
                "Accept" to "application/octet-stream",
                "Accept-Encoding" to "identity",
                "Range" to "bytes=$first-$last"
            ),
            throughEngine
        )
        val code = conn.responseCode
        if (code == HttpURLConnection.HTTP_PARTIAL) return conn
        conn.disconnect()
        if (code == HttpURLConnection.HTTP_OK || code == HTTP_RANGE_NOT_SATISFIABLE) {
            throw RangesUnsupportedException("HTTP $code")
        }
        throw IOException("HTTP $code")
    }

    /** `Content-Range: bytes 0-99/1234` -> 1234 */
    private fun sizeFromContentRange(conn: HttpURLConnection): Long? =
        conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()?.takeIf { it > 0 }

    private fun streamTo(
        apk: ReleaseAsset,
        out: File,
        cancel: AtomicBoolean,
        onProgress: (Long, Long) -> Unit,
        throughEngine: Boolean
    ) {
        val conn = Http.open(
            apk.downloadUrl,
            userAgent,
            mapOf("Accept" to "application/octet-stream"),
            throughEngine
        )
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${conn.responseCode}")
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: apk.size
            var read = 0L
            var lastReport = 0L
            conn.inputStream.use { input ->
                FileOutputStream(out).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancel.get()) throw DownloadCancelledException()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        read += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 100L) {
                            lastReport = now
                            onProgress(read, total)
                        }
                    }
                    output.fd.sync()
                }
            }
            if (cancel.get()) throw DownloadCancelledException()
            onProgress(read, total)
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fetchExpectedSha(checksums: ReleaseAsset, fileName: String): String? {
        val text = Http.withFallback { throughEngine ->
            val conn = Http.open(checksums.downloadUrl, userAgent, emptyMap(), throughEngine)
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("HTTP ${conn.responseCode}")
                }
                conn.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
            } finally {
                conn.disconnect()
            }
        }
        return ReleaseSelector.parseSha256Sums(text)[fileName]
    }

    /** Remove old downloads so the cache never holds more than the current APK. */
    private fun cleanStale() {
        updatesDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.endsWith(".apk") || f.name.endsWith(".part") || f.name.endsWith(HASH_SUFFIX))) {
                f.delete()
            }
        }
    }

    companion object {
        const val UPDATES_DIR = "updates"
        private const val HASH_SUFFIX = ".sha256"
        private val lock = ReentrantLock()
        private const val PARTS = 8
        private const val PART_ATTEMPTS = 3
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
    }
}
