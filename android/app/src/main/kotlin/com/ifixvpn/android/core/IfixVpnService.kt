package com.ifixvpn.android.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.ifixvpn.android.BuildConfig
import com.ifixvpn.android.IfixApp
import com.ifixvpn.android.MainActivity
import com.ifixvpn.android.R
import com.ifixvpn.android.data.ServerItem
import kotlinx.coroutines.runBlocking

class IfixVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    private var core: XrayCore? = null
    private var currentLink: String = ""
    @Volatile private var stopping = false
    @Volatile private var pollerRun = false
    @Volatile private var pollerEpoch = 0
    @Volatile private var reconnecting = false
    @Volatile private var reconnectThread: Thread? = null
    /**
     * Bumped on EVERY onStartCommand action (start or stop). Background work (establish,
     * reconnect loop) captures the value and aborts silently when it goes stale, so a new
     * user request can never be fought by an older one. onStartCommand runs on the main
     * thread only, so the bump itself is race-free.
     */
    @Volatile private var generation = 0
    /** Serializes tunnel establishment so concurrent connects replace each other cleanly. */
    private val connectLock = Any()

    private val app get() = application as IfixApp
    private val repo get() = app.repo
    private val prefs get() = repo.prefs

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val gen = ++generation
        if (intent?.action == ACTION_STOP) {
            prefs.lastLink = ""          // manual stop: never resurrect via STICKY or boot
            reconnectThread?.interrupt()
            synchronized(connectLock) { release() }
            VpnState.set(Phase.IDLE); stopSelf(); return START_NOT_STICKY
        }
        // START_STICKY restart after process death delivers a null intent: fall back to
        // the encrypted last-link cache so the tunnel comes back on its own.
        val link = intent?.getStringExtra(EXTRA_LINK) ?: prefs.lastLink.ifBlank { null }
        if (link.isNullOrBlank()) {
            VpnState.set(Phase.ERROR, "سروری انتخاب نشده است"); stopSelf(); return START_NOT_STICKY
        }
        reconnectThread?.interrupt()     // a pending reconnect loop must not fight the new request
        startForegroundCompat()
        if (VpnState.status.value.phase != Phase.CONNECTED) VpnState.set(Phase.CONNECTING)
        val myGen = gen
        Thread { initialConnect(link, myGen) }.also { it.isDaemon = true }.start()
        return START_STICKY              // if the system kills us, restart and re-establish
    }

    /** Entry point for explicit connects. Failure here is terminal for this session. */
    private fun initialConnect(link: String, gen: Int) {
        try {
            establish(link, gen)
        } catch (e: Throwable) {
            if (gen != generation) return   // a newer request owns the state now
            synchronized(connectLock) { closeTunnel() }
            VpnState.set(Phase.ERROR, e.message ?: "اتصال ناموفق بود")
            stopSelf()
        }
    }

    /**
     * Builds the TUN + core for one link or throws. Fully serialized; a newer generation
     * always aborts and replaces the older one cleanly.
     *
     * IPv6: the TUN routes BOTH stacks (0.0.0.0/0 and ::/0). Without the IPv6 route the
     * phone's native IPv6 traffic would bypass the VPN entirely and leak the real IP.
     */
    private fun establish(link: String, gen: Int) = synchronized(connectLock) {
        if (gen != generation) throw StaleGeneration()
        closeTunnel()
        stopping = false
        currentLink = link

        val outbound = ShareLink.toOutbound(link)
        val config = XrayConfig.build(outbound)

        val b = Builder()
            .setSession(BuildConfig.APP_NAME)
            .setMtu(1500)
            .addAddress("10.10.14.1", 30)
            .addAddress("fdfe:dcba:9876::1", 126)     // IPv6 inside the tunnel — leak fix
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")
            .addDnsServer("2606:4700:4700::1111")
            .setBlocking(false)
        // Our own traffic (API calls, core sockets) must bypass the tunnel to avoid loops.
        b.addDisallowedApplication(packageName)
        // Split tunneling: chosen apps bypass the VPN.
        for (pkg in prefs.splitApps) {
            try { b.addDisallowedApplication(pkg) } catch (_: PackageManager.NameNotFoundException) { }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) b.setMetered(false)

        val pfd = b.establish() ?: throw IllegalStateException("دسترسی VPN داده نشد")
        if (gen != generation) { try { pfd.close() } catch (_: Throwable) {}; throw StaleGeneration() }
        tun = pfd

        val c = XrayCore(this) { onCoreDropped() }
        core = c
        c.start(config, pfd.fd)
        VpnState.set(Phase.CONNECTED)
        prefs.lastLink = link
        try { prefs.lastGoodServerId = prefs.selectedServerId } catch (_: Exception) {}
        updateNotification(getString(R.string.notif_title, BuildConfig.APP_NAME))
        startPoller(c)
    }

    private class StaleGeneration : Exception()

    /** The core stopped on its own (crash / fatal error). */
    private fun onCoreDropped() {
        if (stopping || reconnecting) return
        pollerRun = false
        when {
            prefs.autoReconnect -> startReconnectLoop("اتصال قطع شد")
            prefs.killSwitch && tun != null -> {
                // Kill switch: keep the TUN open (and unread) so traffic stays blocked.
                core = null
                VpnState.set(Phase.ERROR, "اتصال قطع شد؛ اینترنت تا اتصال مجدد مسدود است")
            }
            else -> { teardown(); stopSelf() }
        }
    }

    /**
     * Auto-reconnect strategy:
     *  1. retry the same server twice with backoff (3s, 8s),
     *  2. fail over to the next reachable server (favorites first, quick TCP probe),
     *  3. if everything fails: hold the tunnel (kill switch) or tear down.
     */
    private fun startReconnectLoop(reason: String) {
        reconnecting = true
        val gen = generation
        Thread {
            try {
                VpnState.set(Phase.CONNECTING, "$reason؛ در حال اتصال مجدد…")
                updateNotification("${BuildConfig.APP_NAME} در حال اتصال مجدد…")

                // Phase 1 — same server, patient retries.
                for (delayMs in longArrayOf(3_000, 8_000)) {
                    Thread.sleep(delayMs)
                    if (gen != generation) return@Thread
                    if (tryConnect(currentLink, gen)) return@Thread
                }

                // Phase 2 — fail over to the next reachable server.
                if (gen == generation) {
                    val servers = if (repo.servers.isEmpty()) syncServersSilently() else repo.servers
                    val favorites = prefs.favorites
                    val candidates = servers
                        .filter { it.link != currentLink }
                        .sortedByDescending { it.id in favorites }
                        .take(4)
                    for (sv in candidates) {
                        if (gen != generation) return@Thread
                        val hp = ShareLink.hostPort(sv.link)
                        val reachable = hp != null && runBlocking {
                            Ping.tcp(hp.first, hp.second, timeoutMs = 1500, samples = 1) != null
                        }
                        if (!reachable) continue
                        VpnState.set(Phase.CONNECTING, "در حال جابه‌جایی به سرور ${sv.name}…")
                        updateNotification("جابه‌جایی به ${sv.name}…")
                        prefs.selectedServerId = sv.id
                        if (tryConnect(sv.link, gen)) return@Thread
                    }
                }

                // Phase 3 — give up.
                if (gen != generation) return@Thread
                if (prefs.killSwitch && tun != null) {
                    VpnState.set(Phase.ERROR, "اتصال برقرار نشد؛ اینترنت تا اتصال مجدد مسدود است")
                } else {
                    teardown(); stopSelf()
                }
            } catch (_: InterruptedException) {
                // A newer explicit connect (or manual stop) took over — do nothing.
            } catch (_: StaleGeneration) {
                // Same: superseded by a newer request.
            } finally {
                reconnecting = false
            }
        }.also { it.isDaemon = true; reconnectThread = it }.start()
    }

    /** One non-fatal connect attempt. Returns true when the tunnel is up. */
    private fun tryConnect(link: String, gen: Int): Boolean = try {
        establish(link, gen); true
    } catch (_: StaleGeneration) {
        false
    } catch (_: Throwable) {
        false
    }

    /** Best-effort refresh of license + server list from the service (process may have restarted). */
    private fun syncServersSilently(): List<ServerItem> = try {
        runBlocking {
            repo.refresh()
            repo.loadServers()
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun startPoller(c: XrayCore) {
        val epoch = ++pollerEpoch
        pollerRun = true
        Thread {
            var upTotal = 0L; var downTotal = 0L
            var last = System.nanoTime()
            while (pollerRun && !stopping && pollerEpoch == epoch) {
                try { Thread.sleep(1000) } catch (_: InterruptedException) { return@Thread }
                val now = System.nanoTime()
                val secs = ((now - last) / 1e9).coerceAtLeast(0.2)
                last = now
                val (up, down) = c.pollTraffic()
                upTotal += up; downTotal += down
                VpnState.setTraffic(Traffic((up / secs).toLong(), (down / secs).toLong(), upTotal, downTotal))
            }
        }.also { it.isDaemon = true }.start()
    }

    /** Stops the core and closes the TUN. Does not change lifecycle flags. */
    private fun closeTunnel() {
        pollerRun = false
        try { core?.stop() } catch (_: Throwable) { }
        core = null
        try { tun?.close() } catch (_: Throwable) { }
        tun = null
    }

    private fun release() {
        stopping = true
        closeTunnel()
    }

    private fun teardown() {
        release()
        if (VpnState.status.value.phase != Phase.ERROR) VpnState.set(Phase.IDLE)
    }

    override fun onRevoke() { teardown(); stopSelf() }
    override fun onDestroy() { teardown(); super.onDestroy() }

    private fun buildNotification(title: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder
            .setContentTitle(title)
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun startForegroundCompat() {
        val n = buildNotification(getString(R.string.notif_title, BuildConfig.APP_NAME))
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else startForeground(1, n)
    }

    /** Live status in the persistent notification (connected / reconnecting / failover…). */
    private fun updateNotification(title: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(1, buildNotification(title))
        } catch (_: Throwable) { }
    }

    companion object {
        const val ACTION_STOP = "com.ifixvpn.android.STOP"
        const val EXTRA_LINK = "link"
        private const val CHANNEL = "ifix_conn"

        fun start(ctx: Context, link: String) {
            val i = Intent(ctx, IfixVpnService::class.java).putExtra(EXTRA_LINK, link)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, IfixVpnService::class.java).setAction(ACTION_STOP))
        }
    }
}
