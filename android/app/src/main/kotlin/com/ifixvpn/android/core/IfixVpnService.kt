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
import com.ifixvpn.android.IfixApp
import com.ifixvpn.android.MainActivity
import com.ifixvpn.android.R
import com.ifixvpn.android.data.ServerItem

class IfixVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    private var core: XrayCore? = null
    @Volatile private var stopping = false
    @Volatile private var pollerRun = false
    /** Last link we were/are connected to — needed for auto-reconnect and failover. Memory only. */
    @Volatile private var lastLink: String? = null
    @Volatile private var reconnecting = false
    @Volatile private var connectedAt = 0L
    /**
     * Connection generation: bumped by every user-initiated connect. Background reconnect
     * attempts capture the generation and abort if a newer connection has started, so two
     * Xray cores can never run against one TUN at the same time.
     */
    @Volatile private var generation = 0
    private val lock = Any()
    private val prefs get() = (application as IfixApp).repo.prefs

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            synchronized(lock) { release() }
            VpnState.set(Phase.IDLE); stopSelf(); return START_NOT_STICKY
        }
        if (intent?.action == ACTION_BOOT) {
            val gen = ++generation
            startForegroundCompat()
            VpnState.set(Phase.CONNECTING)
            updateNotification(getString(R.string.notif_boot_connecting), null)
            Thread { bootConnect(gen) }.start()
            return START_NOT_STICKY
        }
        val link = intent?.getStringExtra(EXTRA_LINK)
        if (link.isNullOrBlank()) {
            VpnState.set(Phase.ERROR, "سروری انتخاب نشده است"); stopSelf(); return START_NOT_STICKY
        }
        val gen = ++generation
        startForegroundCompat()
        VpnState.set(Phase.CONNECTING)
        Thread { connect(link, gen) }.start()
        return START_NOT_STICKY
    }

    /**
     * Dual-stack TUN: IPv4 AND IPv6 default routes point into the tunnel, so v6 traffic
     * can never silently leak outside the VPN (previous versions only covered IPv4).
     */
    private fun establishTun(): ParcelFileDescriptor {
        val b = Builder()
            .setSession("IFIXVPN")
            .setMtu(1500)
            .addAddress("10.10.14.1", 30)
            .addAddress("fdfe:dcba:9876::1", 128)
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
        return b.establish() ?: throw IllegalStateException("دسترسی VPN داده نشد")
    }

    private fun startCore(link: String, fd: Int): XrayCore {
        val outbound = ShareLink.toOutbound(link)
        val config = XrayConfig.build(outbound)
        val c = XrayCore(this) { onCoreDropped() }
        c.start(config, fd)
        return c
    }

    private fun connect(link: String, gen: Int) {
        var ok = false
        synchronized(lock) {
            if (gen != generation) return
            release()                     // a previous (kill-switch held) tunnel must not leak
            stopping = false
            reconnecting = false
            lastLink = link
            try {
                val pfd = establishTun()
                tun = pfd
                core = startCore(link, pfd.fd)
                ok = true
            } catch (e: Throwable) {
                release()
                VpnState.set(Phase.ERROR, e.message ?: "اتصال ناموفق بود")
                stopSelf()
            }
        }
        if (ok) onConnected(gen)
    }

    private fun onConnected(gen: Int) {
        if (gen != generation) return
        connectedAt = System.currentTimeMillis()
        VpnState.set(Phase.CONNECTED)
        updateNotification(null, null)
        try { prefs.lastGoodServerId = prefs.selectedServerId } catch (_: Exception) {}
        core?.let { startPoller(it, gen) }
    }

    /** Boot path: wait for internet, pull a fresh server list from the backend, then connect. */
    private fun bootConnect(gen: Int) {
        val link = try {
            kotlinx.coroutines.runBlocking { bootPickLink() }
        } catch (_: Throwable) { null }
        if (stopping || gen != generation) return
        if (link == null) {
            // Silent: the user did not ask for anything, boot connect is best-effort.
            synchronized(lock) { release() }
            VpnState.set(Phase.IDLE); stopSelf()
        } else {
            connect(link, gen)
        }
    }

    private suspend fun bootPickLink(): String? {
        val repo = (application as IfixApp).repo
        if (!waitForInternet(45_000)) return null
        repo.refresh()                              // re-validate license (token may be stale)
        val list = repo.loadServers()
        if (list.isEmpty()) return null
        // Mandatory update blocks connecting, same rule as the in-app auto-connect.
        if (repo.checkUpdate()?.mandatory == true) return null
        val preferred = list.firstOrNull { it.id == prefs.lastGoodServerId && it.id > 0 }
            ?: list.firstOrNull { it.id == prefs.selectedServerId && it.id > 0 }
            ?: list.first()
        prefs.selectedServerId = preferred.id
        val hp = ShareLink.hostPort(preferred.link)
            ?: return preferred.link                // non-probeable link: just try it
        if (Ping.tcp(hp.first, hp.second, timeoutMs = 2500, samples = 1) != null) {
            return preferred.link
        }
        // Preferred server is dead after reboot — pick the first other reachable server.
        return list.firstOrNull { sv ->
            val p = ShareLink.hostPort(sv.link) ?: return@firstOrNull false
            Ping.tcp(p.first, p.second, timeoutMs = 1500, samples = 1) != null
        }?.link
    }

    /** Resolves when the device has internet, or false after [timeoutMs]. */
    private suspend fun waitForInternet(timeoutMs: Long): Boolean = try {
        kotlinx.coroutines.withTimeout(timeoutMs) {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            fun online(): Boolean = cm.activeNetwork?.let {
                cm.getNetworkCapabilities(it)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            } == true
            if (online()) return@withTimeout true
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                val cb = object : android.net.ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: android.net.Network) {
                        try { cm.unregisterNetworkCallback(this) } catch (_: Exception) { }
                        if (cont.isActive) cont.resumeWith(Result.success(true))
                    }
                }
                cm.registerNetworkCallback(
                    android.net.NetworkRequest.Builder()
                        .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb)
                cont.invokeOnCancellation { try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) { } }
            }
        }
    } catch (_: Throwable) { false }

    /**
     * The core stopped on its own (network drop, server down).
     * - Auto-reconnect on: retry the same server (3s/8s), then fail over to the fastest
     *   OTHER server from the backend. While retrying, the TUN stays open so nothing leaks.
     * - Kill switch on (no auto-reconnect): TUN stays open (and unread), traffic is blocked.
     * - Otherwise: tear down.
     */
    private fun onCoreDropped() {
        if (stopping || reconnecting) return
        pollerRun = false
        val link = lastLink
        if (prefs.autoReconnect && link != null) {
            reconnecting = true
            core = null
            val gen = generation
            VpnState.set(Phase.CONNECTING)
            Thread { reconnectLoop(link, gen) }.start()
        } else if (prefs.killSwitch && tun != null) {
            core = null
            VpnState.set(Phase.ERROR, "اتصال قطع شد؛ اینترنت تا اتصال مجدد مسدود است")
            updateNotification(getString(R.string.notif_blocked), null)
        } else {
            teardown(); stopSelf()
        }
    }

    private fun reconnectLoop(originalLink: String, gen: Int) {
        val delays = longArrayOf(3000, 8000)
        try {
            for (i in delays.indices) {
                if (stopping || gen != generation) return
                Thread.sleep(delays[i])
                if (stopping || gen != generation) return
                updateNotification(getString(R.string.notif_reconnecting, i + 1), null)
                if (tryStart(originalLink, gen)) return
            }

            // Same server keeps failing — switch to the best other server from the backend.
            if (!stopping && gen == generation) {
                updateNotification(getString(R.string.notif_failover), null)
                val alt = pickFailoverServer(originalLink)
                if (alt != null) {
                    lastLink = alt
                    if (tryStart(alt, gen)) return
                }
            }
        } catch (_: InterruptedException) { return }

        reconnecting = false
        if (stopping || gen != generation) return
        if (prefs.killSwitch && tun != null) {
            VpnState.set(Phase.ERROR, "اتصال مجدد ناموفق بود؛ اینترنت تا اتصال مجدد مسدود است")
            updateNotification(getString(R.string.notif_blocked), null)
        } else {
            teardown(); stopSelf()
        }
    }

    /** One reconnect attempt under the lock; true when the core came up. */
    private fun tryStart(link: String, gen: Int): Boolean {
        var ok = false
        synchronized(lock) {
            if (stopping || gen != generation) return false
            try {
                val pfd = tun ?: establishTun().also { tun = it }
                core = startCore(link, pfd.fd)
                ok = true
            } catch (_: Throwable) { /* next attempt / failover */ }
        }
        if (ok) {
            reconnecting = false
            onConnected(gen)
        }
        return ok
    }

    /** Asks the backend for a fresh server list and picks the fastest server other than the failed one. */
    private fun pickFailoverServer(failedLink: String): String? = try {
        val repo = (application as IfixApp).repo
        kotlinx.coroutines.runBlocking {
            repo.refresh()
            val list = repo.loadServers()
            if (list.isEmpty()) return@runBlocking null
            val failedHost = ShareLink.hostPort(failedLink)?.first
            val others = list.filter { sv -> ShareLink.hostPort(sv.link)?.first != failedHost }
            val candidates = others.ifEmpty { list }
            var best: Pair<ServerItem, Int>? = null
            for (sv in candidates) {
                val hp = ShareLink.hostPort(sv.link) ?: continue
                val ms = Ping.tcp(hp.first, hp.second, timeoutMs = 1500, samples = 1) ?: continue
                if (best == null || ms < best!!.second) best = sv to ms
            }
            val chosen = best?.first ?: return@runBlocking null
            prefs.selectedServerId = chosen.id
            prefs.lastGoodServerId = chosen.id
            chosen.link
        }
    } catch (_: Throwable) { null }

    private fun startPoller(c: XrayCore, gen: Int) {
        pollerRun = true
        Thread {
            var upTotal = 0L; var downTotal = 0L
            var last = System.nanoTime()
            var lastNotif = 0L
            while (pollerRun && !stopping && gen == generation) {
                try { Thread.sleep(1000) } catch (_: InterruptedException) { return@Thread }
                val now = System.nanoTime()
                val secs = ((now - last) / 1e9).coerceAtLeast(0.2)
                last = now
                val (up, down) = try { c.pollTraffic() } catch (_: Throwable) { 0L to 0L }
                upTotal += up; downTotal += down
                VpnState.setTraffic(Traffic((up / secs).toLong(), (down / secs).toLong(), upTotal, downTotal))
                // Live notification: duration + volume, refreshed at most every 5 seconds.
                if (connectedAt > 0 && System.currentTimeMillis() - lastNotif >= 5000) {
                    lastNotif = System.currentTimeMillis()
                    updateNotification(null, notifLiveText(upTotal, downTotal))
                }
            }
        }.also { it.isDaemon = true }.start()
    }

    private fun notifLiveText(upTotal: Long, downTotal: Long): String {
        val dur = (System.currentTimeMillis() - connectedAt) / 1000
        val h = dur / 3600; val m = (dur % 3600) / 60; val s = dur % 60
        val durText = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
        return "$durText · ↓${fmtBytes(downTotal)} · ↑${fmtBytes(upTotal)}"
    }

    private fun fmtBytes(n: Long): String = when {
        n >= 1 shl 30 -> "%.1f GB".format(n / 1073741824.0)
        n >= 1 shl 20 -> "%.1f MB".format(n / 1048576.0)
        n >= 1 shl 10 -> "%.0f KB".format(n / 1024.0)
        else -> "$n B"
    }

    private fun release() {
        stopping = true
        pollerRun = false
        try { core?.stop() } catch (_: Throwable) { }
        core = null
        try { tun?.close() } catch (_: Throwable) { }
        tun = null
        connectedAt = 0L
    }

    private fun teardown() {
        synchronized(lock) { release() }
        if (VpnState.status.value.phase != Phase.ERROR) VpnState.set(Phase.IDLE)
    }

    override fun onRevoke() { teardown(); stopSelf() }
    override fun onDestroy() { teardown(); super.onDestroy() }

    private fun buildNotification(title: String?, text: String?): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, IfixVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        builder
            .setContentTitle(title ?: getString(R.string.notif_title))
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        if (text != null) builder.setContentText(text)
        builder.addAction(Notification.Action.Builder(
            android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.notif_disconnect), stopIntent).build())
        return builder.build()
    }

    private fun startForegroundCompat() {
        val n = buildNotification(null, null)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else startForeground(NOTIF_ID, n)
    }

    private fun updateNotification(title: String?, text: String?) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(title, text))
    }

    companion object {
        const val ACTION_STOP = "com.ifixvpn.android.STOP"
        const val ACTION_BOOT = "com.ifixvpn.android.BOOT_CONNECT"
        const val EXTRA_LINK = "link"
        private const val CHANNEL = "ifix_conn"
        private const val NOTIF_ID = 1

        fun start(ctx: Context, link: String) {
            val i = Intent(ctx, IfixVpnService::class.java).putExtra(EXTRA_LINK, link)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i)
        }

        /** Boot/auto-connect path: the service resolves the server itself once network is up. */
        fun startFromBoot(ctx: Context) {
            val i = Intent(ctx, IfixVpnService::class.java).setAction(ACTION_BOOT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, IfixVpnService::class.java).setAction(ACTION_STOP))
        }
    }
}
