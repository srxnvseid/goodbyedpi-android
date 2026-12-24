package io.github.srxnvseid.goodbyedpi

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.srxnvseid.goodbyedpi.update.ApkDownloader
import io.github.srxnvseid.goodbyedpi.update.ApkInstaller
import io.github.srxnvseid.goodbyedpi.update.DownloadController
import io.github.srxnvseid.goodbyedpi.update.GitHubReleasesClient
import io.github.srxnvseid.goodbyedpi.update.ReleaseInfo
import io.github.srxnvseid.goodbyedpi.update.ReleaseSelector
import io.github.srxnvseid.goodbyedpi.update.UpdateChecker
import io.github.srxnvseid.goodbyedpi.update.UpdateNotifier
import io.github.srxnvseid.goodbyedpi.update.UpdatePrefs
import io.github.srxnvseid.goodbyedpi.update.compareVersions
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class UpdatesActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_HIGHLIGHT_TAG = "io.github.srxnvseid.goodbyedpi.extra.HIGHLIGHT_TAG"
        const val EXTRA_AUTO_DOWNLOAD = "io.github.srxnvseid.goodbyedpi.extra.AUTO_DOWNLOAD"
        private const val MENU_REFRESH = 1
        private const val MAX_RELEASES = 20
    }

    private lateinit var scroll: NestedScrollView
    private lateinit var currentVersion: TextView
    private lateinit var statusChip: TextView
    private lateinit var deviceMeta: TextView
    private lateinit var updateCallout: View
    private lateinit var calloutTitle: TextView
    private lateinit var calloutNotes: TextView
    private lateinit var calloutSize: TextView
    private lateinit var calloutButton: MaterialButton
    private lateinit var progressGroup: View
    private lateinit var progressTitle: TextView
    private lateinit var progressBar: LinearProgressIndicator
    private lateinit var progressText: TextView
    private lateinit var verifyText: TextView
    private lateinit var hintText: TextView
    private lateinit var stateGroup: View
    private lateinit var stateText: TextView
    private lateinit var stateActions: View
    private lateinit var releaseList: LinearLayout

    private val current: String by lazy { appVersionName(this) }
    private var releases: List<ReleaseInfo> = emptyList()
    private var latest: ReleaseInfo? = null
    private var loading = false
    private var lastError: GitHubReleasesClient.Failure? = null
    private var highlightTag: String? = null
    private var autoDownload = false
    private var pendingInstall: File? = null
    private val expanded = HashSet<String>()

    private val unknownSourcesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        val file = pendingInstall ?: return@registerForActivityResult
        if (ApkInstaller.canInstall(this)) {
            pendingInstall = null
            launchInstaller(file)
        } else {
            showHint(getString(R.string.install_permission_denied))
        }
    }

    private val downloadListener: (DownloadController.State) -> Unit = { onDownloadState(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_updates)
        scroll = findViewById(R.id.updatesScroll)
        applyEdgeToEdge(findViewById(R.id.updatesRoot), scroll)

        val toolbar = findViewById<MaterialToolbar>(R.id.updatesToolbar)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.menu.add(0, MENU_REFRESH, 0, R.string.check_now).apply {
            setIcon(R.drawable.ic_refresh)
            setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == MENU_REFRESH) {
                refresh()
                true
            } else {
                false
            }
        }

        currentVersion = findViewById(R.id.currentVersion)
        statusChip = findViewById(R.id.statusChip)
        deviceMeta = findViewById(R.id.deviceMeta)
        updateCallout = findViewById(R.id.updateCallout)
        calloutTitle = findViewById(R.id.calloutTitle)
        calloutNotes = findViewById(R.id.calloutNotes)
        calloutSize = findViewById(R.id.calloutSize)
        calloutButton = findViewById(R.id.calloutButton)
        progressGroup = findViewById(R.id.progressGroup)
        progressTitle = findViewById(R.id.progressTitle)
        progressBar = findViewById(R.id.progressBar)
        progressText = findViewById(R.id.progressText)
        verifyText = findViewById(R.id.verifyText)
        hintText = findViewById(R.id.hintText)
        stateGroup = findViewById(R.id.stateGroup)
        stateText = findViewById(R.id.stateText)
        stateActions = findViewById(R.id.stateActions)
        releaseList = findViewById(R.id.releaseList)

        findViewById<View>(R.id.progressCancel).setOnClickListener { DownloadController.cancel() }
        findViewById<View>(R.id.retryButton).setOnClickListener { refresh() }
        findViewById<View>(R.id.openGithubButton).setOnClickListener {
            openUrl(this, GitHubReleasesClient.RELEASES_PAGE)
        }
        calloutButton.setOnClickListener { latest?.let { startInstall(it) } }

        ApkInstaller.onNotInstalled = { cancelled ->
            if (cancelled) hintText.visibility = View.GONE else showHint(getString(R.string.install_failed_hint))
        }
        readExtras(intent)
        UpdateNotifier.cancel(this)

        // Show what we know right away, then refresh (cheap thanks to ETag caching).
        val prefs = UpdatePrefs(this)
        releases = GitHubReleasesClient(prefs, UpdateChecker.userAgent(this)).cachedReleases()
        latest = ReleaseSelector.latestUpdate(
            releases, current, Settings(this).includePrereleases, UpdateChecker.supportedAbis()
        )
        renderAll()
        // The announced version is usually downloaded already: install it without waiting for GitHub.
        if (highlightTag != null && highlightTag == latest?.tag) maybeAutoDownload()
        refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        renderList()
        // The list on screen can be older than the version in the notification.
        if (highlightTag == null || highlightTag == latest?.tag) maybeAutoDownload() else refresh()
    }

    override fun onStart() {
        super.onStart()
        DownloadController.setListener(downloadListener)
    }

    override fun onStop() {
        DownloadController.setListener(null)
        super.onStop()
    }

    override fun onDestroy() {
        // After a rotation the new screen has already set its own.
        if (isFinishing) ApkInstaller.onNotInstalled = null
        super.onDestroy()
    }

    private fun readExtras(intent: Intent?) {
        highlightTag = intent?.getStringExtra(EXTRA_HIGHLIGHT_TAG)
        autoDownload = intent?.getBooleanExtra(EXTRA_AUTO_DOWNLOAD, false) == true
    }

    private fun refresh() {
        if (loading) return
        loading = true
        renderStatus()
        renderList()
        val app = applicationContext
        Thread({
            val outcome = try {
                UpdateChecker.check(app, notify = false)
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                loading = false
                if (outcome != null) {
                    releases = outcome.releases
                    latest = outcome.latest
                    lastError = (outcome.result as? GitHubReleasesClient.Result.Error)?.reason
                } else {
                    lastError = GitHubReleasesClient.Failure.OFFLINE
                }
                renderAll()
                maybeAutoDownload()
            }
        }, "gdpi-updates-refresh").start()
    }

    private fun maybeAutoDownload() {
        if (!autoDownload || loading) return
        val target = latest ?: return
        autoDownload = false
        // From here the progress matters, not the card in the list.
        highlightTag = null
        // Rotating the screen must not open the installer again.
        intent?.removeExtra(EXTRA_AUTO_DOWNLOAD)
        if (!DownloadController.isRunning) startInstall(target)
    }

    // ---- rendering ---------------------------------------------------------

    private fun renderAll() {
        renderStatus()
        renderList()
    }

    private fun renderStatus() {
        currentVersion.text = getString(R.string.version_tag_format, current)
        val abi = Build.SUPPORTED_ABIS?.firstOrNull() ?: "?"
        val last = UpdatePrefs(this).lastCheckMs
        val checked = if (last > 0) {
            DateUtils.getRelativeTimeSpanString(
                last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
            ).toString()
        } else {
            getString(R.string.updates_never_checked)
        }
        deviceMeta.text = getString(R.string.updates_device_meta, abi, checked)

        val update = latest
        when {
            loading -> setChip(statusChip, R.string.status_checking, R.color.text_secondary)
            update != null -> setChip(statusChip, R.string.status_update_available, R.color.accent)
            lastError != null -> setChip(statusChip, R.string.status_offline, R.color.warning_text)
            else -> setChip(statusChip, R.string.status_up_to_date, R.color.accent)
        }

        val downloading = DownloadController.isRunning
        if (update != null && !downloading) {
            updateCallout.visibility = View.VISIBLE
            val ready = UpdatePrefs(this).readyTag == update.tag
            calloutTitle.text = getString(
                if (ready) R.string.update_ready_format else R.string.update_available_format, update.tag
            )
            calloutButton.setText(if (ready) R.string.update_action_install else R.string.update_download_install)
            val notes = notesPreview(ReleaseSelector.plainNotes(update.body), update.tag)
            calloutNotes.text = notes.ifEmpty { getString(R.string.update_notif_body_default) }
            val apk = ReleaseSelector.selectApkAsset(update.assets, UpdateChecker.supportedAbis())
            calloutSize.text = apk?.takeIf { it.size > 0 }?.let { getString(R.string.download_size_format, formatMegabytes(it.size)) } ?: ""
            calloutSize.visibility = if (apk != null && !ready) View.VISIBLE else View.GONE
        } else {
            updateCallout.visibility = View.GONE
        }

        if (isDebugBuild() && hintText.visibility != View.VISIBLE) {
            showHint(getString(R.string.hint_debug_build))
        }
    }

    private fun setChip(view: TextView, text: Int, color: Int) {
        view.setText(text)
        view.setTextColor(ContextCompat.getColor(this, color))
    }

    private fun renderList() {
        releaseList.removeAllViews()
        val includePre = Settings(this).includePrereleases
        val visible = ReleaseSelector.visibleReleases(releases, includePre).take(MAX_RELEASES)

        when {
            visible.isNotEmpty() -> stateGroup.visibility = View.GONE
            loading -> {
                stateGroup.visibility = View.VISIBLE
                stateText.setText(R.string.updates_loading)
                stateActions.visibility = View.GONE
            }
            lastError != null -> {
                stateGroup.visibility = View.VISIBLE
                stateText.setText(
                    if (lastError == GitHubReleasesClient.Failure.RATE_LIMITED) R.string.updates_error_rate_limited
                    else R.string.updates_error_offline
                )
                stateActions.visibility = View.VISIBLE
            }
            else -> {
                stateGroup.visibility = View.VISIBLE
                stateText.setText(R.string.updates_empty)
                stateActions.visibility = View.VISIBLE
            }
        }

        val newestStable = visible.firstOrNull { !it.prerelease }?.tag
        val inflater = LayoutInflater.from(this)
        var highlightView: View? = null
        for (release in visible) {
            val item = inflater.inflate(R.layout.item_release, releaseList, false)
            bindRelease(item, release, newestStable)
            if (release.tag == highlightTag) {
                item.setBackgroundResource(R.drawable.bg_card_accent)
                highlightView = item
            }
            releaseList.addView(item)
        }
        // The download progress and Cancel are above the list: stay there when one starts.
        if (autoDownload || DownloadController.isRunning) return
        highlightView?.let { v -> scroll.post { scroll.smoothScrollTo(0, releaseList.top + v.top) } }
    }

    private fun bindRelease(item: View, release: ReleaseInfo, newestStable: String?) {
        val cmp = compareVersions(release.tag, current)
        item.findViewById<TextView>(R.id.releaseTag).text = release.tag

        val chip = item.findViewById<TextView>(R.id.releaseChip)
        when {
            cmp == 0 -> setChip(chip, R.string.chip_current, R.color.accent)
            release.prerelease -> setChip(chip, R.string.chip_prerelease, R.color.warning_text)
            release.tag == newestStable -> setChip(chip, R.string.chip_latest, R.color.accent)
            cmp > 0 -> setChip(chip, R.string.chip_newer, R.color.text_secondary)
            else -> chip.visibility = View.GONE
        }

        val apk = ReleaseSelector.selectApkAsset(release.assets, UpdateChecker.supportedAbis())
        val date = formatDate(release.publishedAt)
        val size = when {
            apk == null -> getString(R.string.no_apk_for_device)
            apk.size > 0 -> formatMegabytes(apk.size)
            else -> ""
        }
        item.findViewById<TextView>(R.id.releaseMeta).text =
            if (date.isEmpty()) size else "$date · $size"

        val notesView = item.findViewById<TextView>(R.id.releaseNotes)
        val expandBtn = item.findViewById<MaterialButton>(R.id.releaseExpand)
        val notes = ReleaseSelector.plainNotes(release.body)
        if (notes.isEmpty()) {
            notesView.visibility = View.GONE
            expandBtn.visibility = View.GONE
        } else {
            val long = notes.length > 160 || notes.count { it == '\n' } >= 3
            expandBtn.visibility = if (long) View.VISIBLE else View.GONE
            applyExpanded(notesView, expandBtn, notes, release.tag)
            expandBtn.setOnClickListener {
                if (!expanded.remove(release.tag)) expanded.add(release.tag)
                applyExpanded(notesView, expandBtn, notes, release.tag)
            }
        }

        val action = item.findViewById<MaterialButton>(R.id.releaseAction)
        when {
            apk == null -> {
                action.setText(R.string.view_on_github)
                action.setOnClickListener { openUrl(this, release.htmlUrl.ifEmpty { GitHubReleasesClient.RELEASES_PAGE }) }
            }
            cmp > 0 -> {
                action.setText(R.string.update_action_update)
                stylePrimary(action)
                action.setOnClickListener { startInstall(release) }
            }
            cmp == 0 -> {
                action.setText(R.string.reinstall)
                action.setOnClickListener { startInstall(release) }
            }
            else -> {
                action.text = getString(R.string.switch_to_format, release.tag)
                action.setOnClickListener { confirmDowngrade(release) }
            }
        }
        action.isEnabled = !DownloadController.isRunning
    }

    /** The first lines that say something: no blank lines, no title that repeats the version. */
    private fun notesPreview(notes: String, tag: String): String {
        val lines = notes.lines().filter { it.isNotBlank() }
        val body = if (lines.size > 1 && lines[0].trim().endsWith(tag)) lines.drop(1) else lines
        return body.joinToString("\n")
    }

    private fun applyExpanded(view: TextView, button: MaterialButton, notes: String, tag: String) {
        val isExpanded = tag in expanded
        view.text = if (isExpanded) notes else notesPreview(notes, tag)
        view.maxLines = if (isExpanded) Int.MAX_VALUE else 3
        button.setText(if (isExpanded) R.string.show_less else R.string.show_more)
    }

    private fun stylePrimary(button: MaterialButton) {
        button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent))
        button.setTextColor(ContextCompat.getColor(this, R.color.accent_on))
    }

    private fun formatDate(iso: String): String {
        if (iso.isEmpty()) return ""
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            parser.timeZone = TimeZone.getTimeZone("UTC")
            val date = parser.parse(iso) ?: return ""
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(date)
        } catch (_: Exception) {
            iso.take(10)
        }
    }

    private fun showHint(text: String) {
        hintText.text = text
        hintText.visibility = View.VISIBLE
    }

    private fun isDebugBuild(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    // ---- actions -----------------------------------------------------------

    private fun startInstall(release: ReleaseInfo) {
        if (DownloadController.isRunning) {
            Toast.makeText(this, R.string.download_in_progress, Toast.LENGTH_SHORT).show()
            return
        }
        verifyText.visibility = View.GONE
        if (!DownloadController.start(this, release, DownloadController.Purpose.INSTALL)) {
            showHint(getString(R.string.no_apk_for_device))
        }
    }

    private fun confirmDowngrade(release: ReleaseInfo) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.downgrade_title, release.tag))
            .setMessage(getString(R.string.downgrade_message, release.tag))
            .setPositiveButton(getString(R.string.downgrade_download, release.tag)) { _, _ ->
                if (DownloadController.isRunning) {
                    Toast.makeText(this, R.string.download_in_progress, Toast.LENGTH_SHORT).show()
                } else if (!DownloadController.start(this, release, DownloadController.Purpose.EXPORT)) {
                    showHint(getString(R.string.no_apk_for_device))
                }
            }
            .setNeutralButton(R.string.open_release_github) { _, _ ->
                openUrl(this, release.htmlUrl.ifEmpty { GitHubReleasesClient.RELEASES_PAGE })
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun onDownloadState(state: DownloadController.State) {
        when (state) {
            is DownloadController.State.Idle -> {
                progressGroup.visibility = View.GONE
                renderStatus()
                renderList()
            }
            is DownloadController.State.Running -> {
                updateCallout.visibility = View.GONE
                progressGroup.visibility = View.VISIBLE
                progressTitle.text = getString(R.string.downloading_format, state.tag)
                val permille = progressPermille(state.read, state.total)
                progressBar.isIndeterminate = state.total <= 0
                progressBar.setProgressCompat(permille, true)
                progressText.text = if (state.total > 0) {
                    getString(
                        R.string.download_progress_format,
                        permille / 10,
                        formatMegabytes(state.read),
                        formatMegabytes(state.total)
                    )
                } else {
                    formatMegabytes(state.read)
                }
                setReleaseActionsEnabled(false)
            }
            is DownloadController.State.Done -> {
                progressGroup.visibility = View.GONE
                verifyText.visibility = View.VISIBLE
                verifyText.setText(if (state.verified) R.string.sha_verified else R.string.sha_missing)
                verifyText.setTextColor(
                    ContextCompat.getColor(this, if (state.verified) R.color.accent else R.color.text_muted)
                )
                DownloadController.acknowledge()
                if (state.purpose == DownloadController.Purpose.INSTALL) {
                    installOrAskPermission(state.file)
                } else {
                    exportForDowngrade(state.tag, state.file)
                }
            }
            is DownloadController.State.Failed -> {
                progressGroup.visibility = View.GONE
                showHint(
                    getString(
                        when (state.reason) {
                            ApkDownloader.Failure.CHECKSUM_MISMATCH -> R.string.error_checksum
                            ApkDownloader.Failure.STORAGE -> R.string.error_storage
                            ApkDownloader.Failure.NETWORK -> R.string.error_network
                        }
                    )
                )
                DownloadController.acknowledge()
            }
        }
    }

    private fun setReleaseActionsEnabled(enabled: Boolean) {
        for (i in 0 until releaseList.childCount) {
            releaseList.getChildAt(i).findViewById<View>(R.id.releaseAction)?.isEnabled = enabled
        }
    }

    private fun installOrAskPermission(file: File) {
        if (ApkInstaller.canInstall(this)) {
            launchInstaller(file)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.install_permission_title)
            .setMessage(R.string.install_permission_message)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                pendingInstall = file
                try {
                    unknownSourcesLauncher.launch(ApkInstaller.unknownSourcesIntent(this))
                } catch (_: Exception) {
                    showHint(getString(R.string.install_permission_denied))
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun launchInstaller(file: File) {
        showHint(getString(R.string.installing_hint))
        val app = applicationContext
        Thread({
            if (ApkInstaller.installWithoutPrompt(app, file)) return@Thread
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                hintText.visibility = View.GONE
                openInstaller(file)
            }
        }, "gdpi-install").start()
    }

    private fun openInstaller(file: File) {
        if (!ApkInstaller.install(this, file)) {
            showHint(getString(R.string.install_failed_hint))
        } else if (isDebugBuild()) {
            showHint(getString(R.string.hint_debug_build))
        }
    }

    private fun exportForDowngrade(tag: String, file: File) {
        val abi = file.name.substringAfterLast('-').removeSuffix(".apk").ifEmpty { "universal" }
        val name = "GoodbyeDPI-$tag-$abi.apk"
        val app = applicationContext
        Thread({
            val location = ApkInstaller.exportToDownloads(app, file, name)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (location == null) {
                    showHint(getString(R.string.error_storage))
                    return@runOnUiThread
                }
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.downgrade_step2_title)
                    .setMessage(getString(R.string.downgrade_step2_message, location))
                    .setPositiveButton(R.string.uninstall_current) { _, _ ->
                        ApkInstaller.uninstallSelf(this)
                    }
                    .setNegativeButton(R.string.close, null)
                    .show()
            }
        }, "gdpi-apk-export").start()
    }
}
