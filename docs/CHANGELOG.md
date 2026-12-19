# CHANGELOG

版本格式遵循 [Semantic Versioning](https://semver.org/)，
记录格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.0.0/)。

---

## [1.0] - 2026-12-19

当前统一发布版本：Python 脚本、Windows exe 版本资源、Android 客户端均为 `1.0`。

### Added

- Android 原生客户端「师大智连」：登录与退出账号、运营商切换、Keystore 加密保存凭据、
  冷启动自动登录、关于页与更新检查、帮助页，以及协议与版本比较单元测试。
- `.github/workflows/android.yml`：Android 单元测试与 debug APK 构建。

### Changed

- 版本号统一为 `1.0`（此前 Python 脚本与 Windows exe 为 `1.1.7`，Android 客户端为 `1.0.0`）。
- README 补充当前版本 `1.0`，Release 压缩包命名改为 `srun-login-bnuz-vX.Y.zip`，
  Windows exe 打包命令加入 `--version-file win_version_info.txt`。

> 下方仍保留此前 1.1.x 等版本的历史记录，仅作历史参考；当前对外版本为 1.0。

## [1.1.7] - 2026-12-05

系统代理导致认证失败，这是实测复现的真 bug。

### Fixed

- **装了 Clash / v2rayN 之类的人永远认证不上。**
  `urllib.request.build_opener()` 默认会挂 `ProxyHandler`，读取 `HTTP_PROXY` /
  `HTTPS_PROXY`，Windows 上还会读注册表里的 IE 代理设置。认证接口是内网地址
  `172.31.8.202`，走代理必然失败，而报错只有「网络错误」，完全指向不了代理。
  现在默认注入 `ProxyHandler({})` 强制直连，需要走代理的学校可设 `use_proxy: true`。

  实测对比（`HTTP_PROXY=http://127.0.0.1:9`）：

  | 配置 | 结果 |
  |---|---|
  | 默认 | 正常到达 portal |
  | `use_proxy: true` | `[!] 网络错误: 由于目标计算机积极拒绝` |

- **配置读坏 / 还是模板时，不给重填机会**：
  `load_config` 解析失败（少个逗号就废）和 `password == "REPLACE_ME"`
  这两条路径原来直接 `return 2`，用户只能盯着报错。
  现在和缺凭据、登录失败一样，会问「要重新填写吗」。
  `_offer_reconfigure()` 增加 `target` 参数，配置还没加载成功时也能指定路径。

### Added

- `.gitattributes`：统一 LF，避免 Windows 提交后 `.sh` 变 CRLF 在 Linux 上跑挂
- `win_version_info.txt`：exe 的版本资源（属性里能看到版本号、产品名、许可证）
- README 补「系统要求」、「第一次运行可能被拦」（SmartScreen / 杀软误报）、
  `--ip` 和 `use_proxy` 说明

### Added (tests)

- 9 个用例：代理注入（默认空 map / 开关）、坏 JSON 与模板密码触发重填、
  非交互时不问不卡、`_retry_login` 的成功 / 失败 / 网络异常。

## [1.1.6] - 2026-12-05

填错了能当场重填，不用重新敲命令。

### Added

- **失败后询问「要重新填写吗？(y/N)」**：
  - 配置缺失（缺学号/密码）→ 问
  - 登录失败（`password_error` / `login_error` / `sign_error` 等）→ 问
  - 网络错误 → 不问（重填解决不了）
  - cron / 管道 / `--selftest` → 不问（没人在终端前）
- 回答 `y` 后走**完整的首次配置流程**（不预填旧值，回到全新状态），
  写完自动重试一次登录。
- 只问一次：重试仍失败就打印错误退出，不循环。

### Changed

- `run_setup(target, assume_yes=False)`：从失败路径进入时传 `True`，
  跳过「文件已存在，覆盖？(y/N)」的二次确认——已经问过要不要重填了。
- README 增加「填错了怎么办」小节，贴了完整交互示例。

### Added (tests)

- 6 个用例：非交互不问、答 n / 空回车不问、答 y 时以 `assume_yes=True`
  调用向导、向导中途取消返回 None、`assume_yes` 确实跳过覆盖确认。

