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

    /** Fire-and-forget foreground check, throttled to once every 6 hours. */
    fun checkInBackgroundIfDue(context: Context, onDone: (() -> Unit)? = null) {
        val app = context.applicationContext
        if (!Settings(app).autoUpdateCheck) return
        val prefs = UpdatePrefs(app)
        if (!UpdatePolicy.isCheckDue(System.currentTimeMillis(), prefs.lastCheckMs, UpdatePolicy.FOREGROUND_INTERVAL_MS)) {
            return
        }
        Thread({
            try {
                check(app, notify = false)
            } catch (_: Exception) {
            }
            onDone?.invoke()
        }, "gdpi-update-check").start()
    }
}
