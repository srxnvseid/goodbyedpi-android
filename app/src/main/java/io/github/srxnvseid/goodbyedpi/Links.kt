package io.github.srxnvseid.goodbyedpi

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.content.pm.PackageManager

object Links {
    const val HANDLE = "@srxnvseid"
    const val GITHUB = "https://github.com/srxnvseid"
    const val LINKEDIN = "https://www.linkedin.com/in/srxnvseid"
    const val REPO = "https://github.com/srxnvseid/goodbyedpi-android"
    const val ISSUES = "https://github.com/srxnvseid/goodbyedpi-android/issues"
    const val DOWNLOAD = "https://github.com/srxnvseid/goodbyedpi-android/releases/latest"
    const val CREDITS = "https://github.com/srxnvseid/goodbyedpi-android#credits"
}

fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: ActivityNotFoundException) {
    }
}

fun shareApp(context: Context) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_text, Links.DOWNLOAD))
    context.startActivity(Intent.createChooser(send, null))
}

fun appVersionName(context: Context): String {
    return try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName ?: "?"
    } catch (_: Exception) {
        "?"
    }
}
