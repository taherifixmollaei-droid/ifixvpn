package com.ifixvpn.android.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Phase { IDLE, CONNECTING, CONNECTED, ERROR }

/** [since] = epoch millis when the current connection was established (0 when not connected). */
data class VpnStatus(val phase: Phase = Phase.IDLE, val message: String = "", val since: Long = 0)

/** Speeds in bytes/second, totals in bytes, measured on the proxy outbound. */
data class Traffic(val upBps: Long = 0, val downBps: Long = 0, val upTotal: Long = 0, val downTotal: Long = 0)

/** Process-wide connection state shared between the service and the UI. */
object VpnState {
    private val _status = MutableStateFlow(VpnStatus())
    val status: StateFlow<VpnStatus> = _status.asStateFlow()

    private val _traffic = MutableStateFlow(Traffic())
    val traffic: StateFlow<Traffic> = _traffic.asStateFlow()

    @Synchronized
    fun set(phase: Phase, message: String = "") {
        val prev = _status.value
        val since = when {
            phase != Phase.CONNECTED -> 0L
            prev.phase == Phase.CONNECTED -> prev.since
            else -> System.currentTimeMillis()
        }
        _status.value = VpnStatus(phase, message, since)
        if (phase != Phase.CONNECTED) _traffic.value = Traffic()
    }

    fun setTraffic(t: Traffic) { _traffic.value = t }
}
