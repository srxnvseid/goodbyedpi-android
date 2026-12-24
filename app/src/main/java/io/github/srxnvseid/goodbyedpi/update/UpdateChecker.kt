package io.github.srxnvseid.goodbyedpi.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import io.github.srxnvseid.goodbyedpi.Settings
import io.github.srxnvseid.goodbyedpi.appVersionName
import java.util.concurrent.atomic.AtomicBoolean

/** Runs one update check: fetch releases, remember the newest, optionally download it and notify. */
object UpdateChecker {

    data class Outcome(
        val result: GitHubReleasesClient.Result,
        val releases: List<ReleaseInfo>,
        val latest: ReleaseInfo?
    )

    fun userAgent(context: Context): String = "GoodbyeDPI-Android/${appVersionName(context)}"

    fun supportedAbis(): List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()

    /** Blocking; call from a background thread. */
    fun check(context: Context, notify: Boolean): Outcome {
        val app = context.applicationContext
        val prefs = UpdatePrefs(app)
        val settings = Settings(app)
        val client = GitHubReleasesClient(prefs, userAgent(app))
        val result = client.fetch()
        val releases = when (result) {
            is GitHubReleasesClient.Result.Success -> result.releases
            is GitHubReleasesClient.Result.Error -> result.cached
        }
        val current = appVersionName(app)
        val latest = ReleaseSelector.latestUpdate(
            releases,
            current,
            settings.includePrereleases,
            supportedAbis()
        )
        if (result is GitHubReleasesClient.Result.Success) {
            prefs.lastCheckMs = System.currentTimeMillis()
            prefs.latestAvailableTag = latest?.tag
            prefs.latestSummary = latest?.let { ReleaseSelector.firstNoteLine(it.body) }
        }
        if (notify && latest != null &&
            UpdatePolicy.shouldNotify(latest.tag, prefs.lastNotifiedTag, current)
        ) {
            // Download first, so there is one notification and a tap on it installs.
            // If that fails, the same notification offers the download instead.
            val ready = mayDownload(app) && downloadInBackground(app, latest)
            // Another check may have notified while this one was downloading.
            if (UpdatePolicy.shouldNotify(latest.tag, prefs.lastNotifiedTag, current) &&
                UpdateNotifier.notifyUpdate(app, latest, ready)
            ) {
                prefs.lastNotifiedTag = latest.tag
            }
        }
        return Outcome(result, releases, latest)
    }

    /** Not while roaming, and not on mobile data when Data Saver is on. */
    private fun mayDownload(app: Context): Boolean {
        if (!Settings(app).autoDownload) return false
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return true
        if (cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
    }

    private fun downloadInBackground(app: Context, release: ReleaseInfo): Boolean {
        val apk = ReleaseSelector.selectApkAsset(release.assets, supportedAbis()) ?: return false
        UpdatePrefs(app).lastDownloadTryMs = System.currentTimeMillis()
        val result = download(app, release, apk, AtomicBoolean(false)) { _, _ -> }
        return result is ApkDownloader.Result.Success && result.verified
    }

    /** Downloads [apk] (or finds it already downloaded) and remembers that it is ready. Blocking. */
    fun download(
        app: Context,
        release: ReleaseInfo,
        apk: ReleaseAsset,
        cancel: AtomicBoolean,
        onProgress: (Long, Long) -> Unit
    ): ApkDownloader.Result {
        val checksums = ReleaseSelector.findChecksumAsset(release.assets)
        val result = ApkDownloader(app, userAgent(app)).download(apk, checksums, cancel, onProgress)
        val ready = result is ApkDownloader.Result.Success && result.verified
        UpdatePrefs(app).readyTag = if (ready) release.tag else null
        return result
    }

    /**
     * Cheap probe of the releases feed; runs the full [check] only when a new
     * version appears (or the 12-hour refresh is due). Blocking; background thread.
     */
    fun probe(context: Context, notify: Boolean): Outcome? {
        val app = context.applicationContext
        val prefs = UpdatePrefs(app)
        val settings = Settings(app)
        val now = System.currentTimeMillis()
        val tags = ReleaseFeed.fetchTags(prefs, userAgent(app))
        prefs.lastProbeMs = now
        if (tags == null) {
            // Feed unreachable: fall back to the API only when the refresh is due.
            return if (UpdatePolicy.isCheckDue(now, prefs.lastCheckMs, UpdatePolicy.FULL_CHECK_INTERVAL_MS)) {
                check(app, notify)
            } else {
                null
            }
        }
        val newest = ReleaseFeed.newestTag(tags, settings.includePrereleases)
        val full = UpdatePolicy.needsFullCheck(
            newest,
            appVersionName(app),
            prefs.latestAvailableTag,
            prefs.lastNotifiedTag,
            notify && UpdateNotifier.canNotify(app),
            now,
            prefs.lastCheckMs
        )
        return if (full) check(app, notify) else null
    }

    /**
     * The download failed, or was not allowed (roaming), when the version was
     * found: try again later, and replace "Update available" once it is ready.
     */
    private fun retryDownload(app: Context) {
        val prefs = UpdatePrefs(app)
        val current = appVersionName(app)
        val tag = prefs.latestAvailableTag
        if (tag == prefs.readyTag || !UpdatePolicy.hasUpdate(tag, current)) return
        val now = System.currentTimeMillis()
        if (!UpdatePolicy.isCheckDue(now, prefs.lastDownloadTryMs, UpdatePolicy.DOWNLOAD_RETRY_MS)) return
        if (!mayDownload(app)) return
        val cached = GitHubReleasesClient(prefs, userAgent(app)).cachedReleases()
        val latest = ReleaseSelector.latestUpdate(
            ReleaseFeed.withFeedTags(cached, prefs.feedTags.orEmpty()),
            current,
            Settings(app).includePrereleases,
            supportedAbis()
        ) ?: return
        if (downloadInBackground(app, latest) && UpdateNotifier.notifyUpdate(app, latest, ready = true)) {
            prefs.lastNotifiedTag = latest.tag
        }
    }

    /** Everything that runs on a timer: new versions and developer messages. Blocking. */
    fun periodic(context: Context) {
        try {
            if (Settings(context).autoUpdateCheck && probe(context, notify = true) == null) {
                retryDownload(context.applicationContext)
            }
        } finally {
            Announcements.check(context)
        }
    }

    /** Fire-and-forget probe when the app opens, at most once a minute. */
    fun checkInBackgroundIfDue(context: Context, onDone: (() -> Unit)? = null) {
        val app = context.applicationContext
        if (!UpdateScheduler.needed(app)) return
        val prefs = UpdatePrefs(app)
        if (!UpdatePolicy.isCheckDue(System.currentTimeMillis(), prefs.lastProbeMs, UpdatePolicy.FOREGROUND_INTERVAL_MS)) {
            return
        }
        Thread({
            try {
                if (Settings(app).autoUpdateCheck) {
                    probe(app, notify = false)
                } else {
                    prefs.lastProbeMs = System.currentTimeMillis()
                }
            } catch (_: Exception) {
            }
            Announcements.check(app)
            onDone?.invoke()
        }, "gdpi-update-check").start()
    }
}
