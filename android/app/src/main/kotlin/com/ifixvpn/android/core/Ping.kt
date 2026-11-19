package com.ifixvpn.android.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Latency probe for server ranking.
 * - Takes up to [samples] TCP connect samples and returns the median (ms).
 * - Adds a small penalty for bare public IPs (prefer domain/SNI endpoints).
 * - Returns null if unreachable.
 */
object Ping {
    suspend fun tcp(host: String, port: Int, timeoutMs: Int = 2500, samples: Int = 3): Int? = withContext(Dispatchers.IO) {
        try {
            val addr = InetAddress.getByName(host)
            val times = ArrayList<Int>(samples)
            repeat(samples) {
                try {
                    val t0 = System.nanoTime()
                    Socket().use { it.connect(InetSocketAddress(addr, port), timeoutMs) }
                    times.add(((System.nanoTime() - t0) / 1_000_000).toInt().coerceAtLeast(1))
                } catch (_: Exception) { /* skip failed sample */ }
            }
            if (times.isEmpty()) return@withContext null
            times.sort()
            var median = times[times.size / 2]
            // Prefer domain names over raw public IPs for ranking stability / TLS hosts.
            if (host.matches(Regex("""^(\d{1,3}\.){3}\d{1,3}$"""))) {
                median += 15
            }
            if (host.contains("sslip.io")) median += 25
            median
        } catch (_: Exception) { null }
    }

    /** Parallel ping of many endpoints; results map host:port -> ms or -1. */
    suspend fun many(targets: List<Pair<String, Int>>, concurrency: Int = 6): Map<String, Int> = coroutineScope {
        targets.map { (h, p) ->
            async {
                val key = "$h:$p"
                key to (tcp(h, p) ?: -1)
            }
        }.awaitAll().toMap()
    }
}
