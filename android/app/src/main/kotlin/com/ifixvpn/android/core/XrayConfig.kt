package com.ifixvpn.android.core

import org.json.JSONArray
import org.json.JSONObject

object XrayConfig {

    const val SOCKS_PORT = 10808

    /**
     * Private/LAN ranges — explicit CIDRs so we never need geoip.dat on device.
     * Covers RFC1918, loopback, link-local, CGNAT, multicast, and docs ranges.
     */
    private val PRIVATE_CIDRS = listOf(
        "0.0.0.0/8",
        "10.0.0.0/8",
        "100.64.0.0/10",
        "127.0.0.0/8",
        "169.254.0.0/16",
        "172.16.0.0/12",
        "192.0.0.0/24",
        "192.0.2.0/24",
        "192.168.0.0/16",
        "198.18.0.0/15",
        "198.51.100.0/24",
        "203.0.113.0/24",
        "224.0.0.0/4",
        "240.0.0.0/4",
        "255.255.255.255/32",
        "::1/128",
        "fc00::/7",
        "fe80::/10",
        "ff00::/8",
    )

    /** Builds a full Xray config (TUN inbound + local SOCKS) around one outbound. */
    fun build(outbound: JSONObject): String {
        val sniffing = JSONObject()
            .put("enabled", true)
            .put("destOverride", JSONArray(listOf("http", "tls", "quic")))
            .put("routeOnly", true)

        val inbounds = JSONArray()
            .put(JSONObject()
                .put("tag", "tun")
                .put("protocol", "tun")
                .put("settings", JSONObject().put("name", "xray0").put("MTU", 1500))
                .put("sniffing", sniffing))
            .put(JSONObject()
                .put("tag", "socks")
                .put("listen", "127.0.0.1")
                .put("port", SOCKS_PORT)
                .put("protocol", "socks")
                .put("settings", JSONObject().put("auth", "noauth").put("udp", true))
                .put("sniffing", sniffing))

        // Ensure proxy outbound has a stable tag for stats / routing
        if (!outbound.has("tag") || outbound.optString("tag").isEmpty()) {
            outbound.put("tag", "proxy")
        }

        val outbounds = JSONArray()
            .put(outbound)
            .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
            .put(JSONObject().put("tag", "block").put("protocol", "blackhole"))

        val dns = JSONObject()
            .put("servers", JSONArray(listOf("1.1.1.1", "8.8.8.8", "1.0.0.1")))
            .put("queryStrategy", "UseIPv4")

        val privateIps = JSONArray()
        for (cidr in PRIVATE_CIDRS) privateIps.put(cidr)

        val routing = JSONObject()
            .put("domainStrategy", "IPIfNonMatch")
            .put("rules", JSONArray()
                // Local / private traffic never goes through the proxy
                .put(JSONObject()
                    .put("type", "field")
                    .put("ip", privateIps)
                    .put("outboundTag", "direct"))
                // Block bittorrent by protocol if sniffed
                .put(JSONObject()
                    .put("type", "field")
                    .put("protocol", JSONArray(listOf("bittorrent")))
                    .put("outboundTag", "block"))
            )

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("stats", JSONObject())
            .put("policy", JSONObject().put("system", JSONObject()
                .put("statsOutboundUplink", true)
                .put("statsOutboundDownlink", true)))
            .put("dns", dns)
            .put("inbounds", inbounds)
            .put("outbounds", outbounds)
            .put("routing", routing)
            .toString()
    }
}