## [1.1.5] - 2026-12-05

把 BNUZ 的站点参数写回代码，单文件分发也能开箱即用。

### Fixed

- **只拷一个 `srun_login.py` 出来，`--setup` 要求手填 `portal` 和 `ac_id`**。
  根因是 1.0.2 把 `DEFAULT_CONFIG` 的站点参数清空了，预设只活在
  `srun.conf.example` 里——而 example 不在身边时就读不到。
  现在 `DEFAULT_CONFIG` 直接带 `https://172.31.8.202` / `@cmcc` / `ac_id=8`，
  向导显示「认证地址 [https://172.31.8.202]」「ac_id [8]」「1) 中国移动 ← 预设」。

### Changed

- `run_setup` 的 `base` 从 `DEFAULT_CONFIG` 起，读到的 `srun.conf.example`
  只做 `update` 覆盖。这样 example 缺字段时仍有默认值，不会出现空值。
- README「设计原则：配置与程序分离」改写为「配置优先级与内置默认值」，
  明确四层优先级（命令行 > 环境变量 > 配置文件 > 内置默认值），
  并把底线收窄为：**账号密码在代码里必须是空字符串**。
- 维护必读第 8 条同步调整口径。

### Added

- 3 个用例：内置默认值齐全、没有 example 时向导仍带预设、example 能覆盖默认值。

### Notes

- 1.0.2～1.1.4 期间「代码零学校常量」的说法作废——那是把手段当成了目的。
  真正的底线是凭据不进代码，站点默认值留在这台学校专用仓库里没有问题。

## [1.1.4] - 2026-12-05

上传 GitHub 前的自查，清掉几处会误导人的地方。

### Fixed

- **README 里的打包命令漏了 `--add-data`**：照抄打出来的 exe 不带预设，
  首次运行会要求手填 portal / ac_id（正是 1.1.2 修过的坑）。
  现在命令和说明都补齐了。
- **状态文件名改成按配置名派生**：原来是写死的 `.srun.conf.last_ip`，
  同一目录下多个配置文件会共用同一个状态文件。现在 `srun.conf` 对应
  `.srun.last_ip`，`other.conf` 对应 `.other.last_ip`。
  顺带修掉测试里 `tearDown` 删错文件名导致残留的问题。
- README 的测试数量从 16 更新为 49（1.1.2/1.1.3 加过用例但没同步）。

### Changed

- `.gitignore` 补 `*.last_ip`、`dist/`、`build/`、`*.spec`
- 测试用例里的认证 IP 从真实值换成 `10.8.0.10` 这种中性地址

## [1.1.3] - 2026-12-05

让 `.py` 和 `.exe` 的首次使用体验一致。

### Changed

- **裸跑 `python srun_login.py` 会自动进配置向导**，不再只甩一句「还差账号密码」。
  之前只有双击 exe 才会自动进向导（`win_entry.py` 里做了判断），
  命令行用户得自己知道要加 `--setup`。
- 新增 `_is_interactive()`：**stdin 和 stdout 都必须是终端**才进向导。
  只看 stdin 不够——某些环境（如 MSYS 的 `/dev/null` 重定向）会把 stdin 报成 tty，
  而 cron 里两个流都不是终端。这样可以保证 cron / 管道 / `--config` 场景
  绝不会卡在 `input()` 上。

### Added

- `tests/test_config.py` 补 7 个用例：`_is_interactive` 的三种组合、
  裸跑进向导、带参数跳过、非交互跳过、已有配置跳过。

### Docs

- README「配置」章节改为「第一次直接跑就行」，并说明只有
  「无参数 + 无配置 + 终端」三个条件同时满足才会进向导。
- Linux / 路由器用法从两条命令简化成一条。

## [1.1.2] - 2026-12-05

修一轮审查发现的问题，主要是「同学实际会卡住」的三处。

### Fixed

- **`openwrt/install.sh` 装错包名**：`python3-ssl` 在 OpenWrt 仓库里不存在，
  脚本会在依赖这一步直接死掉。改成 `python3-openssl`，并补上
  `python3-urllib` / `python3-email`（`urllib.request` 的依赖）。
- **exe 的 `--setup` 找不到预设**：打包后 `__file__` 指向临时解包目录，
  原来只靠 `cwd` 兜底，快捷方式启动就会退化成「手填 portal 和 ac_id」。
  现在按 exe 目录 → `_MEIPASS`（内置那份）→ 脚本目录 → cwd → /etc 依次找，
  同时把 `srun.conf.example` 用 `--add-data` 打进 exe，单独拷走 exe 也能用。
- **`install.sh` 生成的模板是旧格式**且要求用户 `vi` 手动改。
  改为直接调 `--setup` 向导，并把预设一起部署到 `/usr/bin/srun.conf.example`。
- **`srun.last_ip` 硬编码 `/etc`**：Windows 上写不进去，「重启换 IP 自动注销旧会话」
  失效。改成跟着配置文件走（配置文件旁边生成 `.srun.conf.last_ip`）。

### Added

- `tests/test_config.py`：26 个用例覆盖 1.1.x 新增逻辑——
  必填校验分级、运营商菜单每条分支、home NAT 判定、状态文件读写、
  打包后的 example 查找、向导写盘。
- `install.sh` 增加离线安装提示：在线装不上时打印 10 个 ipk 的名字和下载地址。
- `TROUBLESHOOTING.md` 增加「还差账号密码」「OpenWrt SSL」两节。

### Changed

- README 增加 Windows 解释器说明（`python3` 换成 `python`）
- 「适配其他学校」里的 `--dump` 明确写成 `srun_login_debug.py --dump`
- CI 的语法检查补上 `win_entry.py`

## [1.1.1] - 2026-12-05

运营商不同的人后缀不一样，配置要能跟着改。

### Changed

- `--setup` 里运营商改成**菜单选择**，不再让用户自己背 `@cmcc`：

  ```
  运营商（决定账号后缀，选错会登录失败）：
    1) 中国移动     @cmcc   ← 预设
    2) 中国电信     @telecom
    3) 中国联通     @unicom
    4) 不要后缀     （空）
    5) 其他（手动输入）
  选择 [1]:
  ```

  也认直接输入 `@bnuz` 这种写法。
- `srun.conf.example` 增加 `_运营商` 说明，列出四个选项

### Notes

- 选错后缀的表现通常是 `password_error` 或账号不存在，
  改 `domain` 再跑一次即可，不用重新抓包

---

## [1.1.0] - 2026-12-05

面向「发给同校同学直接用」：只填账号密码，Windows 双击 exe 即可。

### Added

- **Windows 便携 exe**：`srun-login.exe`（单文件 ~9MB，免装 Python）。
  双击 → 首次自动引导填学号密码 → 之后一键登录；跑完停住不闪退。
  由 `win_entry.py` 作为打包入口，配置文件跟着 exe 走。
- `--setup` 交互式向导：从 `srun.conf.example` 继承站点参数，只问学号和密码，
  写完自动 `chmod 600`。
- 登录失败且认证 IP 是 `192.168.x.x` 时提示「你似乎在路由器后面，这台设备不用再登录」。
- 必填校验拆成两类，报错口径不同：
  - 个人凭据缺失 → 「还差账号密码，填上就能用」+ 提示跑 `--setup`
  - 站点参数缺失 → 「学校还没适配」+ 指向适配文档

### Changed

- `srun.conf.example` 改为 BNUZ 预设：`portal` / `domain` / `ac_id` 已填好，
  `username` / `password` 留空并标注「填你自己的」
- README 重写：**先说程序是什么、怎么用**（Windows / Android / iOS 三端产物形态），
  原理、踩坑、OpenWrt 部署移到后面
- `_config_candidates` 支持 PyInstaller 打包场景：优先找 exe 同目录的 `srun.conf`
- `--setup` 在管道/重定向输入下不会卡在 `getpass`（无 TTY 时退化用 `input`）

### Notes

- 代码里依然没有任何学校常量，「配置与程序分离」原则不变；
  预设值只存在于 `srun.conf.example`
- 已有 `srun.conf` 的同学升级后无需改动

---

## [1.0.2] - 2026-12-05

配置与程序彻底分离：程序可原样分发，不含任何站点常量。

### Changed

- `DEFAULT_CONFIG` 清空 `portal` / `domain` / `ac_id`，代码里只保留协议常量
  （`n`、`type`、`os`、`device_name`、`timeout`、`verify_ssl`）。
  原来把 `https://172.31.8.202`、`@cmcc`、`ac_id=8` 写死在代码里，
  换个学校就得改源码。
- 新增 `check_required()`：缺失必填项时在发请求前报错，
  逐项列出「这个键是什么、去哪抄」，并提示可用环境变量覆盖。

### Added

- README 新增「设计原则：配置与程序分离」章节，
  明确三层优先级（命令行 > 环境变量 > 配置文件）与对 exe / 手机端的约束。
- 配置缺失时的报错示例：

  ```
  [!] 缺少必填配置: portal、ac_id
    portal    认证接口地址，形如 https://172.31.8.202（抓包里的 Host）
    ac_id     认证设备号，抓包 URL 里 ac_id= 的值
  配置文件当前路径: /etc/srun.conf（格式参考 srun.conf.example）
  也可用环境变量: SRUN_PORTAL / SRUN_AC_ID
  ```

### Notes

- 升级无需改动已有 `srun.conf`：它本来就包含全部字段。
- `srun.conf.example` 保留 BNUZ 的值作为**示例**，示例可以带具体值，代码不带。

---

## [1.0.1] - 2026-12-05

在 Xiaomi AX3000T（OpenWrt 24.10.8）+ BNUZ `@cmcc` 环境实测暴露并修复两个问题。

### Fixed

- **在线检测永远失败**：`online_check` 把 `username@cmcc` 整个拼进了 `rad_user_info`，
  服务端返回 `some_parameter_error`，脚本每次都判定"不在线"并真的重新认证。
  cron 保活会变成每 5 分钟认证一次，既有被限流风险也刷认证日志。
  现在先试裸学号，失败再退回带域名（兼容个别反过来的学校）。
- **重启换 IP 后无法登录（E2620 already_online）**：路由器重启后 DHCP 常分配新 IP，
  旧 IP 上的会话不会自动回收，新 IP 上线被 BAS 拒绝。
  实测 `rad_user_info` 只能查本机 IP，拿不到旧会话地址，
  因此改为本地记住上次成功的 IP。

### Added

- `logout(ip=...)`：可注销指定 IP 的旧会话，不再局限于本机 IP
- `/etc/srun.last_ip`：记录上次登录成功的认证 IP（放 /etc，重启后仍在）
- 登录流程：发现认证 IP 变化时自动先注销旧会话再登录，无需人工干预
- 在线检测日志：`[*] 在线检测 username=... 返回 not_online_error`，便于排查

### Verified

- 5G 做 STA 接开放 SSID + portal，2.4G 做 AP，NAT 后多设备共用
- 断电重启后：STA 自动重连 → DHCP 拿到新 IP → cron 触发 → 自动注销旧会话 → 登录成功
- nftables `ip ttl set 64` 统一 TTL（无需 iptables / kmod-ipt-ttl）

---

## [1.0.0] - 2026-12-03

BNUZ 环境首次完整跑通，并整理成可维护的工程结构。

### Added

- `srun_login.py`：主程序，基于 BNUZ 实测通过的脚本整理；纯标准库，支持在线检测、登录、注销
- `srun_login_debug.py`：`--dump` 逐字段对比抓包，`--check` 查询在线状态
- `srun.conf.example`：JSON 配置模板，支持环境变量与命令行覆盖
- `openwrt/install.sh`：一键安装依赖、部署脚本、配置 cron
- `tests/`：16 个用例，覆盖加密层与完整登录流程（本地假 portal）
- `.github/workflows/ci.yml`：Python 3.9 / 3.11 / 3.12 编译与测试
- 文档：[README](../README.md)、[协议详解](PROTOCOL.md)、[排错手册](TROUBLESHOOTING.md)

### 开发历程（踩坑记录）

从"以为是普通网页表单"到最终 `{"error": "ok"}`，一共失败了 6 次，涉及 4 类错误码。
下面每一阶段都是真实发生过的，按时间顺序记录，供后续维护参考。

#### 阶段 1：误以为是网页表单

- **尝试**：Playwright 模拟点击（选中国移动 → 本地认证 → 输账号密码 → 登录）
- **结果**：Pydroid 3 上装不了 Playwright（需要 Node + Chromium 二进制）
- **教训**：Srun 的提交走 Ajax，不是 `<form>`，必须直接分析接口

#### 阶段 2：抓包发现是 Srun（深澜）

从认证页 Network 里拿到两个关键请求：

```text
/cgi-bin/get_challenge?...
/cgi-bin/srun_portal?action=login&password={MD5}...&info={SRBX1}...&chksum=...
```

响应头里有 `srun_ver: SRunCGIAuthIntfSvr V1.18 B20261022`，
确认是 Srun 系统，后续按 Srun 协议实现即可。

#### 阶段 3：`sign_error`（第 1 次）

- **现象**：`{"error": "sign_error"}`
- **原因**：chksum 里用的是不带域名的学号
- **修复**：换成带 `@cmcc` 的完整账号

#### 阶段 4：`sign_error`（第 2 次）

- **原因**：chksum 末尾漏了 `+ token + info`
- **修复**：补上第 14 段 `+ info`

#### 阶段 5：`challenge_expire_error`

- **现象**：`{"error": "challenge_expire_error"}`，但请求耗时只有 0.09s
- **原因**：`get_challenge` 和 `srun_portal` 用了不同的 HTTP 会话，Cookie 丢失
- **修复**：引入 `http.cookiejar.CookieJar()`，所有请求走同一个 opener

#### 阶段 6：`auth_info_error`（第 1 次）

- **现象**：`{"error": "auth_info_error"}`
- **原因**：`info` 用的是简单异或，不是真正的 xEncode
- **修复**：实现 XXTEA 变种 `xencode()`，每步 `& 0xFFFFFFFF`

#### 阶段 7：`auth_info_error`（第 2 次）

- **原因**：`info` 用标准 `base64.b64encode`，不是 quirk_base64
- **修复**：换用 Srun 自定义字母表，并保留 `=` 填充

#### 阶段 8：`login_error` / `BAS respond timeout`

- **现象**：`{"error": "login_error", "error_msg": "INFO failed, BAS respond timeout."}`
- **原因**：多次尝试期间账号其实已经在线，BAS 拒绝重复认证
- **修复**：先 `--logout` 清理会话，等 10 分钟后再登录

#### 阶段 9：成功

最终命中组合：

| 参数 | 正确值 |
| --- | --- |
| `ac_id` | `8` |
| `info` 里 `password` | **明文** |
| `info` 编码 | **quirk_base64** |
| `info` 加密 | **XXTEA 变种 xEncode** |
| `password` 字段 | `{MD5}` + HMAC-MD5(token, pwd) |
| `chksum` | `SHA1(token+user+token+hmd5+token+acid+token+ip+token+n+token+type+token+info)` |
| 会话 | 同一 Cookie（`SF_cookie_12`） |

输出：`{"error": "ok", "res": "ok"}` ✅

> 补充：最终实现里 `xEncode` 会把**明文长度**作为最后一个 `uint32` 一起加密，
> 密文因此比明文多 4 字节。这一点是区分"网上抄来的实现"和"能真正跑通"的关键，
> 详见 [PROTOCOL.md 第 5.2.1 节](PROTOCOL.md#521-xencodebnuz-实际使用的变种)。

#### 阶段 10：精简与保活

- 增加 `online_check()`（`rad_user_info`），已在线时零开销退出，避免 cron 刷认证日志
- 精简主程序，去掉全部调试分支
- 手机（Pydroid 3）和 OpenWrt 均验证通过

---

## 维护须知

如果某天突然登录不上，按这个顺序排查：

1. 抓包看 `srun_ver` 是否变化（学校升级了 Srun）；
2. `ac_id` 是否变化；
3. 运营商后缀（`@cmcc` / `@telecom` / `@bnuz`）是否变化；
4. `info` 里 password 模式是否变化（用 `srun_login_debug.py --dump` 对比）；
5. 以上都正常，再对照 [PROTOCOL.md](PROTOCOL.md) 逐字节检查加密参数。

更多排查步骤见 [TROUBLESHOOTING.md](TROUBLESHOOTING.md)。
