package io.github.srxnvseid.goodbyedpi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.app.NotificationCompat
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

interface VpnBuilderLike {
    fun setSession(session: String)
    fun setMtu(mtu: Int)
    fun addAddress(address: String, prefixLength: Int)
    fun addRoute(address: String, prefixLength: Int)
    fun addDnsServer(address: String)
    fun addDisallowedApplication(packageName: String)
}

fun buildTunnelYaml(port: Int): String = buildString {
    appendLine("tunnel:")
    appendLine("  mtu: ${LaptopConfig.VPN_MTU}")
    appendLine("socks5:")
    appendLine("  port: $port")
    appendLine("  address: 127.0.0.1")
    appendLine("  udp: 'udp'")
}

fun configureBuilder(b: VpnBuilderLike, ipv6: Boolean, own: String) {
    b.setSession("GoodbyeDPI")
    b.setMtu(LaptopConfig.VPN_MTU)
    b.addAddress(LaptopConfig.VPN_ADDR4, LaptopConfig.VPN_PREFIX4)
    b.addRoute("0.0.0.0", 0)
    b.addDnsServer(LaptopConfig.VDNS4)
    if (ipv6) {
        b.addAddress(LaptopConfig.VPN_ADDR6, LaptopConfig.VPN_PREFIX6)
        b.addRoute("::", 0)
        b.addDnsServer(LaptopConfig.VDNS6)
    }
    b.addDisallowedApplication(own)
}

class DpiVpnService : VpnService() {

    private val lock = Any()
    private var tunInterface: ParcelFileDescriptor? = null
    private var engineThread: Thread? = null
    private var tunnelThread: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                startVpn()
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    private fun startVpn() {
        synchronized(lock) {
            if (running.get()) {
                return
            }

            startForegroundCompat()

            val settings = Settings(this)
            val port = LaptopConfig.SOCKS_PORT
            val splitPos = settings.splitPos
            val fakeOn = settings.fakeOn
            val fakeTtl = settings.fakeTtl
            val ipv6 = settings.ipv6

            val eThread = Thread({
                val rc = Native.engineRun(port, splitPos, fakeOn, fakeTtl, ipv6)
                Log.i(TAG, "engineRun exited with $rc")
            }, "gdpi-engine")
            engineThread = eThread
            eThread.start()

            if (!waitForPort(port, 3000L)) {
                Log.e(TAG, "Engine failed to bind port $port within 3s")
                cleanupLocked()
                stopForegroundCompat()
                stopSelf()
                return
            }

            val builder = Builder()
            configureBuilder(RealVpnBuilder(builder), ipv6 = ipv6, own = packageName)
            val tun = builder.establish()
            if (tun == null) {
                Log.e(TAG, "VpnService.Builder.establish() returned null")
                cleanupLocked()
                stopForegroundCompat()
                stopSelf()
                return
            }
            tunInterface = tun

            val yaml = buildTunnelYaml(port)
            val fd = tun.fd
            val tThread = Thread({
                val rc = Native.tunnelRun(yaml, fd)
                Log.i(TAG, "tunnelRun exited with $rc")
            }, "gdpi-tunnel")
            tunnelThread = tThread
            tThread.start()

            setRunning(true)
            requestTileUpdate()
        }
    }

    private fun stopVpn() {
        synchronized(lock) {
            cleanupLocked()
            setRunning(false)
            requestTileUpdate()
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun cleanupLocked() {
        // Stop in reverse order: tunnel -> tun fd -> engine
        tunnelThread?.let { t ->
            Native.tunnelStop()
            try {
                t.join(3000L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        tunnelThread = null

        tunInterface?.let {
            try {
                it.close()
            } catch (_: Exception) {
            }
        }
        tunInterface = null

        engineThread?.let { e ->
            Native.engineStop()
            try {
                e.join(3000L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        engineThread = null
    }

    private fun requestTileUpdate() {
        try {
            TileService.requestListeningState(
                this,
                ComponentName(this, ToggleTileService::class.java)
            )
        } catch (_: Exception) {
        }
    }

    private fun waitForPort(port: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 150)
                    return true
                }
            } catch (_: Exception) {
                try {
                    Thread.sleep(50L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return false
    }

    private fun startForegroundCompat() {
        ensureNotificationChannel()
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.status_on))
            .setSmallIcon(R.drawable.ic_shield)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.app_name),
                    NotificationManager.IMPORTANCE_LOW
                )
                nm.createNotificationChannel(ch)
            }
        }
    }

    private class RealVpnBuilder(private val delegate: VpnService.Builder) : VpnBuilderLike {
        override fun setSession(session: String) {
            delegate.setSession(session)
        }

        override fun setMtu(mtu: Int) {
            delegate.setMtu(mtu)
        }

        override fun addAddress(address: String, prefixLength: Int) {
            delegate.addAddress(address, prefixLength)
        }

        override fun addRoute(address: String, prefixLength: Int) {
            delegate.addRoute(address, prefixLength)
        }

        override fun addDnsServer(address: String) {
            delegate.addDnsServer(address)
        }

        override fun addDisallowedApplication(packageName: String) {
            delegate.addDisallowedApplication(packageName)
        }
    }

    companion object {
        private const val TAG = "DpiVpnService"
        private const val CHANNEL_ID = "gdpi_vpn"
        private const val NOTIF_ID = 1

        const val ACTION_START = "io.github.srxnvseid.goodbyedpi.START"
        const val ACTION_STOP = "io.github.srxnvseid.goodbyedpi.STOP"

        private val running = AtomicBoolean(false)
        private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()

        val isRunning: Boolean
            get() = running.get()

        fun addStateListener(listener: (Boolean) -> Unit) {
            listeners.add(listener)
        }

        fun removeStateListener(listener: (Boolean) -> Unit) {
            listeners.remove(listener)
        }

        private fun setRunning(value: Boolean) {
            running.set(value)
            for (l in listeners) {
                l(value)
            }
        }
    }
}
