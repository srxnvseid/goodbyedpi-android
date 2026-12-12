package io.github.srxnvseid.goodbyedpi

import android.content.Intent
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.text.InputType
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.appbar.MaterialToolbar

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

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

            findPreference<Preference>("always_on_vpn")?.setOnPreferenceClickListener {
                try {
                    startActivity(Intent(AndroidSettings.ACTION_VPN_SETTINGS))
                } catch (_: Exception) {
                }
                true
            }

            configureNumericPref(Settings.KEY_SPLIT_POS)
            configureNumericPref(Settings.KEY_FAKE_TTL)

            linkPref("about_developer", Links.GITHUB)
            linkPref("about_github", Links.GITHUB)
            linkPref("about_linkedin", Links.LINKEDIN)
            linkPref("about_source", Links.REPO)
            linkPref("about_credits", Links.CREDITS)

            findPreference<Preference>("about_version")?.summary =
                appVersionName(requireContext())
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
