package io.github.srxnvseid.goodbyedpi

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

class ToggleTileService : TileService() {

    private val stateListener: (Boolean) -> Unit = { running ->
        updateTile(running)
    }

    override fun onStartListening() {
        super.onStartListening()
        DpiVpnService.addStateListener(stateListener)
        updateTile(DpiVpnService.isRunning)
    }

    override fun onStopListening() {
        DpiVpnService.removeStateListener(stateListener)
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (DpiVpnService.isRunning) {
            val stopIntent = Intent(this, DpiVpnService::class.java).apply {
                action = DpiVpnService.ACTION_STOP
            }
            startService(stopIntent)
            updateTile(false)
            return
        }

        if (VpnService.prepare(this) == null) {
            val startIntent = Intent(this, DpiVpnService::class.java).apply {
                action = DpiVpnService.ACTION_START
            }
            ContextCompat.startForegroundService(this, startIntent)
            updateTile(true)
        } else {
            val openMain = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    1,
                    openMain,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(openMain)
            }
        }
    }

    private fun updateTile(running: Boolean) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(if (running) R.string.button_on else R.string.button_off)
        }
        tile.updateTile()
    }
}
