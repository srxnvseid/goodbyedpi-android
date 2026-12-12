package io.github.srxnvseid.goodbyedpi

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var toggleButton: Button

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startVpnService()
        }
    }

    private val stateListener: (Boolean) -> Unit = { running ->
        runOnUiThread { updateButton(running) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        toggleButton = Button(this).apply {
            textSize = 20f
            setOnClickListener { onToggleClick() }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(toggleButton)
        }
        setContentView(root)
        updateButton(DpiVpnService.isRunning)
    }

    override fun onStart() {
        super.onStart()
        DpiVpnService.addStateListener(stateListener)
        updateButton(DpiVpnService.isRunning)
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
        } else {
            val prepare = VpnService.prepare(this)
            if (prepare != null) {
                vpnConsentLauncher.launch(prepare)
            } else {
                startVpnService()
            }
        }
    }

    private fun startVpnService() {
        val intent = Intent(this, DpiVpnService::class.java).apply {
            action = DpiVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun updateButton(running: Boolean) {
        toggleButton.text = if (running) "Stop" else "Start"
    }
}
