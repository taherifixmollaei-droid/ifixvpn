package com.ifixvpn.android.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Client-side TCP connect latency to a server (milliseconds), or null if unreachable.
 * It measures the network path to the server, not the speed of the proxy protocol itself,
 * and cannot test servers that only speak UDP transports (e.g. QUIC/KCP).
 */
object Ping {
    suspend fun tcp(host: String, port: Int, timeoutMs: Int = 3000): Int? = withContext(Dispatchers.IO) {
        try {
            val addr = InetAddress.getByName(host)          // DNS excluded from the measurement
            val t0 = System.nanoTime()
            Socket().use { it.connect(InetSocketAddress(addr, port), timeoutMs) }
            ((System.nanoTime() - t0) / 1_000_000).toInt().coerceAtLeast(1)
        } catch (_: Exception) { null }
    }
}
