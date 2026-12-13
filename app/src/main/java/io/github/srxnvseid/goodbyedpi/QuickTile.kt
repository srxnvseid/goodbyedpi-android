package io.github.srxnvseid.goodbyedpi

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Helps people put the ON/OFF tile into Quick Settings (the pull-down control panel). */
object QuickTile {

    private const val KEY_ADDED = "qs_tile_added"
    private const val KEY_OFFERED = "qs_tile_offered"

    fun markAdded(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY_ADDED, true).apply()
    }

    fun isAdded(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ADDED, false)

    /** Offer the tile once, the first time protection turns on (Android 13+ system dialog). */
    fun offerOnce(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        if (prefs.getBoolean(KEY_ADDED, false) || prefs.getBoolean(KEY_OFFERED, false)) return
        prefs.edit().putBoolean(KEY_OFFERED, true).apply()
        request(activity)
    }

    /** Android 13+: system "Add tile?" dialog. Older versions: short instructions. */
    fun request(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val sbm = activity.getSystemService(StatusBarManager::class.java)
                if (sbm != null) {
                    sbm.requestAddTileService(
                        ComponentName(activity, ToggleTileService::class.java),
                        activity.getString(R.string.app_name),
                        Icon.createWithResource(activity, R.drawable.ic_shield),
                        ContextCompat.getMainExecutor(activity)
                    ) { result ->
                        if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                            result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                        ) {
                            markAdded(activity)
                        }
                    }
                    return
                }
            } catch (_: Exception) {
            }
        }
        if (activity.isFinishing || activity.isDestroyed) return
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.qs_tile_manual_title)
            .setMessage(R.string.qs_tile_manual_message)
            .setPositiveButton(R.string.close, null)
            .show()
    }
}
