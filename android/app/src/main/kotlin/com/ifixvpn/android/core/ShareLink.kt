package com.ifixvpn.android.core

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/**
 * Parses vless:// vmess:// trojan:// ss:// share links (delivered by the backend)
 * into an Xray outbound JSON object tagged "proxy".
 */
object ShareLink {

    class ParseException(msg: String) : Exception(msg)

    /** Display name from URI fragment (#name), or a short default. */
    fun remark(link: String): String {
        val frag = link.substringAfter('#', "").trim()
        if (frag.isNotEmpty()) {
            return try { URLDecoder.decode(frag, "UTF-8") } catch (_: Exception) { frag }.take(48)
        }
        val proto = when {
            link.startsWith("vless://") -> "VLESS"
            link.startsWith("vmess://") -> "VMess"
            link.startsWith("trojan://") -> "Trojan"
            link.startsWith("ss://") -> "SS"
            else -> "Custom"
        }
        return "کانفیگ $proto"
    }

    fun toOutbound(link: String): JSONObject {
        val l = link.trim()
        return when {
            l.startsWith("vless://") -> vless(l)
            l.startsWith("vmess://") -> vmess(l)
            l.startsWith("trojan://") -> trojan(l)
            l.startsWith("ss://") -> shadowsocks(l)
            else -> throw ParseException("پروتکل پشتیبانی نمی‌شود")
        }
    }

    /** host:port of the outbound, used by the core for dialing diagnostics. */
    fun endpoint(out: JSONObject): String {
        val s = out.getJSONObject("settings")
        val node = when {
            s.has("vnext") -> s.getJSONArray("vnext").getJSONObject(0)
            else -> s.getJSONArray("servers").getJSONObject(0)
        }
        return "${node.getString("address")}:${node.getInt("port")}"
    }

    /** (host, port) of a server link, or null if it cannot be parsed. Used for latency tests. */
    fun hostPort(link: String): Pair<String, Int>? = try {
        val s = toOutbound(link).getJSONObject("settings")
        val node = if (s.has("vnext")) s.getJSONArray("vnext").getJSONObject(0) else s.getJSONArray("servers").getJSONObject(0)
        node.getString("address") to node.getInt("port")
    } catch (_: Exception) { null }

    // ---- helpers -----------------------------------------------------------------------------

    /**
     * Recent Xray rejects VLESS/Trojan with security=none when the address is a public IP.
     * Mapping to *.sslip.io keeps the same destination while satisfying the "domain" rule.
     */
    private fun dialAddress(host: String?, security: String): String {
        val h = (host ?: "").trim().trimStart('[').trimEnd(']')
        if (h.isEmpty()) return h
        val sec = security.lowercase()
        if (sec !in setOf("", "none") && sec != "null") return h
        if (!h.matches(Regex("""^(\d{1,3}\.){3}\d{1,3}$"""))) return h
        val parts = h.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return h
        val a = parts[0]
        if (a == 10 || a == 127 || (a == 172 && parts[1] in 16..31) || (a == 192 && parts[1] == 168)) return h
        return "$h.sslip.io"
    }


    private fun query(u: URI): Map<String, String> {
        val q = u.rawQuery ?: return emptyMap()
        return q.split("&").filter { it.isNotEmpty() }.associate {
            val i = it.indexOf('=')
            if (i < 0) dec(it) to "" else dec(it.substring(0, i)) to dec(it.substring(i + 1))
        }
    }

    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")

