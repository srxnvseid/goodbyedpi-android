package io.github.srxnvseid.goodbyedpi

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

class Settings(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(autoOnce(PreferenceManager.getDefaultSharedPreferences(context)))

    val autostart: Boolean
        get() = prefs.getBoolean(KEY_AUTOSTART, false)

    val ipv6: Boolean
        get() = prefs.getBoolean(KEY_IPV6, true)

    val splitPos: Int
        get() = readIntPref(KEY_SPLIT_POS, LaptopConfig.SPLIT_POS, 1..64)

    val fakeOn: Boolean
        get() = prefs.getBoolean(KEY_FAKE_ON, LaptopConfig.FAKE)

    val fakeTtl: Int
        get() = readIntPref(KEY_FAKE_TTL, LaptopConfig.FAKE_TTL, 1..64)

    /** Messages the developer publishes, see [io.github.srxnvseid.goodbyedpi.update.Announcements]. */
    val announcements: Boolean
        get() = prefs.getBoolean(KEY_ANNOUNCEMENTS, true)

    val autoUpdateCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE_CHECK, true)

    /** Fetch a new version in the background, so only the install is left. */
    val autoDownload: Boolean
        get() = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)

    val disorder: Boolean
        get() = prefs.getBoolean(KEY_DISORDER, LaptopConfig.DISORDER)

    val tlsrec: Boolean
        get() = prefs.getBoolean(KEY_TLSREC, true)

    val hostSplit: Boolean
        get() = prefs.getBoolean(KEY_HOST_SPLIT, true)

    val dnsServer: DnsServer
        get() = DnsServer.byId(prefs.getString(KEY_DNS_SERVER, null))

    /** DNS over HTTPS first; [dnsServer] is the backup. */
    val encryptedDns: Boolean
        get() = prefs.getBoolean(KEY_ENCRYPTED_DNS, true)

    /** Packages that use the network directly, outside protection. */
    val excludedApps: Set<String>
        get() = prefs.getStringSet(KEY_EXCLUDED_APPS, null).orEmpty()

    val includePrereleases: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_PRERELEASES, false)

    /**
     * The selected bypass preset. People who changed the advanced values before
     * presets existed keep their values (they are treated as "custom").
     */
    val bypassMode: String
        get() {
            val stored = prefs.getString(KEY_BYPASS_MODE, null)
            if (stored != null && stored in BypassProfile.MODES) {
                return stored
            }
            val customized = splitPos != LaptopConfig.SPLIT_POS ||
                fakeOn != LaptopConfig.FAKE ||
                fakeTtl != LaptopConfig.FAKE_TTL
            return if (customized) BypassProfile.CUSTOM else BypassProfile.AUTO
        }

    val profile: BypassProfile
        get() = BypassProfile.resolve(bypassMode, splitPos, fakeOn, fakeTtl, disorder, tlsrec, hostSplit)

    private fun readIntPref(key: String, default: Int, validRange: IntRange): Int {
        val raw = prefs.all[key]
        val parsed = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
        return if (parsed != null && parsed in validRange) parsed else default
    }

    companion object {
        const val KEY_AUTOSTART = "autostart"
        const val KEY_IPV6 = "ipv6"
        const val KEY_SPLIT_POS = "split_pos"
        const val KEY_FAKE_ON = "fake_on"
        const val KEY_FAKE_TTL = "fake_ttl"
        const val KEY_BYPASS_MODE = "bypass_mode"
        const val KEY_DISORDER = "disorder"
        const val KEY_TLSREC = "tlsrec"
        const val KEY_HOST_SPLIT = "host_split"
        const val KEY_DNS_SERVER = "dns_server"
        const val KEY_ENCRYPTED_DNS = "encrypted_dns"
        const val KEY_EXCLUDED_APPS = "excluded_apps"
        const val KEY_ANNOUNCEMENTS = "announcements"
        const val KEY_AUTO_UPDATE_CHECK = "auto_update_check"
        const val KEY_AUTO_DOWNLOAD = "auto_download"
        const val KEY_INCLUDE_PRERELEASES = "include_prereleases"
        private const val KEY_AUTO_ONCE = "auto_once"

        /** v0.7.0 puts everyone on Auto, once. A mode chosen after that stays. */
        private fun autoOnce(prefs: SharedPreferences): SharedPreferences {
            if (!prefs.getBoolean(KEY_AUTO_ONCE, false)) {
                prefs.edit().putString(KEY_BYPASS_MODE, BypassProfile.AUTO).putBoolean(KEY_AUTO_ONCE, true).apply()
            }
            return prefs
        }
    }
}
