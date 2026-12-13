package io.github.srxnvseid.goodbyedpi

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

/** Quick Settings tile: one tap turns protection on or off from the notification shade. */
class ToggleTileService : TileService() {

    private val stateListener: (VpnState) -> Unit = { state ->
        updateTile(state)
    }

    override fun onStartListening() {
        super.onStartListening()
        DpiVpnService.addStateChangeListener(stateListener)
        updateTile(DpiVpnService.currentState)
    }

    override fun onStopListening() {
        DpiVpnService.removeStateChangeListener(stateListener)
        super.onStopListening()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        QuickTile.markAdded(this)
        updateTile(DpiVpnService.currentState)
    }

    override fun onClick() {
        super.onClick()
        if (DpiVpnService.currentState != VpnState.OFF) {
            val stopIntent = Intent(this, DpiVpnService::class.java).apply {
                action = DpiVpnService.ACTION_STOP
            }
            startService(stopIntent)
            return
        }

        if (VpnService.prepare(this) == null) {
            val startIntent = Intent(this, DpiVpnService::class.java).apply {
                action = DpiVpnService.ACTION_START
            }
            ContextCompat.startForegroundService(this, startIntent)
            updateTile(VpnState.STARTING)
        } else {
            // First use: Android must show the VPN permission dialog inside the app.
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

    private fun updateTile(state: VpnState) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        tile.state = when (state) {
            VpnState.OFF -> Tile.STATE_INACTIVE
            VpnState.STARTING, VpnState.ON -> Tile.STATE_ACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                when (state) {
                    VpnState.ON -> R.string.button_on
                    VpnState.STARTING -> R.string.status_starting
                    VpnState.OFF -> R.string.button_off
                }
            )
        }
        tile.contentDescription = getString(
            if (state == VpnState.OFF) R.string.power_desc else R.string.power_desc_on
        )
        tile.updateTile()
    }
}
