package io.github.srxnvseid.goodbyedpi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import io.github.srxnvseid.goodbyedpi.update.UpdateScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val received = intent?.action
        if (received == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // App was just updated: make sure the faster update checks are scheduled.
            UpdateScheduler.sync(context)
            return
        }
        if (received != Intent.ACTION_BOOT_COMPLETED) {
            return
        }
        UpdateScheduler.sync(context)

        val settings = Settings(context)
        if (!settings.autostart) {
            return
        }
        if (VpnService.prepare(context) != null) {
            return
        }
        val startIntent = Intent(context, DpiVpnService::class.java).apply {
            action = DpiVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(context, startIntent)
    }
}
