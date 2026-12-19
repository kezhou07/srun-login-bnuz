package com.kezhou07.srunlogin

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.kezhou07.srunlogin.auth.AuthEngine
import com.kezhou07.srunlogin.auth.AuthRequest
import com.kezhou07.srunlogin.auth.LoginResult
import com.kezhou07.srunlogin.auth.LoginState
import com.kezhou07.srunlogin.auth.LogoutResult
import com.kezhou07.srunlogin.data.SecureStore
import com.kezhou07.srunlogin.data.StoredState
import com.kezhou07.srunlogin.net.NetworkUtils
import com.kezhou07.srunlogin.net.PortalUrl
import com.kezhou07.srunlogin.net.WebViewDataCleaner
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private enum class Screen { LOGIN, LOADING, FAILURE, SUCCESS }

    private enum class OperatorOption(val label: String, val domain: String?) {
        MOBILE("中国移动", "@cmcc"),
        TELECOM("中国电信", "@telecom"),
        CAMPUS("校园内网", "@bnuz"),
        OTHER("自定义", null),
    }

    private lateinit var loginScreen: View
    private lateinit var loadingScreen: View
    private lateinit var failureScreen: View
    private lateinit var successScreen: View
    private lateinit var aboutEntry: View

    private lateinit var wifiChip: View
    private lateinit var wifiChipIcon: ImageView
    private lateinit var wifiChipText: TextView
    private lateinit var operatorField: View
    private lateinit var operatorValue: TextView
    private lateinit var accountInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var passwordToggle: ImageButton
    private lateinit var loginButton: Button
    private lateinit var loginHelp: TextView
    private lateinit var advancedHeader: View
    private lateinit var advancedChevron: ImageView
    private lateinit var advancedPanel: View
    private lateinit var portalInput: EditText
    private lateinit var acIdInput: EditText

    private lateinit var failureReason: TextView
    private lateinit var failureCode: TextView
    private lateinit var failureBackButton: Button
    private lateinit var failureOpenPortalButton: Button

    private lateinit var successTitle: TextView
    private lateinit var successSubtitle: TextView
    private lateinit var successResultValue: TextView
    private lateinit var successLocalIp: TextView
    private lateinit var successPublicIp: TextView
    private lateinit var logoutError: TextView
    private lateinit var logoutButton: Button
    private lateinit var openPortalButton: Button

    private lateinit var store: SecureStore
    private var storedState = StoredState()

    private val authExecutor = Executors.newSingleThreadExecutor()
    private val ipExecutor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private val customDomainRegex = Regex("^@[A-Za-z0-9][A-Za-z0-9._-]{0,31}$")

    private var wifiConnected = false
    private var submitting = false
    private var logoutInProgress = false
    private var selectedOperator: OperatorOption? = null
    private var customDomain = ""
    private var currentScreen = Screen.LOGIN
    private var currentRequest: AuthRequest? = null
    private var lastSuccessRequest: AuthRequest? = null
    private var lastSuccessIp = ""
    private var failurePortal = PortalUrl.DEFAULT
    private var failureAcId = StoredState.DEFAULT_AC_ID
    private var successSequence = 0
    private var loginTimeoutRunnable: Runnable? = null
    private var advancedExpanded = false

    private var wifiCallbacksRegistered = false
    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = postWifiRefresh()
        override fun onLost(network: Network) = postWifiRefresh()
        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) = postWifiRefresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()

        store = SecureStore(this)
        storedState = store.load()

        prefillForm(storedState)
        setupListeners()
        setupTextWatchers()

        refreshWifiState()

        val hasSavedCredentials = storedState.autoLogin &&
            storedState.username.isNotEmpty() &&
            storedState.password.isNotEmpty() &&
            selectedOperator != null
        val autoRequest = if (hasSavedCredentials) requestFromStoredState() else null

        if (autoRequest != null && wifiConnected) {
            startAutoLogin(autoRequest)
        } else {
            showScreen(Screen.LOGIN)
        }
    }

    override fun onResume() {
        super.onResume()
        registerWifiCallback()
        refreshWifiState()
    }

    override fun onPause() {
        unregisterWifiCallback()
        super.onPause()
    }

    override fun onDestroy() {
        unregisterWifiCallback()
        handler.removeCallbacksAndMessages(null)
        authExecutor.shutdownNow()
        ipExecutor.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (currentScreen) {
            Screen.LOGIN -> super.onBackPressed()
            Screen.LOADING -> finishAffinity()
            Screen.FAILURE -> showScreen(Screen.LOGIN)
            Screen.SUCCESS -> finishAffinity()
        }
    }

    private fun bindViews() {
        loginScreen = findViewById(R.id.loginScreen)
        loadingScreen = findViewById(R.id.loadingScreen)
        failureScreen = findViewById(R.id.failureScreen)
        successScreen = findViewById(R.id.successScreen)
        aboutEntry = findViewById(R.id.aboutEntry)

        wifiChip = findViewById(R.id.wifiChip)
        wifiChipIcon = findViewById(R.id.wifiChipIcon)
        wifiChipText = findViewById(R.id.wifiChipText)
        operatorField = findViewById(R.id.operatorField)
        operatorValue = findViewById(R.id.operatorValue)
        accountInput = findViewById(R.id.accountInput)
        passwordInput = findViewById(R.id.passwordInput)
        passwordToggle = findViewById(R.id.passwordToggle)
        loginButton = findViewById(R.id.loginButton)
        loginHelp = findViewById(R.id.loginHelp)
        advancedHeader = findViewById(R.id.advancedHeader)
        advancedChevron = findViewById(R.id.advancedChevron)
        advancedPanel = findViewById(R.id.advancedPanel)
        portalInput = findViewById(R.id.portalInput)
        acIdInput = findViewById(R.id.acIdInput)

        failureReason = findViewById(R.id.failureReason)
        failureCode = findViewById(R.id.failureCode)
        failureBackButton = findViewById(R.id.failureBackButton)
        failureOpenPortalButton = findViewById(R.id.failureOpenPortalButton)

        successTitle = findViewById(R.id.successTitle)
        successSubtitle = findViewById(R.id.successSubtitle)
        successResultValue = findViewById(R.id.successResultValue)
        successLocalIp = findViewById(R.id.successLocalIp)
        successPublicIp = findViewById(R.id.successPublicIp)
        logoutError = findViewById(R.id.logoutError)
        logoutButton = findViewById(R.id.logoutButton)
        openPortalButton = findViewById(R.id.openPortalButton)
    }

    private fun setupListeners() {
        operatorField.setOnClickListener {
            if (!submitting) showOperatorPicker()
        }
        passwordToggle.setOnClickListener { togglePasswordVisibility() }
        loginButton.setOnClickListener { startManualLogin() }
        advancedHeader.setOnClickListener {
            if (!submitting) setAdvancedExpanded(!advancedExpanded)
        }
        passwordInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                if (loginButton.isEnabled) startManualLogin()
                true
            } else {
                false
            }
        }
        failureBackButton.setOnClickListener { showScreen(Screen.LOGIN) }
        failureOpenPortalButton.setOnClickListener { openPortal(failurePortal, failureAcId) }
        aboutEntry.setOnClickListener { AboutActivity.start(this) }
        logoutButton.setOnClickListener { performLogout() }
        openPortalButton.setOnClickListener {
            openPortal(
                lastSuccessRequest?.portal ?: storedState.portal,
                lastSuccessRequest?.acId ?: storedState.acId
            )
        }
    }

    private fun setupTextWatchers() {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                refreshLoginState()
            }
        }
        for (field in listOf(accountInput, passwordInput, portalInput, acIdInput)) {
            field.addTextChangedListener(watcher)
        }
    }

    private fun prefillForm(state: StoredState) {
        portalInput.setText(state.portal)
        acIdInput.setText(state.acId)

        if (state.autoLogin && state.username.isNotEmpty() && state.password.isNotEmpty()) {
            accountInput.setText(state.username)
            passwordInput.setText(state.password)
            applyDomainToUi(state.domain)
        } else {
            selectedOperator = null
            customDomain = ""
            updateOperatorUi()
        }
    }

    private fun requestFromStoredState(): AuthRequest? {
        val portal = PortalUrl.normalize(storedState.portal) ?: return null
        if (storedState.username.isEmpty() || storedState.password.isEmpty()) return null
        val acId = storedState.acId.trim().ifEmpty { StoredState.DEFAULT_AC_ID }
        return AuthRequest(
            username = storedState.username,
            password = storedState.password,
            domain = storedState.domain,
            portal = portal,
            acId = acId,
        )
    }

    private fun resolvePortalInput(): String? {
        val raw = portalInput.text.toString()
        return if (raw.isBlank()) PortalUrl.DEFAULT else PortalUrl.normalize(raw)
    }

    private fun effectiveDomain(): String = when (val option = selectedOperator) {
        null -> ""
        OperatorOption.OTHER -> customDomain
        else -> option.domain.orEmpty()
    }

    private fun applyDomainToUi(domain: String) {
        when (domain) {
            "@cmcc" -> {
                selectedOperator = OperatorOption.MOBILE
                customDomain = ""
            }
            "@telecom" -> {
                selectedOperator = OperatorOption.TELECOM
                customDomain = ""
            }
            "@bnuz" -> {
                selectedOperator = OperatorOption.CAMPUS
                customDomain = ""
            }
            "" -> {
                selectedOperator = null
                customDomain = ""
            }
            else -> {
                selectedOperator = OperatorOption.OTHER
                customDomain = domain
            }
        }
        updateOperatorUi()
    }

    private fun updateOperatorUi() {
        val option = selectedOperator
        if (option == null) {
            operatorValue.text = "请选择运营商"
            operatorValue.setTextColor(getColor(R.color.text_muted))
        } else {
            val label = when (option) {
                OperatorOption.OTHER -> "自定义 $customDomain"
                else -> "${option.label} ${option.domain.orEmpty()}"
            }
            operatorValue.text = label
            operatorValue.setTextColor(getColor(R.color.text_primary))
        }
    }

    private fun showOperatorPicker() {
        val labels = arrayOf(
            "中国移动  @cmcc",
            "中国电信  @telecom",
            "校园内网  @bnuz",
            "自定义（手动输入）",
        )
        AlertDialog.Builder(this)
            .setTitle("选择运营商")
            .setItems(labels) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> selectOperator(OperatorOption.MOBILE, "")
                    1 -> selectOperator(OperatorOption.TELECOM, "")
                    2 -> selectOperator(OperatorOption.CAMPUS, "")
                    3 -> showCustomSuffixDialog()
                }
            }
            .show()
    }

    private fun selectOperator(option: OperatorOption, custom: String) {
        selectedOperator = option
        customDomain = if (option == OperatorOption.OTHER) custom else ""
        updateOperatorUi()
        refreshLoginState()
    }

    private fun normalizeCustomDomain(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val normalized = if (trimmed.startsWith("@")) trimmed else "@$trimmed"
        return if (customDomainRegex.matches(normalized)) normalized else null
    }

    private fun showCustomSuffixDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_custom_suffix, null)
        val input = view.findViewById<EditText>(R.id.customSuffixInput)
        if (selectedOperator == OperatorOption.OTHER && customDomain.isNotEmpty()) {
            input.setText(customDomain)
            input.setSelection(input.text.length)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("自定义运营商后缀")
            .setView(view)
            .setPositiveButton("确定", null)
            .setNegativeButton("取消", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val normalized = normalizeCustomDomain(input.text.toString())
                if (normalized == null) {
                    input.error = "请输入合法后缀，例如 @bnuz"
                } else {
                    selectOperator(OperatorOption.OTHER, normalized)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun togglePasswordVisibility() {
        val variation = passwordInput.inputType and InputType.TYPE_MASK_VARIATION
        val isVisible = variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val variationType = if (isVisible) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }
        passwordInput.inputType = InputType.TYPE_CLASS_TEXT or variationType
        passwordToggle.contentDescription = if (isVisible) "显示密码" else "隐藏密码"
        passwordInput.setSelection(passwordInput.text.length)
    }

    private fun setAdvancedExpanded(expanded: Boolean) {
        advancedExpanded = expanded
        advancedPanel.visibility = if (expanded) View.VISIBLE else View.GONE
        advancedChevron.animate()
            .rotation(if (expanded) 180f else 0f)
            .setDuration(160L)
            .start()
    }

    private fun validationIssue(): String? {
        val account = accountInput.text.toString().trim()
        val password = passwordInput.text.toString()

        if (!wifiConnected) return "未连接 Wi-Fi，请先连接校园网"

        if (selectedOperator == null) {
            return if (account.isEmpty() || password.isEmpty()) {
                "请选择运营商并填写学号、密码"
            } else {
                "请选择运营商"
            }
        }
        if (selectedOperator == OperatorOption.OTHER) {
            if (customDomain.isEmpty() || normalizeCustomDomain(customDomain) != customDomain) {
                return "请填写合法的自定义运营商后缀"
            }
        }
        if (account.isEmpty() || password.isEmpty()) return "请填写学号和密码"

        val portal = resolvePortalInput()
        if (portal == null) return "认证地址仅支持 https:// 开头，请检查高级设置"
        return null
    }

    private fun refreshLoginState() {
        val issue = validationIssue()
        val canLogin = issue == null && !submitting
        loginButton.isEnabled = canLogin
        loginButton.text = if (submitting) "登录中…" else "登录"

        if (submitting) {
            loginHelp.visibility = View.VISIBLE
            loginHelp.text = "正在认证，请稍候…"
        } else if (issue != null) {
            loginHelp.visibility = View.VISIBLE
            loginHelp.text = issue
        } else {
            loginHelp.visibility = View.INVISIBLE
            loginHelp.text = ""
        }

        val enabled = !submitting
        operatorField.isEnabled = enabled
        accountInput.isEnabled = enabled
        passwordInput.isEnabled = enabled
        passwordToggle.isEnabled = enabled
        advancedHeader.isEnabled = enabled
        portalInput.isEnabled = enabled
        acIdInput.isEnabled = enabled
    }

    private fun requestFromForm(): AuthRequest? {
        val portal = resolvePortalInput() ?: return null
        val acId = acIdInput.text.toString().trim().ifEmpty { StoredState.DEFAULT_AC_ID }
        return AuthRequest(
            username = accountInput.text.toString().trim(),
            password = passwordInput.text.toString(),
            domain = effectiveDomain(),
            portal = portal,
            acId = acId,
        )
    }

    private fun startManualLogin() {
        if (submitting) return
        if (validationIssue() != null) {
            refreshLoginState()
            return
        }
        if (NetworkUtils.bindProcessToWifi(this) == null) {
            wifiConnected = false
            updateWifiUi()
            refreshLoginState()
            return
        }
        val request = requestFromForm() ?: return

        hideKeyboard()
        submitting = true
        currentRequest = request
        refreshLoginState()
        scheduleLoginTimeout(request)

        authExecutor.execute {
            val result = AuthEngine.login(request, storedState.lastIp.ifBlank { null })
            handler.post {
                if (isFinishing || isDestroyed) return@post
                onLoginFinished(request, result)
            }
        }
    }

    private fun startAutoLogin(request: AuthRequest) {
        if (NetworkUtils.bindProcessToWifi(this) == null) {
            submitting = false
            currentRequest = null
            failurePortal = request.portal
            failureAcId = request.acId
            showFailure(LoginResult.Failure(
                "未连接 Wi-Fi，请先连接校园网 Wi-Fi 后重试。",
                "wifi_unavailable"
            ))
            return
        }
        currentRequest = request
        submitting = true
        showScreen(Screen.LOADING)
        scheduleLoginTimeout(request)

        authExecutor.execute {
            val result = AuthEngine.login(request, storedState.lastIp.ifBlank { null })
            handler.post {
                if (isFinishing || isDestroyed) return@post
                onLoginFinished(request, result)
            }
        }
    }

    private fun onLoginFinished(request: AuthRequest, result: LoginResult) {
        if (currentRequest !== request) return
        loginTimeoutRunnable?.let { handler.removeCallbacks(it) }
        loginTimeoutRunnable = null
        submitting = false
        when (result) {
            is LoginResult.Success -> {
                val newState = StoredState(
                    portal = request.portal,
                    acId = request.acId,
                    username = request.username,
                    password = request.password,
                    domain = request.domain,
                    autoLogin = true,
                    lastIp = result.ip,
                )
                storedState = newState
                val saved = store.save(newState)
                lastSuccessRequest = request
                lastSuccessIp = result.ip
                currentRequest = null
                showSuccess(result)
                if (!saved) {
                    Toast.makeText(this, "登录成功，但保存登录信息失败", Toast.LENGTH_LONG).show()
                }
            }
            is LoginResult.Failure -> {
                failurePortal = request.portal
                failureAcId = request.acId
                currentRequest = request
                showFailure(result)
            }
        }
    }

    private fun showFailure(result: LoginResult.Failure) {
        failureReason.text = result.reason
        val code = result.code
        if (code.isNullOrBlank()) {
            failureCode.text = ""
            failureCode.visibility = View.GONE
        } else {
            failureCode.text = "错误码：$code"
            failureCode.visibility = View.VISIBLE
        }
        showScreen(Screen.FAILURE)
    }

    private fun showSuccess(result: LoginResult.Success) {
        val alreadyOnline = result.state == LoginState.ALREADY_ONLINE
        successTitle.text = if (alreadyOnline) "已在线" else "登录成功"
        successSubtitle.text = if (alreadyOnline) "当前设备已经在线" else "校园网认证已完成"
        successResultValue.text = if (alreadyOnline) "已在线，无需登录" else "登录成功"
        successLocalIp.text = result.ip
        successPublicIp.text = "获取中…"
        successPublicIp.setTextColor(getColor(R.color.text_primary))
        logoutError.text = ""
        logoutError.visibility = View.GONE
        logoutButton.text = "退出账号"
        logoutButton.isEnabled = true
        openPortalButton.isEnabled = true
        logoutInProgress = false
        showScreen(Screen.SUCCESS)
        startPublicIpLookup()
    }

    private fun startPublicIpLookup() {
        val sequence = ++successSequence
        successPublicIp.text = "获取中…"
        successPublicIp.setTextColor(getColor(R.color.text_primary))
        ipExecutor.execute {
            val ip = AuthEngine.fetchPublicIp()
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (currentScreen == Screen.SUCCESS && sequence == successSequence) {
                    if (ip != null) {
                        successPublicIp.text = ip
                        successPublicIp.setTextColor(getColor(R.color.text_primary))
                    } else {
                        successPublicIp.text = "获取失败"
                        successPublicIp.setTextColor(getColor(R.color.warning))
                    }
                }
            }
        }
    }

    private fun performLogout() {
        if (logoutInProgress) return
        val request = lastSuccessRequest ?: run {
            showLogoutError("无法确定当前登录信息，请返回重新登录。")
            return
        }
        val ip = lastSuccessIp.ifBlank { storedState.lastIp }
        if (ip.isBlank()) {
            showLogoutError("无法确定当前认证 IP，请返回重新填写。")
            return
        }

        logoutInProgress = true
        logoutButton.isEnabled = false
        openPortalButton.isEnabled = false
        logoutButton.text = "退出中…"
        logoutError.visibility = View.GONE

        authExecutor.execute {
            val result = AuthEngine.logout(request, ip)
            handler.post {
                if (isFinishing || isDestroyed) return@post
                when (result) {
                    LogoutResult.Success -> finishLogout(request)
                    is LogoutResult.Failure -> {
                        logoutInProgress = false
                        logoutButton.text = "退出账号"
                        logoutButton.isEnabled = true
                        openPortalButton.isEnabled = true
                        showLogoutError(result.reason)
                    }
                }
            }
        }
    }

    private fun finishLogout(request: AuthRequest) {
        logoutInProgress = false
        submitting = false
        successSequence++

        val cleared = StoredState(
            portal = request.portal,
            acId = request.acId,
            username = "",
            password = "",
            domain = "",
            autoLogin = false,
            lastIp = "",
        )
        storedState = cleared
        val saved = store.save(cleared)
        if (!saved) {
            val clearedBlob = store.clear()
            if (!clearedBlob) {
                Toast.makeText(
                    this,
                    "已退出登录，但本地登录信息清理失败，请清除应用数据",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        lastSuccessRequest = null
        lastSuccessIp = ""
        currentRequest = null

        WebViewDataCleaner.clear(this)
        resetLoginUiAfterLogout(cleared)
        showScreen(Screen.LOGIN)
    }

    private fun resetLoginUiAfterLogout(state: StoredState) {
        accountInput.setText("")
        passwordInput.setText("")
        selectedOperator = null
        customDomain = ""
        updateOperatorUi()
        portalInput.setText(state.portal)
        acIdInput.setText(state.acId)
        setAdvancedExpanded(false)
        logoutError.text = ""
        logoutError.visibility = View.GONE
        logoutButton.text = "退出账号"
        logoutButton.isEnabled = true
        openPortalButton.isEnabled = true
        hideKeyboard()
    }

    private fun showLogoutError(message: String) {
        logoutError.text = message
        logoutError.visibility = View.VISIBLE
    }

    private fun openPortal(portal: String, acId: String) {
        val normalized = PortalUrl.normalize(portal)
        if (normalized == null) {
            Toast.makeText(this, "认证地址无效", Toast.LENGTH_SHORT).show()
            return
        }
        val safeAcId = acId.trim().ifEmpty { StoredState.DEFAULT_AC_ID }
        WebViewActivity.start(this, normalized, safeAcId)
    }

    private fun showScreen(screen: Screen) {
        currentScreen = screen
        loginScreen.visibility = if (screen == Screen.LOGIN) View.VISIBLE else View.GONE
        loadingScreen.visibility = if (screen == Screen.LOADING) View.VISIBLE else View.GONE
        failureScreen.visibility = if (screen == Screen.FAILURE) View.VISIBLE else View.GONE
        successScreen.visibility = if (screen == Screen.SUCCESS) View.VISIBLE else View.GONE
        if (screen == Screen.LOGIN) {
            refreshWifiState()
        } else {
            hideKeyboard()
        }
    }

    private fun refreshWifiState() {
        wifiConnected = NetworkUtils.bindProcessToWifi(this) != null
        updateWifiUi()
        refreshLoginState()
    }

    private fun scheduleLoginTimeout(request: AuthRequest) {
        loginTimeoutRunnable?.let { handler.removeCallbacks(it) }
        val runnable = Runnable {
            if (currentRequest !== request || !submitting) return@Runnable
            submitting = false
            currentRequest = null
            loginTimeoutRunnable = null
            failurePortal = request.portal
            failureAcId = request.acId
            showFailure(LoginResult.Failure(
                "登录超时，请确认已连接校园网 Wi-Fi 后重试。",
                "timeout"
            ))
            refreshLoginState()
        }
        loginTimeoutRunnable = runnable
        handler.postDelayed(runnable, 40_000L)
    }

    private fun updateWifiUi() {
        if (wifiConnected) {
            wifiChip.setBackgroundResource(R.drawable.bg_chip_connected)
            wifiChipIcon.setColorFilter(getColor(R.color.success))
            wifiChipText.setTextColor(getColor(R.color.success_text))
            wifiChipText.text = "已连接 Wi-Fi"
        } else {
            wifiChip.setBackgroundResource(R.drawable.bg_chip_disconnected)
            wifiChipIcon.setColorFilter(getColor(R.color.warning))
            wifiChipText.setTextColor(getColor(R.color.warning))
            wifiChipText.text = "未连接 Wi-Fi"
        }
    }

    private fun postWifiRefresh() {
        handler.post {
            if (!isFinishing && !isDestroyed) refreshWifiState()
        }
    }

    private fun registerWifiCallback() {
        if (wifiCallbacksRegistered) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(request, wifiCallback)
            wifiCallbacksRegistered = true
        } catch (e: Exception) {
            wifiCallbacksRegistered = false
        }
    }

    private fun unregisterWifiCallback() {
        if (!wifiCallbacksRegistered) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(wifiCallback)
        } catch (e: Exception) {
            // Ignore: the callback will be gone with the activity anyway.
        } finally {
            wifiCallbacksRegistered = false
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val focus = currentFocus
        if (imm != null && focus != null) {
            imm.hideSoftInputFromWindow(focus.windowToken, 0)
            focus.clearFocus()
        }
    }
}
