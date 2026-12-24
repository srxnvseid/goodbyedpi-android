package io.github.srxnvseid.goodbyedpi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.text.InputType
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.srxnvseid.goodbyedpi.update.UpdateChecker
import io.github.srxnvseid.goodbyedpi.update.UpdatePolicy
import io.github.srxnvseid.goodbyedpi.update.UpdatePrefs
import io.github.srxnvseid.goodbyedpi.update.UpdateScheduler
import java.lang.ref.WeakReference

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        applyEdgeToEdge(findViewById(R.id.settingsRoot), findViewById(R.id.settingsContainer))

        val toolbar = findViewById<MaterialToolbar>(R.id.settingsToolbar)
        toolbar.title = getString(R.string.settings_title)
        toolbar.setNavigationOnClickListener { finish() }

        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(R.id.settingsContainer, SettingsFragment())
                .commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.settings, rootKey)
            val ctx = requireContext()

            findPreference<Preference>("qs_tile")?.setOnPreferenceClickListener {
                activity?.let { QuickTile.request(it) }
                true
            }

            findPreference<Preference>("always_on_vpn")?.setOnPreferenceClickListener {
                try {
                    startActivity(Intent(AndroidSettings.ACTION_VPN_SETTINGS))
                } catch (_: Exception) {
                }
                true
            }

            configureNumericPref(Settings.KEY_SPLIT_POS)
            configureNumericPref(Settings.KEY_FAKE_TTL)

            // Bypass preset: show the plain-language description as the summary.
            findPreference<ListPreference>(Settings.KEY_BYPASS_MODE)?.let { pref ->
                pref.value = Settings(ctx).bypassMode
                pref.summary = bypassSummary(pref.value)
                pref.setOnPreferenceChangeListener { p, newValue ->
                    p.summary = bypassSummary(newValue as String)
                    updateAdvancedEnabled(newValue)
                    view?.post { findPreference<Preference>("engine_info")?.summary = engineSummary() }
                    true
                }
                updateAdvancedEnabled(pref.value)
            }

            findPreference<Preference>("diagnostics")?.setOnPreferenceClickListener {
                showReport()
                true
            }

            findPreference<ListPreference>(Settings.KEY_DNS_SERVER)?.let { pref ->
                pref.summaryProvider = Preference.SummaryProvider<ListPreference> { p ->
                    getString(R.string.pref_dns_summary_format, p.entry ?: "", DnsServer.byId(p.value).label)
                }
                pref.setOnPreferenceChangeListener { _, _ ->
                    view?.post { findPreference<Preference>("engine_info")?.summary = engineSummary() }
                    true
                }
            }

            findPreference<MultiSelectListPreference>(Settings.KEY_EXCLUDED_APPS)?.let { pref ->
                val pm = ctx.packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val apps = pm.queryIntentActivities(launcher, 0)
                    .filter { it.activityInfo.packageName != ctx.packageName }
                    .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                    .toList()
                    .sortedBy { it.second.lowercase() }
                pref.entryValues = apps.map { it.first }.toTypedArray()
                pref.entries = apps.map { it.second }.toTypedArray()
                pref.summaryProvider = Preference.SummaryProvider<MultiSelectListPreference> { p ->
                    val names = apps.filter { it.first in p.values }.joinToString { it.second }
                    names.ifEmpty { getString(R.string.pref_excluded_apps_summary) }
                }
            }

            findPreference<Preference>("updates_open")?.setOnPreferenceClickListener {
                startActivity(Intent(ctx, UpdatesActivity::class.java))
                true
            }
            for (key in listOf(Settings.KEY_AUTO_UPDATE_CHECK, Settings.KEY_ANNOUNCEMENTS)) {
                findPreference<SwitchPreferenceCompat>(key)?.setOnPreferenceChangeListener { _, _ ->
                    // The new value is stored after this returns.
                    val app = ctx.applicationContext
                    view?.post { UpdateScheduler.sync(app) }
                    true
                }
            }
            findPreference<SwitchPreferenceCompat>(Settings.KEY_INCLUDE_PRERELEASES)
                ?.setOnPreferenceChangeListener { _, _ ->
                    // Re-evaluate the "latest" release with the new channel on the next tick.
                    val app = ctx.applicationContext
                    val ref = WeakReference(this)
                    UpdatePrefs(app).lastCheckMs = 0L
                    UpdatePrefs(app).lastProbeMs = 0L
                    view?.post {
                        UpdateChecker.checkInBackgroundIfDue(app) {
                            ref.get()?.activity?.runOnUiThread { ref.get()?.renderUpdateRow() }
                        }
                    }
                    true
                }

            linkPref("about_developer", Links.GITHUB)
            linkPref("about_github", Links.GITHUB)
            linkPref("about_linkedin", Links.LINKEDIN)
            linkPref("about_source", Links.REPO)
            linkPref("about_credits", Links.CREDITS)

            findPreference<Preference>("about_version")?.apply {
                summary = getString(R.string.version_tag_format, appVersionName(ctx))
                setOnPreferenceClickListener {
                    startActivity(Intent(ctx, UpdatesActivity::class.java))
                    true
                }
            }
            findPreference<Preference>("engine_info")?.summary = engineSummary()
        }

        override fun onCreateRecyclerView(
            inflater: LayoutInflater,
            parent: ViewGroup,
            savedInstanceState: Bundle?
        ): RecyclerView {
            val rv = super.onCreateRecyclerView(inflater, parent, savedInstanceState)
            rv.addItemDecoration(PreferenceCardDecoration(requireContext()))
            rv.clipToPadding = false
            return rv
        }

        override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            setDivider(null)
        }

        override fun onResume() {
            super.onResume()
            renderUpdateRow()
            findPreference<Preference>("engine_info")?.summary = engineSummary()
        }

        fun renderUpdateRow() {
            val ctx = context ?: return
            val current = appVersionName(ctx)
            val latest = UpdatePrefs(ctx).latestAvailableTag
            val status = if (UpdatePolicy.hasUpdate(latest, current)) {
                getString(R.string.update_available_format, latest)
            } else {
                getString(R.string.status_up_to_date)
            }
            findPreference<Preference>("updates_open")?.summary =
                getString(R.string.version_tag_format, current) + " · " + status
        }

        /** The text is shown before it goes anywhere; the user chooses where. */
        private fun showReport() {
            val ctx = context ?: return
            val text = Diagnostics.report(ctx)
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.pref_diagnostics)
                .setMessage(text)
                .setPositiveButton(R.string.share) { _, _ ->
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    startActivity(Intent.createChooser(send, null))
                }
                .setNeutralButton(R.string.copy) { _, _ ->
                    ctx.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("GoodbyeDPI", text))
                }
                .setNegativeButton(R.string.close, null)
                .show()
        }

        private fun bypassSummary(mode: String?): String = getString(
            when (mode) {
                BypassProfile.AUTO -> R.string.bypass_auto_desc
                BypassProfile.FAST -> R.string.bypass_fast_desc
                BypassProfile.ALTERNATIVE -> R.string.bypass_alternative_desc
                BypassProfile.CLASSIC -> R.string.bypass_classic_desc
                BypassProfile.CUSTOM -> R.string.bypass_custom_desc
                else -> R.string.bypass_standard_desc
            }
        )

        private fun updateAdvancedEnabled(mode: String?) {
            val custom = mode == BypassProfile.CUSTOM
            for (key in listOf(
                Settings.KEY_SPLIT_POS, Settings.KEY_FAKE_ON, Settings.KEY_FAKE_TTL,
                Settings.KEY_DISORDER, Settings.KEY_TLSREC, Settings.KEY_HOST_SPLIT
            )) {
                findPreference<Preference>(key)?.isEnabled = custom
            }
        }

        private fun engineSummary(): String {
            val settings = Settings(requireContext())
            val p = DpiVpnService.activeProfile ?: settings.profile
            val parts = ArrayList<String>()
            if (settings.bypassMode == BypassProfile.AUTO) {
                parts.add(
                    getString(R.string.bypass_auto) + ": " + getString(
                        when (p.mode) {
                            BypassProfile.FAST -> R.string.bypass_fast
                            BypassProfile.ALTERNATIVE -> R.string.bypass_alternative
                            BypassProfile.CLASSIC -> R.string.bypass_classic
                            else -> R.string.bypass_standard
                        }
                    )
                )
            }
            parts.add(
                if (p.hostSplit) getString(R.string.engine_host_split)
                else getString(R.string.engine_split_format, p.splitPos)
            )
            if (p.tlsrec) parts.add(getString(R.string.engine_tlsrec))
            if (p.disorder) parts.add(getString(R.string.engine_disorder))
            parts.add(
                if (p.fakeOn) getString(R.string.engine_fake_ttl_format, p.fakeTtl)
                else getString(R.string.engine_fake_off)
            )
            if (p.vary) parts.add(getString(R.string.engine_vary))
            if (settings.encryptedDns) parts.add(getString(R.string.pref_encrypted_dns))
            parts.add("DNS " + settings.dnsServer.label)
            parts.add(getString(R.string.engine_quic))
            return parts.joinToString(" · ")
        }

        private fun linkPref(key: String, url: String) {
            findPreference<Preference>(key)?.setOnPreferenceClickListener {
                openUrl(requireContext(), url)
                true
            }
        }

        private fun configureNumericPref(key: String) {
            findPreference<EditTextPreference>(key)?.setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_NUMBER
            }
        }
    }
}
