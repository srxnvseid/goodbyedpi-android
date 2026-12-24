package io.github.srxnvseid.goodbyedpi.update

import android.content.Context
import android.content.SharedPreferences

/** Update-check state. User switches live in [io.github.srxnvseid.goodbyedpi.Settings]. */
class UpdatePrefs(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    )

    var lastCheckMs: Long
        get() = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECK_MS, value).apply()

    var cachedReleasesJson: String?
        get() = prefs.getString(KEY_CACHED_JSON, null)
        set(value) = prefs.edit().putString(KEY_CACHED_JSON, value).apply()

    var cachedEtag: String?
        get() = prefs.getString(KEY_CACHED_ETAG, null)
        set(value) = prefs.edit().putString(KEY_CACHED_ETAG, value).apply()

    var latestAvailableTag: String?
        get() = prefs.getString(KEY_LATEST_TAG, null)
        set(value) = prefs.edit().putString(KEY_LATEST_TAG, value).apply()

    var lastNotifiedTag: String?
        get() = prefs.getString(KEY_LAST_NOTIFIED_TAG, null)
        set(value) = prefs.edit().putString(KEY_LAST_NOTIFIED_TAG, value).apply()

    var dismissedBannerTag: String?
        get() = prefs.getString(KEY_DISMISSED_TAG, null)
        set(value) = prefs.edit().putString(KEY_DISMISSED_TAG, value).apply()

    /** One-line summary of the latest release, used by the home banner. */
    var latestSummary: String?
        get() = prefs.getString(KEY_LATEST_SUMMARY, null)
        set(value) = prefs.edit().putString(KEY_LATEST_SUMMARY, value).apply()

    /** The version that ran last, to tell an update from a reinstall. */
    var seenVersion: String?
        get() = prefs.getString(KEY_SEEN_VERSION, null)
        set(value) = prefs.edit().putString(KEY_SEEN_VERSION, value).apply()

    /** "Updated to" still has to be shown inside the app: it could not be a notification. */
    var installedNotice: Boolean
        get() = prefs.getBoolean(KEY_INSTALLED_NOTICE, false)
        set(value) = prefs.edit().putBoolean(KEY_INSTALLED_NOTICE, value).apply()

    var lastDownloadTryMs: Long
        get() = prefs.getLong(KEY_LAST_DOWNLOAD_TRY_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_DOWNLOAD_TRY_MS, value).apply()

    /** The version whose APK is downloaded and checked; only decides the wording. */
    var readyTag: String?
        get() = prefs.getString(KEY_READY_TAG, null)
        set(value) = prefs.edit().putString(KEY_READY_TAG, value).apply()

    var lastProbeMs: Long
        get() = prefs.getLong(KEY_LAST_PROBE_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_PROBE_MS, value).apply()

    /** Last in-app update notice: which version, and when it was shown. */
    val inAppNoticeTag: String?
        get() = prefs.getString(KEY_IN_APP_TAG, null)
    val inAppNoticeMs: Long
        get() = prefs.getLong(KEY_IN_APP_MS, 0L)

    fun saveInAppNotice(tag: String, nowMs: Long) {
        prefs.edit().putString(KEY_IN_APP_TAG, tag).putLong(KEY_IN_APP_MS, nowMs).apply()
    }

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(l)

    val feedEtag: String?
        get() = prefs.getString(KEY_FEED_ETAG, null)

    /** Tags from the last successful feed read (newline-separated in storage). */
    val feedTags: List<String>?
        get() = prefs.getString(KEY_FEED_TAGS, null)?.split('\n')?.filter { it.isNotEmpty() }

    fun saveFeed(tags: List<String>, etag: String?) {
        prefs.edit()
            .putString(KEY_FEED_TAGS, tags.joinToString("\n"))
            .putString(KEY_FEED_ETAG, etag)
            .apply()
    }

    fun saveCache(json: String, etag: String?) {
        prefs.edit()
            .putString(KEY_CACHED_JSON, json)
            .putString(KEY_CACHED_ETAG, etag)
            .apply()
    }

    companion object {
        const val FILE = "updates"
        const val KEY_LAST_CHECK_MS = "last_update_check_ms"
        const val KEY_CACHED_JSON = "cached_releases_json"
        const val KEY_CACHED_ETAG = "cached_etag"
        const val KEY_LATEST_TAG = "latest_available_tag"
        const val KEY_LAST_NOTIFIED_TAG = "last_notified_tag"
        const val KEY_DISMISSED_TAG = "dismissed_banner_tag"
        const val KEY_LATEST_SUMMARY = "latest_summary"
        const val KEY_SEEN_VERSION = "seen_version"
        const val KEY_INSTALLED_NOTICE = "installed_notice"
        const val KEY_LAST_DOWNLOAD_TRY_MS = "last_download_try_ms"
        const val KEY_READY_TAG = "ready_tag"
        const val KEY_LAST_PROBE_MS = "last_probe_ms"
        const val KEY_IN_APP_TAG = "in_app_notice_tag"
        const val KEY_IN_APP_MS = "in_app_notice_ms"
        const val KEY_FEED_ETAG = "feed_etag"
        const val KEY_FEED_TAGS = "feed_tags"
    }
}
