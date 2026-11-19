package com.ifixvpn.android.data

import android.os.Build
import com.ifixvpn.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class Api(private val prefs: Prefs) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .apply {
            val pin = BuildConfig.CERT_PIN
            if (pin.isNotBlank()) {
                val host = java.net.URI(BuildConfig.API_BASE).host
                certificatePinner(CertificatePinner.Builder().add(host, "sha256/$pin").build())
            }
        }
        .build()

    private val json = "application/json; charset=utf-8".toMediaType()
    private fun url(path: String) = BuildConfig.API_BASE.trimEnd('/') + "/" + path.trimStart('/')

    private suspend fun call(req: Request): JSONObject = withContext(Dispatchers.IO) {
        try {
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val obj = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (!resp.isSuccessful) {
                    val code = obj.optString("code", if (resp.code == 429) "rate_limited" else "error")
                    throw ApiException(code, errorMessage(code, obj.optString("message", "خطای سرور (${resp.code})")))
                }
                obj
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("network", errorMessage("network", "ارتباط با سرور برقرار نشد"))
        }
    }

    suspend fun activate(key: String): Session {
        val body = JSONObject()
            .put("license_key", key.trim())
            .put("device_id", prefs.deviceId())
            .put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".take(60))
            .put("app_version", BuildConfig.VERSION_NAME)
            .toString().toRequestBody(json)
        return parseSession(call(Request.Builder().url(url("license/activate")).post(body).build()))
    }

    /** One-time 30-day single-device trial for this installation. */
    suspend fun claimTrial(): Session {
        val body = JSONObject()
            .put("device_id", prefs.deviceId())
            .put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".take(60))
            .put("app_version", BuildConfig.VERSION_NAME)
            .toString().toRequestBody(json)
        val o = call(Request.Builder().url(url("license/trial")).post(body).build())
        val key = o.optString("license_key", "")
        if (key.isNotBlank()) prefs.licenseKey = key
        return parseSession(o)
    }

    suspend fun refresh(): Session {
        val req = Request.Builder().url(url("license/refresh"))
            .header("Authorization", "Bearer ${prefs.token}")
            .post("{}".toRequestBody(json)).build()
        return parseSession(call(req))
    }

    /**
     * Server list with ETag support. Returns null when HTTP 304 (caller keeps cache).
     * Prefer [serversOrNull] from Repository which merges with in-memory list.
     */
    suspend fun servers(): List<ServerItem> {
        return serversFetch() ?: emptyList()
    }

    /** null means not modified (304). */
    suspend fun serversFetch(): List<ServerItem>? = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url("servers")).header("Authorization", "Bearer ${prefs.token}").get()
        val etag = prefs.serversEtag
        if (etag.isNotBlank()) b.header("If-None-Match", etag)
        try {
            client.newCall(b.build()).execute().use { resp ->
                if (resp.code == 304) return@withContext null
                val text = resp.body?.string().orEmpty()
                val obj = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                if (!resp.isSuccessful) {
                    val code = obj.optString("code", if (resp.code == 429) "rate_limited" else "error")
                    throw ApiException(code, errorMessage(code, obj.optString("message", "خطای سرور (${resp.code})")))
                }
                resp.header("ETag")?.let { prefs.serversEtag = it }
                val arr = obj.optJSONArray("servers") ?: return@withContext emptyList()
                (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    ServerItem(o.getInt("id"), o.getString("name"), o.getString("link"))
                }
            }
        } catch (e: ApiException) { throw e }
        catch (e: Exception) { throw ApiException("network", errorMessage("network", "ارتباط با سرور برقرار نشد")) }
    }

    /** Public endpoint: returns null when the app is current. */
    suspend fun checkUpdate(): UpdateInfo? {
        val o = call(Request.Builder().url(url("app/version?v=" + BuildConfig.VERSION_NAME)).get().build())
        if (!o.optBoolean("update_available", false)) return null
        val link = o.optString("download_url", "")
        if (!link.startsWith("https://")) return null
        return UpdateInfo(o.optString("version", ""), link, o.optString("notes", ""), o.optBoolean("mandatory", false))
    }

    /** Public endpoint: where the app sends people to buy/renew and get support. */
    suspend fun appConfig(): AppConfig {
        val o = call(Request.Builder().url(url("app/config")).get().build())
        return AppConfig(o.optString("store_url", ""), o.optString("support_url", ""))
    }

    private fun parseSession(o: JSONObject) = Session(
        token = o.getString("token"),
        licenseExpiresAt = o.optString("license_expires_at", ""),
        maxDevices = o.optInt("max_devices", 1),
        devicesUsed = o.optInt("devices_used", 1),
    )
}
