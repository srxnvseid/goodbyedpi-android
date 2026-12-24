package io.github.srxnvseid.goodbyedpi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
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
import androidx.core.content.ContextCompat
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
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

/** Crashes in a row, counting the one that just happened; a long good run starts over. */
fun crashesInARow(previous: Int, ranMs: Long): Int =
    if (ranMs >= DpiVpnService.STABLE_RUN_MS) 1 else previous + 1

/**
 * Whether the phone is offline, from the real networks (true = Android confirmed
 * internet there). Null when only a test can tell: some networks block Android's
 * own check while sites still open.
 */
fun offlineFrom(networks: Collection<Boolean>): Boolean? = when {
    networks.isEmpty() -> true
    networks.any { it } -> false
    else -> null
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
    /** The real networks, and whether Android confirmed internet on each. */
    private val networks = ConcurrentHashMap<Network, Boolean>()
    /** Only the newest online check counts. */
    private val onlineRound = AtomicInteger()
    private val recovering = AtomicBoolean(false)
    private var crashes = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (resolveServiceAction(intent?.action)) {
            ServiceAction.STOP -> {
                stopping.set(true)
                setWanted(false)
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
        setWanted(false)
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
            crashes = 0
            startWithRetries()
        }
    }

    /** Call with [lock] held, on the control thread. */
    private fun startWithRetries() {
        for (attempt in 1..START_ATTEMPTS) {
            setState(VpnState.STARTING)
            requestTileUpdate()
            if (startOnce()) {
                if (!stopping.get()) setWanted(true)
                getSystemService(NotificationManager::class.java)?.cancel(FAILED_NOTIF_ID)
                return
            }
            cleanupLocked()
            // Without the VPN permission only the user can help.
            if (stopping.get() || attempt == START_ATTEMPTS || prepare(this) != null) break
            DiagLog.add("trying to start again")
            pauseUnlessStopped(1000L * attempt)
        }
        giveUp()
    }

    private fun giveUp() {
        if (!stopping.get()) {
            setWanted(false)
            notifyFailed()
        }
        setRunning(false)
        requestTileUpdate()
        stopForegroundCompat()
        stopSelf()
    }

    /** The engine or the tunnel ended without being asked to: start again. */
    private fun recover() {
        synchronized(lock) {
            val wasRunning = running.getAndSet(false)
            recovering.set(false)
            if (!wasRunning || stopping.get()) return
            crashes = crashesInARow(crashes, System.currentTimeMillis() - startedAt.get())
            DiagLog.add("the engine stopped by itself ($crashes in a row)")
            cleanupLocked()
            if (crashes <= MAX_CRASHES) startWithRetries() else giveUp()
        }
    }

    private fun pauseUnlessStopped(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until && !stopping.get()) {
            Thread.sleep(50L)
        }
    }

    /** One try. On false the caller cleans up. */
    private fun startOnce(): Boolean {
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

        // Another program may own the port: then it answers, but our engine is gone.
        if (!waitForPort(port, 3000L) || !eThread.isAlive || stopping.get()) {
            DiagLog.add("engine did not start")
            Log.e(TAG, "Engine failed to bind port $port within 3s (or stopped)")
            return false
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
            return false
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

        offlineValue.set(network == null)
        setRunning(true)
        showOnNotification()
        startUpdateProbe()
        requestTileUpdate()
        tunedNetwork = network
        tuner = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "gdpi-tune") }
        scheduleTune(0L, firstRun = true)
        watchNetworks()
        // It may have ended before it counted as running.
        if (!eThread.isAlive) onNativeThreadExited()
        return true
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
            override fun onAvailable(network: Network) {
                networks.putIfAbsent(network, false)
                changed()
            }

            override fun onLost(network: Network) {
                networks.remove(network)
                changed()
            }

            /** Android may move to a new network only once it has checked it. */
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val ok = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (networks.put(network, ok) != ok) changed()
            }

            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) = changed()

            private fun changed() {
                if (!running.get()) return
                pushSystemDns()
                // Addresses arrive in several steps; look once they have settled.
                scheduleTune(1500L, firstRun = false)
                val round = onlineRound.incrementAndGet()
                when (val offline = offlineFrom(networks.values)) {
                    null -> scheduleOnlineCheck(round, 1500L)
                    else -> setOffline(offline)
                }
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

    /** For a network that Android has not confirmed: try real sites, again every 30 s while none opens. */
    private fun scheduleOnlineCheck(round: Int, delayMs: Long) {
        try {
            tuner?.schedule({
                try {
                    val profile = activeProfileValue.get()
                    if (round != onlineRound.get() || !running.get() || profile == null) return@schedule
                    val dns = Settings(this).dnsServer
                    val opened = inParallel(SELF_TEST_HOSTS) { h ->
                        NetworkHealth.opens(LaptopConfig.SOCKS_PORT, h, NetworkHealth.resolve(h, doh, dns), trial = profile)
                    }.any { it }
                    if (round != onlineRound.get() || !running.get()) return@schedule
                    setOffline(!opened)
                    if (!opened) scheduleOnlineCheck(round, 30_000L)
                } catch (e: Throwable) {
                    Log.w(TAG, "online check failed", e)
                }
            }, delayMs, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }

    private fun setOffline(value: Boolean) {
        if (!running.get() || offlineValue.getAndSet(value) == value) return
        DiagLog.add(if (value) "no internet" else "internet is back")
        showOnNotification()
        if (!value) {
            // Tests made without internet said nothing about this network.
            tunedNetwork = null
            scheduleTune(1500L, firstRun = false)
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
        if (running.get() && !stopping.get() && recovering.compareAndSet(false, true)) {
            try {
                ctrlExecutor.execute { recover() }
            } catch (_: Exception) {
                recovering.set(false)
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
     * update notification arrives soon after it is published. Uses the
     * small releases feed, so it costs almost no data and no API quota.
     */
    private fun startUpdateProbe() {
        if (updateProbe != null) return
        val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "gdpi-update-probe") }
        updateProbe = exec
        val app = applicationContext
        exec.scheduleWithFixedDelay({
            try {
                io.github.srxnvseid.goodbyedpi.update.UpdateChecker.periodic(app)
            } catch (_: Throwable) {
            }
        }, 30_000L, io.github.srxnvseid.goodbyedpi.update.UpdatePolicy.VPN_PROBE_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }

    private fun cleanupLocked() {
        unwatchNetworks()
        networks.clear()
        onlineRound.incrementAndGet()
        offlineValue.set(false)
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
            // A stop request to an engine that already ended would stop the next one.
            if (e.isAlive) Native.engineStop()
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
                getString(
                    when {
                        on && offlineValue.get() -> R.string.subtitle_offline
                        compat -> R.string.notif_compat_mode
                        else -> R.string.notif_tap_to_open
                    }
                )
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

    /** Protection is off although the user wants it on: say so. */
    private fun notifyFailed() {
        try {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        FAILED_CHANNEL_ID, getString(R.string.failed_channel_name), NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
            }
            val open = PendingIntent.getActivity(
                this, 3, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val text = getString(R.string.failed_text)
            nm.notify(
                FAILED_NOTIF_ID,
                NotificationCompat.Builder(this, FAILED_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_mark)
                    .setContentTitle(getString(R.string.failed_title))
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .setContentIntent(open)
                    .build()
            )
        } catch (e: Exception) {
            Log.w(TAG, "cannot show the failure", e)
        }
    }

    private fun setWanted(value: Boolean) =
        statePrefs(this).edit().putBoolean(KEY_WANTED, value).apply()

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
        private const val FAILED_CHANNEL_ID = "gdpi_problems"
        private const val FAILED_NOTIF_ID = 2
        private const val START_ATTEMPTS = 3
        private const val MAX_CRASHES = 3
        const val STABLE_RUN_MS = 60_000L
        private const val KEY_WANTED = "wanted"

        private fun statePrefs(context: Context) =
            context.getSharedPreferences("vpn_state", Context.MODE_PRIVATE)

        /** Protection was on and nobody turned it off; an app update only killed the process. */
        fun wasOn(context: Context): Boolean = statePrefs(context).getBoolean(KEY_WANTED, false)

        /** Start from the background, if the user has already allowed the VPN. */
        fun startIfAllowed(context: Context) {
            if (VpnService.prepare(context) != null) return
            try {
                ContextCompat.startForegroundService(
                    context, Intent(context, DpiVpnService::class.java).setAction(ACTION_START)
                )
            } catch (e: Exception) {
                Log.w(TAG, "cannot start from the background", e)
            }
        }

        const val ACTION_START = "io.github.srxnvseid.goodbyedpi.START"
        const val ACTION_STOP = "io.github.srxnvseid.goodbyedpi.STOP"

        private val running = AtomicBoolean(false)
        private val state = AtomicReference(VpnState.OFF)
        private val startedAt = AtomicLong(0L)
        private val fakeStateValue = AtomicReference(FakeState.ACTIVE)
        private val SELF_TEST_HOSTS = listOf("www.google.com", "www.cloudflare.com", "www.wikipedia.org")

        private val activeProfileValue = AtomicReference<BypassProfile?>(null)
        private val decoyOff = AtomicBoolean(false)
        private val offlineValue = AtomicBoolean(false)

        /** Protection is on, but the phone has no internet. */
        val isOffline: Boolean
            get() = offlineValue.get()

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
