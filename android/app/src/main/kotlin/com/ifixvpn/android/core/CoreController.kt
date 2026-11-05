package com.ifixvpn.android.core

import android.content.Context
import android.provider.Settings
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

/**
 * Thin wrapper around the real Xray core (libv2ray.aar from 2dust/AndroidLibXrayLite).
 * This is the ONLY file that touches the native library, so a core upgrade means touching only this file.
 */
class XrayCore(private val ctx: Context, private val onStopped: () -> Unit) {

    private var controller: CoreController? = null

    private val handler = object : CoreCallbackHandler {
        override fun startup(): Long = 0
        override fun shutdown(): Long { onStopped(); return 0 }
        override fun onEmitStatus(l: Long, s: String?): Long = 0
    }

    @Suppress("HardwareIds")
    private fun xudpKey(): String {
        val id = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        val seed = if (id.isNotEmpty()) id else "ifixvpn-fallback"
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(Charsets.UTF_8))
        return android.util.Base64.encodeToString(
            digest,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
    }

    val isRunning: Boolean get() = controller?.isRunning == true

    fun start(configJson: String, tunFd: Int) {
        Libv2ray.initCoreEnv(ctx.filesDir.absolutePath, xudpKey())
        val c = Libv2ray.newCoreController(handler)
        controller = c
        c.startLoop(configJson, tunFd)
    }

    /**
     * Bytes (up, down) moved through the "proxy" outbound since the previous call
     * (the core resets its counters on every query). Format: "tag,direction,value;..."
     */
    fun pollTraffic(): Pair<Long, Long> {
        val raw = try { controller?.queryAllOutboundTrafficStats() } catch (_: Throwable) { null }.orEmpty()
        var up = 0L; var down = 0L
        for (item in raw.split(';')) {
            val p = item.split(',')
            if (p.size != 3 || p[0] != "proxy") continue
            val v = p[2].toLongOrNull() ?: continue
            if (p[1] == "uplink") up += v else if (p[1] == "downlink") down += v
        }
        return up to down
    }

    fun stop() {
        try { controller?.stopLoop() } catch (_: Exception) { }
        controller = null
    }
}
