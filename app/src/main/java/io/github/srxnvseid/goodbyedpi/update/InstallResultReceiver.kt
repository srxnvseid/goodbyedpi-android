package io.github.srxnvseid.goodbyedpi.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.core.content.IntentCompat

/** Android's answer to [ApkInstaller.installWithoutPrompt]. After a success this process is gone. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                try {
                    context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Log.w(TAG, "cannot show the install dialog", e)
                    ApkInstaller.onNotInstalled?.invoke(false)
                }
            }
            else -> {
                Log.w(TAG, "status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                ApkInstaller.onNotInstalled?.invoke(status == PackageInstaller.STATUS_FAILURE_ABORTED)
            }
        }
    }

    private companion object {
        const val TAG = "InstallResult"
    }
}
