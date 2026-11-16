package com.ifixvpn.android.data

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Encrypted storage. Holds only the license key + short-lived token; never any server list. */
class Prefs(private val ctx: Context) {

    private val sp: SharedPreferences = try {
        val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            ctx, "ifix_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        ctx.deleteSharedPreferences("ifix_secure")
        ctx.getSharedPreferences("ifix_secure_fallback", Context.MODE_PRIVATE)
    }

    var licenseKey: String
        get() = sp.getString("license_key", "") ?: ""
        set(v) = sp.edit().putString("license_key", v).apply()

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(v) = sp.edit().putString("token", v).apply()

    var licenseExpiresAt: String
        get() = sp.getString("license_exp", "") ?: ""
        set(v) = sp.edit().putString("license_exp", v).apply()

    var selectedServerId: Int
        get() = sp.getInt("server_id", -1)
        set(v) = sp.edit().putInt("server_id", v).apply()

    var licenseTotalDays: Int
        get() = sp.getInt("license_total", 0)
        set(v) = sp.edit().putInt("license_total", v).apply()

    var maxDevices: Int
        get() = sp.getInt("max_devices", 0)
        set(v) = sp.edit().putInt("max_devices", v).apply()

    var devicesUsed: Int
        get() = sp.getInt("devices_used", 0)
        set(v) = sp.edit().putInt("devices_used", v).apply()

    /** "system" | "light" | "dark" */
    var themeMode: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    var killSwitch: Boolean
        get() = sp.getBoolean("kill_switch", false)
        set(v) = sp.edit().putBoolean("kill_switch", v).apply()

    var autoConnect: Boolean
        get() = sp.getBoolean("auto_connect", false)
        set(v) = sp.edit().putBoolean("auto_connect", v).apply()

    /** Package names that bypass the VPN (split tunneling). */
    var splitApps: Set<String>
        get() = HashSet(sp.getStringSet("split_apps", emptySet()) ?: emptySet())
        set(v) = sp.edit().putStringSet("split_apps", HashSet(v)).apply()


    var trafficStyle: Int
        get() = sp.getInt("traffic_style", 1)
        set(v) = sp.edit().putInt("traffic_style", v.coerceIn(0, 7)).apply()

    /** 0.5 .. 2.0 relative animation speed for Traffic Hub. */
    var animSpeed: Float
        get() = sp.getFloat("anim_speed", 1f)
        set(v) = sp.edit().putFloat("anim_speed", v.coerceIn(0.5f, 2.5f)).apply()

    var favorites: Set<Int>
        get() = (sp.getStringSet("favorites", emptySet()) ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet()
        set(v) = sp.edit().putStringSet("favorites", HashSet(v.map { it.toString() })).apply()

    /** Wipes only the license session; user settings (theme, kill switch...) survive logout. */
    fun clearSession() {
        sp.edit().remove("license_key").remove("token").remove("license_exp").remove("server_id")
            .remove("license_total").remove("max_devices").remove("devices_used").apply()
    }

    @Suppress("HardwareIds")
    fun deviceId(): String =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
}
