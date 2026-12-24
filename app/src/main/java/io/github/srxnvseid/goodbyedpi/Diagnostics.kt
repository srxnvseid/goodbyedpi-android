package io.github.srxnvseid.goodbyedpi

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.TelephonyManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's own last events for the diagnostic report. Never add a site, app or
 * address the user opened: only our settings, test results and errors.
 */
object DiagLog {
    private const val MAX = 60
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(event: String) {
        if (lines.size >= MAX) lines.removeFirst()
        lines.addLast(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + " " + event)
    }

    @Synchronized
    fun all(): List<String> = lines.toList()
}

object Diagnostics {
    private val STAT_NAMES = listOf(
        "connections", "connections failed", "TLS handshakes", "TLS refused by server",
        "TLS without answer", "DNS lookups", "DNS lookups sent to backup servers",
        "decoy handshakes ok", "decoy handshakes failed"
    )

    fun statLines(stats: IntArray): List<String> =
        STAT_NAMES.zip(stats.toList()) { name, n -> "$name: $n" }

    fun decoyText(s: FakeState): String = when (s) {
        FakeState.ACTIVE -> "on"
        FakeState.OFF_USER -> "not used by this mode"
        FakeState.OFF_KERNEL, FakeState.OFF_AUTO -> "switched off, it broke connections"
    }

    /** Plain text, in English so that whoever helps can read it. */
    fun report(context: Context): String {
        val s = Settings(context)
        val out = ArrayList<String>()
        out += "GoodbyeDPI ${appVersionName(context)} diagnostic report"
        out += "No sites, apps, accounts or addresses are included."
        out += ""
        out += "Phone: ${Build.MANUFACTURER} ${Build.MODEL}"
        out += "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.firstOrNull()}"
        out += "Kernel: ${System.getProperty("os.version")}"
        out += "Network: ${network(context)}"
        out += "Private DNS set by hand: ${yes(isStrictPrivateDnsOn(context))}"
        out += ""
        out += "Protection: ${DpiVpnService.currentState}"
        out += "Mode: ${s.bypassMode}"
        val p = DpiVpnService.activeProfile
        if (p != null) {
            out += "In use: ${p.mode} (decoy ${yes(p.fakeOn)}, TTL ${p.fakeTtl}, out of order ${yes(p.disorder)}, " +
                "TLS split ${yes(p.tlsrec)}, name split ${yes(p.hostSplit)}, varied ${yes(p.vary)})"
            out += "Decoy: ${decoyText(DpiVpnService.liveFakeState())}"
        }
        out += "Encrypted DNS: ${if (s.encryptedDns) DpiVpnService.dohStatus() else "off"}"
        out += "Plain DNS: ${s.dnsServer.id}"
        out += "IPv6 allowed: ${yes(s.ipv6)}"
        out += "Apps without protection: ${s.excludedApps.size}"
        if (p != null) {
            out += "Backup DNS in use: ${yes(Native.dnsFallbackActive())}"
            out += ""
            out += statLines(Native.stats())
        }
        val exits = exits(context)
        if (exits.isNotEmpty()) {
            out += ""
            out += "Last times the app stopped:"
            out += exits
        }
        out += ""
        out += "Events:"
        out += DiagLog.all().ifEmpty { listOf("none since the app started") }
        return out.joinToString("\n")
    }

    private fun yes(b: Boolean) = if (b) "yes" else "no"

    private fun network(context: Context): String = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                "mobile, " + context.getSystemService(TelephonyManager::class.java)?.networkOperatorName
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            else -> "other"
        }
    } catch (_: Exception) {
        "unknown"
    }

    private fun exits(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 5)
                .map { "${fmt.format(Date(it.timestamp))} reason ${it.reason}, status ${it.status}" }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
