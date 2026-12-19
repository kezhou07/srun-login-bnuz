package com.kezhou07.srunlogin.auth

import com.kezhou07.srunlogin.net.PublicIpFetcher
import com.kezhou07.srunlogin.protocol.SrunClient
import com.kezhou07.srunlogin.protocol.SrunConfig
import com.kezhou07.srunlogin.protocol.SrunException
import com.kezhou07.srunlogin.protocol.SrunLocalIpException
import com.kezhou07.srunlogin.protocol.SrunNetworkException
import com.kezhou07.srunlogin.protocol.SrunProtocolException
import com.kezhou07.srunlogin.protocol.SrunRejectedException

data class AuthRequest(
    val username: String,
    val password: String,
    val domain: String,
    val portal: String,
    val acId: String,
) {
    val fullUsername: String
        get() {
            val user = username.trim()
            return if ('@' in user || domain.isEmpty()) user else user + domain
        }

    fun toClientConfig(): SrunConfig =
        SrunConfig(
            portal = portal,
            acId = acId,
            username = fullUsername,
            password = password,
        )
}

enum class LoginState {
    LOGGED_IN,
    ALREADY_ONLINE,
}

sealed class LoginResult {
    data class Success(val state: LoginState, val ip: String) : LoginResult()
    data class Failure(val reason: String, val code: String? = null) : LoginResult()
}

sealed class LogoutResult {
    object Success : LogoutResult()
    data class Failure(val reason: String) : LogoutResult()
}

object AuthEngine {
    fun login(request: AuthRequest, previousIp: String?): LoginResult {
        return try {
            val ip = SrunClient.resolveLocalIpv4(request.portal)
            val client = SrunClient(request.toClientConfig())

            if (client.onlineCheck(ip)) {
                return LoginResult.Success(LoginState.ALREADY_ONLINE, ip)
            }

            // DHCP may hand out a new IP while the previous session is still
            // online, which can make the new login fail with already_online.
            // Best-effort logout of the last known IP mirrors the Python script.
            if (!previousIp.isNullOrBlank() && previousIp != ip) {
                try {
                    client.logout(previousIp)
                } catch (e: SrunException) {
                    // Ignore: the following login attempt may still succeed.
                }
            }

            val reply = client.login(ip)
            if (reply.success) {
                val state = if (reply.code == "ok") {
                    LoginState.LOGGED_IN
                } else {
                    LoginState.ALREADY_ONLINE
                }
                LoginResult.Success(state, ip)
            } else {
                LoginResult.Failure(
                    friendlyReason(reply.code, reply.detail),
                    reply.code.ifBlank { null },
                )
            }
        } catch (e: SrunRejectedException) {
            LoginResult.Failure(
                friendlyReason(e.code, e.detail),
                e.code.ifBlank { null },
            )
        } catch (e: SrunLocalIpException) {
            LoginResult.Failure("获取本机 IP 失败，请检查 Wi-Fi 连接后重试。")
        } catch (e: SrunNetworkException) {
            LoginResult.Failure("无法连接认证服务器，请检查是否连接校园 Wi-Fi。")
        } catch (e: SrunProtocolException) {
            LoginResult.Failure("认证服务器返回了无法识别的数据，请稍后重试。")
        } catch (e: Exception) {
            LoginResult.Failure("登录失败，请稍后重试。")
        }
    }

    fun logout(request: AuthRequest, ip: String): LogoutResult {
        return try {
            val client = SrunClient(request.toClientConfig())
            val reply = client.logout(ip)
            if (!reply.success) return LogoutResult.Failure(logoutReason(reply.code))
            when (confirmOffline(client, ip)) {
                true -> LogoutResult.Success
                false -> LogoutResult.Failure(
                    "注销请求已发送，但当前设备仍在线，请稍后重试，或打开认证网址在「本地认证 → 自助服务」中下线设备。"
                )
                null -> LogoutResult.Failure("无法确认注销结果，请检查网络后重试。")
            }
        } catch (e: SrunNetworkException) {
            LogoutResult.Failure("无法连接认证服务器，请检查网络后重试。")
        } catch (e: SrunProtocolException) {
            LogoutResult.Failure("认证服务器返回了无法识别的数据，请稍后重试。")
        } catch (e: Exception) {
            LogoutResult.Failure("退出失败，请稍后重试。")
        }
    }

    /**
     * True = confirmed offline, false = still online, null = probe failed.
     */
    private fun confirmOffline(client: SrunClient, ip: String): Boolean? {
        return try {
            repeat(4) { attempt ->
                if (!client.queryOnline(ip)) return true
                if (attempt < 3) Thread.sleep(700)
            }
            false
        } catch (e: SrunException) {
            null
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    fun fetchPublicIp(): String? = PublicIpFetcher.fetch()

    private fun friendlyReason(code: String, detail: String?): String {
        val extra = detail.orEmpty()
        return when (code) {
            "password_error" -> "账号、密码或运营商有误，请检查后重试。"
            "user_already_online", "already_online" -> "账号已在线，无需重复登录。"
            "login_error" -> if (extra.contains("already_online", ignoreCase = true) ||
                extra.contains("E2620", ignoreCase = true)
            ) {
                "账号可能已在其他设备在线，请稍后重试。"
            } else {
                "认证被拒绝，请检查运营商或认证设备号，或稍后重试。"
            }
            "sign_error", "auth_info_error", "challenge_expire_error" ->
                "认证协议校验失败，请返回重新填写后重试。"
            "no_challenge" -> "认证服务器没有返回认证令牌，请稍后重试。"
            "user_not_found" -> "账号不存在，请检查学号。"
            else -> if (code.isBlank()) {
                "登录失败，请稍后重试。"
            } else {
                "登录失败，服务器返回错误：$code"
            }
        }
    }

    private fun logoutReason(code: String): String = when (code) {
        "not_online" -> "当前会话已不在线，请重试。"
        else -> if (code.isBlank()) {
            "退出失败，请稍后重试。"
        } else {
            "退出失败，服务器返回错误：$code"
        }
    }
}
