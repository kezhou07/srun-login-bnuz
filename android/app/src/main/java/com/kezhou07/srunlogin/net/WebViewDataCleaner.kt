package com.kezhou07.srunlogin.net

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase

object WebViewDataCleaner {
    /**
     * Clear WebView cookies, local storage, form data and cache.
     * Must be called from the main thread.
     */
    fun clear(context: Context) {
        try {
            val cookies = CookieManager.getInstance()
            cookies.removeAllCookies(null)
            cookies.flush()
            WebStorage.getInstance().deleteAllData()
            WebViewDatabase.getInstance(context).clearFormData()
            WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
            val webView = WebView(context)
            try {
                webView.clearCache(true)
                webView.clearFormData()
                webView.clearHistory()
            } finally {
                webView.destroy()
            }
        } catch (e: Exception) {
            // Best-effort cleanup: never block logout because WebView failed.
        }
    }
}
