package io.github.srxnvseid.goodbyedpi.update

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streams a release APK into `cacheDir/updates/` and verifies it against the
 * release's SHA256SUMS.txt when one is published.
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

    fun download(
        apk: ReleaseAsset,
        checksums: ReleaseAsset?,
        cancel: AtomicBoolean,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result {
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return Result.Failed(Failure.STORAGE, "Cannot create ${updatesDir.path}")
        }
        cleanStale()
        val safeName = apk.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(updatesDir, if (safeName.endsWith(".apk")) safeName else "$safeName.apk")
        val partial = File(updatesDir, "$safeName.part")

        val expected: String? = try {
            checksums?.let { fetchExpectedSha(it, apk.name) }
        } catch (_: IOException) {
            null
        }

        val digest = MessageDigest.getInstance("SHA-256")
        try {
            Http.withFallback { throughEngine ->
                digest.reset()
                streamTo(apk, partial, digest, cancel, onProgress, throughEngine)
            }
        } catch (_: DownloadCancelledException) {
            partial.delete()
            return Result.Cancelled
        } catch (e: IOException) {
            partial.delete()
            return Result.Failed(Failure.NETWORK, e.message ?: "Download failed")
        }

        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (expected != null && !expected.equals(actual, ignoreCase = true)) {
            partial.delete()
            return Result.Failed(Failure.CHECKSUM_MISMATCH, "SHA-256 mismatch")
        }
        target.delete()
        if (!partial.renameTo(target)) {
            partial.delete()
            return Result.Failed(Failure.STORAGE, "Cannot save APK")
        }
        return Result.Success(target, verified = expected != null, sha256 = actual)
    }

    private fun streamTo(
        apk: ReleaseAsset,
        out: File,
        digest: MessageDigest,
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
                        digest.update(buf, 0, n)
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
            if (f.isFile && (f.name.endsWith(".apk") || f.name.endsWith(".part"))) {
                f.delete()
            }
        }
    }

    companion object {
        const val UPDATES_DIR = "updates"
    }
}
