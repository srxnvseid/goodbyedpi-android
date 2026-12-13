package io.github.srxnvseid.goodbyedpi

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale

/**
 * Edge-to-edge (required look on Android 15): draw behind the system bars and
 * pad [top] for the status bar / cutout and [bottom] for the navigation bar.
 */
fun Activity.applyEdgeToEdge(top: View, bottom: View = top) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val topBase = intArrayOf(top.paddingLeft, top.paddingTop, top.paddingRight)
    val bottomBase = intArrayOf(bottom.paddingLeft, bottom.paddingRight, bottom.paddingBottom)
    ViewCompat.setOnApplyWindowInsetsListener(top) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        if (bottom === v) {
            v.setPadding(
                topBase[0] + bars.left,
                topBase[1] + bars.top,
                topBase[2] + bars.right,
                bottomBase[2] + bars.bottom
            )
        } else {
            v.setPadding(topBase[0] + bars.left, topBase[1] + bars.top, topBase[2] + bars.right, v.paddingBottom)
            bottom.setPadding(bottomBase[0], bottom.paddingTop, bottomBase[1], bottomBase[2] + bars.bottom)
        }
        insets
    }
    ViewCompat.requestApplyInsets(top)
}

/** `12:34` under an hour, `1:02:03` after. */
fun formatUptime(elapsedMs: Long): String {
    val total = (elapsedMs.coerceAtLeast(0L)) / 1000L
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

/** `7.4 MB` (one decimal). */
fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / (1024.0 * 1024.0))

/** Download progress in 0..1000 (0 when the total is unknown). */
fun progressPermille(read: Long, total: Long): Int =
    if (total <= 0L) 0 else ((read.coerceAtLeast(0L) * 1000L) / total).toInt().coerceIn(0, 1000)
