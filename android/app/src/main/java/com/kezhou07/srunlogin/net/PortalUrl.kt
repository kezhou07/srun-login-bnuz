package com.kezhou07.srunlogin.net

import java.net.URI
import java.net.URLEncoder

object PortalUrl {
    const val DEFAULT = "https://172.31.8.202"
    private const val PORTAL_PAGE_PATH = "/srun_portal_pc"
    private const val PORTAL_THEME = "pro-new"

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

    /**
     * Build the HTTPS address of the Srun portal web page.
     *
     * The portal root is served over HTTPS but redirects to an HTTP copy of
     * index_1.html, which WebView rejects when cleartext traffic is disabled.
     * Loading the final portal page directly avoids that HTTP hop.
     */
    fun pageUrl(base: String, acId: String): String? {
        val normalized = normalize(base) ?: return null
        val id = acId.trim()
        if (id.isEmpty() || id.any { it.isWhitespace() }) return null
        return normalized + PORTAL_PAGE_PATH +
            "?ac_id=" + URLEncoder.encode(id, Charsets.UTF_8.name()) +
            "&theme=" + PORTAL_THEME
    }
}
