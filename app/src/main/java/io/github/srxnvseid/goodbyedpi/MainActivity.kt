package io.github.srxnvseid.goodbyedpi

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.CircularProgressIndicator
import io.github.srxnvseid.goodbyedpi.update.Announcements
import io.github.srxnvseid.goodbyedpi.update.UpdateChecker
import io.github.srxnvseid.goodbyedpi.update.UpdateNotifier
import io.github.srxnvseid.goodbyedpi.update.UpdatePolicy
import io.github.srxnvseid.goodbyedpi.update.UpdatePrefs
import io.github.srxnvseid.goodbyedpi.update.UpdateScheduler
import java.lang.ref.WeakReference

fun privateDnsWarning(mode: String?): Boolean {
    return mode.equals("hostname", ignoreCase = true)
}

fun isStrictPrivateDnsOn(context: Context): Boolean {
    val mode = try {
        AndroidSettings.Global.getString(context.contentResolver, "private_dns_mode")
    } catch (_: Exception) {
        null
    }
    if (privateDnsWarning(mode)) {
        return true
    }
    if (mode == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        try {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val lp = cm?.getLinkProperties(cm.activeNetwork)
            if (lp != null && lp.isPrivateDnsActive && !lp.privateDnsServerName.isNullOrEmpty()) {
                return true
            }
        } catch (_: Exception) {
        }
    }
    return false
}

/**
 * What the screen shows: the service state, or STARTING while we wait for the
 * service after a tap (so the tap feels immediate).
 */
fun displayState(service: VpnState, pendingStart: Boolean): VpnState =
    if (pendingStart && service == VpnState.OFF) VpnState.STARTING else service

class MainActivity : AppCompatActivity() {

    private lateinit var powerBezel: View
    private lateinit var powerButton: View
    private lateinit var powerProgress: CircularProgressIndicator
    private lateinit var powerIcon: ImageView
    private lateinit var powerLabel: TextView
    private lateinit var statusPill: View
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var statusSubtitle: TextView
    private lateinit var privateDnsBanner: View
    private lateinit var versionPill: View
    private lateinit var versionDot: View
    private lateinit var versionPillText: TextView
    private lateinit var updateBanner: View
    private lateinit var updateBannerTitle: TextView
    private lateinit var updateBannerSummary: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var pendingStart = false
    private var lastServiceState = VpnState.OFF
    private var rendered: VpnState? = null
    private var colorAnimator: ValueAnimator? = null
    private var currentFg = 0

    private val ticker = object : Runnable {
        override fun run() {
            updateSubtitle()
            handler.postDelayed(this, 1000L)
        }
    }

