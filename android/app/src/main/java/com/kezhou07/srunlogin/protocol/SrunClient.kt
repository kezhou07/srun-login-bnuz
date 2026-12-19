package com.kezhou07.srunlogin.protocol

import org.json.JSONObject
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

open class SrunException(message: String, cause: Throwable? = null) : Exception(message, cause)
class SrunNetworkException(message: String, cause: Throwable? = null) : SrunException(message, cause)
class SrunProtocolException(message: String, cause: Throwable? = null) : SrunException(message, cause)
class SrunLocalIpException(message: String) : SrunException(message)
class SrunRejectedException(
    val code: String,
    val detail: String? = null,
) : SrunException("认证被拒绝: ${code.ifBlank { "unknown" }}")

data class SrunConfig(
    val portal: String,
    val acId: String,
    val username: String,
    val password: String,
    val timeoutMs: Int = 8000,
    val n: String = SrunProtocol.N,
    val type: String = SrunProtocol.TYPE,
)

data class SrunReply(
    val code: String,
    val detail: String?,
    val success: Boolean,
)

/**
 * Minimal Srun HTTP client.
 *
 * The portal uses a self-signed certificate on an internal IP, so this client
 * intentionally trusts all certificates — but only for requests built from the
 * validated portal origin supplied to it. It never follows redirects, disables
 * system HTTP proxy use (which commonly breaks campus network logins), and
 * keeps cookies manually between get_challenge and srun_portal.
 */
class SrunClient(private val config: SrunConfig) {
    private val portal = config.portal.trimEnd('/')
    private val cookies = LinkedHashMap<String, String>()

    fun login(ip: String): SrunReply {
        val ts = System.currentTimeMillis().toString()
        val cb = callback(ts)
        val challengeReply = getJson(
            "/cgi-bin/get_challenge",
            linkedMapOf(
                "callback" to cb,
                "username" to config.username,
                "ip" to ip,
                "_" to ts,
            )
        )
        val token = challengeReply.optString("challenge")
        if (token.isBlank()) {
            val code = firstNonEmpty(challengeReply.optString("error"), challengeReply.optString("res"))
            if (code.isNotEmpty()) {
                throw SrunRejectedException(code, detailOf(challengeReply, code))
            }
            throw SrunProtocolException("get_challenge 未返回 challenge")
        }

        val auth = SrunProtocol.buildAuth(
            username = config.username,
            password = config.password,
            ip = ip,
            acid = config.acId,
            token = token,
            n = config.n,
            type = config.type,
        )
        val reply = getJson(
            "/cgi-bin/srun_portal",
            linkedMapOf(
                "callback" to cb,
                "action" to "login",
                "username" to config.username,
                "password" to auth.passwordField,
                "os" to "AndroidOS",
                "name" to "Smartphones/PDAs/Tablets",
                "double_stack" to "0",
                "chksum" to auth.chksum,
                "info" to auth.info,
                "ac_id" to config.acId,
                "ip" to ip,
                "n" to config.n,
                "type" to config.type,
                "backup_auth" to "0",
                "_" to ts,
            )
        )
        val code = firstNonEmpty(reply.optString("error"), reply.optString("res"))
        return SrunReply(code, detailOf(reply, code), code in SUCCESS_CODES)
    }

    fun onlineCheck(ip: String): Boolean {
        return try {
            queryOnline(ip)
        } catch (e: SrunException) {
            // The Python implementation treats a failed online probe as
            // "not online" and lets the login request produce the real error.
            false
        }
    }

    /**
     * Same probe as [onlineCheck] but propagates network/protocol errors so a
     * logout confirmation can distinguish "offline" from "could not check".
     */
    fun queryOnline(ip: String): Boolean {
        val bare = config.username.substringBefore("@")
        val candidates = if (bare == config.username) listOf(bare) else listOf(bare, config.username)
        for (username in candidates) {
            val ts = System.currentTimeMillis().toString()
            val reply = getJson(
                "/cgi-bin/rad_user_info",
                linkedMapOf(
                    "callback" to "cb",
                    "username" to username,
                    "ip" to ip,
                    "_" to ts,
                )
            )
            if (reply.optString("error") == "ok") {
                return reply.optString("online_ip") == ip
            }
        }
        return false
    }

    fun logout(ip: String): SrunReply {
        // This portal runs in MacAuth mode: the portal's own logout button
        // unbinds the device through rad_user_dm with a SHA-1 signature. The
        // plain srun_portal logout is kept as a fallback for other portals.
        var macReply: SrunReply? = null
        var macError: SrunException? = null
        try {
            macReply = logoutMacAuth(ip)
            if (macReply.success) return macReply
        } catch (e: SrunException) {
            macError = e
        }
        return try {
            val normalReply = logoutNormal(ip)
            if (normalReply.success) normalReply else macReply ?: normalReply
        } catch (e: SrunException) {
            throw macError ?: e
        }
    }

    private fun logoutMacAuth(ip: String): SrunReply {
        val ts = System.currentTimeMillis().toString()
        val time = (System.currentTimeMillis() / 1000).toString()
        val username = config.username.substringBefore("@")
        val unbind = "1"
        val sign = SrunProtocol.macLogoutSign(time, username, ip, unbind)
        val raw = rawGet(
            "/cgi-bin/rad_user_dm",
            linkedMapOf(
                "callback" to callback(ts),
                "ip" to ip,
                "username" to username,
                "time" to time,
                "unbind" to unbind,
                "sign" to sign,
            )
        )
        return parseLogoutReply(raw)
    }

