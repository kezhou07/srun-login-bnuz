package com.kezhou07.srunlogin

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import com.kezhou07.srunlogin.about.VersionComparator
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class AboutActivity : Activity() {

    companion object {
        private const val RELEASES_API =
            "https://api.github.com/repos/kezhou07/srun-login-bnuz/releases/latest"
        private const val REPO_URL = "https://github.com/kezhou07/srun-login-bnuz"
        private const val ISSUES_URL = "https://github.com/kezhou07/srun-login-bnuz/issues"
        private const val LICENSE_URL = "https://github.com/kezhou07/srun-login-bnuz/blob/main/LICENSE"

        fun start(context: Context) {
            context.startActivity(Intent(context, AboutActivity::class.java))
        }
    }

    private data class ReleaseInfo(val tagName: String, val htmlUrl: String)

    private lateinit var aboutAppName: TextView
    private lateinit var aboutVersion: TextView
    private lateinit var aboutInstallTime: TextView
    private lateinit var updateStatus: TextView
    private lateinit var updateRow: android.view.View

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var checking = false
    private var latestHtmlUrl: String? = null
    private var currentVersionName = "1.0.0"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        aboutAppName = findViewById(R.id.aboutAppName)
        aboutVersion = findViewById(R.id.aboutVersion)
        aboutInstallTime = findViewById(R.id.aboutInstallTime)
        updateStatus = findViewById(R.id.updateStatus)
        updateRow = findViewById(R.id.updateRow)

        val packageInfo = try {
            packageManager.getPackageInfo(packageName, 0)
        } catch (ignored: Exception) {
            null
        }
        val versionName = packageInfo?.versionName?.takeIf { it.isNotBlank() } ?: "1.0.0"
        val versionCode = try {
            if (packageInfo != null) {
                @Suppress("DEPRECATION")
                packageInfo.versionCode
            } else {
                1
            }
        } catch (ignored: Exception) {
            1
        }
        currentVersionName = versionName

        aboutVersion.text = "$versionName (Build $versionCode)"
        aboutInstallTime.text = formatInstallTime(packageInfo?.firstInstallTime ?: 0L)
        updateStatus.text = "点此检查 GitHub Releases 最新版本"
        try {
            aboutAppName.text = packageManager.getApplicationLabel(applicationInfo).toString()
        } catch (ignored: Exception) {
            aboutAppName.text = getString(R.string.app_name)
        }

        findViewById<ImageButton>(R.id.aboutBackButton).setOnClickListener {
            finish()
        }
        findViewById<android.view.View>(R.id.helpRow).setOnClickListener {
            HelpActivity.start(this)
        }
        findViewById<android.view.View>(R.id.authorRow).setOnClickListener {
            openUrl("https://github.com/kezhou07")
        }
        findViewById<android.view.View>(R.id.repoLinkRow).setOnClickListener {
            openUrl(REPO_URL)
        }
        findViewById<android.view.View>(R.id.issuesLinkRow).setOnClickListener {
            openUrl(ISSUES_URL)
        }
        findViewById<android.view.View>(R.id.licenseLinkRow).setOnClickListener {
            openUrl(LICENSE_URL)
        }
        updateRow.setOnClickListener {
            checkForUpdate()
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun formatInstallTime(timestamp: Long): String {
        if (timestamp <= 0L) return "未知"
        return try {
            SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(timestamp))
        } catch (ignored: Exception) {
            "未知"
        }
    }

    private fun checkForUpdate() {
        if (checking) return
        checking = true
        latestHtmlUrl = null
        updateStatus.isClickable = false
        updateStatus.setOnClickListener(null)
        updateStatus.setTextColor(getColor(R.color.text_soft))
        updateStatus.text = "正在检查更新…"

        executor.execute {
            val release = fetchLatestRelease()
            handler.post {
                if (isFinishing || isDestroyed) return@post
                checking = false
                showUpdateResult(release)
            }
        }
    }

    private fun fetchLatestRelease(): ReleaseInfo? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(RELEASES_API).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "srun-login-bnuz-android")

            val status = connection.responseCode
            if (status !in 200..299) return null

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name").orEmpty().trim()
            val htmlUrl = json.optString("html_url").orEmpty().trim()
            if (tagName.isBlank()) null else ReleaseInfo(tagName, htmlUrl)
        } catch (ignored: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun showUpdateResult(release: ReleaseInfo?) {
        if (release == null) {
            updateStatus.setTextColor(getColor(R.color.warning))
            updateStatus.text = "检查更新失败，请稍后重试"
            updateStatus.isClickable = false
            updateStatus.setOnClickListener(null)
            return
        }

        if (VersionComparator.isNewer(release.tagName, currentVersionName)) {
            val displayTag = if (release.tagName.startsWith("v", ignoreCase = true)) {
                release.tagName
            } else {
                "v${release.tagName}"
            }
            updateStatus.setTextColor(getColor(R.color.primary))
            updateStatus.text = "发现新版本 $displayTag，点此查看"
            latestHtmlUrl = release.htmlUrl
            updateStatus.isClickable = release.htmlUrl.isNotBlank()
            updateStatus.setOnClickListener {
                openUrl(latestHtmlUrl.orEmpty())
            }
        } else {
            updateStatus.setTextColor(getColor(R.color.success_text))
            updateStatus.text = "已是最新版本"
            updateStatus.isClickable = false
            updateStatus.setOnClickListener(null)
        }
    }

    private fun openUrl(url: String) {
        if (TextUtils.isEmpty(url)) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (ignored: ActivityNotFoundException) {
            Toast.makeText(this, "未找到可打开链接的应用", Toast.LENGTH_SHORT).show()
        } catch (ignored: Exception) {
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show()
        }
    }
}
