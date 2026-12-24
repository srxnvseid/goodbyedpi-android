package io.github.srxnvseid.goodbyedpi.update

import android.content.Context
import android.os.Build
import io.github.srxnvseid.goodbyedpi.Settings
import io.github.srxnvseid.goodbyedpi.appVersionName

/** Runs one update check: fetch releases, remember the newest, optionally notify. */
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
            if (UpdateNotifier.notifyUpdate(app, latest)) {
                prefs.lastNotifiedTag = latest.tag
            }
        }
        return Outcome(result, releases, latest)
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

    /** Everything that runs on a timer: new versions and developer messages. Blocking. */
    fun periodic(context: Context) {
        try {
            if (Settings(context).autoUpdateCheck) probe(context, notify = true)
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
