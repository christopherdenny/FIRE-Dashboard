package org.applebush.lidarr.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object Address {
    /** Validates the address the user typed. Plain http is only allowed to private addresses. */
    fun parse(raw: String): HttpUrl {
        val u = raw.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw LidarrException("That isn't a valid address. Include http:// or https://")
        if (u.username.isNotEmpty() || u.query != null) {
            throw LidarrException("Enter just the address, without a login or ?query.")
        }
        if (!u.isHttps && !isPrivateHost(u.host)) {
            throw LidarrException("Plain http is only allowed to LAN or Tailscale addresses. Use https:// for ${u.host}.")
        }
        return u
    }

    fun isPrivateHost(host: String): Boolean {
        if (host.endsWith(".ts.net")) return true   // MagicDNS: only resolves inside the tailnet
        val p = host.split('.')
        if (p.size != 4) return false
        val o = p.map { it.toIntOrNull() ?: return false }
        if (o.any { it !in 0..255 }) return false
        return o[0] == 10 ||
            o[0] == 127 ||
            (o[0] == 192 && o[1] == 168) ||
            (o[0] == 172 && o[1] in 16..31) ||
            (o[0] == 100 && o[1] in 64..127)     // Tailscale CGNAT range 100.64.0.0/10
    }

    fun sameServer(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port
}

/** The credentials every request to the Lidarr server carries. */
fun Config.headers(): Map<String, String> = buildMap {
    put("X-Api-Key", apiKey)
    if (cfClientId.isNotBlank() && cfClientSecret.isNotBlank()) {
        put("CF-Access-Client-Id", cfClientId)
        put("CF-Access-Client-Secret", cfClientSecret)
    }
}
