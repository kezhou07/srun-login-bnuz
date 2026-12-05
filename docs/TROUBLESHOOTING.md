# 排错手册

按错误码分类，每个错误码给出：**现象 → 根因 → 排查 → 修复**。
不确定属于哪一类时，先看最后的「快速定位表」。

---

## 快速定位表

| 现象 | 最先检查 |
| --- | --- |
| `challenge_expire_error` | `CookieJar` 是否为空、两步间隔是否超 60 秒 |
| `sign_error` | chksum 是否包含末尾的 `+ token + info`、hmd5 是否裸 hex、username 是否带域名 |
| `auth_info_error` | info 与抓包对比长度；xEncode 长度字；base64 字母表 |
| `password_error` | 账号密码；username 是否误带 `@cmcc` |
| `login_error` / `BAS respond timeout` | 账号是否在线、`ac_id`、请求频率 |
| SSL 证书报错 | `verify_ssl` 配置（内网 IP + 自签证书） |
| 完全没有响应 / 连接超时 | `portal` 地址、路由器能否访问认证网段 |

---

## challenge_expire_error

**现象**

```json
{"error": "challenge_expire_error", "res": "challenge_expire_error"}
```

**根因**（按概率）

1. `get_challenge` 和 `srun_portal` 没有共用同一个 `CookieJar` —— 80%
2. 两步间隔超过 60 秒 —— 15%
3. 设备时间与服务器时间偏差过大 —— 5%

**排查**

```bash
python3 srun_login_debug.py --dump
```

看输出最后的「会话 Cookie」：如果是空列表，说明 Cookie 根本没保存下来。

**修复**

- 确认 `get_challenge` 与 `srun_portal` 走同一个 opener（带 `HTTPCookieProcessor`）；
- 两步之间不要插入 `input()`、`time.sleep()`、大段打印；
- 手机 / 路由器开启 NTP 自动对时。

---

## sign_error

**现象**

```json
{"error": "sign_error", "res": "sign_error"}
```

**根因**

1. chksum 末尾漏了 `+ token + info` —— 约 40%
2. chksum 里的 hmd5 带了 `{MD5}` 前缀 —— 约 30%
3. chksum 里 username 的域名规则不对 —— 约 20%
4. password 字段的 HMAC 方向反了 —— 约 10%

**排查**

```bash
python3 srun_login_debug.py --dump --token <抓包 token> --ip <抓包 ip>
```

工具会打印完整拼接串（14 段）和 password 字段，与抓包逐段对比。

**修复**

