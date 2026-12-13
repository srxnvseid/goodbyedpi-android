package io.github.srxnvseid.goodbyedpi

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet6Address
import java.net.InetAddress

/**
 * True when at least one address is a routable (global) IPv6 address and the
 * network has an IPv6 default route.
 */
fun hasUsableIpv6(addresses: List<InetAddress>, hasIpv6DefaultRoute: Boolean): Boolean {
    if (!hasIpv6DefaultRoute) {
        return false
    }
    return addresses.any { addr ->
        addr is Inet6Address &&
            !addr.isLoopbackAddress &&
            !addr.isLinkLocalAddress &&
            !addr.isSiteLocalAddress &&
            !addr.isAnyLocalAddress &&
            !addr.isMulticastAddress &&
            (addr.address[0].toInt() and 0xFE) != 0xFC // not ULA fc00::/7
    }
}

object NetworkCheck {
    /**
     * Decide whether the tunnel should carry IPv6. Turning IPv6 on when the real
     * network has none makes apps try IPv6 first and wait before falling back,
     * which feels like slow or broken sites. Returns [userWantsIpv6] when the
     * network cannot be inspected.
     */
    fun effectiveIpv6(context: Context, userWantsIpv6: Boolean): Boolean {
        if (!userWantsIpv6) {
            return false
        }
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val network = cm.activeNetwork ?: return true
            val caps = cm.getNetworkCapabilities(network)
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return true
            }
            val lp = cm.getLinkProperties(network) ?: return true
            val addrs = lp.linkAddresses.map { it.address }
            val v6Default = lp.routes.any { route ->
                route.isDefaultRoute && route.destination.address is Inet6Address
            }
            hasUsableIpv6(addrs, v6Default)
        } catch (_: Exception) {
            true
        }
    }
}
