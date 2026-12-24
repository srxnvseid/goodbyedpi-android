package io.github.srxnvseid.goodbyedpi

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainStateTest {

    private class InMemoryPrefs : SharedPreferences {
        val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { map[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { map[key] = values }
            override fun putInt(key: String, value: Int) = apply { map[key] = value }
            override fun putLong(key: String, value: Long) = apply { map[key] = value }
            override fun putFloat(key: String, value: Float) = apply { map[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
            override fun remove(key: String) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    @Test
    fun crashes_add_up_until_a_long_run() {
        assertEquals(1, crashesInARow(0, 500L))
        assertEquals(3, crashesInARow(2, 500L))
        assertEquals(1, crashesInARow(3, DpiVpnService.STABLE_RUN_MS))
    }

    @Test
    fun offline_only_when_it_is_certain() {
        assertEquals(true, offlineFrom(emptyList()))
        assertEquals(false, offlineFrom(listOf(false, true)))
        assertEquals(null, offlineFrom(listOf(false)))
    }

    @Test
    fun warns_when_private_dns_on() {
        assertTrue(privateDnsWarning("hostname"))
        assertFalse(privateDnsWarning("opportunistic"))
        assertFalse(privateDnsWarning("off"))
        assertFalse(privateDnsWarning(null))
    }

    @Test
    fun settings_defaults_match_laptop() {
        val prefs = InMemoryPrefs()
        val settings = Settings(prefs)

        assertEquals(2, settings.splitPos)
        assertEquals(8, settings.fakeTtl)
        assertTrue(settings.fakeOn)
        assertTrue(settings.ipv6)
        assertFalse(settings.autostart)
        assertTrue(settings.autoUpdateCheck)
        assertFalse(settings.includePrereleases)
        assertEquals(BypassProfile.AUTO, settings.bypassMode)
        assertEquals(BypassProfile.STANDARD_PROFILE, settings.profile)
    }

    @Test
    fun customized_advanced_values_become_custom_mode() {
        val prefs = InMemoryPrefs()
        prefs.map["split_pos"] = "3"
        val settings = Settings(prefs)
        assertEquals(BypassProfile.CUSTOM, settings.bypassMode)
        assertEquals(3, settings.profile.splitPos)

        prefs.map["tlsrec"] = false
        assertFalse(settings.profile.tlsrec)
        assertEquals("9.9.9.9", Settings(prefs.also { it.map["dns_server"] = "quad9" }).dnsServer.ipv4)

        prefs.map["bypass_mode"] = BypassProfile.FAST
        assertEquals(BypassProfile.FAST, settings.bypassMode)
        assertFalse(settings.profile.fakeOn)
    }

    @Test
    fun settings_parses_string_advanced_prefs() {
        val prefs = InMemoryPrefs()
        prefs.map["split_pos"] = "1"
        prefs.map["fake_ttl"] = "6"
        prefs.map["fake_on"] = false
        val settings = Settings(prefs)

        assertEquals(1, settings.splitPos)
        assertEquals(6, settings.fakeTtl)
        assertFalse(settings.fakeOn)

        prefs.map["split_pos"] = "bad"
        prefs.map["fake_ttl"] = "0"
        assertEquals(LaptopConfig.SPLIT_POS, settings.splitPos)
        assertEquals(LaptopConfig.FAKE_TTL, settings.fakeTtl)
    }
}
