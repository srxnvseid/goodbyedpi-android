package io.github.srxnvseid.goodbyedpi

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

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

class MainActivity : AppCompatActivity() {

    private lateinit var powerRing: View
    private lateinit var powerButton: View
    private lateinit var powerIcon: ImageView
    private lateinit var powerLabel: TextView
    private lateinit var statusPill: View
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var privateDnsBanner: View

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startVpnService()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        proceedWithVpnStart()
    }

    private val stateListener: (Boolean) -> Unit = { running ->
        runOnUiThread { renderState(running) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        powerRing = findViewById(R.id.powerRing)
        powerButton = findViewById(R.id.powerButton)
        powerIcon = findViewById(R.id.powerIcon)
        powerLabel = findViewById(R.id.powerLabel)
        statusPill = findViewById(R.id.statusPill)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        privateDnsBanner = findViewById(R.id.privateDnsWarning)

        powerButton.setOnClickListener { v ->
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).withEndAction {
                v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }.start()
            onToggleClick()
        }

        findViewById<ImageButton>(R.id.settingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<TextView>(R.id.handleText).setOnClickListener {
            openUrl(this, Links.GITHUB)
        }

        privateDnsBanner.setOnClickListener {
            try {
                startActivity(Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS))
            } catch (_: Exception) {
            }
        }

        findViewById<TextView>(R.id.footerText).text =
            getString(R.string.footer_format, appVersionName(this))

        renderState(DpiVpnService.isRunning)
        updatePrivateDnsBanner()
    }

    override fun onStart() {
        super.onStart()
        DpiVpnService.addStateListener(stateListener)
        renderState(DpiVpnService.isRunning)
    }

    override fun onResume() {
        super.onResume()
        renderState(DpiVpnService.isRunning)
        updatePrivateDnsBanner()
    }

    override fun onStop() {
        DpiVpnService.removeStateListener(stateListener)
        super.onStop()
    }

    private fun onToggleClick() {
        if (DpiVpnService.isRunning) {
            val stopIntent = Intent(this, DpiVpnService::class.java).apply {
                action = DpiVpnService.ACTION_STOP
            }
            startService(stopIntent)
            return
        }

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

    private fun renderState(running: Boolean) {
        val onColor = ContextCompat.getColor(this, R.color.text_primary)
        val offColor = ContextCompat.getColor(this, R.color.text_secondary)
        if (running) {
            powerRing.setBackgroundResource(R.drawable.bg_power_ring_on)
            powerButton.setBackgroundResource(R.drawable.bg_power_on)
            powerIcon.setColorFilter(onColor)
            powerLabel.setTextColor(onColor)
            powerLabel.text = getString(R.string.button_on)
            statusPill.setBackgroundResource(R.drawable.bg_status_pill_on)
            statusDot.setBackgroundResource(R.drawable.dot_on)
            statusText.setTextColor(ContextCompat.getColor(this, R.color.accent))
            statusText.text = getString(R.string.status_on)
        } else {
            powerRing.setBackgroundResource(R.drawable.bg_power_ring_off)
            powerButton.setBackgroundResource(R.drawable.bg_power_off)
            powerIcon.setColorFilter(offColor)
            powerLabel.setTextColor(offColor)
            powerLabel.text = getString(R.string.button_off)
            statusPill.setBackgroundResource(R.drawable.bg_status_pill_off)
            statusDot.setBackgroundResource(R.drawable.dot_off)
            statusText.setTextColor(offColor)
            statusText.text = getString(R.string.status_off)
        }
    }

    private fun updatePrivateDnsBanner() {
        privateDnsBanner.visibility = if (isStrictPrivateDnsOn(this)) View.VISIBLE else View.GONE
    }
}
