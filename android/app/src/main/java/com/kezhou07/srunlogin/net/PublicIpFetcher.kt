package com.kezhou07.srunlogin.net

import java.net.HttpURLConnection
import java.net.URL

/**
 * Best-effort public egress IP lookup.
 *
 * This uses the system TLS stack (never the portal's trust-all context) and a
 * short timeout. Failure is non-fatal: the result page simply shows "获取失败".
 */
object PublicIpFetcher {
    private val endpoints = listOf(
        "https://api.ipify.org",
        "https://4.ipw.cn",
        "https://ipv4.icanhazip.com",
    )

    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val ipv6Regex = Regex("^[0-9a-fA-F:]+$")

    fun fetch(): String? {
        for (endpoint in endpoints) {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(endpoint).openConnection() as HttpURLConnection
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "SrunLogin/1.0")
                connection.setRequestProperty("Accept", "text/plain")
                val code = connection.responseCode
                if (code !in 200..299) continue
                val text = connection.inputStream
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                    .trim()
                if (isIp(text)) return text
            } catch (e: Exception) {
                // Try the next endpoint.
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun isIp(text: String): Boolean {
        if (text.isEmpty() || text.length > 45) return false
        if (ipv4Regex.matches(text)) {
            return text.split('.').all { part ->
                val value = part.toIntOrNull()
                value != null && value in 0..255
            }
        }
        if (!text.contains(':')) return false
        return ipv6Regex.matches(text)
    }
}
