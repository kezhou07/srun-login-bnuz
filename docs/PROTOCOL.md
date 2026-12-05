# Srun 认证协议详解

本文档描述 **北师大珠海校区（BNUZ）** 使用的 Srun（深澜）认证协议，
内容以实测通过的脚本 `srun_login.py` 为准，抓包版本为
`SRunCGIAuthIntfSvr V1.18 B20261022`。

> 文中所有账号、密码、IP、token、哈希均为脱敏示例，不要直接照抄。
> 其他学校 / 其他版本的差异见第 8 节。

---

## 1. 环境与前提

| 项 | 值 |
| --- | --- |
| 认证接口地址 | `https://172.31.8.202`（内网 IP） |
| 证书 | 自签证书，脚本默认关闭校验（`verify_ssl: false`） |
| 账号 | `学号@cmcc`（`@cmcc` 为运营商后缀） |
| 客户端声明 | `os=AndroidOS`，`name=Smartphones/PDAs/Tablets` |
| `ac_id` | `8` |

因为 portal 是内网 IP，用默认的 TLS 校验会报
`CERTIFICATE_VERIFY_FAILED`，所以 `SrunClient` 构造时把
`check_hostname` 设为 `False`、`verify_mode` 设为 `CERT_NONE`。
只建议在校园网内使用。

---

## 2. 认证流程总览

```mermaid
sequenceDiagram
    participant C as 客户端
    participant P as Portal(BAS)

    C->>P: GET /cgi-bin/rad_user_info?username=...&ip=...
    P-->>C: {"error":"not_online"}
    C->>P: GET /cgi-bin/get_challenge?username=...&ip=...
    P-->>C: Set-Cookie: SF_cookie_12=...<br/>{"challenge":"<token>","expire":"60"}
    Note over C: 本地计算 password / info / chksum
    C->>P: GET /cgi-bin/srun_portal?action=login&password=...&info=...&chksum=...
    P-->>C: {"error":"ok","res":"ok"}
```

三个阶段：

| 阶段 | 请求 | 作用 |
| --- | --- | --- |
| ① 在线检测 | `rad_user_info` | 已在线则直接退出，不消耗 token |
| ② 取挑战 | `get_challenge` | 下发一次性 token（60 秒）并种下会话 Cookie |
| ③ 提交认证 | `srun_portal` | 携带三个加密参数完成上线 |

时间戳约定：本实现全部使用**毫秒**时间戳（`int(time.time() * 1000)`）。
`get_challenge` 与 `srun_portal` 复用**同一个 callback 名**：

```python
ts = str(int(time.time() * 1000))
cb = "jQuery%d_%s" % (int(ts) % 1000000, ts)
```

---

## 3. 请求 ①：rad_user_info

**用途**：查询当前 IP 是否已经在线。不消耗 token，不触发认证。

```http
GET /cgi-bin/rad_user_info?callback=cb&username=202500000000@cmcc&ip=172.31.8.99&_=1796240000000
```

响应（剥离 JSONP 后）：

```json
{"error": "ok", "online_ip": "172.31.8.99"}
```

不在线时返回 `{"error": "not_online"}`。

本实现判断在线的条件是 **`error == "ok"` 且 `online_ip == 本机 IP`**；
接口异常时按"不在线"处理，继续走登录流程（失败也能拿到服务器返回的错误码）。

---

## 4. 请求 ②：get_challenge

```http
GET /cgi-bin/get_challenge
    ?callback=jQuery1796239_1796240000123
    &username=202500000000@cmcc
    &ip=172.31.8.99
    &_=1796240000123
```

| 参数 | 说明 |
| --- | --- |
| `callback` | JSONP 回调名，`jQuery<时间戳后 6 位>_<毫秒时间戳>`，两次请求复用 |
| `username` | **带域名**的完整账号 |
| `ip` | 本机在认证网段的 IP |
| `_` | 毫秒时间戳，防缓存 |

响应：

```json
{
  "challenge": "a3b6595233c3e2934fb48868eb053fdf9ed91369...",
  "expire": "60",
  "error": "ok"
}
```

响应头同时下发：

```http
Set-Cookie: SF_cookie_12=xxxxxxxx; path=/
```

> **Cookie 必须保存**，`srun_portal` 时要带上。否则服务器返回
> `challenge_expire_error` —— 这个错误码的真实含义往往是
> "token 不属于当前会话"，而不只是"过期"。

> **token 只有 60 秒**。两步之间不要插入交互、休眠或大段日志输出。

---

## 5. 本地计算：三个加密参数

### 5.1 password 字段

```python
hmd5 = HMAC-MD5(key=token, msg=明文密码).hexdigest()   # 32 位小写 hex
pwd_field = "{MD5}" + hmd5
```

会导致 `sign_error` 的常见错误写法：

