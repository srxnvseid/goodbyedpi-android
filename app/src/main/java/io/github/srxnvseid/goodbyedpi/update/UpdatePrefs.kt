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
    }
}