对照 [PROTOCOL.md 第 5.3 节](PROTOCOL.md#53-chksum-字段) 检查每一段：

- 第 2 段 username 是否带域名；
- 第 4 段是不是裸 hmd5；
- 第 14 段是否存在且为完整的 `{SRBX1}...`；
- `n` / `type` / `ac_id` / `ip` 是否和提交的 query 参数完全一致。

---

## auth_info_error

**现象**

```json
{"error": "auth_info_error", "res": "auth_info_error"}
```

**根因**

1. xEncode 漏了末尾的**长度字**（`_sencode(msg, True)` 里 `pwd.append(len(msg))`）—— 约 40%
2. quirk_base64 用成了标准 Base64 —— 约 30%
3. `info` 里 password 模式不对（BNUZ 要明文） —— 约 20%
4. JSON 不是紧凑格式，多了空格 —— 约 10%

**排查**

```bash
python3 srun_login_debug.py --dump --token <抓包 token> --ip <抓包 ip>
```

把输出里的 `info` 和抓包 URL 里的 `info` 对比：

| 对比结果 | 结论 |
| --- | --- |
| 完全一致 | 问题不在 info，看 chksum |
| 长度差 4 字节 | xEncode 长度字问题 |
| 长度差 1~3 字节 | base64 填充问题 |
| 长度完全不同 | 字母表或 password 模式问题 |
| 解码后 JSON 正常 | 加密没问题，检查 `enc_ver` 是否为 `srun_bx1` |

**修复**

- 用 `python3 srun_login.py --selftest` 验证本地密码学实现；
- 确认 `_sencode(msg, True)` 会追加明文长度；
- 确认 Base64 字母表是 Srun 的自定义表且保留 `=`；
- JSON 用 `separators=(",", ":")`。

---

## password_error

**现象**

```json
{"error": "password_error"}
```

**根因**

- 密码错误；
- 账号后缀错误（如移动号用了 `@telecom`）；
- `username` 误写成了带 `@cmcc` 的形式，而 `domain` 又拼了一次。

**排查**

1. 浏览器手动登录一次，确认账号密码正确；
2. 检查配置文件：

```json
{"username": "202500000000", "domain": "@cmcc"}
```

`username` **不要**带 `@cmcc`，域名写在 `domain` 里。如果确实要写完整账号，
脚本检测到 `@` 就不会再拼 `domain`。

---

## login_error + BAS respond timeout

**现象**

```json
{"error": "login_error", "error_msg": "INFO failed, BAS respond timeout."}
```

**根因**

1. 账号其实已在线，BAS 拒绝重复认证 —— 约 60%
2. `ac_id` 不对，指向了错误的 BAS 实例 —— 约 30%
3. 短时间高频认证被限流 —— 约 10%

**排查**

```bash
# 1. 先确认是不是已经在线
python3 srun_login_debug.py --check
python3 srun_login.py            # 输出「已在线，无需登录」就说明是重复认证

# 2. 手动注销后再试
python3 srun_login.py --logout
python3 srun_login.py -f         # -f 表示跳过在线检测强制登录
```

**修复**

- 等 10~15 分钟让 BAS 自动释放；
- 重新抓包确认 `ac_id`；
- 把 cron 间隔从 5 分钟放宽到 10 分钟，避免频繁认证。

---

## SSL 证书错误

**现象**

```text
urllib.error.URLError: <urlopen error [SSL: CERTIFICATE_VERIFY_FAILED] ...>
```

**根因**

认证接口是内网 IP（如 `https://172.31.8.202`），证书是自签的，默认校验必然失败。

**修复**

`srun.conf` 里保持：

```json
{"verify_ssl": false}
```

只有在 portal 使用可信域名证书时才改成 `true`。

---

## 环境类问题

### Pydroid 3 报 ModuleNotFoundError

本项目只用标准库，正常不会缺包。出现该错误通常是把脚本里误加了对
`requests` / `playwright` 的引用。检查 `import` 段。

### OpenWrt 上报 SSL 相关错误

`_ssl` 在 **`python3-openssl`** 包里，不是 `python3-ssl`（那个包不存在）：

```bash
opkg install python3-openssl python3-urllib python3-codecs python3-email
python3 -c 'import ssl; print(ssl.OPENSSL_VERSION)'   # 验证
```

路由器没有外网时，从
`https://downloads.openwrt.org/releases/<版本>/packages/<架构>/packages/`
下载这 10 个包，按顺序 `opkg install --nodeps`：

```text
zlib  libbz2-1.0  libopenssl3  libpython3-3.11  python3-base
python3-light  python3-codecs  python3-email  python3-urllib  python3-openssl
```

### 提示「还差账号密码」

说明配置里 `username` / `password` 还是空的。跑一次向导，不用手改 JSON：

```bash
python3 srun_login.py --setup
# 或指定路径
python3 srun_login.py --setup --config /etc/srun.conf
```

向导会列出运营商菜单（移动 / 电信 / 联通 / 不要后缀 / 手动），
选错会导致 `password_error`。

### OpenWrt 空间不足

```bash
df -h /overlay
```

安装 Python 解释器大约需要 8 MB（含 libopenssl）。空间不够可以插 U 盘挂载到
`/overlay`。

### cron 不生效

```bash
# 1. 确认 cron 服务在跑
/etc/init.d/cron status

# 2. 看日志有没有执行
tail -f /tmp/srun.log

# 3. 手动跑同一行命令，排除脚本自身问题
/usr/bin/python3 /usr/bin/srun_login.py --config /etc/srun.conf -v
```

OpenWrt 默认时区是 UTC，脚本使用的是毫秒时间戳，不受时区影响；
但如果你自己往日志里加了本地时间，记得同步时区。

### 路由器重启后不自动登录

cron 配置在 `/etc/crontabs/root`，重启后由 cron 服务自动加载。
如果没生效，检查 `crontab -l` 是否真的写入了。

### 重启后报 E2620 already_online（新 IP 登不上）

```
login_error: E2620: You are already online.
```

路由器重启后 DHCP 可能换一个 IP，旧 IP 上的会话不会自动回收，新 IP 上线就被 BAS 拒绝。

麻烦之处：`rad_user_info` 只返回**本机** IP，查不到旧会话地址，所以没法自动发现。

脚本的处理办法（1.0.1 起）：登录成功时把 IP 写进 `/etc/srun.last_ip`，
下次发现认证 IP 变了，先 `logout(ip=旧IP)` 再登录。

如果还是卡住，手动注销：

```bash
python3 srun_login.py --logout        # 注销本机 IP
```

本机已不在线时，用旧 IP 手动注销（`--logout` 用当前 IP 会返回 `You are not online`）：

```bash
python3 - <<'EOF'
import json, time, urllib.parse, urllib.request, ssl
cfg = json.load(open("/etc/srun.conf"))
ctx = ssl.create_default_context(); ctx.check_hostname=False; ctx.verify_mode=ssl.CERT_NONE
p = {"callback":"cb","action":"logout","username":cfg["username"]+"@"+cfg["domain"].lstrip("@"),
     "ip":"旧IP","ac_id":cfg["ac_id"],"_":int(time.time()*1000)}
u = cfg["portal"] + "/cgi-bin/srun_portal?" + urllib.parse.urlencode(p)
print(urllib.request.urlopen(u, timeout=10, context=ctx).read().decode()[:200])
EOF
```

若拿不到旧 IP，等 10~15 分钟让会话自行超时，cron 下一轮会自动重试。

---

## 如何确认"不是我的问题"

如果昨天还能用，今天突然所有参数都对不上，按这个顺序确认：

1. 抓包看 `srun_ver` 是否变化（学校升级了 Srun）；
2. `ac_id` / 认证地址是否变化；
3. `info` 里 password 模式是否变化（用 `--dump` 对比）；
4. 官方认证页是否改成了 `srun_bx1` 之外的新加密方式。

以上都正常时，再回头逐字节对比 `password` / `info` / `chksum`。
