package io.github.srxnvseid.goodbyedpi

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import java.net.Inet4Address
import java.security.MessageDigest

/** What auto mode found on one network. */
data class AutoResult(val mode: String, val score: Int, val atMs: Long = 0L) {
    fun encode() = "$mode|$score|$atMs"

    companion object {
        fun decode(s: String?): AutoResult? {
            val p = s?.split('|') ?: return null
            if (p.size != 3 || p[0] !in AutoMode.CANDIDATES) return null
            return AutoResult(p[0], p[1].toIntOrNull() ?: return null, p[2].toLongOrNull() ?: return null)
        }
    }
}

object AutoMode {
    /**
     * Tried in this order; an earlier one wins a tie. Fast comes first because
     * the others make every new connection wait for a resend, more than one
     * extra round trip, which people notice in apps whose servers are far away.
     */
    val CANDIDATES = listOf(
        BypassProfile.FAST, BypassProfile.ALTERNATIVE, BypassProfile.STANDARD, BypassProfile.CLASSIC
    )

    /** Sites that networks often block, plus a few that everyone can open. */
    val HOSTS = listOf(
        "www.youtube.com", "discord.com", "www.instagram.com", "x.com", "www.facebook.com",
        "www.tiktok.com", "www.google.com", "www.wikipedia.org"
    )

    private const val SEARCH_AGAIN_MS = 7L * 24 * 3600 * 1000

    fun profile(mode: String): BypassProfile = BypassProfile.resolve(mode, 0, false, 0)

    /**
     * Pick a mode. [score] opens the test sites with one mode and returns how
     * many worked, or null to stop (the network changed). What worked last time
     * is checked first and kept while it is as good as it was. Returns null when
     * stopped or when nothing opened at all (no internet).
     */
    fun search(
        remembered: AutoResult?,
        total: Int,
        nowMs: Long,
        score: (String) -> Int?
    ): AutoResult? {
        val first = remembered?.mode ?: CANDIDATES.first()
        var best = AutoResult(first, score(first) ?: return null, nowMs)
        if (best.score >= total) return best
        if (remembered != null && best.score > 0 && best.score >= remembered.score &&
            nowMs - remembered.atMs < SEARCH_AGAIN_MS
        ) {
            return remembered
        }
        for (mode in CANDIDATES) {
            if (mode == first) continue
            val s = score(mode) ?: return null
            if (s > best.score) best = AutoResult(mode, s, nowMs)
            if (s >= total) break
        }
        return if (best.score > 0) best else null
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("auto_mode", Context.MODE_PRIVATE)

    fun remembered(context: Context, network: String): AutoResult? =
        AutoResult.decode(prefs(context).getString(network, null))

    fun remember(context: Context, network: String, r: AutoResult) {
        val p = prefs(context)
        val e = p.edit()
        // Hotels, cafes, trains: keep the list short.
        if (!p.contains(network)) {
            p.all.entries.sortedByDescending { AutoResult.decode(it.value as? String)?.atMs ?: 0L }
                .drop(49).forEach { e.remove(it.key) }
        }
        e.putString(network, r.encode()).apply()
    }
}

object NetworkKey {
    /**
     * A name for the current network, or null when there is none. Wi-Fi is
     * recognised by a hash of its router and DNS addresses, because the Wi-Fi
     * name needs the location permission. Two networks with the same addresses
     * look alike; auto mode notices, since it checks the remembered mode.
     */
    fun current(context: Context): String? = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val net = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(net)
        val lp = cm?.getLinkProperties(net)
        when {
            caps == null || lp == null -> null
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                "cell:" + context.getSystemService(TelephonyManager::class.java)?.networkOperator.orEmpty()
            else -> {
                val gateway = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                    ?.gateway?.hostAddress
                val dns = lp.dnsServers.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }.sorted()
                "lan:" + shortHash("$gateway|$dns|${lp.domains}")
            }
        }
    } catch (_: Exception) {
        null
    }

    internal fun shortHash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(6)
            .joinToString("") { "%02x".format(it) }
}
