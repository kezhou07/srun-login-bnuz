package com.kezhou07.srunlogin

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import com.kezhou07.srunlogin.net.PortalUrl

class WebViewActivity : Activity() {

    companion object {
        private const val EXTRA_PORTAL = "extra_portal"

        fun start(context: Context, portal: String) {
            context.startActivity(
                Intent(context, WebViewActivity::class.java)
                    .putExtra(EXTRA_PORTAL, portal)
            )
        }
    }

    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var errorOverlay: View
    private lateinit var errorText: TextView
    private lateinit var retryButton: Button

    private var portalUrl = ""
    private var portalHost = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val normalized = PortalUrl.normalize(intent.getStringExtra(EXTRA_PORTAL).orEmpty())
        if (normalized == null) {
            finish()
            return
        }
        portalUrl = normalized
        portalHost = Uri.parse(normalized).host.orEmpty()
        if (portalHost.isBlank()) {
            finish()
            return
        }

        setContentView(R.layout.activity_webview)
        val backButton = findViewById<ImageButton>(R.id.webBackButton)
        webView = findViewById(R.id.webView)
        progress = findViewById(R.id.webProgress)
        errorOverlay = findViewById(R.id.webErrorOverlay)
        errorText = findViewById(R.id.webErrorText)
        retryButton = findViewById(R.id.webRetryButton)

        backButton.setOnClickListener { handleBack() }
        retryButton.setOnClickListener {
            errorOverlay.visibility = View.GONE
            progress.visibility = View.VISIBLE
            progress.progress = 0
            webView.reload()
        }

        setupWebView()
        webView.loadUrl("$portalUrl/")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBack()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility =
                    if (newProgress >= 100 || errorOverlay.visibility == View.VISIBLE) {
                        View.GONE
                    } else {
                        View.VISIBLE
                    }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                errorOverlay.visibility = View.GONE
                progress.visibility = View.VISIBLE
                progress.progress = 0
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (errorOverlay.visibility != View.VISIBLE) {
                    progress.visibility = View.GONE
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") return false
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (e: ActivityNotFoundException) {
                    true
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    val description = error?.description?.toString().orEmpty()
                    showError(
                        if (description.isBlank()) "页面加载失败" else "页面加载失败：$description"
                    )
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                if (request?.isForMainFrame == true) {
                    val status = errorResponse?.statusCode ?: 0
                    if (status >= 400) {
                        showError("页面加载失败（HTTP $status）")
                    }
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                val host = error?.url?.let { Uri.parse(it).host }
                if (host != null && host.equals(portalHost, ignoreCase = true)) {
                    // The campus portal uses a self-signed certificate. This
                    // exception is deliberately scoped to the configured host.
                    handler?.proceed()
                } else {
                    handler?.cancel()
                    showError("安全证书校验失败，无法打开认证页面。")
                }
            }
        }
    }

    private fun showError(message: String) {
        progress.visibility = View.GONE
        errorText.text = message
        errorOverlay.visibility = View.VISIBLE
    }

    private fun handleBack() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            finish()
        }
    }
}
