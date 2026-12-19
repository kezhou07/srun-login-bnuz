# 师大智连（srun-login-bnuz）

> **一句话介绍**：面向北京师范大学珠海校区（BNUZ）校园网的 Srun（深澜）自动登录工具，提供 Android 原生客户端与零第三方依赖的 Python 脚本，也支持 Windows 便携版和 OpenWrt 路由器部署。

> **当前版本**：1.0

站点参数（认证地址 `https://172.31.8.202`、`ac_id 8`、运营商后缀）已内置，同校同学**只需填学号和密码**；外校可改配置适配。

---

## 功能

### Android 原生客户端（`android/`）

Kotlin 实现，包名 `com.kezhou07.srunlogin`，`minSdk 26`（Android 8.0+），无第三方运行时依赖。

- 登录页检测 Wi-Fi，未连接或表单未填完整时禁用登录按钮；认证请求绑定 Wi-Fi，同时开移动数据也不会走流量，40 秒超时保护。
- 运营商可选：中国移动 `@cmcc`、中国电信 `@telecom`、校园内网 `@bnuz`、自定义后缀；高级设置可改认证地址（仅 HTTPS）和 `ac_id`。
- 首次登录成功后，用 Android Keystore 的 AES-GCM 密钥加密保存凭据与站点参数；之后冷启动自动在线检测，离线则自动登录。
- 成功页显示登录结果、认证内网 IP 和公网 IP；失败页可返回重填（保留原输入）或打开认证网址。
- 内置 WebView，仅对当前认证地址主机允许自签证书；退出账号先调用门户注销接口并确认离线，再清除凭据和 WebView 数据。
- 关于页提供版本、安装时间、更新检查、帮助与 GitHub 链接。
- 仅申请 `INTERNET` 和 `ACCESS_NETWORK_STATE` 权限，不读 SSID、不申请定位权限。

### Python 脚本（`srun_login.py`）

Python 3.8+，纯标准库，零第三方依赖，适用于 Linux / Android（Pydroid 3、Termux）/ iOS（Pythonista、a-Shell）/ OpenWrt。

- 已在线时秒退，不重复认证；`--force` 强制登录，`--logout` 注销。
- 首次运行自动进入配置向导（认证地址、`ac_id`、运营商、学号、密码），写入 `srun.conf` 并设为 `chmod 600`。
- 配置优先级：命令行参数 > 环境变量 > 配置文件 > 内置默认值；账号密码永远不写进代码。
- 认证失败或配置有误时，可在终端直接重填并自动重试一次（cron / 管道中不会询问）。
- 默认强制直连、不读系统代理（`use_proxy: true` 可开启）；认证页为自签证书，默认关闭 TLS 校验。
- 支持 `--selftest` 本地密码学自检、`-v` 调试输出，退出码 `0` 成功 / `1` 登录失败 / `2` 配置错误 / `3` 网络错误。

### 其他能力

- **Windows 便携版**：`win_entry.py` 配合 PyInstaller 打包单文件 exe，双击即用，配置跟随 exe。
- **OpenWrt 部署**：`openwrt/install.sh` 一键安装 Python 依赖、部署脚本、生成配置并写入每 5 分钟保活的 cron。
- **调试工具**：`srun_login_debug.py --dump` 对比抓包参数，`--check` 查询在线状态。
- **协议与排错文档**：`docs/PROTOCOL.md`、`docs/TROUBLESHOOTING.md`、`docs/CHANGELOG.md`。
- **测试与 CI**：67 个 Python 单元测试，Android 单元测试；GitHub Actions 覆盖 Python 3.9/3.11/3.12 与 Android 构建。

---

## 安装

### 方式一：下载现成包

