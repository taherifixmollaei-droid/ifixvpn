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

class IfixVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    private var core: XrayCore? = null
    @Volatile private var stopping = false
    @Volatile private var pollerRun = false
    private val prefs get() = (application as IfixApp).repo.prefs

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            release(); VpnState.set(Phase.IDLE); stopSelf(); return START_NOT_STICKY
        }
        val link = intent?.getStringExtra(EXTRA_LINK)
        if (link.isNullOrBlank()) {
            VpnState.set(Phase.ERROR, "سروری انتخاب نشده است"); stopSelf(); return START_NOT_STICKY
        }
        startForegroundCompat()
        VpnState.set(Phase.CONNECTING)
        Thread { connect(link) }.start()
        return START_NOT_STICKY
    }

    private fun connect(link: String) {
        try {
            release()                     // a previous (kill-switch held) tunnel must not leak
            stopping = false
            val outbound = ShareLink.toOutbound(link)
            val config = XrayConfig.build(outbound)

            val b = Builder()
                .setSession("IFIXVPN")
                .setMtu(1500)
                .addAddress("10.10.14.1", 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .setBlocking(false)
            // Our own traffic (API calls, core sockets) must bypass the tunnel to avoid loops.
            b.addDisallowedApplication(packageName)
            // Split tunneling: chosen apps bypass the VPN.
            for (pkg in prefs.splitApps) {
                try { b.addDisallowedApplication(pkg) } catch (_: PackageManager.NameNotFoundException) { }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) b.setMetered(false)

            val pfd = b.establish() ?: throw IllegalStateException("دسترسی VPN داده نشد")
            tun = pfd

            val c = XrayCore(this) { onCoreDropped() }
            core = c
            c.start(config, pfd.fd)
            VpnState.set(Phase.CONNECTED)
            try { prefs.lastGoodServerId = prefs.selectedServerId } catch (_: Exception) {}
            startPoller(c)
        } catch (e: Throwable) {
            release()
            VpnState.set(Phase.ERROR, e.message ?: "اتصال ناموفق بود")
            stopSelf()
        }
    }

    /** The core stopped on its own. With the kill switch on, the TUN stays open (and unread) so traffic is blocked. */
    private fun onCoreDropped() {
        if (stopping) return
        pollerRun = false
        if (prefs.killSwitch && tun != null) {
            core = null
            VpnState.set(Phase.ERROR, "اتصال قطع شد؛ اینترنت تا اتصال مجدد مسدود است")
        } else {
            teardown(); stopSelf()
        }
    }

    private fun startPoller(c: XrayCore) {
        pollerRun = true
        Thread {
            var upTotal = 0L; var downTotal = 0L
            var last = System.nanoTime()
            while (pollerRun && !stopping) {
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

    private fun release() {
        stopping = true
        pollerRun = false
        try { core?.stop() } catch (_: Throwable) { }
        core = null
        try { tun?.close() } catch (_: Throwable) { }
        tun = null
    }

    private fun teardown() {
        release()
        if (VpnState.status.value.phase != Phase.ERROR) VpnState.set(Phase.IDLE)
    }

    override fun onRevoke() { teardown(); stopSelf() }
    override fun onDestroy() { teardown(); super.onDestroy() }

    private fun startForegroundCompat() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val n: Notification = builder
            .setContentTitle(getString(R.string.notif_title))
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else startForeground(1, n)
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
