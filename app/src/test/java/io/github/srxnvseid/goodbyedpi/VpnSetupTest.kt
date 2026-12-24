package io.github.srxnvseid.goodbyedpi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnSetupTest {

    private class FakeVpnBuilder : VpnBuilderLike {
        val addresses = mutableListOf<Pair<String, Int>>()
        val routes = mutableListOf<Pair<String, Int>>()
        val dnsServers = mutableListOf<String>()
        val disallowedApps = mutableListOf<String>()
        var configuredMtu: Int = -1
        var sessionName: String? = null
        var metered: Boolean? = null

        override fun setSession(session: String) {
            sessionName = session
        }

        override fun setMtu(mtu: Int) {
            configuredMtu = mtu
        }

        override fun addAddress(address: String, prefixLength: Int) {
            addresses.add(address to prefixLength)
        }

        override fun addRoute(address: String, prefixLength: Int) {
            routes.add(address to prefixLength)
        }

        override fun addDnsServer(address: String) {
            dnsServers.add(address)
        }

        override fun addDisallowedApplication(packageName: String) {
            disallowedApps.add(packageName)
        }

        override fun setMetered(metered: Boolean) {
            this.metered = metered
        }
    }

    @Test
    fun vpn_excludes_own_package() {
        val fake = FakeVpnBuilder()
        configureBuilder(fake, ipv6 = true, own = "io.github.srxnvseid.goodbyedpi")

        assertTrue(fake.disallowedApps.contains("io.github.srxnvseid.goodbyedpi"))
        assertEquals(8500, fake.configuredMtu)
        assertTrue(fake.addresses.contains("10.10.10.10" to 32))
        assertTrue(fake.addresses.contains("fd00::1" to 128))
        assertTrue(fake.routes.contains("0.0.0.0" to 0))
        assertTrue(fake.routes.contains("::" to 0))
        assertTrue(fake.dnsServers.contains("10.10.10.53"))
        assertTrue(fake.dnsServers.contains("fd00::53"))
    }

    @Test
    fun vpn_excludes_chosen_apps_and_itself_once() {
        val fake = FakeVpnBuilder()
        val own = "io.github.srxnvseid.goodbyedpi"
        configureBuilder(fake, ipv6 = true, own = own, excludedApps = setOf("com.example.game", own))
        assertEquals(listOf(own, "com.example.game"), fake.disallowedApps)
    }

    @Test
    fun vpn_is_not_metered() {
        val fake = FakeVpnBuilder()
        configureBuilder(fake, ipv6 = true, own = "io.github.srxnvseid.goodbyedpi")
        assertEquals(false, fake.metered)
    }

    @Test
    fun vpn_ipv4_only_omits_ipv6_dns() {
        val fake = FakeVpnBuilder()
        configureBuilder(fake, ipv6 = false, own = "io.github.srxnvseid.goodbyedpi")

        assertTrue(fake.dnsServers.contains("10.10.10.53"))
        assertTrue(!fake.dnsServers.contains("fd00::53"))
    }

    @Test
    fun tunnel_yaml_has_port() {
        val yaml = buildTunnelYaml(10808)

        assertTrue(yaml.contains("mtu: 8500"))
        assertTrue(yaml.contains("address: 127.0.0.1"))
        assertTrue(yaml.contains("port: 10808"))
        assertTrue(yaml.contains("udp: 'udp'"))
    }

    @Test
    fun service_action_handles_always_on_vpn() {
        assertEquals(ServiceAction.START, resolveServiceAction(DpiVpnService.ACTION_START))
        assertEquals(ServiceAction.START, resolveServiceAction("android.net.VpnService"))
        assertEquals(ServiceAction.START, resolveServiceAction(null))
        assertEquals(ServiceAction.STOP, resolveServiceAction(DpiVpnService.ACTION_STOP))
        assertEquals(ServiceAction.IGNORE, resolveServiceAction("io.github.srxnvseid.goodbyedpi.UNKNOWN"))
    }
}