- ❌ `md5(密码 + token)`：拼接方向反了
- ❌ `md5(token + 密码)`：用成了 MD5，不是 HMAC
- ❌ `HMAC-MD5(key=密码, msg=token)`：密钥和消息反了

### 5.2 info 字段

```python
raw = json.dumps({
    "username": "202500000000@cmcc",   # 带域名
    "password": "明文密码",             # ⚠️ BNUZ 要求明文
    "ip":       "172.31.8.99",
    "acid":     "8",
    "enc_ver":  "srun_bx1",
}, separators=(",", ":"))              # 紧凑 JSON，无空格

info = "{SRBX1}" + qb64(xencode(raw, token).encode("latin-1"))
```

字段顺序不参与校验，但建议保持与浏览器一致（`username, password, ip, acid, enc_ver`），
便于和抓包逐字节对比。

#### 5.2.1 xEncode（BNUZ 实际使用的变种）

来源是认证页前端 `portal.main.min3.js`，与标准 XXTEA 有两处关键差异：
**明文长度会作为最后一个字一起加密**，且 `mx` 的写法更简化。
`xencode()` 的完整逻辑：

1. 明文按 4 字节一组、**小端**打包成 `uint32`；
2. **额外追加一个 `uint32`：明文的字节长度**（`_sencode(msg, True)`）；
3. token 按同样规则打包，补齐/截断为 4 个 `uint32` 作为 key；
4. 轮数 `floor(6 + 52 / 字数)`；每轮：

```python
d = (d + 0x9E3779B9) & 0xFFFFFFFF
e = (d >> 2) & 3
for p in range(n):                      # 前 n 个字
    y = pwd[p + 1]
    m = ((z >> 5) ^ (y << 2)) + (((y >> 3) ^ (z << 4)) ^ (d ^ y))
    pwd[p] = (pwd[p] + (m & 0xFFFFFFFF) + (pwdk[(p & 3) ^ e] ^ z)) & 0xFFFFFFFF
    z = pwd[p]
# 最后一个字单独处理
y = pwd[0]
m = ((z >> 5) ^ (y << 2)) + (((y >> 3) ^ (z << 4)) ^ (d ^ y))
pwd[n] = (pwd[n] + (m & 0xFFFFFFFF) + (pwdk[(n & 3) ^ e] ^ z)) & 0xFFFFFFFF
z = pwd[n]
```

5. 每个 `uint32` 按小端输出 4 字节，拼成密文串（`latin-1` 字符）。

因此**密文长度 = 4 × (⌈明文长度 / 4⌉ + 1)**，比明文至少多 4 字节。
漏掉这个长度字，服务器解不开，就是 `auth_info_error`。

`xdecode()` 是逆运算：解密后最后一个字是长度，用它裁剪出原始明文
（仅用于调试和测试）。

> 字符编码：账号、密码、IP、JSON 结构都是 ASCII，按字节处理即可。
> 若密码含非 ASCII 字符，Srun 前端本身用 `charCodeAt`，行为与本实现可能有差异。

#### 5.2.2 quirk_base64

Srun 用的是**自定义字母表**的 Base64，不是标准 Base64：

```text
标准: ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/
Srun: LVoJPiCN2R8G90yg+hmFHuacZ1OWMnrsSTXkYpUq/3dlbfKwv6xztjI7DeBE45QA
```

```python
STD  = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
SRUN = "LVoJPiCN2R8G90yg+hmFHuacZ1OWMnrsSTXkYpUq/3dlbfKwv6xztjI7DeBE45QA"

def qb64(data):
    return base64.b64encode(data).decode("ascii").translate(str.maketrans(STD, SRUN))
```

**保留 `=` 填充符**（不要 strip）。

### 5.3 chksum 字段

```python
chk = SHA1(
    token + username + token + hmd5 + token + ac_id
    + token + ip + token + n + token + type
    + token + info
).hexdigest()
```

token 作为分隔符穿插在每一项之间，按顺序共 14 段：

| # | 段 | 注意 |
| --- | --- | --- |
| 1 | `token` | |
| 2 | `username` | **带域名** |
| 3 | `token` | |
| 4 | `hmd5` | **裸 hex，不带 `{MD5}`** |
| 5 | `token` | |
| 6 | `ac_id` | |
| 7 | `token` | |
| 8 | `ip` | |
| 9 | `token` | |
| 10 | `n` | 通常 `"200"` |
| 11 | `token` | |
| 12 | `type` | 通常 `"1"` |
| 13 | `token` | |
| 14 | `info` | **完整的 `{SRBX1}...` 字符串** |

最容易出错的三个地方：

- ❌ 漏掉末尾的 `+ token + info` → `sign_error`
- ❌ 第 4 段用了带 `{MD5}` 前缀的值 → `sign_error`
- ❌ 第 2 段用了不带域名的账号 → `sign_error`

