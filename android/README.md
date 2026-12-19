# 师大智连 Android 客户端

原生 Kotlin 实现，包名 `com.kezhou07.srunlogin`，`minSdk 26`（Android 8.0+），无第三方运行时依赖。

## 功能

- 登录页打开时检测 Wi-Fi；未连接 Wi-Fi 或表单未填完整时禁用登录按钮。
- 认证请求固定走当前 Wi-Fi 网络：进程绑定到 Wi-Fi，同时开启移动数据时不会走移动数据；登录流程有 40 秒超时保护。
- 手动选择运营商：中国移动 `@cmcc`、中国电信 `@telecom`、校园内网 `@bnuz`、自定义后缀。
- 可折叠高级设置，预填认证地址 `https://172.31.8.202` 和 `ac_id 8`；留空会回退默认值，认证地址仅支持 HTTPS。
- 登录成功 / 失败各为独立页面；失败页可返回重新填写（保留原输入）或打开认证网址。
- 成功页显示登录结果、认证内网 IP 和公网 IP（公网 IP 异步查询，失败时显示“获取失败”）。
- 登录成功后使用 Android Keystore 中的 AES-GCM 密钥加密保存账号、密码、运营商、站点参数和上次成功 IP。
- 之后冷启动会自动在线检测；未在线则自动登录。Wi-Fi 未连接时回到登录页并禁用按钮。
- 内置 WebView 打开认证地址；只对当前认证地址主机允许自签证书。WebView 直接加载 HTTPS 认证页，避免门户根路径的 HTTP 跳转；网络安全配置仅对默认门户主机 `172.31.8.202` 放行明文，其他域名仍禁止 HTTP。
- “退出账号”优先调用门户 MacAuth 注销接口 `/cgi-bin/rad_user_dm`（带 SHA-1 签名），并回退到 `/cgi-bin/srun_portal`；注销后通过 `/cgi-bin/rad_user_info` 确认当前离线，再清除个人凭据、自动登录标记和 WebView 数据，保留认证地址与 `ac_id`。注销失败或仍在线时停留在成功页并允许重试。
- 所有页面右上角有“关于”入口；关于页显示版本、安装时间、更新检查、作者和 GitHub 链接，并包含“帮助”子页面。

## 构建

需要 JDK 17+、Android SDK `platforms;android-34`、`build-tools;34.0.0`（仓库带 Gradle wrapper 8.7）：

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```

APK 输出：

```
android/app/build/outputs/apk/debug/app-debug.apk
```

CI 配置见 `.github/workflows/android.yml`，产物名 `srun-login-debug`。

手机上的 Ubuntu ARM64 环境也能构建：需要使用 ARM64 版 `aapt2` / `zipalign`，并传入
`-Pandroid.aapt2FromMavenOverride=/usr/bin/aapt2`。

## 测试

`testDebugUnitTest` 使用原 Python 仓库的固定向量，覆盖 Srun 的 `xEncode`、自定义 Base64、HMAC-MD5、`chksum` 和 Python 风格 JSON 转义：

```bash
./gradlew testDebugUnitTest
```

真实账号登录无法在 CI 中测试，需要在校园网环境中手工验证。

## 安全与隐私

- 仅申请 `INTERNET` 和 `ACCESS_NETWORK_STATE`，不读取 SSID，不申请定位权限。
- 凭据使用 Android Keystore 加密，SharedPreferences 只保存密文；`allowBackup="false"`。
- `network_security_config.xml` 保持全局禁止明文，仅允许默认认证主机 `172.31.8.202` 的 HTTP 连接；应用图标和名称统一为“师大智连”。
- 公网 IP 查询会向以下 HTTPS 接口依次发起请求，直到拿到合法 IP；均失败显示“获取失败”：
  `api.ipify.org`、`4.ipw.cn`、`ipv4.icanhazip.com`。该查询使用系统 TLS，不复用认证地址的信任例外。
- 认证请求不跟随重定向，并禁用系统 HTTP 代理，避免本机代理干扰内网认证。
- v1 为浅色主题，强制不跟随系统深色反色。