    private fun b64(s: String): String {
        var fixed = s.trim().replace('-', '+').replace('_', '/').trimEnd('=')
        while (fixed.length % 4 != 0) fixed += "="
        return String(Base64.decode(fixed, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun stream(
        net: String, security: String, q: (String) -> String,
    ): JSONObject {
        val network = when (net) { "", "tcp", "raw" -> "tcp"; "h2" -> "http"; else -> net }
        val ss = JSONObject().put("network", network)

        when (network) {
            "ws" -> ss.put("wsSettings", JSONObject()
                .put("path", q("path").ifEmpty { "/" })
                .put("headers", JSONObject().put("Host", q("host"))))
            "grpc" -> ss.put("grpcSettings", JSONObject()
                .put("serviceName", q("serviceName").ifEmpty { q("path") })
                .put("multiMode", q("mode") == "multi"))
            "httpupgrade" -> ss.put("httpupgradeSettings", JSONObject()
                .put("path", q("path").ifEmpty { "/" }).put("host", q("host")))
            "xhttp", "splithttp" -> ss.put("xhttpSettings", JSONObject()
                .put("path", q("path").ifEmpty { "/" }).put("host", q("host")).put("mode", q("mode").ifEmpty { "auto" }))
            "http" -> ss.put("httpSettings", JSONObject()
                .put("path", q("path").ifEmpty { "/" })
                .put("host", JSONArray(q("host").split(",").filter { it.isNotBlank() })))
            "tcp" -> if (q("headerType") == "http") {
                ss.put("tcpSettings", JSONObject().put("header", JSONObject()
                    .put("type", "http")
                    .put("request", JSONObject()
                        .put("path", JSONArray(q("path").ifEmpty { "/" }.split(",")))
                        .put("headers", JSONObject().put("Host", JSONArray(q("host").split(",")))))))
            }
        }

        when (security) {
            "tls" -> {
                ss.put("security", "tls")
                val insecure = q("allowInsecure") == "1" || q("insecure") == "1" || q("allowInsecure") == "true"
                val t = JSONObject().put("allowInsecure", insecure)
                val sni = q("sni").ifEmpty { q("host") }
                if (sni.isNotEmpty()) t.put("serverName", sni)
                if (q("fp").isNotEmpty()) t.put("fingerprint", q("fp"))
                if (q("alpn").isNotEmpty()) t.put("alpn", JSONArray(q("alpn").split(",")))
                ss.put("tlsSettings", t)
            }
            "reality" -> {
                ss.put("security", "reality")
                ss.put("realitySettings", JSONObject()
                    .put("serverName", q("sni"))
                    .put("fingerprint", q("fp").ifEmpty { "chrome" })
                    .put("publicKey", q("pbk"))
                    .put("shortId", q("sid"))
                    .put("spiderX", q("spx")))
            }
            else -> ss.put("security", "none")
        }
        return ss
    }

    private fun base(protocol: String, settings: JSONObject, stream: JSONObject) = JSONObject()
        .put("tag", "proxy").put("protocol", protocol)
        .put("settings", settings).put("streamSettings", stream)

    // ---- protocols ---------------------------------------------------------------------------

    private fun vless(link: String): JSONObject {
        val u = URI(link)
        val q = query(u)
        val user = JSONObject().put("id", u.userInfo ?: throw ParseException("UUID ندارد"))
            .put("encryption", q["encryption"] ?: "none")
        q["flow"]?.takeIf { it.isNotEmpty() }?.let { user.put("flow", it) }
        val settings = JSONObject().put("vnext", JSONArray().put(JSONObject()
            .put("address", dialAddress(u.host, q["security"] ?: "none")).put("port", if (u.port > 0) u.port else 443).put("users", JSONArray().put(user))))
        val st = stream(q["type"] ?: "tcp", q["security"] ?: "none") { q[it] ?: "" }
        return base("vless", settings, st)
    }

    private fun vmess(link: String): JSONObject {
        val j = JSONObject(b64(link.removePrefix("vmess://")))
        fun s(k: String) = j.optString(k, "")
        val user = JSONObject().put("id", s("id"))
            .put("alterId", j.optString("aid", "0").toIntOrNull() ?: 0)
            .put("security", s("scy").ifEmpty { "auto" })
        val settings = JSONObject().put("vnext", JSONArray().put(JSONObject()
            .put("address", dialAddress(s("add"), if (s("tls") == "tls") "tls" else "none")).put("port", j.optString("port", "443").toInt())
            .put("users", JSONArray().put(user))))
        val sec = if (s("tls") == "tls") "tls" else "none"
        val st = stream(s("net"), sec) { k -> if (k == "headerType") s("type") else s(k) }
        return base("vmess", settings, st)
    }

    private fun trojan(link: String): JSONObject {
        val u = URI(link)
        val q = query(u)
        val settings = JSONObject().put("servers", JSONArray().put(JSONObject()
            .put("address", dialAddress(u.host, q["security"] ?: "none")).put("port", if (u.port > 0) u.port else 443)
            .put("password", dec(u.rawUserInfo ?: throw ParseException("رمز ندارد")))))
        val st = stream(q["type"] ?: "tcp", q["security"] ?: "none") { q[it] ?: "" }
        return base("trojan", settings, st)
    }

    private fun shadowsocks(link: String): JSONObject {
        var body = link.removePrefix("ss://").substringBefore('#')
        val plugin = body.substringAfter('?', "")
        body = body.substringBefore('?')
        val method: String; val password: String; val host: String; val port: Int
        if (body.contains('@')) {
            val cred = body.substringBeforeLast('@')
            val hp = body.substringAfterLast('@')
            val decoded = if (cred.contains(':')) dec(cred) else b64(cred)
            method = decoded.substringBefore(':'); password = decoded.substringAfter(':')
            host = hp.substringBeforeLast(':'); port = hp.substringAfterLast(':').toInt()
        } else {
            val decoded = b64(body)
            method = decoded.substringBefore(':')
            val rest = decoded.substringAfter(':')
            password = rest.substringBeforeLast('@')
            val hp = rest.substringAfterLast('@')
            host = hp.substringBeforeLast(':'); port = hp.substringAfterLast(':').toInt()
        }
        val settings = JSONObject().put("servers", JSONArray().put(JSONObject()
            .put("address", host.trim('[', ']')).put("port", port)
            .put("method", method).put("password", password)))
        return base("shadowsocks", settings, JSONObject().put("network", "tcp").put("security", "none"))
            .also { if (plugin.isNotEmpty()) throw ParseException("پلاگین SS پشتیبانی نمی‌شود") }
    }
}
