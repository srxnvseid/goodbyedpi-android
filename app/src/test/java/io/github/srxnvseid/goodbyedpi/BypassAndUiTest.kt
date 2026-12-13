package io.github.srxnvseid.goodbyedpi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class BypassAndUiTest {

    @Test
    fun presets_resolve() {
        assertEquals(BypassProfile.STANDARD_PROFILE, BypassProfile.resolve(null, 9, false, 3))
        assertEquals(BypassProfile.STANDARD_PROFILE, BypassProfile.resolve("unknown", 9, false, 3))
        val fast = BypassProfile.resolve(BypassProfile.FAST, 9, true, 3)
        assertFalse(fast.fakeOn)
        assertEquals(LaptopConfig.SPLIT_POS, fast.splitPos)
        val custom = BypassProfile.resolve(BypassProfile.CUSTOM, 9, false, 3)
        assertEquals(BypassProfile(BypassProfile.CUSTOM, 9, false, 3), custom)
        assertEquals(1, BypassProfile.resolve(BypassProfile.ALTERNATIVE, 9, false, 3).splitPos)
    }

    @Test
    fun display_state_shows_starting_while_pending() {
        assertEquals(VpnState.STARTING, displayState(VpnState.OFF, pendingStart = true))
        assertEquals(VpnState.OFF, displayState(VpnState.OFF, pendingStart = false))
        assertEquals(VpnState.ON, displayState(VpnState.ON, pendingStart = true))
        assertEquals(VpnState.STARTING, displayState(VpnState.STARTING, pendingStart = false))
    }

    @Test
    fun formats_numbers() {
        assertEquals("00:00", formatUptime(0))
        assertEquals("01:05", formatUptime(65_000))
        assertEquals("1:00:01", formatUptime(3_601_000))
        assertEquals("00:00", formatUptime(-5))
        assertEquals("7.4 MB", formatMegabytes(7_759_462))
        assertEquals(500, progressPermille(50, 100))
        assertEquals(0, progressPermille(50, 0))
        assertEquals(1000, progressPermille(200, 100))
    }

    @Test
    fun ipv6_needs_global_address_and_route() {
        val global = InetAddress.getByName("2a02:6b8::feed:ff")
        val ula = InetAddress.getByName("fd00::1")
        val linkLocal = InetAddress.getByName("fe80::1")
        val v4 = InetAddress.getByName("192.168.1.5")
        assertTrue(hasUsableIpv6(listOf(v4, global), true))
        assertFalse(hasUsableIpv6(listOf(v4, global), false))
        assertFalse(hasUsableIpv6(listOf(v4, ula, linkLocal), true))
        assertFalse(hasUsableIpv6(listOf(v4), true))
    }
}
