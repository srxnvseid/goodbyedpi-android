package io.github.srxnvseid.goodbyedpi.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.srxnvseid.goodbyedpi.R
import io.github.srxnvseid.goodbyedpi.UpdatesActivity

object UpdateNotifier {

    const val CHANNEL_ID = "gdpi_updates"
    private const val NOTIF_ID = 2001

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.update_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            channel.description = context.getString(R.string.update_channel_desc)
            nm.createNotificationChannel(channel)
        }
    }

    /** False when the permission, the app's notifications or this channel is off. */
    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val nmc = NotificationManagerCompat.from(context)
        if (!nmc.areNotificationsEnabled()) return false
        ensureChannel(context)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            nmc.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /**
     * Posts "Update ready". Returns false when the phone would not show it; the
     * home screen then shows the update itself (see MainActivity).
     */
    fun notifyUpdate(context: Context, release: ReleaseInfo): Boolean {
        if (!canNotify(context)) return false

        val version = release.tag
        val openIntent = Intent(context, UpdatesActivity::class.java)
            .putExtra(UpdatesActivity.EXTRA_HIGHLIGHT_TAG, version)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val updateIntent = Intent(context, UpdatesActivity::class.java)
            .putExtra(UpdatesActivity.EXTRA_HIGHLIGHT_TAG, version)
            .putExtra(UpdatesActivity.EXTRA_AUTO_DOWNLOAD, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val openPi = PendingIntent.getActivity(context, 10, openIntent, flags)
        val updatePi = PendingIntent.getActivity(context, 11, updateIntent, flags)

        val body = ReleaseSelector.firstNoteLine(release.body)
            ?: context.getString(R.string.update_notif_body_default)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(context.getString(R.string.update_notif_title, version))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_download, context.getString(R.string.update_action_update), updatePi)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_ID)
    }
}
