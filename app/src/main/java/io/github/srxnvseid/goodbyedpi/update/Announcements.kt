package io.github.srxnvseid.goodbyedpi.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.srxnvseid.goodbyedpi.MainActivity
import io.github.srxnvseid.goodbyedpi.R
import io.github.srxnvseid.goodbyedpi.Settings
import io.github.srxnvseid.goodbyedpi.activeLanguageCode
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection

/** One message written by the developer, already in the phone's language. */
data class Announcement(
    val id: Long,
    val title: String,
    val text: String,
    val url: String?,
    val expiresAtMs: Long
) {
    companion object {
        private const val MAX_TITLE = 100
        private const val MAX_TEXT = 1000

        /**
         * Reads announcement.json. Null when there is nothing to show (withdrawn
         * or malformed). A missing language falls back to Azerbaijani.
         */
        fun parse(json: String, language: String): Announcement? = try {
            val o = JSONObject(json)
            fun pick(key: String, max: Int): String {
                val all = o.optJSONObject(key) ?: return ""
                return listOf(language, "az").map { all.optString(it, "").trim() }
                    .firstOrNull { it.isNotEmpty() }.orEmpty().take(max)
            }
            val id = o.optLong("id", 0L)
            val title = pick("title", MAX_TITLE)
            if (id <= 0L || title.isEmpty()) {
                null
            } else {
                Announcement(
                    id, title, pick("text", MAX_TEXT),
                    o.optString("url", "").trim().takeIf { it.startsWith("https://") },
                    o.optLong("expires_at", 0L) * 1000L
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Once per message, and not after its last day. Ids only grow. */
    fun shouldShow(lastShownId: Long, nowMs: Long): Boolean = id > lastShownId && nowMs < expiresAtMs
}

/**
 * Messages from the developer. They are written in the "Publish notification"
 * form on GitHub (.github/workflows/notify.yml), which saves one small file in
 * the `announcements` branch. Every phone reads that same file, so nothing about
 * the phone or its user is sent.
 */
object Announcements {

    private const val TAG = "Announcements"
    const val URL = "https://raw.githubusercontent.com/" +
        "${GitHubReleasesClient.OWNER}/${GitHubReleasesClient.REPO}/announcements/announcement.json"
    private const val CHANNEL_ID = "gdpi_news"
    private const val NOTIF_ID = 2002
    private const val MAX_BYTES = 32 * 1024
    private const val PREFS = "announcements"
    private const val KEY_SHOWN = "shown_id"
    private const val KEY_JSON = "json"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Blocking; call from a background thread. */
    @Synchronized
    fun check(context: Context) {
        val app = context.applicationContext
        if (!Settings(app).announcements) return
        val json = try {
            fetch(app)
        } catch (e: Exception) {
            Log.i(TAG, "not read: ${e.javaClass.simpleName}")
            return
        }
        prefs(app).edit().putString(KEY_JSON, json).apply()
        val a = Announcement.parse(json, activeLanguageCode(app))
        if (a == null) {
            NotificationManagerCompat.from(app).cancel(NOTIF_ID)
        } else if (a.shouldShow(prefs(app).getLong(KEY_SHOWN, 0L), System.currentTimeMillis()) && notify(app, a)) {
            markShown(app, a)
        }
    }

    /**
     * The message to show inside the app, for phones where the notification
     * cannot be shown. Null when it was already seen.
     */
    fun pendingInApp(context: Context): Announcement? {
        if (!Settings(context).announcements || canNotify(context)) return null
        val a = Announcement.parse(prefs(context).getString(KEY_JSON, null) ?: return null,
            activeLanguageCode(context)) ?: return null
        return a.takeIf { it.shouldShow(prefs(context).getLong(KEY_SHOWN, 0L), System.currentTimeMillis()) }
    }

    fun markShown(context: Context, a: Announcement) =
        prefs(context).edit().putLong(KEY_SHOWN, a.id).apply()

    /** An empty string when nothing was ever published. */
    private fun fetch(app: Context): String = Http.withFallback { throughEngine ->
        val conn = Http.open(URL, UpdateChecker.userAgent(app), throughEngine = throughEngine)
        try {
            when (conn.responseCode) {
                HttpURLConnection.HTTP_NOT_FOUND -> ""
                HttpURLConnection.HTTP_OK -> conn.inputStream.use { input ->
                    val buf = ByteArray(MAX_BYTES + 1)
                    var n = 0
                    while (n < buf.size) {
                        val r = input.read(buf, n, buf.size - n)
                        if (r < 0) break
                        n += r
                    }
                    if (n > MAX_BYTES) throw IOException("too large")
                    String(buf, 0, n, Charsets.UTF_8)
                }
                else -> throw IOException("HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun canNotify(context: Context): Boolean {
        val nmc = NotificationManagerCompat.from(context)
        if (!nmc.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val channel = NotificationChannel(
            CHANNEL_ID, context.getString(R.string.news_channel_name), NotificationManager.IMPORTANCE_DEFAULT
        )
        channel.description = context.getString(R.string.pref_news_summary)
        nmc.createNotificationChannel(channel)
        return nmc.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun notify(context: Context, a: Announcement): Boolean {
        if (!canNotify(context)) return false
        val intent = if (a.url != null) {
            Intent(Intent.ACTION_VIEW, Uri.parse(a.url))
        } else {
            Intent(context, MainActivity::class.java)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(
            context, 12, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(a.title)
            .setContentText(a.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, n)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
