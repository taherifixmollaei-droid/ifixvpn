package com.ifixvpn.android.data


/** Single source of truth: license session + server list (memory only, fetched from backend). */
class Repository(val prefs: Prefs, private val api: Api) {

    @Volatile var servers: List<ServerItem> = emptyList()
        private set

    val hasLicense: Boolean get() = prefs.licenseKey.isNotBlank() && prefs.token.isNotBlank()

    suspend fun claimTrial(): Session {
        val s = api.claimTrial()
        store(s)
        return s
    }

    suspend fun activate(key: String): Session {
        val s = api.activate(key)
        prefs.licenseKey = key.trim()
        store(s)
        return s
    }

    /** Re-validates with the server. On fatal license errors the local session is wiped. */
    suspend fun refresh(): Session {
        try {
            val s = try {
                api.refresh()
            } catch (e: ApiException) {
                // Token unusable (too old / secret rotated): the saved key + device id can re-establish the session.
                if (e.code == "invalid_token" && prefs.licenseKey.isNotBlank()) api.activate(prefs.licenseKey) else throw e
            }
            store(s)
            return s
        } catch (e: ApiException) {
            if (e.code in setOf("invalid_license", "expired", "revoked", "device_revoked", "device_limit")) {
                prefs.clearSession()
                servers = emptyList()
            }
            throw e
        }
    }

    suspend fun loadServers(): List<ServerItem> {
        val remote = api.servers()
        servers = mergeCustom(remote)
        if (servers.none { it.id == prefs.selectedServerId }) {
            prefs.selectedServerId = servers.firstOrNull()?.id ?: -1
        }
        return servers
    }

    suspend fun appConfig(): AppConfig = api.appConfig()

    suspend fun checkUpdate(): UpdateInfo? = api.checkUpdate()

    fun customServer(): ServerItem? {
        val link = prefs.customLink.trim()
        if (link.isEmpty()) return null
        val name = prefs.customName.ifBlank { "کانفیگ سفارشی" }
        return ServerItem(CUSTOM_SERVER_ID, "⭐ $name", link)
    }

    private fun mergeCustom(remote: List<ServerItem>): List<ServerItem> {
        val c = customServer() ?: return remote
        return listOf(c) + remote.filter { it.id != CUSTOM_SERVER_ID }
    }

    fun setCustomLink(link: String, name: String) {
        prefs.customLink = link.trim()
        prefs.customName = name.trim().ifBlank { "کانفیگ سفارشی" }
        prefs.selectedServerId = CUSTOM_SERVER_ID
        servers = mergeCustom(servers.filter { it.id != CUSTOM_SERVER_ID })
    }

    fun clearCustomLink() {
        prefs.customLink = ""
        prefs.customName = ""
        if (prefs.selectedServerId == CUSTOM_SERVER_ID) {
            prefs.selectedServerId = servers.firstOrNull { it.id != CUSTOM_SERVER_ID }?.id ?: -1
        }
        servers = servers.filter { it.id != CUSTOM_SERVER_ID }
    }

    fun selected(): ServerItem? = servers.firstOrNull { it.id == prefs.selectedServerId } ?: servers.firstOrNull()

    fun logout() {
        prefs.clearSession()
        servers = emptyList()
    }

    private fun store(s: Session) {
        prefs.token = s.token
        prefs.licenseExpiresAt = s.licenseExpiresAt
        prefs.maxDevices = s.maxDevices
        prefs.devicesUsed = s.devicesUsed
    }
}
