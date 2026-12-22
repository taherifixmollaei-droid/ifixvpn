package com.ifixvpn.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ifixvpn.android.BuildConfig
import com.ifixvpn.android.IfixApp
import com.ifixvpn.android.core.Ping
import com.ifixvpn.android.core.ShareLink
import com.ifixvpn.android.data.ApiException
import com.ifixvpn.android.data.ServerItem
import com.ifixvpn.android.data.UpdateInfo
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class UiState(
    val licensed: Boolean = false,
    val busy: Boolean = false,
    val error: String = "",
    val notice: String = "",
    val servers: List<ServerItem> = emptyList(),
    val selectedId: Int = -1,
    val expiresAt: String = "",
    val daysLeft: Int? = null,
    val totalDays: Int = 0,
    val maskedKey: String = "",
    val maxDevices: Int = 0,
    val devicesUsed: Int = 0,
    val update: UpdateInfo? = null,
    val storeUrl: String = "",
    val supportUrl: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val killSwitch: Boolean = false,
    val autoConnect: Boolean = false,
    val autoReconnect: Boolean = true,
    val connectOnBoot: Boolean = false,
    val splitApps: Set<String> = emptySet(),
    val favorites: Set<Int> = emptySet(),
    /** server id -> latency ms, -1 = unreachable. Missing = not measured yet. */
    val pings: Map<Int, Int> = emptyMap(),
    val pinging: Boolean = false,
    val trafficStyle: Int = 1,
    val animSpeed: Float = 1f,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = (app as IfixApp).repo
    private val prefs = repo.prefs

    /** Fallback until /app/config answers: the site is served from the same host as the API. */
    private val defaultStore = BuildConfig.API_BASE.substringBefore("/api/").trimEnd('/') + "/"

    private val _ui = MutableStateFlow(
        UiState(
            licensed = repo.hasLicense,
            expiresAt = prefs.licenseExpiresAt,
            daysLeft = Expiry.daysLeft(prefs.licenseExpiresAt),
            totalDays = prefs.licenseTotalDays,
            maskedKey = maskKey(prefs.licenseKey),
            maxDevices = prefs.maxDevices, devicesUsed = prefs.devicesUsed,
            storeUrl = defaultStore,
            themeMode = ThemeMode.from(prefs.themeMode),
            killSwitch = prefs.killSwitch, autoConnect = prefs.autoConnect,
            autoReconnect = prefs.autoReconnect, connectOnBoot = prefs.connectOnBoot,
            splitApps = prefs.splitApps, favorites = prefs.favorites,
            trafficStyle = prefs.trafficStyle, animSpeed = prefs.animSpeed,
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    init {
        if (repo.hasLicense) sync()
        checkUpdate()
        loadConfig()
    }

    private fun checkUpdate() = viewModelScope.launch {
        try { _ui.update { it.copy(update = repo.checkUpdate()) } } catch (_: Exception) { /* best effort */ }
    }

    private fun loadConfig() = viewModelScope.launch {
        try {
            val c = repo.appConfig()
            _ui.update { it.copy(storeUrl = c.storeUrl.ifBlank { it.storeUrl }, supportUrl = c.supportUrl) }
        } catch (_: Exception) { /* keep fallback */ }
    }

    /** Fills license-derived fields. totalDays only ever grows, so the bar resets when the license is renewed. */
    private fun licenseFields(expiresAt: String): UiState.() -> UiState = {
        val left = Expiry.daysLeft(expiresAt)
        // Track peak remaining as total only while still active (ignore expired negatives)
        if (left != null && left > 0 && left > prefs.licenseTotalDays) prefs.licenseTotalDays = left
        copy(
            expiresAt = expiresAt, daysLeft = left, totalDays = prefs.licenseTotalDays,
            maskedKey = maskKey(prefs.licenseKey), maxDevices = prefs.maxDevices, devicesUsed = prefs.devicesUsed,
        )
    }

    /** Server-side re-validation + fresh server list. Wipes the session on fatal license errors. */
    fun sync() = viewModelScope.launch {
        _ui.update { it.copy(busy = true, error = "") }
        try {
            val s = repo.refresh()
            val list = repo.loadServers()
            _ui.update {
                it.copy(licensed = true, busy = false, servers = list, selectedId = repo.selected()?.id ?: -1)
                    .let(licenseFields(s.licenseExpiresAt))
            }
        } catch (e: ApiException) {
            _ui.update {
                it.copy(
                    busy = false, error = e.message, licensed = repo.hasLicense,
                    servers = if (repo.hasLicense) it.servers else emptyList(),
                )
            }
        }
    }

    fun claimTrial() = viewModelScope.launch {
        if (_ui.value.busy) return@launch
        _ui.update { it.copy(busy = true, error = "", notice = "") }
        try {
            val s = repo.claimTrial()
            _ui.update {
                it.copy(
                    licensed = true, busy = false,
                    expiresAt = s.licenseExpiresAt,
                    daysLeft = Expiry.daysLeft(s.licenseExpiresAt),
                    totalDays = prefs.licenseTotalDays,
                    maskedKey = maskKey(prefs.licenseKey),
                    maxDevices = s.maxDevices, devicesUsed = s.devicesUsed,
                    notice = "تست یک‌ماهه فعال شد",
                )
            }
            sync()
        } catch (e: Exception) {
            val msg = (e as? com.ifixvpn.android.data.ApiException)?.message ?: e.message ?: "خطا"
            _ui.update { it.copy(busy = false, error = msg) }
        }
    }

    fun activate(key: String) = viewModelScope.launch {
        if (key.isBlank()) { _ui.update { it.copy(error = "کد لایسنس را وارد کنید") }; return@launch }
        _ui.update { it.copy(busy = true, error = "") }
        try {
            val s = repo.activate(key)
            val list = repo.loadServers()
            prefs.licenseTotalDays = 0
            _ui.update {
                it.copy(licensed = true, busy = false, servers = list, selectedId = repo.selected()?.id ?: -1, pings = emptyMap())
                    .let(licenseFields(s.licenseExpiresAt))
            }
        } catch (e: ApiException) {
            _ui.update { it.copy(busy = false, error = e.message) }
        }
    }

    fun select(id: Int) {
        prefs.selectedServerId = id
        _ui.update { it.copy(selectedId = id) }
    }



    /**
     * Fast connect path:
     * 1) Refresh license (must stay valid).
     * 2) Prefer last-good / currently selected server if a quick probe succeeds (<~2.5s).
     * 3) Otherwise probe only a short candidate list (selected, last-good, favorites, first few) — not the full roster.
     * Full [pingAll] remains available from the servers tab.
     */
    suspend fun prepareConnect(): String? {
        return try {
            val s = repo.refresh()
            val list = repo.loadServers()
            if (list.isEmpty()) {
                _ui.update { it.copy(error = "سروری در دسترس نیست", servers = emptyList()) }
                return null
            }
            _ui.update {
                it.copy(servers = list, pinging = true, error = "")
                    .let(licenseFields(s.licenseExpiresAt))
            }

            suspend fun probe(sv: com.ifixvpn.android.data.ServerItem): Int? {
                val hp = ShareLink.hostPort(sv.link) ?: return null
                val ms = Ping.tcp(hp.first, hp.second, timeoutMs = 2000, samples = 1)
                if (ms != null) _ui.update { st -> st.copy(pings = st.pings + (sv.id to ms)) }
                else _ui.update { st -> st.copy(pings = st.pings + (sv.id to -1)) }
                return ms
            }

            // 1) Instant path: selected or last-good
            val preferredIds = listOfNotNull(
                prefs.selectedServerId.takeIf { it > 0 },
                prefs.lastGoodServerId.takeIf { it > 0 },
            ).distinct()
            for (id in preferredIds) {
                val sv = list.firstOrNull { it.id == id } ?: continue
                if (probe(sv) != null) {
                    select(sv.id)
                    prefs.lastGoodServerId = sv.id
                    _ui.update { it.copy(pinging = false, selectedId = sv.id) }
                    return sv.link
                }
            }

            // 2) Small candidate set only
            val candidates = buildList {
                list.firstOrNull { it.id == prefs.selectedServerId }?.let { add(it) }
                list.filter { it.id in _ui.value.favorites }.forEach { add(it) }
                addAll(list.take(8))
            }.distinctBy { it.id }.take(10)

            val gate = Semaphore(6)
            coroutineScope {
                candidates.map { sv ->
                    async {
                        gate.withPermit { probe(sv) }
                    }
                }.forEach { it.await() }
            }
            val bestId = _ui.value.pings.filter { (id, v) -> v > 0 && candidates.any { it.id == id } }.minByOrNull { it.value }?.key
            val best = list.firstOrNull { it.id == bestId } ?: candidates.firstOrNull() ?: list.firstOrNull()
            if (best != null) {
                select(best.id)
                if (_ui.value.pings[best.id]?.let { it > 0 } == true) prefs.lastGoodServerId = best.id
            }
            _ui.update { it.copy(pinging = false, selectedId = best?.id ?: -1) }
            best?.link ?: run {
                _ui.update { it.copy(error = "سروری در دسترس نیست") }
                null
            }
        } catch (e: ApiException) {
            _ui.update { it.copy(error = e.message, licensed = repo.hasLicense, pinging = false) }
            null
        }
    }

    // ---- latency ---------------------------------------------------------------------------------

    /** TCP-connect latency to every server, up to 6 in parallel; results appear as they arrive. */
    fun refreshServers() = viewModelScope.launch {
        try {
            val list = repo.loadServers()
            _ui.update { it.copy(servers = list, notice = "سرورها به‌روز شد") }
        } catch (e: Exception) {
            _ui.update { it.copy(error = e.message ?: "خطا در دریافت سرورها") }
        }
    }

    fun pingAll() = viewModelScope.launch {
        if (_ui.value.pinging) return@launch
        val servers = _ui.value.servers
        _ui.update { it.copy(pinging = true, pings = emptyMap()) }
        val gate = Semaphore(6)
        coroutineScope {
            servers.map { sv ->
                async {
                    gate.withPermit {
                        val hp = ShareLink.hostPort(sv.link)
                        val ms = if (hp == null) null else Ping.tcp(hp.first, hp.second)
                        _ui.update { st -> st.copy(pings = st.pings + (sv.id to (ms ?: -1))) }
                    }
                }
            }.forEach { it.await() }
        }
        _ui.update { it.copy(pinging = false) }
    }

    /** Measures everything, then selects the fastest reachable server. */
    fun autoSelectBest() = viewModelScope.launch {
        pingAll().join()
        val best = _ui.value.pings.filter { it.value > 0 }.minByOrNull { it.value }
        if (best == null) _ui.update { it.copy(notice = "هیچ سروری پاسخ نداد") }
        else {
            select(best.key)
            val name = _ui.value.servers.firstOrNull { it.id == best.key }?.name.orEmpty()
            _ui.update { it.copy(notice = "سریع‌ترین سرور انتخاب شد: $name") }
        }
    }

    // ---- settings ---------------------------------------------------------------------------------

    fun toggleFavorite(id: Int) {
        val next = _ui.value.favorites.let { if (id in it) it - id else it + id }
        prefs.favorites = next
        _ui.update { it.copy(favorites = next) }
    }

    fun setTheme(m: ThemeMode) { prefs.themeMode = m.key; _ui.update { it.copy(themeMode = m) } }
    fun setKillSwitch(v: Boolean) { prefs.killSwitch = v; _ui.update { it.copy(killSwitch = v) } }
    fun setAutoConnect(v: Boolean) { prefs.autoConnect = v; _ui.update { it.copy(autoConnect = v) } }
    fun setAutoReconnect(v: Boolean) { prefs.autoReconnect = v; _ui.update { it.copy(autoReconnect = v) } }
    fun setConnectOnBoot(v: Boolean) { prefs.connectOnBoot = v; _ui.update { it.copy(connectOnBoot = v) } }
    fun setSplitApps(s: Set<String>) { prefs.splitApps = s; _ui.update { it.copy(splitApps = s) } }

    fun logout() {
        repo.logout()
        _ui.update {
            UiState(
                update = it.update, storeUrl = it.storeUrl, supportUrl = it.supportUrl, themeMode = it.themeMode,
                killSwitch = it.killSwitch, autoConnect = it.autoConnect,
                autoReconnect = it.autoReconnect, connectOnBoot = it.connectOnBoot,
                splitApps = it.splitApps, favorites = it.favorites,
                trafficStyle = it.trafficStyle, animSpeed = it.animSpeed,
            )
        }
    }

    fun setTrafficStyle(style: Int) {
        prefs.trafficStyle = style
        _ui.update { it.copy(trafficStyle = style) }
    }

    fun setAnimSpeed(speed: Float) {
        prefs.animSpeed = speed
        _ui.update { it.copy(animSpeed = speed) }
    }


    fun toast(msg: String) { _ui.update { it.copy(notice = msg) } }
    fun clearNotice() { _ui.update { it.copy(notice = "") } }
    fun clearError() { _ui.update { it.copy(error = "") } }
}