    private fun logoutNormal(ip: String): SrunReply {
        val ts = System.currentTimeMillis().toString()
        val raw = rawGet(
            "/cgi-bin/srun_portal",
            linkedMapOf(
                "callback" to callback(ts),
                "action" to "logout",
                "username" to config.username,
                "ip" to ip,
                "ac_id" to config.acId,
                "_" to ts,
            )
        )
        return parseLogoutReply(raw)
    }

    private fun parseLogoutReply(raw: String): SrunReply {
        val text = raw.trim()
        if (text.contains("not online", ignoreCase = true)) {
            // Already offline means the desired end state is already reached.
            // The same applies to the JSON {"error":"not_online"} response.
            return SrunReply("ok", null, true)
        }
        val reply = parseJsonObject(text)
        val code = firstNonEmpty(reply.optString("error"), reply.optString("res"))
        val success = code == "ok" || code == "not_online"
        return SrunReply(code, detailOf(reply, code), success)
    }

    private fun getJson(path: String, params: LinkedHashMap<String, String>): JSONObject =
        parseJsonObject(rawGet(path, params))

    private fun rawGet(path: String, params: LinkedHashMap<String, String>): String {
        val query = params.entries.joinToString("&") {
            "${urlEnc(it.key)}=${urlEnc(it.value)}"
        }
        val url = try {
            URL(portal + path + "?" + query)
        } catch (e: Exception) {
            throw SrunNetworkException("认证地址无效", e)
        }
        val connection: HttpURLConnection = try {
            url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        } catch (e: Exception) {
            throw SrunNetworkException("无法建立连接", e)
        }
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = config.timeoutMs
            connection.readTimeout = config.timeoutMs
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Referer", "$portal/")
            connection.setRequestProperty("Origin", portal)
            connection.setRequestProperty("Accept", "*/*")
            if (cookies.isNotEmpty()) {
                connection.setRequestProperty(
                    "Cookie",
                    cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                )
            }
            if (connection is HttpsURLConnection) {
                connection.sslSocketFactory = sslContext.socketFactory
                connection.hostnameVerifier = trustAllHosts
            }

            val code = connection.responseCode
            collectCookies(connection)
            if (code !in 200..299) {
                throw SrunNetworkException("HTTP $code")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: SrunException) {
            throw e
        } catch (e: Exception) {
            throw SrunNetworkException(e.message ?: e.javaClass.simpleName, e)
        } finally {
            connection.disconnect()
        }
    }

    private fun collectCookies(connection: HttpURLConnection) {
        val headers = connection.headerFields
        for ((name, values) in headers) {
            if (name == null || !name.equals("Set-Cookie", ignoreCase = true)) continue
            for (header in values) {
                val pair = header.substringBefore(';')
                val equals = pair.indexOf('=')
                if (equals > 0) {
                    cookies[pair.substring(0, equals).trim()] = pair.substring(equals + 1).trim()
                }
            }
        }
    }

    private fun parseJsonObject(text: String): JSONObject {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw SrunProtocolException("portal 返回空响应")
        val left = trimmed.indexOf('(')
        val right = trimmed.lastIndexOf(')')
        val jsonText = if (left != -1 && right > left) trimmed.substring(left + 1, right) else trimmed
        return try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw SrunProtocolException("无法解析响应", e)
        }
    }

    private fun callback(ts: String): String {
        val value = ts.toLongOrNull() ?: 0L
        return "jQuery${value % 1_000_000}_$ts"
    }

    private fun urlEnc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun firstNonEmpty(first: String?, second: String?): String {
        if (!first.isNullOrBlank()) return first.trim()
        if (!second.isNullOrBlank()) return second.trim()
        return ""
    }

    private fun detailOf(reply: JSONObject, code: String): String? {
        val detail = firstNonEmpty(reply.optString("error_msg"), reply.optString("res"))
        if (detail.isEmpty() || detail == code) return null
        return detail
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
            .take(200)
    }

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13)"
        private val SUCCESS_CODES = setOf("ok", "user_already_online", "already_online")

        private val trustAllHosts = HostnameVerifier { _, _ -> true }

        private val sslContext: SSLContext by lazy {
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    // The portal is an internal IP with a self-signed certificate.
                }

                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    // Same as checkClientTrusted; scoped to this client's portal origin.
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
            }
        }

        /**
         * Resolve the local IPv4 address used to reach the portal.
         * Connecting a UDP socket does not send any packet; it only asks the
         * kernel which local address would be selected.
         */
        fun resolveLocalIpv4(portalUrl: String): String {
            val host = try {
                URI(portalUrl).host
            } catch (e: Exception) {
                null
            }
            if (host.isNullOrBlank()) throw SrunLocalIpException("认证地址无法解析")
            try {
                val target = InetAddress.getAllByName(host).firstOrNull { it is Inet4Address }
                    ?: throw SrunLocalIpException("认证地址没有可用的 IPv4 地址")
                val socket = DatagramSocket()
                try {
                    socket.connect(target, 443)
                    val local = socket.localAddress
                    if (local is Inet4Address && !local.isLoopbackAddress && !local.isAnyLocalAddress) {
                        val address = local.hostAddress
                        if (!address.isNullOrBlank()) return address
                    }
                } finally {
                    socket.close()
                }
            } catch (e: SrunLocalIpException) {
                throw e
            } catch (e: Exception) {
                throw SrunLocalIpException("获取本机 IP 失败")
            }
            throw SrunLocalIpException("获取本机 IP 失败")
        }
    }
}
