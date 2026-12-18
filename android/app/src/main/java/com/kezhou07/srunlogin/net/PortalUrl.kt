package com.kezhou07.srunlogin.net

import java.net.URI

object PortalUrl {
    const val DEFAULT = "https://172.31.8.202"

    /**
     * Validate and normalize a portal base URL.
     *
     * Only HTTPS is supported by the app. The path (if any) is kept because the
     * Srun API paths are appended to this base. Queries, fragments and embedded
     * credentials are rejected.
     */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith("https://", ignoreCase = true)) return null
        if (trimmed.any { it.isWhitespace() }) return null
        return try {
            val uri = URI(trimmed)
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.host.isNullOrBlank()) return null
            if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
            "https://" + trimmed.substring("https://".length)
        } catch (e: Exception) {
            null
        }
    }
}
