package com.ifixvpn.android.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * App preferences. Sensitive session fields live in EncryptedSharedPreferences;
 * non-sensitive UX settings stay in plain prefs so theme survives keystore issues.
 */
class Prefs(private val ctx: Context) {

    private val plain: SharedPreferences =
        ctx.getSharedPreferences("ifix_prefs", Context.MODE_PRIVATE)

    private val secure: SharedPreferences = try {
        val master = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            ctx,
            "ifix_secure",
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ).also { migrateSessionToSecure(it) }
    } catch (_: Exception) {
        // Fallback if Keystore is unavailable — still better than crashing.
        plain
    }

    /** One-time move of token/license from legacy plain prefs into encrypted store. */
    private fun migrateSessionToSecure(target: SharedPreferences) {
        if (target.contains("token") || !plain.contains("token")) return
        target.edit()
            .putString("license_key", plain.getString("license_key", "") ?: "")
            .putString("token", plain.getString("token", "") ?: "")
            .putString("license_exp", plain.getString("license_exp", "") ?: "")
            .putInt("server_id", plain.getInt("server_id", -1))
            .putInt("license_total", plain.getInt("license_total", 0))
            .putInt("max_devices", plain.getInt("max_devices", 0))
            .putInt("devices_used", plain.getInt("devices_used", 0))
            .apply()
        plain.edit()
            .remove("license_key").remove("token").remove("license_exp").remove("server_id")
            .remove("license_total").remove("max_devices").remove("devices_used")
            .apply()
    }

    var licenseKey: String
        get() = secure.getString("license_key", "") ?: ""
        set(v) = secure.edit().putString("license_key", v).apply()

    var token: String
        get() = secure.getString("token", "") ?: ""
        set(v) = secure.edit().putString("token", v).apply()

    var licenseExpiresAt: String
        get() = secure.getString("license_exp", "") ?: ""
        set(v) = secure.edit().putString("license_exp", v).apply()

    var selectedServerId: Int
        get() = secure.getInt("server_id", -1)
        set(v) = secure.edit().putInt("server_id", v).apply()

    var licenseTotalDays: Int
        get() = secure.getInt("license_total", 0)
        set(v) = secure.edit().putInt("license_total", v).apply()

    var maxDevices: Int
        get() = secure.getInt("max_devices", 0)
        set(v) = secure.edit().putInt("max_devices", v).apply()

    var devicesUsed: Int
        get() = secure.getInt("devices_used", 0)
        set(v) = secure.edit().putInt("devices_used", v).apply()

    /** "system" | "light" | "dark" */
    var themeMode: String
        get() = plain.getString("theme", "dark") ?: "dark"
        set(v) = plain.edit().putString("theme", v).apply()

    var killSwitch: Boolean
        get() = plain.getBoolean("kill_switch", false)
        set(v) = plain.edit().putBoolean("kill_switch", v).apply()

    var autoConnect: Boolean
        get() = plain.getBoolean("auto_connect", false)
        set(v) = plain.edit().putBoolean("auto_connect", v).apply()

    /** Auto-reconnect + failover to the next server when the tunnel drops unexpectedly. */
    var autoReconnect: Boolean
        get() = plain.getBoolean("auto_reconnect", true)
        set(v) = plain.edit().putBoolean("auto_reconnect", v).apply()

    /**
     * Last successfully established server link, encrypted at rest.
     * Used ONLY for reliability: START_STICKY restart after the process is killed and
     * boot auto-connect fallback. Cleared on manual disconnect and logout, so a stale
     * link never reconnects on its own after the user chose to stop.
     */
    var lastLink: String
        get() = secure.getString("last_link", "") ?: ""
        set(v) = secure.edit().putString("last_link", v).apply()

    var splitApps: Set<String>
        get() = HashSet(plain.getStringSet("split_apps", emptySet()) ?: emptySet())
        set(v) = plain.edit().putStringSet("split_apps", HashSet(v)).apply()

    var trafficStyle: Int
        get() = plain.getInt("traffic_style", 1)
        set(v) = plain.edit().putInt("traffic_style", v.coerceIn(0, 7)).apply()

    var animSpeed: Float
        get() = plain.getFloat("anim_speed", 1f)
        set(v) = plain.edit().putFloat("anim_speed", v.coerceIn(0.5f, 2.5f)).apply()

    var lastGoodServerId: Int
        get() = plain.getInt("last_good_server", -1)
        set(v) = plain.edit().putInt("last_good_server", v).apply()

    var lastPingAt: Long
        get() = plain.getLong("last_ping_at", 0L)
        set(v) = plain.edit().putLong("last_ping_at", v).apply()

    var serversEtag: String
        get() = plain.getString("servers_etag", "") ?: ""
        set(v) = plain.edit().putString("servers_etag", v).apply()

    var favorites: Set<Int>
        get() = (plain.getStringSet("favorites", emptySet()) ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet()
        set(v) = plain.edit().putStringSet("favorites", HashSet(v.map { it.toString() })).apply()

    fun clearSession() {
        secure.edit().remove("license_key").remove("token").remove("license_exp").remove("server_id")
            .remove("license_total").remove("max_devices").remove("devices_used").remove("last_link").apply()
    }

    @SuppressLint("HardwareIds")
    fun deviceId(): String =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
}