    private val pendingTimeout = Runnable {
        pendingStart = false
        render()
    }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startVpnService()
        } else {
            clearPending()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        proceedWithVpnStart()
    }

    /** The background probe found a release while this screen is open. */
    private val updateListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == UpdatePrefs.KEY_LATEST_TAG) {
            runOnUiThread { if (!isFinishing && !isDestroyed) renderUpdateState() }
        }
    }

    private val stateListener: (VpnState) -> Unit = { state ->
        runOnUiThread { onServiceState(state) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applyEdgeToEdge(findViewById(R.id.mainRoot))

        powerBezel = findViewById(R.id.powerBezel)
        powerButton = findViewById(R.id.powerButton)
        powerProgress = findViewById(R.id.powerProgress)
        powerIcon = findViewById(R.id.powerIcon)
        powerLabel = findViewById(R.id.powerLabel)
        statusPill = findViewById(R.id.statusPill)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        statusSubtitle = findViewById(R.id.statusSubtitle)
        privateDnsBanner = findViewById(R.id.privateDnsWarning)
        versionPill = findViewById(R.id.versionPill)
        versionDot = findViewById(R.id.versionDot)
        versionPillText = findViewById(R.id.versionPillText)
        updateBanner = findViewById(R.id.updateBanner)
        updateBannerTitle = findViewById(R.id.updateBannerTitle)
        updateBannerSummary = findViewById(R.id.updateBannerSummary)

        currentFg = ContextCompat.getColor(this, R.color.text_secondary)

        powerButton.setOnClickListener { v ->
            v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).withEndAction {
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }.start()
            onToggleClick()
        }

        findViewById<View>(R.id.settingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.handleText).setOnClickListener {
            openUrl(this, Links.GITHUB)
        }
        versionPill.setOnClickListener { openUpdates(autoDownload = false) }
        findViewById<View>(R.id.footerText).setOnClickListener { openUpdates(autoDownload = false) }
        findViewById<View>(R.id.updateBannerUpdate).setOnClickListener { openUpdates(autoDownload = true) }
        findViewById<View>(R.id.updateBannerLater).setOnClickListener { dismissBanner() }

        privateDnsBanner.setOnClickListener {
            try {
                startActivity(Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS))
            } catch (_: Exception) {
            }
        }

        findViewById<TextView>(R.id.footerText).text =
            getString(R.string.footer_format, appVersionName(this))

        UpdateScheduler.sync(this)
        lastServiceState = DpiVpnService.currentState
        render(animate = false)
        updatePrivateDnsBanner()
        renderUpdateState()
    }

    override fun onStart() {
        super.onStart()
        DpiVpnService.addStateChangeListener(stateListener)
        UpdatePrefs(this).registerListener(updateListener)
        onServiceState(DpiVpnService.currentState)
        val ref = WeakReference(this)
        UpdateChecker.checkInBackgroundIfDue(this) {
            ref.get()?.let { a ->
                a.runOnUiThread { if (!a.isFinishing && !a.isDestroyed) a.renderUpdateState() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        onServiceState(DpiVpnService.currentState)
        updatePrivateDnsBanner()
        renderUpdateState()
    }

    override fun onStop() {
        DpiVpnService.removeStateChangeListener(stateListener)
        UpdatePrefs(this).unregisterListener(updateListener)
        handler.removeCallbacks(ticker)
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        colorAnimator?.cancel()
        super.onDestroy()
    }

    private fun onServiceState(state: VpnState) {
        if (state == VpnState.ON || (state == VpnState.OFF && lastServiceState == VpnState.STARTING)) {
            clearPending(renderNow = false)
        }
        if (state == VpnState.ON && lastServiceState != VpnState.ON && !isFinishing) {
            // After the first successful start, offer the Quick Settings tile once.
            handler.postDelayed({ if (!isFinishing && !isDestroyed) QuickTile.offerOnce(this) }, 600L)
        }
        lastServiceState = state
        render()
    }

    private fun clearPending(renderNow: Boolean = true) {
        pendingStart = false
        handler.removeCallbacks(pendingTimeout)
        if (renderNow) render()
    }

    private fun onToggleClick() {
        val state = displayState(DpiVpnService.currentState, pendingStart)
        if (state == VpnState.ON || state == VpnState.STARTING && DpiVpnService.currentState != VpnState.OFF) {
            clearPending(renderNow = false)
            val stopIntent = Intent(this, DpiVpnService::class.java).apply {
                action = DpiVpnService.ACTION_STOP
            }
            startService(stopIntent)
            return
        }
        if (state == VpnState.STARTING) {
            return
        }

        pendingStart = true
        handler.removeCallbacks(pendingTimeout)
        handler.postDelayed(pendingTimeout, 8000L)
        render()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        proceedWithVpnStart()
    }

    private fun proceedWithVpnStart() {
        val prepare = VpnService.prepare(this)
        if (prepare != null) {
            vpnConsentLauncher.launch(prepare)
        } else {
            startVpnService()
        }
    }

    private fun startVpnService() {
        val intent = Intent(this, DpiVpnService::class.java).apply {
            action = DpiVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun render(animate: Boolean = true) {
        val state = displayState(DpiVpnService.currentState, pendingStart)
        if (state == rendered) {
            updateSubtitle()
            return
        }
        rendered = state

        val accent = ContextCompat.getColor(this, R.color.accent)
        val accentOn = ContextCompat.getColor(this, R.color.accent_on)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)

        val fg: Int
        when (state) {
            VpnState.ON -> {
                powerBezel.setBackgroundResource(R.drawable.bg_power_bezel_on)
                powerButton.setBackgroundResource(R.drawable.bg_power_on)
                powerLabel.text = getString(R.string.button_on)
                statusPill.setBackgroundResource(R.drawable.bg_status_pill_on)
                statusDot.setBackgroundResource(R.drawable.dot_on)
                statusText.setTextColor(accent)
                statusText.text = getString(R.string.status_on)
                powerButton.contentDescription = getString(R.string.power_desc_on)
                fg = accentOn
                powerProgress.hide()
                handler.removeCallbacks(ticker)
                handler.post(ticker)
            }
            VpnState.STARTING -> {
                powerBezel.setBackgroundResource(R.drawable.bg_power_bezel_off)
                powerButton.setBackgroundResource(R.drawable.bg_power_starting)
                powerLabel.text = getString(R.string.button_starting)
                statusPill.setBackgroundResource(R.drawable.bg_status_pill)
                statusDot.setBackgroundResource(R.drawable.dot_on)
                statusText.setTextColor(secondary)
                statusText.text = getString(R.string.status_starting)
                powerButton.contentDescription = getString(R.string.status_starting)
                fg = accent
                powerProgress.show()
                handler.removeCallbacks(ticker)
            }
            VpnState.OFF -> {
                powerBezel.setBackgroundResource(R.drawable.bg_power_bezel_off)
                powerButton.setBackgroundResource(R.drawable.bg_power_off)
                powerLabel.text = getString(R.string.button_off)
                statusPill.setBackgroundResource(R.drawable.bg_status_pill)
                statusDot.setBackgroundResource(R.drawable.dot_off)
                statusText.setTextColor(secondary)
                statusText.text = getString(R.string.status_off)
                powerButton.contentDescription = getString(R.string.power_desc)
                fg = secondary
                powerProgress.hide()
                handler.removeCallbacks(ticker)
            }
        }
        animateForeground(fg, animate)
        if (animate) {
            powerBezel.scaleX = 0.985f
            powerBezel.scaleY = 0.985f
            powerBezel.animate().scaleX(1f).scaleY(1f).setDuration(200L).start()
        }
        updateSubtitle()
    }

    private fun animateForeground(target: Int, animate: Boolean) {
        colorAnimator?.cancel()
        if (!animate) {
            applyForeground(target)
            return
        }
        val from = currentFg
        colorAnimator = ValueAnimator.ofObject(ArgbEvaluator(), from, target).apply {
            duration = 180L
            addUpdateListener { applyForeground(it.animatedValue as Int) }
            start()
        }
    }

    private fun applyForeground(color: Int) {
        currentFg = color
        ImageViewCompat.setImageTintList(powerIcon, ColorStateList.valueOf(color))
        powerLabel.setTextColor(color)
    }

    private fun updateSubtitle() {
        statusSubtitle.text = when (displayState(DpiVpnService.currentState, pendingStart)) {
            VpnState.ON -> {
                val since = DpiVpnService.startedAtMs
                val elapsed = if (since > 0) System.currentTimeMillis() - since else 0L
                val fmt = if (DpiVpnService.fakeState.isCompatibilityMode) {
                    R.string.subtitle_on_compat_format
                } else {
                    R.string.subtitle_on_format
                }
                getString(fmt, formatUptime(elapsed))
            }
            VpnState.STARTING -> getString(R.string.subtitle_starting)
            VpnState.OFF -> getString(R.string.subtitle_off)
        }
    }

    private fun updatePrivateDnsBanner() {
        privateDnsBanner.visibility = if (isStrictPrivateDnsOn(this)) View.VISIBLE else View.GONE
    }

    private fun renderUpdateState() {
        val prefs = UpdatePrefs(this)
        val current = appVersionName(this)
        val latest = prefs.latestAvailableTag
        val hasUpdate = UpdatePolicy.hasUpdate(latest, current)

        if (hasUpdate) {
            versionPill.setBackgroundResource(R.drawable.bg_pill_accent)
            versionDot.visibility = View.VISIBLE
            versionPillText.setTextColor(ContextCompat.getColor(this, R.color.accent))
            versionPillText.text = latest
            versionPill.contentDescription = getString(R.string.update_ready_format, latest)
        } else {
            versionPill.setBackgroundResource(R.drawable.bg_pill)
            versionDot.visibility = View.GONE
            versionPillText.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            versionPillText.text = getString(R.string.version_tag_format, current)
            versionPill.contentDescription = getString(R.string.updates_title)
        }

        if (UpdatePolicy.shouldShowBanner(latest, prefs.dismissedBannerTag, current)) {
            updateBannerTitle.text = getString(R.string.update_ready_format, latest)
            updateBannerSummary.text = prefs.latestSummary ?: getString(R.string.update_notif_body_default)
            if (updateBanner.visibility != View.VISIBLE) {
                updateBanner.alpha = 0f
                updateBanner.visibility = View.VISIBLE
                updateBanner.animate().alpha(1f).setDuration(200L).start()
            }
        } else {
            updateBanner.visibility = View.GONE
        }
        showInAppNotice(prefs, latest, current)
        showAnnouncement()
    }

    /** For phones where the "Update ready" notification cannot be shown. */
    private fun showInAppNotice(prefs: UpdatePrefs, latest: String?, current: String) {
        val now = System.currentTimeMillis()
        if (latest == null || !UpdatePolicy.shouldShowInApp(
                latest, current, UpdateNotifier.canNotify(this),
                prefs.inAppNoticeTag, prefs.inAppNoticeMs, now
            )
        ) return
        prefs.saveInAppNotice(latest, now)
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.update_ready_format, latest))
            .setMessage(prefs.latestSummary ?: getString(R.string.update_notif_body_default))
            .setPositiveButton(R.string.update_action_update) { _, _ -> openUpdates(autoDownload = true) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    /** For phones where the developer's message cannot be shown as a notification. */
    private fun showAnnouncement() {
        val a = Announcements.pendingInApp(this) ?: return
        Announcements.markShown(this, a)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(a.title)
            .setMessage(a.text)
            .setNegativeButton(R.string.close, null)
        a.url?.let { url -> dialog.setPositiveButton(R.string.news_open) { _, _ -> openUrl(this, url) } }
        dialog.show()
    }

    private fun dismissBanner() {
        val prefs = UpdatePrefs(this)
        prefs.dismissedBannerTag = prefs.latestAvailableTag
        updateBanner.animate().alpha(0f).setDuration(160L).withEndAction {
            updateBanner.visibility = View.GONE
            updateBanner.alpha = 1f
        }.start()
    }

    private fun openUpdates(autoDownload: Boolean) {
        val latest = UpdatePrefs(this).latestAvailableTag
        startActivity(
            Intent(this, UpdatesActivity::class.java).apply {
                if (autoDownload && latest != null) {
                    putExtra(UpdatesActivity.EXTRA_HIGHLIGHT_TAG, latest)
                    putExtra(UpdatesActivity.EXTRA_AUTO_DOWNLOAD, true)
                }
            }
        )
    }
}