到 [Releases](https://github.com/kezhou07/srun-login-bnuz/releases/latest) 下载最新的
`srun-login-bnuz-vX.Y.zip`，解压后包含：

- `srun-login.exe`：Windows 双击运行，无需安装 Python；
- `srun_login.py` + `srun.conf.example`：Python 脚本与配置模板。

> Android 客户端目前通过 CI 构建：在 GitHub Actions 的 Android 工作流中下载 `srun-login-debug` 产物（`app-debug.apk`），或按下方步骤本地构建。

### 方式二：从源码运行 Python 脚本

```bash
git clone https://github.com/kezhou07/srun-login-bnuz.git
cd srun-login-bnuz
python3 srun_login.py
```

首次运行会检测不到配置并进入向导，按提示填写即可。也可手动复制模板：

```bash
cp srun.conf.example srun.conf
# 编辑 srun.conf，至少填写 username 和 password
```

### 方式三：构建 Android 客户端

需要 JDK 17+、Android SDK `platforms;android-34`、`build-tools;34.0.0`（仓库自带 Gradle wrapper 8.7）：

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```

APK 输出在 `android/app/build/outputs/apk/debug/app-debug.apk`。更多细节见 [`android/README.md`](android/README.md)。

### 方式四：OpenWrt 路由器部署

把仓库传到路由器，在仓库目录执行：

```bash
./openwrt/install.sh
```

脚本会安装依赖、部署到 `/usr/bin/srun_login.py`、生成 `/etc/srun.conf`、试跑登录并写入 cron（每 5 分钟检查一次）。已有配置不会被覆盖。

### 方式五：自己打包 Windows exe

```bash
pip install pyinstaller
pyinstaller --onefile --console --name srun-login \
    --version-file win_version_info.txt \
    --add-data "srun.conf.example;." \
    win_entry.py
```

产物为 `dist/srun-login.exe`（约 9 MB）。`--add-data` 不能省，否则首次运行没有站点预设。

---

## 使用示例

### Android 客户端

1. 安装并打开「师大智连」，连接校园网 Wi-Fi（如 `BNUZ-Student`）。
2. 选择运营商，填写学号和密码；需要时展开高级设置修改认证地址或 `ac_id`。
3. 点击登录；成功后进入成功页，显示认证内网 IP 和公网 IP。
4. 下次冷启动会自动检测在线状态并自动登录；在成功页可「退出账号」。

### Python 命令行

```bash
# 首次配置向导（重新配置也可用）
python3 srun_login.py --setup

# 日常使用：已在线跳过，离线自动登录
python3 srun_login.py

# 指定配置文件 / 强制重新登录 / 输出调试信息
python3 srun_login.py --config /etc/srun.conf
python3 srun_login.py --force -v

# 注销当前会话
python3 srun_login.py --logout

# 只跑本地密码学自检（不联网）
python3 srun_login.py --selftest

# 手动指定认证 IP（多网卡或拿错地址时）
python3 srun_login.py --ip 10.8.1.23

# 通过环境变量传凭据（适合容器 / cron）
SRUN_USERNAME=2025xxx SRUN_PASSWORD=xxx python3 srun_login.py
```

定时保活示例：

```cron
*/5 * * * * /usr/bin/python3 /usr/bin/srun_login.py --config /etc/srun.conf >> /tmp/srun.log 2>&1
```

### 调试工具

```bash
# 只查询当前 IP 是否在线
python3 srun_login_debug.py --check

# 用抓包里的 challenge 重新计算参数，便于逐字节对比
python3 srun_login_debug.py --dump --token <challenge> --ip <抓包 IP>
```

### 配置字段

| 字段 | 说明 |
|---|---|
| `portal` | 认证接口地址，BNUZ 为 `https://172.31.8.202` |
| `domain` | 运营商后缀：`@cmcc` / `@telecom` / `@unicom` / `@bnuz` / 留空 |
| `ac_id` | 认证设备号，BNUZ 为 `8` |
| `username` / `password` | 学号与校园网密码（必填，勿提交到 git） |
| `ip` | 留空自动探测，NAT 环境下手动指定 |
| `verify_ssl` | 认证页为自签证书，默认 `false` |
| `use_proxy` | 默认 `false` 强制直连；学校要求走代理时才设为 `true` |

常见错误码与处理见 [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)。

---

## 目录结构

```text
.
├── srun_login.py            # Python 主程序：Srun 协议实现、登录/注销/向导/自检
├── srun_login_debug.py      # 调试工具：--dump 对比抓包、--check 查在线
├── win_entry.py             # Windows PyInstaller 入口（双击场景、配置跟随 exe）
├── win_version_info.txt     # exe 版本资源
├── srun.conf.example        # 配置模板（BNUZ 预设）
├── android/                 # Android 原生客户端（Kotlin / Gradle）
│   ├── app/src/main/        # Activity、Srun 协议、Keystore 存储、网络工具与布局资源
│   ├── app/src/test/        # 协议向量、URL、版本比较单元测试
│   ├── app/build.gradle.kts # 应用配置（minSdk 26 / targetSdk 34）
│   └── README.md            # Android 构建、功能与安全说明
├── openwrt/
│   ├── install.sh           # OpenWrt 一键部署脚本
│   └── crontab.example      # cron 保活示例
├── docs/
│   ├── PROTOCOL.md          # Srun 认证协议详解
│   ├── TROUBLESHOOTING.md   # 常见错误与排错手册
│   └── CHANGELOG.md         # 版本记录
├── tests/                   # Python 单元测试（配置、登录流程、协议）
├── .github/workflows/       # CI：Python 测试 + Android 测试与构建
├── LICENSE                  # MIT
└── README.md
```

---

## 测试

```bash
python3 -m unittest discover -s tests -v   # Python 单元测试
python3 srun_login.py --selftest           # 密码学自检
cd android && ./gradlew testDebugUnitTest  # Android 单元测试
```

---

## 说明与安全

- 本项目仅供**本人账号**的自动化登录使用。
- 认证页为内网 IP + 自签证书，脚本默认关闭 TLS 校验，仅限校园网内使用。
- `srun.conf` 含明文密码，请保持 `chmod 600`，不要提交到 git 或发给他人。
- 路由器 NAT 后多设备共用一个认证 IP，是否违反学校规定请自行判断。

## License

[MIT](LICENSE)
