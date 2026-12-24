package io.github.srxnvseid.goodbyedpi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.app.NotificationCompat
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** What the UI shows: OFF, STARTING (engine binding / tunnel coming up) or ON. */
enum class VpnState {
    OFF,
    STARTING,
    ON
}

enum class ServiceAction {
    START,
    STOP,
    IGNORE
}

fun resolveServiceAction(action: String?): ServiceAction = when (action) {
    DpiVpnService.ACTION_START,
    VpnService.SERVICE_INTERFACE,
    null -> ServiceAction.START
    DpiVpnService.ACTION_STOP -> ServiceAction.STOP
    else -> ServiceAction.IGNORE
}

interface VpnBuilderLike {
    fun setSession(session: String)
    fun setMtu(mtu: Int)
    fun addAddress(address: String, prefixLength: Int)
    fun addRoute(address: String, prefixLength: Int)
    fun addDnsServer(address: String)
    fun addDisallowedApplication(packageName: String)

    /** Let Android inherit metered/unmetered from the real network (API 29+). */
    fun setMetered(metered: Boolean) {}
}

fun buildTunnelYaml(port: Int): String = buildString {
    appendLine("tunnel:")
    appendLine("  mtu: ${LaptopConfig.VPN_MTU}")
    appendLine("socks5:")
    appendLine("  port: $port")
    appendLine("  address: 127.0.0.1")
    appendLine("  udp: 'udp'")
}

fun configureBuilder(
    b: VpnBuilderLike,
    ipv6: Boolean,
    own: String,
    excludedApps: Set<String> = emptySet()
) {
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
    (excludedApps - own).forEach { b.addDisallowedApplication(it) }
    // A VPN is "metered" by default on Android 10+, which makes Google apps,
    // Play Store and others hold back downloads and sync. Inherit from the
    // real network instead.
    b.setMetered(false)
}

class DpiVpnService : VpnService() {

