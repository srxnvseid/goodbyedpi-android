package io.github.srxnvseid.goodbyedpi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.srxnvseid.goodbyedpi.update.UpdateNotifier
import io.github.srxnvseid.goodbyedpi.update.UpdateScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val received = intent?.action
        if (received == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // App was just updated, which also ended the running protection.
            UpdateScheduler.sync(context)
            UpdateNotifier.announceInstalled(context)
            if (DpiVpnService.wasOn(context)) DpiVpnService.startIfAllowed(context)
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
        DpiVpnService.startIfAllowed(context)
    }
}
