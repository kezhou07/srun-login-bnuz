# srun-login-bnuz

> 北京师范大学珠海校区（BNUZ）校园网一键登录。
> 双击运行，自动完成 Srun（深澜）认证，不用每次开浏览器输账号密码。

[![Python](https://img.shields.io/badge/python-3.8%2B-blue)](https://www.python.org/)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Windows%20%7C%20Android%20%7C%20iOS%20%7C%20OpenWrt-lightgrey)]()

---

## 这是什么

一个纯 Python 写的 Srun 认证客户端，**零第三方依赖**。

- 双击 `srun-login.exe` 就登录，不用打开浏览器
- 已在线时秒退，不会重复认证
- 账号密码只存在本地配置文件里，不联网上传
- 站点参数（认证地址、`ac_id`、`@cmcc`）已经内置，同校同学**只需要填学号和密码**

站点参数给了 BNUZ 的默认值，外校改配置覆盖即可，见 [适配其他学校](#适配其他学校)。

---

## 系统要求

| 平台 | 要求 |
|---|---|
| Windows | Windows 10 / 11（64 位）。exe 自带 Python 运行时，不用另装 |
| Android | Android 8 以上；原生 APK（推荐）或 Pydroid 3 / Termux |
| iOS | iOS 14 以上，装 Pythonista 或 a-Shell |
| Linux / OpenWrt | Python 3.8 以上；OpenWrt 见 [部署](#openwrt-部署可选) |

---

## 拿到之后怎么用

先下载：到 [Releases](https://github.com/kezhou07/srun-login-bnuz/releases/latest) 拿最新的
`srun-login-bnuz-vX.Y.Z.zip`，三种形态都在这一个包里。

按你的设备选一个：

### Windows：exe 便携包

解压 Release 里的 zip，会看到：

```
srun-login.exe        ← 双击这个
srun.conf.example     ← 配置模板（第一次运行会自动生成 srun.conf）
```

第一次双击：

```
第一次使用，填一下学号和密码就行，其他都配好了。

认证地址 [https://172.31.8.202]:
ac_id [8]:

运营商（决定账号后缀，选错会登录失败）：
  1) 中国移动     @cmcc   ← 预设
  2) 中国电信     @telecom
  3) 中国联通     @unicom
  4) 不要后缀     （空）
  5) 其他（手动输入）
选择 [1]:

学号: 2025xxxxxxxx
密码:
[+] 已写入 srun.conf
```

**认证地址和 ac_id 直接回车**，**运营商按你的手机套餐选一个数字**，然后输学号和密码。

> 运营商选错的表现是登录时报 `password_error` 或账号不存在，
> 不用重新抓包，改一下 `domain` 再跑就行。

之后再双击，输出会是：

```
[+] 登录成功
按回车键退出...
```

或者

```
[=] 已在线，无需登录
按回车键退出...
```

不需要装 Python，不需要命令行。

> 想在桌面放个快捷方式：右键 exe → 发送到 → 桌面快捷方式，改名「校园网登录」。

**第一次运行可能被拦**，这是未签名 exe 的常态，不是有毒：

- Windows 弹出「Windows 已保护你的电脑」→ 点「更多信息」→「仍要运行」
- 杀毒软件报「未知程序」→ 加白名单。PyInstaller 打包的程序经常被误报
- 浏览器下载被拦 → 右键文件 → 属性 → 勾「解除锁定」

### Android

#### 原生 Android App（推荐，开发版）

仓库里的 `android/` 目录提供 Kotlin 原生客户端，不依赖 Pydroid 或 Termux：

- 打开即检测 Wi-Fi，未连接时禁用登录按钮。
- 手动选择运营商（支持自定义后缀），填写学号和密码；高级设置可改认证地址和 `ac_id`。
- 首次登录成功后加密保存凭据，下次冷启动自动检测/登录。
- 失败页可返回重填或打开认证网址；成功页显示登录结果、内网 IP 与公网 IP。
- 内置 WebView；退出账号会注销会话并清除本地凭据与 WebView 数据。

构建方法和安全说明见 [`android/README.md`](android/README.md)。

#### Python 脚本（Pydroid 3 / Termux）

仓库里的 `srun_login.py` 可以直接跑，找一个能运行 Python 的 App：

| App | 说明 |
|---|---|
| **Pydroid 3** | 最省事。把 `srun_login.py` 和 `srun.conf` 放进同一个文件夹，Pydroid 打开脚本，菜单里「Create shortcut」可以放到桌面 |
| **Termux** | `pkg install python`，然后 `python srun_login.py --config srun.conf` |

Pydroid 3 里的首次配置：打开脚本后，把 `srun.conf.example` 复制成 `srun.conf` 并填账号密码，或者直接在脚本目录跑一次 `--setup`。

### iOS

iOS 没有能直接跑 Python 的免费 App，两个办法：

1. **Pythonista**（付费）或 **a-Shell**（免费，内置 Python）：把 `srun_login.py` 和 `srun.conf` 导入，运行即可
2. **直接用浏览器**：连上 `BNUZ-Student` 后会自动弹认证页，手动登录

### Linux / 路由器

```bash
python3 srun_login.py      # 第一次跑会自动进向导；之后就是登录
```

OpenWrt 上跑见 [OpenWrt 部署](#openwrt-部署可选)。

---

## 配置

> 下面的命令都写成 `python3`。Windows 上如果提示「不是内部或外部命令」，
> 把 `python3` 换成 `python` 即可。

### 交互式生成（推荐）

**第一次直接跑就行**，检测到没有配置会自动进向导：

```bash
python3 srun_login.py
```

```
第一次使用，填一下学号和密码就行，其他都配好了。

认证地址 [https://172.31.8.202]:
ac_id [8]:

运营商（决定账号后缀，选错会登录失败）：
  1) 中国移动     @cmcc   ← 预设
  ...

学号: 2025xxxxxxxx
密码:
[+] 已写入 /path/to/srun.conf
```

和双击 exe 的行为完全一致。站点参数从 `srun.conf.example` 继承，
只问学号和密码，写完自动 `chmod 600`。

也可以显式调用向导（已有配置想改，或者要指定路径时）：

```bash
python3 srun_login.py --setup
python3 srun_login.py --setup --config /etc/srun.conf
```

> 只有「不带任何参数 + 找不到配置 + 人在终端里」才会自动进向导。
> cron、管道、`--config` 指定的场景都会直接报错，不会卡住等你输入。

### 手动编辑

```bash
cp srun.conf.example srun.conf
```

只需要改这两行：

```json
"username": "你的学号",
"password": "你的密码"
```

其余字段：

| 字段 | 说明 |
|---|---|
| `portal` | 认证接口地址，BNUZ 是 `https://172.31.8.202` |
| `domain` | **按你的运营商选**：`@cmcc` 移动 / `@telecom` 电信 / `@unicom` 联通 / 留空 = 不要后缀。不确定就跑 `--setup` 用菜单选 |
| `ac_id` | 认证设备号，BNUZ 是 `8` |
| `ip` | 留空自动探测，NAT 环境下手动指定 |
| `verify_ssl` | 认证页是自签证书，保持 `false` |
| `use_proxy` | 默认 `false`：认证请求直连，不走系统代理。学校要求走代理时才改 `true` |

### 命令行 / 环境变量

优先级：命令行 > 环境变量 > 配置文件。

```bash
python3 srun_login.py --username 2025xxx --password xxx
SRUN_USERNAME=2025xxx SRUN_PASSWORD=xxx python3 srun_login.py
```

常用参数：

```bash
-v                          打印认证 IP、challenge、耗时
-f, --force                 跳过在线检测，强制登录
--logout                    注销当前会话
--setup                     重新走一遍配置向导
--ip 10.8.1.23              手动指定认证 IP（多网卡、拿错地址时用）
--selftest                  只跑本地密码学自检，不联网
```

`--ip` 的使用场景：电脑同时开着 Wi-Fi 和网线，脚本按默认路由算出来的地址
可能不是连着校园网那张网卡的。`-v` 会打印「认证 IP」，对不上就手动指定。

---

## 常见输出

| 输出 | 意思 / 怎么办 |
|---|---|
| `[+] 登录成功` | 好了 |
| `[=] 已在线，无需登录` | 本来就在线，不用重复登 |
| `[!] 还差账号密码` | 没跑 `--setup`，或者配置里那两行还是空的 |
| `[!] 登录失败: password_error` | 密码错 |
| `[!] 登录失败: login_error` + `E2620` | 账号在别的设备在线，等 10 分钟或去那台设备注销 |
| `[!] 网络错误` | 没连上校园网，先连 `BNUZ-Student` |
| `提示：当前认证 IP 是 192.168.x.x` | 你在路由器后面，这台设备不需要再登录 |

完整错误码见 [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md)。

### 填错了怎么办

配置缺失或登录失败时，脚本会直接问一句，不用重新敲命令：

```
[!] 登录失败: password_error
    密码错了，检查学号和密码。

    要重新填写吗？(y/N): y

=== Srun 首次配置 ===
认证地址 [https://172.31.8.202]:
ac_id [8]:
运营商… 选择 [1]:
学号: 202500000000
密码:
[+] 已写入 srun.conf

[*] 用新配置重试登录...
[+] 登录成功
```

- 回答 `y` 就**从头走一遍首次配置**（和第一次装的时候一样），不会预填旧值
- 填完**自动重试一次登录**，成功就结束，不用再敲命令
- 只问一次：重试还失败就直接报错退出，不会来回循环
- **网络错误不问**（重填解决不了），cron / 管道里也不问（没人在终端前）

---

## 配置优先级与内置默认值

代码里内置了 BNUZ 的默认值（`portal` / `ac_id` / `@cmcc`），
所以**只拷一个 `srun_login.py` 出来也能用**，向导会直接带上预设。
外校改配置即可，不用改代码。

| 优先级 | 来源 | 示例 | 用途 |
|---|---|---|---|
| 1（最高） | 命令行参数 | `--username 2025...` | 临时覆盖 |
| 2 | 环境变量 | `SRUN_USERNAME=2025...` | 容器 / cron |
| 3 | 配置文件 | `srun.conf` | 常规使用 |
| 4（最低） | 内置默认值 | `portal` / `ac_id` / `domain` / `n` / `type` | 开箱即用 |

**唯一的硬底线：`username` / `password` 在代码里必须是空字符串。**
站点参数可以有默认值（这是 BNUZ 专用仓库），但任何人的凭据都不能进代码。

缺字段时在**发请求之前**就报错，并直接指出该改哪个键：

```
[!] 还差账号密码，填上就能用：
  username  学号，不带运营商后缀
  password  校园网密码
不想手改就运行: python3 srun_login.py --setup
```

站点参数缺失时口径不同（说明这学校还没适配）：

```
[!] 站点参数缺失（学校还没适配）：ac_id
  ac_id     认证设备号，抓包 URL 里 ac_id= 的值
```

---

## 原理

Srun 的认证不是普通表单，是三步加密交互：

```
1. get_challenge   → 拿一个 64 字符的 token
2. 本地算签名       → password = {MD5}HMAC-MD5(token, 密码)
                     info     = {SRBX1}xEncode(JSON, token)
                     chksum   = SHA1(拼接串)
3. srun_portal     → 提交，返回 {"error":"ok"}
```

两个容易踩的点：

- `xEncode` 是 XXTEA 变体，且会把明文长度作为最后一个 `uint32` 一起加密，密文比明文多 4 字节
- `quirk_base64` 的字母表不是标准 Base64：

```
标准: ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/
Srun: LVoJPiCN2R8G90yg+hmFHuacZ1OWMnrsSTXkYpUq/3dlbfKwv6xztjI7DeBE45QA
```

完整协议说明见 [docs/PROTOCOL.md](docs/PROTOCOL.md)。

---

## 踩坑记录

后续改代码时，**前 7 条任意一处改动都可能导致 `sign_error` / `auth_info_error`**：

1. **Cookie 会话**：`get_challenge` 与 `srun_portal` 必须用同一个 `CookieJar`
2. **token 时效**：两步之间必须 < 60 秒
3. **HMAC 方向**：`HMAC-MD5(key=token, msg=密码)`，不是 `md5(密码+token)`
4. **`chksum` 末尾必须拼 `info`**，里面的 `hmd5` 是裸 hex 不带 `{MD5}` 前缀
5. **`info` 里的 `password` 用明文**（BNUZ 特有）
6. **xEncode 的长度字**：漏了服务器报 `auth_info_error`
7. **`quirk_base64` 字母表**：不是标准 Base64，`=` 填充要保留
8. **`DEFAULT_CONFIG` 里的账号密码必须保持空字符串**：站点参数可以带 BNUZ 默认值，
   但 `username` / `password` 一旦写进去，仓库就把凭据公开了

另外两个细节：时间戳用**毫秒**；`get_challenge` 和 `srun_portal` 复用**同一个 callback 名**。

两个实测过的坑（已在 1.0.1 修复）：

- `rad_user_info` 认的是**不带域名后缀**的学号，传 `2025xxx@cmcc` 会返回 `some_parameter_error`，
  导致在线检测永远失败、cron 每次都真的重新认证
- 路由器重启后 DHCP 换 IP，旧会话占着账号 → `E2620 already_online`。
  现在会记录上次成功的 IP，发现变了先注销旧会话

---

## OpenWrt 部署（可选）

路由器上跑可以做到全屋无感。适合「5G 接校园网 + 2.4G 发 Wi-Fi」的场景。

### 装依赖

`_ssl` 在 **`python3-openssl`** 包里，不是 `python3-ssl`（那个包不存在）：

```bash
opkg update
opkg install python3-light python3-openssl python3-urllib python3-codecs python3-email
```

路由器还没外网时（正要用它自己接校园网），从
`https://downloads.openwrt.org/releases/<版本>/packages/<架构>/packages/` 下这 10 个包，
按顺序 `opkg install --nodeps`：

```text
zlib  libbz2-1.0  libopenssl3  libpython3-3.11  python3-base
python3-light  python3-codecs  python3-email  python3-urllib  python3-openssl
```

### 部署 + 保活

```bash
scp srun_login.py root@192.168.1.1:/usr/bin/
scp srun.conf      root@192.168.1.1:/etc/
ssh root@192.168.1.1 'chmod 755 /usr/bin/srun_login.py; chmod 600 /etc/srun.conf'

# 每 5 分钟检查，已在线时零开销退出
echo '*/5 * * * * /usr/bin/python3 /usr/bin/srun_login.py --config /etc/srun.conf >> /tmp/srun.log 2>&1' \
    | ssh root@192.168.1.1 crontab -
```

### 无线接上游 + 自己发 AP

```bash
# 5G 做 STA（锁 BSSID，避免漫游到弱信号同名 AP）
uci set wireless.wwan=wifi-iface
uci set wireless.wwan.device='radio1'
uci set wireless.wwan.mode='sta'
uci set wireless.wwan.ssid='BNUZ-Student'
uci set wireless.wwan.bssid='上游BSSID'
uci set wireless.wwan.encryption='none'
uci set wireless.wwan.network='wwan'

# 2.4G 做 AP
uci set wireless.radio0.disabled='0'
uci set wireless.default_radio0.ssid='自家SSID'
uci set wireless.default_radio0.encryption='psk2'
uci set wireless.default_radio0.key='自家密码'

uci set network.wwan=interface
uci set network.wwan.proto='dhcp'
uci add_list firewall.@zone[1].network='wwan'
uci commit wireless; uci commit network; uci commit firewall
wifi reload
```

多设备共享若被检测，用 nftables 统一 TTL（OpenWrt 24.10 是 fw4，不需要 `kmod-ipt-ttl`）：

```sh
# /etc/ttlfix.sh
nft add table inet ttlfix
nft add chain inet ttlfix postrouting '{ type filter hook postrouting priority mangle; }'
nft add rule inet ttlfix postrouting iifname "br-lan" ip ttl set 64
nft add rule inet ttlfix postrouting iifname "br-lan" ip6 hoplimit set 64
```

```bash
uci set firewall.ttlfix=include
uci set firewall.ttlfix.type='script'
uci set firewall.ttlfix.path='/etc/ttlfix.sh'
uci commit firewall && fw4 reload
```

---

## 适配其他学校

差异通常集中在这几处，抓一次浏览器真实登录，用 `srun_login_debug.py --dump` 对比后改配置或代码：

| 差异点 | 位置 |
|---|---|
| `portal` / `ac_id` / 域名后缀 | `srun.conf`（优先看这里） |
| `info` 里 password 的形态 | `SrunClient.build_auth()` |
| username 是否带域名 | `build_auth()` 两处 |
| Base64 是否保留 `=` | `qb64()` |

最稳的做法：`python3 srun_login_debug.py --dump --token <同一个 token> --ip <抓包 ip>`
打印本地参数，与抓包逐字节对齐。
长度差 4 字节 = xEncode 长度字问题；完全不同 = 字母表或 password 模式问题。

---

## 项目结构

```
srun_login.py          主程序
srun_login_debug.py    调试工具（--dump 对比抓包 / --check 查在线）
win_entry.py           Windows 打包入口（双击场景处理）
srun.conf.example      配置模板（BNUZ 预设）
openwrt/install.sh     路由器一键部署
docs/PROTOCOL.md       协议详解
docs/TROUBLESHOOTING.md 排错手册
docs/CHANGELOG.md      版本记录
tests/                 49 个用例
```

### 自己打 exe

```bash
pip install pyinstaller
pyinstaller --onefile --console --name srun-login \
    --add-data "srun.conf.example;." \
    win_entry.py
```

`--add-data` 不能省：它把 `srun.conf.example` 打进 exe，
`--setup` 才能带上预设的 portal / ac_id。少了它，首次运行会要求手填站点参数。

产物在 `dist/srun-login.exe`，约 9MB，单文件，不需要目标机装 Python。

---

## 测试

```bash
python -m unittest discover -s tests -v
python srun_login.py --selftest
```

49 个用例覆盖加密层、登录流程、配置校验、运营商菜单与打包路径，CI 跑 Python 3.9 / 3.11 / 3.12。

---

## ⚠️ 说明

- 本项目仅供**本人账号**的自动化登录使用
- 认证页是内网 IP + 自签证书，脚本默认关闭 TLS 校验，只在校园网内用
- 路由器 NAT 后多设备共用一个认证 IP，是否违反学校规定请自行判断
- `srun.conf` 含明文密码，`chmod 600`，不要提交到 git、不要发给别人
- Windows 上 `chmod` 不生效，配置文件权限由 NTFS 继承。放在自己用户目录下即可，别放共享盘

---

## 贡献者

- **kezhou07** — 需求提出、真机测试、路由器部署与验收
- **DeepSeek V4.1 Flash** — Srun 协议实现、排错调试、文档撰写、Windows 打包

---

## License

MIT