    private val lock = Any()
    private val ctrlExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "gdpi-ctrl")
    }
    private val tunnelActive = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)

    private var tunInterface: ParcelFileDescriptor? = null
    private var engineThread: Thread? = null
    private var tunnelThread: Thread? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var dnsProxy: DnsProxy? = null
    private var tuner: ScheduledExecutorService? = null
    /** Goes up on every network change and stop: older checks give up. */
    private val tuneRound = AtomicInteger()
    @Volatile
    private var tunedNetwork: String? = null
    @Volatile
    private var updateProbe: ScheduledExecutorService? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (resolveServiceAction(intent?.action)) {
            ServiceAction.STOP -> {
                stopping.set(true)
                ctrlExecutor.execute { stopVpn() }
                START_NOT_STICKY
            }
            ServiceAction.START -> {
                stopping.set(false)
                startForegroundCompat()
                ctrlExecutor.execute { startVpn() }
                START_STICKY
            }
            ServiceAction.IGNORE -> START_NOT_STICKY
        }
    }

    override fun onRevoke() {
        stopping.set(true)
        ctrlExecutor.execute { stopVpn() }
        super.onRevoke()
    }

    override fun onDestroy() {
        stopping.set(true)
        ctrlExecutor.execute { stopVpn() }
        ctrlExecutor.shutdown()
        super.onDestroy()
    }

    private fun startVpn() {
        synchronized(lock) {
            if (running.get() || stopping.get()) {
                if (stopping.get()) {
                    stopForegroundCompat()
                    stopSelf()
                }
                return
            }

            setState(VpnState.STARTING)
            requestTileUpdate()

            val settings = Settings(this)
            val port = LaptopConfig.SOCKS_PORT
            val network = NetworkKey.current(this)
            val profile = startProfile(settings, network)
            val ipv6 = NetworkCheck.effectiveIpv6(this, settings.ipv6)

            val dns = settings.dnsServer
            val proxy = if (settings.encryptedDns) startDnsProxy(port) else null
            dnsProxy = proxy
            activeProfileValue.set(profile)
            DiagLog.add("start: mode ${settings.bypassMode}, using ${profile.mode}")

            val eThread = Thread({
                val rc = Native.engineRun(
                    port, profile.splitPos, profile.fakeOn, profile.fakeTtl, ipv6,
                    profile.disorder, profile.tlsrec, profile.hostSplit,
                    dns.ipv4, dns.port, dns.ipv6, dns.port,
                    profile.vary, proxy?.port ?: 0
                )
                Log.i(TAG, "engineRun exited with $rc")
                onNativeThreadExited()
            }, "gdpi-engine")
            engineThread = eThread
            eThread.start()

            if (!waitForPort(port, 3000L) || stopping.get()) {
                DiagLog.add("engine did not start")
                Log.e(TAG, "Engine failed to bind port $port within 3s (or stopped)")
                cleanupLocked()
                setRunning(false)
                requestTileUpdate()
                stopForegroundCompat()
                stopSelf()
                return
            }

            tryDecoyOnOldKernel(port)

            // DNS failover targets: the real network's resolvers (read before the
            // tunnel exists, so they are not our own virtual resolver).
            pushSystemDns()

            val builder = Builder()
            configureBuilder(RealVpnBuilder(builder), ipv6 = ipv6, own = packageName, excludedApps = settings.excludedApps)
            val tun = builder.establish()
            if (tun == null || stopping.get()) {
                DiagLog.add("Android refused the VPN")
                Log.e(TAG, "VpnService.Builder.establish() returned null (or stopped)")
                try {
                    tun?.close()
                } catch (_: Exception) {
                }
                cleanupLocked()
                setRunning(false)
                requestTileUpdate()
                stopForegroundCompat()
                stopSelf()
                return
            }
            tunInterface = tun

            val yaml = buildTunnelYaml(port)
            val fd = tun.fd
            val tThread = Thread({
                tunnelActive.set(true)
                try {
                    val rc = Native.tunnelRun(yaml, fd)
                    Log.i(TAG, "tunnelRun exited with $rc")
                } finally {
                    tunnelActive.set(false)
                    onNativeThreadExited()
                }
            }, "gdpi-tunnel")
            tunnelThread = tThread
            tThread.start()

            setRunning(true)
            showOnNotification()
            startUpdateProbe()
            requestTileUpdate()
            tunedNetwork = network
            tuner = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "gdpi-tune") }
            scheduleTune(0L, firstRun = true)
            watchNetworks()
        }
    }

    /**
     * Old kernels run the decoy on some phones and break it on others. Find out
     * with our own handshakes before the tunnel exists, so apps never see a
     * broken decoy. Offline, the guard decides from the first app connections.
     */
    private fun tryDecoyOnOldKernel(port: Int) {
        for (host in SELF_TEST_HOSTS) {
            if (stopping.get() || !Native.fakeOnTrial()) return
            val ips = NetworkHealth.resolve(host, doh, Settings(this).dnsServer)
            val ok = NetworkHealth.opens(port, host, ips, timeoutMs = 2000)
            Log.i(TAG, "old kernel, decoy trial $host: ${if (ok) "ok" else "failed"}")
        }
    }

    private fun pushSystemDns() {
        val list = NetworkHealth.systemDnsList(this)
        Log.i(TAG, "system DNS fallbacks: [$list]")
        try {
            Native.setSystemDns(list)
        } catch (e: Throwable) {
            Log.w(TAG, "setSystemDns failed", e)
        }
    }

    /**
     * Watches the real networks. Not the default-network callback: Android counts
     * our own tunnel as this app's default there and never reports a switch.
     */
    private fun watchNetworks() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            private val validated = HashMap<Network, Boolean>()

            override fun onAvailable(network: Network) = changed()

            override fun onLost(network: Network) {
                validated.remove(network)
                changed()
            }

            /** Android may move to a new network only once it has checked it. */
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val ok = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (validated.put(network, ok) != ok) changed()
            }

            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) = changed()

            private fun changed() {
                if (!running.get()) return
                pushSystemDns()
                // Addresses arrive in several steps; look once they have settled.
                scheduleTune(1500L, firstRun = false)
            }
        }
        try {
            val real = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(real, cb)
            netCallback = cb
        } catch (e: Exception) {
            Log.w(TAG, "cannot watch networks", e)
        }
    }

    private fun unwatchNetworks() {
        val cb = netCallback ?: return
        netCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    /** The profile to start with: in auto mode, what worked on this network before. */
    private fun startProfile(settings: Settings, network: String?): BypassProfile {
        if (settings.bypassMode != BypassProfile.AUTO) return settings.profile
        val known = network?.let { AutoMode.remembered(this, it) }
        return AutoMode.profile(known?.mode ?: AutoMode.CANDIDATES.first())
    }

    private fun startDnsProxy(port: Int): DnsProxy? = try {
        val client = DohClient(port)
        client.onUnreachable = { if (running.get()) Native.dnsPrimaryUnreachable() }
        DnsProxy(client).also {
            it.start()
            doh = client
        }
    } catch (e: Exception) {
        Log.w(TAG, "no local DNS proxy", e)
        DiagLog.add("encrypted DNS could not start: ${e.javaClass.simpleName}")
        null
    }

    private fun scheduleTune(delayMs: Long, firstRun: Boolean) {
        try {
            tuner?.schedule({
                try {
                    val network = NetworkKey.current(this)
                    if (firstRun || (network != null && network != tunedNetwork)) {
                        tunedNetwork = network
                        tune(tuneRound.incrementAndGet(), network, firstRun)
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "network check failed", e)
                    DiagLog.add("network check failed: ${e.javaClass.simpleName}")
                }
            }, delayMs, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }

    /**
     * Fit the engine to the current network, right after start and whenever the
     * phone moves to another one:
     *  1. Does the DNS upstream answer? If not, lookups go to the backups at once.
     *  2. Auto mode: which preset opens the most test sites?
     *  3. Other modes: does the decoy break handshakes here? It depends on the
     *     network device as well as the phone, so a new network needs a new
     *     check, and apps go without the decoy until it has passed.
     */
    private fun tune(round: Int, network: String?, firstRun: Boolean) {
        val settings = Settings(this)
        val auto = settings.bypassMode == BypassProfile.AUTO
        val start = startProfile(settings, network)
        fun stale() = round != tuneRound.get() || !running.get() || stopping.get()

        if (!firstRun) {
            DiagLog.add("network changed, checking again")
            applyProfile(start.copy(fakeOn = false))
            doh?.reset()
            Native.dnsForgetHealth()
        }
        val dns = settings.dnsServer
        val dnsOk = doh?.warmUp() ?: NetworkHealth.dnsReachable(dns.ipv4, dns.port)
        if (stale()) return
        if (!dnsOk) {
            DiagLog.add("first DNS choice did not answer")
            Native.dnsPrimaryUnreachable()
        }

        val hosts = if (auto) AutoMode.HOSTS else SELF_TEST_HOSTS
        val sites = inParallel(hosts) { it to NetworkHealth.resolve(it, doh, dns) }.toMap()
        fun score(p: BypassProfile): Int? {
            if (stale()) return null
            val n = inParallel(hosts) { h ->
                (1..2).any { !stale() && NetworkHealth.opens(LaptopConfig.SOCKS_PORT, h, sites[h].orEmpty(), trial = p) }
            }.count { it }
            if (stale()) return null
            DiagLog.add("test ${p.mode}${if (p.fakeOn) "" else " without decoy"}: $n of ${hosts.size} sites")
            return n
        }

        var decoyBroken = false
        val chosen = if (auto) {
            val known = network?.let { AutoMode.remembered(this, it) }
            val found = AutoMode.search(known, hosts.size, System.currentTimeMillis()) { score(AutoMode.profile(it)) }
            if (stale()) return
            if (found != null && network != null) AutoMode.remember(this, network, found)
            found?.let { AutoMode.profile(it.mode) } ?: start
        } else if (start.fakeOn && score(start) == 0) {
            val plain = start.copy(fakeOn = false)
            // Nothing opens without it either: offline, so keep it and let the guard watch.
            decoyBroken = (score(plain) ?: return) > 0
            if (decoyBroken) plain else start
        } else {
            start
        }
        if (stale()) return
        if (chosen != activeProfileValue.get()) applyProfile(chosen)
        decoyOff.set(decoyBroken)
        // The engine takes a new profile within 200 ms; its answer is stale before that.
        Thread.sleep(400L)
        if (stale()) return
        val fs = liveFakeState()
        doh?.retryEngine()
        DiagLog.add("using ${chosen.mode}, decoy ${Diagnostics.decoyText(fs)}")
        Log.i(TAG, "tuned: ${chosen.mode}, decoy $fs")
        fakeStateValue.set(fs)
        showOnNotification()
    }

    private fun applyProfile(p: BypassProfile) {
        activeProfileValue.set(p)
        Native.setProfile(p.splitPos, p.fakeOn, p.fakeTtl, p.disorder, p.tlsrec, p.hostSplit, p.vary)
    }

    private fun <A, B> inParallel(items: List<A>, block: (A) -> B): List<B> {
        val pool = Executors.newFixedThreadPool(items.size)
        try {
            return pool.invokeAll(items.map { Callable { block(it) } }).map { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun onNativeThreadExited() {
        if (running.get() && !stopping.get()) {
            stopping.set(true)
            try {
                ctrlExecutor.execute { stopVpn() }
            } catch (_: Exception) {
            }
        }
    }

    private fun stopVpn() {
        synchronized(lock) {
            stopping.set(true)
            cleanupLocked()
            setRunning(false)
            requestTileUpdate()
            stopForegroundCompat()
            stopSelf()
        }
    }

    /**
     * While protection is on, look for a new release every few minutes so the
     * "Update ready" notification arrives soon after it is published. Uses the
     * small releases feed, so it costs almost no data and no API quota.
     */
    private fun startUpdateProbe() {
        if (!Settings(this).autoUpdateCheck || updateProbe != null) return
        val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "gdpi-update-probe") }
        updateProbe = exec
        val app = applicationContext
        exec.scheduleWithFixedDelay({
            try {
                if (Settings(app).autoUpdateCheck) {
                    io.github.srxnvseid.goodbyedpi.update.UpdateChecker.probe(app, notify = true)
                }
            } catch (_: Throwable) {
            }
        }, 30_000L, io.github.srxnvseid.goodbyedpi.update.UpdatePolicy.VPN_PROBE_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }

    private fun cleanupLocked() {
        unwatchNetworks()
        tuneRound.incrementAndGet()
        tuner?.shutdownNow()
        tuner = null
        doh?.shutdown()
        doh = null
        dnsProxy?.stop()
        dnsProxy = null
        activeProfileValue.set(null)
        decoyOff.set(false)
        fakeStateValue.set(FakeState.ACTIVE)
        updateProbe?.shutdownNow()
        updateProbe = null

        // Stop in reverse order: tunnel -> tun fd -> engine
        tunnelThread?.let { t ->
            if (tunnelActive.get()) {
                Native.tunnelStop()
            }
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
        while (System.currentTimeMillis() < deadline && !stopping.get()) {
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

    private fun buildNotification(on: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, DpiVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val compat = on && fakeStateValue.get().isCompatibilityMode
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(if (on) R.string.status_on else R.string.status_starting))
            .setContentText(
                getString(if (compat) R.string.notif_compat_mode else R.string.notif_tap_to_open)
            )
            .setSmallIcon(R.drawable.ic_mark)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openIntent)
            .addAction(R.drawable.ic_power, getString(R.string.notif_action_turn_off), stopIntent)
        val since = startedAtMs
        if (on && since > 0) {
            builder.setWhen(since).setShowWhen(true).setUsesChronometer(true)
        }
        return builder.build()
    }

    private fun startForegroundCompat() {
        ensureNotificationChannel()
        val notif = buildNotification(on = running.get())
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

    /** Swap "Starting…" for "Protection is on" with a live timer and the Turn off button. */
    private fun showOnNotification() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIF_ID, buildNotification(on = true))
        } catch (_: Exception) {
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
            try {
                delegate.addDisallowedApplication(packageName)
            } catch (e: PackageManager.NameNotFoundException) {
                Log.i(TAG, "excluded app is not installed any more: $packageName")
            }
        }

        override fun setMetered(metered: Boolean) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                delegate.setMetered(metered)
            }
        }
    }

    companion object {
        private const val TAG = "DpiVpnService"
        private const val CHANNEL_ID = "gdpi_vpn"
        private const val NOTIF_ID = 1

        const val ACTION_START = "io.github.srxnvseid.goodbyedpi.START"
        const val ACTION_STOP = "io.github.srxnvseid.goodbyedpi.STOP"

        private val running = AtomicBoolean(false)
        private val state = AtomicReference(VpnState.OFF)
        private val startedAt = AtomicLong(0L)
        private val fakeStateValue = AtomicReference(FakeState.ACTIVE)
        private val SELF_TEST_HOSTS = listOf("www.google.com", "www.cloudflare.com", "www.wikipedia.org")

        private val activeProfileValue = AtomicReference<BypassProfile?>(null)
        private val decoyOff = AtomicBoolean(false)
        @Volatile
        private var doh: DohClient? = null

        /** What the running engine uses, or null when protection is off. */
        val activeProfile: BypassProfile?
            get() = activeProfileValue.get()

        fun liveFakeState(): FakeState =
            if (decoyOff.get()) FakeState.OFF_AUTO else FakeState.fromCode(Native.fakeState())

        fun dohStatus(): String {
            val c = doh ?: return "on"
            return "${c.server ?: "no server reached"}, ${c.answered} answered, ${c.failed} failed"
        }

        /** Decoy state of the running session (compatibility mode when switched off). */
        val fakeState: FakeState
            get() = fakeStateValue.get()
        private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()
        private val stateListeners = CopyOnWriteArraySet<(VpnState) -> Unit>()

        val isRunning: Boolean
            get() = running.get()

        /** OFF / STARTING / ON. [isRunning] stays the source of truth for ON. */
        val currentState: VpnState
            get() = state.get()

        /** Wall-clock time protection turned on, or 0 when off. */
        val startedAtMs: Long
            get() = startedAt.get()

        fun addStateChangeListener(listener: (VpnState) -> Unit) {
            stateListeners.add(listener)
        }

        fun removeStateChangeListener(listener: (VpnState) -> Unit) {
            stateListeners.remove(listener)
        }

        private fun setState(value: VpnState) {
            val previous = state.getAndSet(value)
            if (previous != value) {
                for (l in stateListeners) {
                    l(value)
                }
            }
        }

        fun addStateListener(listener: (Boolean) -> Unit) {
            listeners.add(listener)
        }

        fun removeStateListener(listener: (Boolean) -> Unit) {
            listeners.remove(listener)
        }

        private fun setRunning(value: Boolean) {
            running.set(value)
            startedAt.set(if (value) System.currentTimeMillis() else 0L)
            setState(if (value) VpnState.ON else VpnState.OFF)
            for (l in listeners) {
                l(value)
            }
        }
    }
}