---

## 6. 请求 ③：srun_portal

```http
GET /cgi-bin/srun_portal
    ?callback=jQuery1796239_1796240000123
    &action=login
    &username=202500000000@cmcc
    &password={MD5}0123456789abcdef0123456789abcdef
    &os=AndroidOS
    &name=Smartphones/PDAs/Tablets
    &double_stack=0
    &chksum=0123456789abcdef0123456789abcdef01234567
    &info={SRBX1}QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo...
    &ac_id=8
    &ip=172.31.8.99
    &n=200
    &type=1
    &backup_auth=0
    &_=1796240000123
```

| 参数 | 说明 |
| --- | --- |
| `action` | `login` / `logout` |
| `username` | 带域名的完整账号 |
| `password` | `{MD5}` + HMAC-MD5 |
| `info` | `{SRBX1}` + quirk_base64(xEncode(...)) |
| `chksum` | SHA1 签名 |
| `ac_id` | 认证设备号，抓包确定 |
| `ip` | 认证 IP |
| `n` / `type` | 固定值 `200` / `1` |
| `backup_auth` | `0` |
| `os` / `name` / `double_stack` | 客户端声明，按抓包填写 |
| `_` | 与 `get_challenge` 相同的毫秒时间戳 |

**必须携带第 ② 步的 Cookie。**

---

## 7. 服务器校验顺序与错误码

| 顺序 | 校验内容 | 失败返回 |
| --- | --- | --- |
| 1 | Cookie 会话是否存在 | `challenge_expire_error` |
| 2 | token 是否属于该会话 / 是否过期 | `challenge_expire_error` |
| 3 | `chksum` 是否正确 | `sign_error` |
| 4 | `info` 能否解密、字段是否合法 | `auth_info_error` |
| 5 | `password` 是否正确 | `password_error` |
| 6 | 账号是否已在线 | `user_already_online` |
| 7 | 转交 BAS 上线是否成功 | `login_error` + `BAS respond timeout` |
| 8 | 全部通过 | `error: ok` |

排查时按这个顺序**从下往上**收窄：能拿到 `password_error` 说明前 4 步都对了，
只剩账号密码问题，这比盯着日志猜要快得多。

---

## 8. 适配其他学校

不同学校的 Srun 部署差异，通常集中在以下几处，用 `--dump` 对比后直接改代码：

| 差异点 | 取值示例 | 改动位置 |
| --- | --- | --- |
| `info` 里 password 的形态 | 明文 / `{MD5}xxx` / 裸 hex | `SrunClient.build_auth()` |
| `info` 里 username 是否带域名 | 带 / 不带 | `build_auth()` 的 JSON |
| `chksum` 里 username 是否带域名 | 带 / 不带 | `build_auth()` 的签名串 |
| Base64 是否保留 `=` | 保留 / 不保留 | `qb64()` |
| `portal` / `ac_id` / 域名后缀 | — | `srun.conf` |

### 8.1 最快路径：抓包对照

1. 浏览器 F12 → Network → 勾选 *Preserve log*；
2. 手动登录一次，找到 `srun_portal` 请求，记录 `get_challenge` 响应里的 `challenge`
   以及提交的 `password`、`info`、`chksum`；
3. 用同一个 token 重算本地参数：

```bash
python3 srun_login_debug.py --dump --token <抓包 token> --ip <抓包 ip>
```

4. 从前往后找第一个不一致的位置。

### 8.2 差异定位表

| 对比结果 | 结论 |
| --- | --- |
| `password` 不一致 | HMAC 方向或前缀问题 |
| `info` 长度差 4 字节 | xEncode 长度字问题 |
| `info` 长度差 1~3 字节 | base64 填充问题 |
| `info` 长度差很多 | password 模式 / 字母表 / JSON 空格 |
| `info` 一致但 `chksum` 不一致 | 拼接顺序或字段来源（域名、裸 hex） |

### 8.3 BNUZ 最终命中组合

| 项 | 值 |
| --- | --- |
| `ac_id` | `8` |
| `info.password` | 明文 |
| `info.username` | 带 `@cmcc` |
| `info` 编码 | quirk_base64，保留 `=` |
| `chksum.username` | 带 `@cmcc` |
| xEncode | 带长度字（密文 = 明文向上取整到 4 字节 + 4 字节） |
| 会话 | 同一 CookieJar（`SF_cookie_12`） |
| 时间戳 | 毫秒，两次请求复用 |

---

## 9. 参考

- [SrunPortaLogin](https://github.com/coffee-srh/SrunPortaLogin)：Srun 协议的开源实现
- Srun 认证页前端 `portal.main.min3.js`：xEncode / quirk_base64 原始出处
