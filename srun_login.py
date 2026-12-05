#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Srun 校园网自动登录（BNUZ 实测环境，@cmcc）。

纯 Python 标准库实现，零第三方依赖，可用于：
  * Android 手机（Pydroid 3）
  * OpenWrt / LEDE 路由器（cron 保活）
  * 任意装有 Python 3 的 Linux

用法::

    python3 srun_login.py                     # 已在线则跳过，离线则登录
    python3 srun_login.py --config /etc/srun.conf
    python3 srun_login.py --force             # 跳过在线检测，强制登录
    python3 srun_login.py --logout            # 注销当前会话
    python3 srun_login.py --selftest          # 只跑本地密码学自检，不联网
    python3 srun_login.py -v                  # 打印 token、耗时等调试信息

退出码::

    0  已在线 / 登录成功 / 自检通过
    1  登录失败（协议参数、账号密码）
    2  配置错误
    3  网络错误
"""

from __future__ import print_function

import argparse
import base64
import getpass
import hashlib
import hmac
import http.cookiejar
import json
import math
import os
import socket
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

__version__ = "1.1.7"

# --------------------------------------------------------------------------
# 默认配置
# --------------------------------------------------------------------------
# 优先级：命令行参数 > 环境变量 > 配置文件 > 这里的默认值。
# 配置文件是 JSON（示例见 srun.conf.example），含密码，权限建议 600。
DEFAULT_CONFIG = {
    # 站点参数直接给 BNUZ 的默认值，单文件分发也能开箱即用；
    # 配置文件 / 环境变量 / 命令行都能覆盖（外校改配置即可，不用改代码）。
    # 账号密码永远不进代码。
    "portal": "https://172.31.8.202",     # 认证接口地址
    "domain": "@cmcc",                    # 运营商后缀，按套餐改
    "ac_id": "8",                         # 认证设备号
    "username": "",                       # 学号（不带 @cmcc）
    "password": "",                       # 明文密码
    "ip": "",                             # 留空自动探测
    # 以下是协议常量，一般不用改
    "n": "200",
    "type": "1",
    "os": "AndroidOS",
    "device_name": "Smartphones/PDAs/Tablets",
    "timeout": 8,
    "verify_ssl": False,                  # 认证页是 IP + 自签证书，默认关闭校验
}

# 缺了就没法认证。分成两类，报错口径不一样：
#   SITE_FIELDS     学校相关，预设文件里已经填好，正常情况下同学不用管
#   PERSONAL_FIELDS 个人凭据，必须自己填
SITE_FIELDS = ("portal", "ac_id")
PERSONAL_FIELDS = ("username", "password")

CONFIG_HINTS = {
    "portal": "认证接口地址，形如 https://172.31.8.202（抓包里的 Host）",
    "ac_id": "认证设备号，抓包 URL 里 ac_id= 的值",
    "username": "学号，不带运营商后缀",
    "password": "校园网密码",
}

USER_AGENT = "Mozilla/5.0 (Linux; Android 13)"

# Srun 的 quirk_base64 字母表（不是标准 Base64）
STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
SRUN = "LVoJPiCN2R8G90yg+hmFHuacZ1OWMnrsSTXkYpUq/3dlbfKwv6xztjI7DeBE45QA"
TRANS = str.maketrans(STD, SRUN)

# xEncode 的魔数（0x86014019 | 0x183639A0 == 0x9E3779B9）
C = 0x86014019 | 0x183639A0


# --------------------------------------------------------------------------
# 异常类型（main() 按类型决定退出码）
# --------------------------------------------------------------------------
class SrunError(Exception):
    """所有可预期错误的基类。"""


class SrunConfigError(SrunError):
    """配置缺失或非法。"""


class SrunNetworkError(SrunError):
    """连接不上 portal / HTTP 失败。"""


class SrunProtocolError(SrunError):
    """响应不是预期的 JSON / JSONP。"""


# --------------------------------------------------------------------------
# 密码学与编码（与实测通过版本逐行一致，改动前务必先跑 --selftest）
# --------------------------------------------------------------------------
def qb64(b):
    return base64.b64encode(b).decode("ascii").translate(TRANS)


def _ord(s, i):
    return ord(s[i]) if len(s) > i else 0


def _sencode(msg, key):
    pwd = [_ord(msg, i) | _ord(msg, i + 1) << 8 |
           _ord(msg, i + 2) << 16 | _ord(msg, i + 3) << 24
           for i in range(0, len(msg), 4)]
    if key:
        pwd.append(len(msg))
    return pwd


def _lencode(msg, key):
    ll = (len(msg) - 1) << 2
    if key:
        m = msg[-1]
        if m < ll - 3 or m > ll:
            return ""
        ll = m
    for i in range(len(msg)):
        msg[i] = "".join(chr(msg[i] >> (8 * j) & 0xff) for j in range(4))
    return "".join(msg)[:ll] if key else "".join(msg)


def xencode(msg, key):
    """Srun 的 xEncode：XXTEA 变种，返回 latin-1 字符组成的密文串。"""
    if not msg:
        return ""
    pwd = _sencode(msg, True)
    pwdk = _sencode(key, False)
    if len(pwdk) < 4:
        pwdk += [0] * (4 - len(pwdk))
    n = len(pwd) - 1
    z, y = pwd[n], pwd[0]
    d = 0
    for _ in range(math.floor(6 + 52 / (n + 1))):
        d = (d + C) & 0xFFFFFFFF
        e = (d >> 2) & 3
        for p in range(n):
            y = pwd[p + 1]
            m = ((z >> 5) ^ (y << 2)) + (((y >> 3) ^ (z << 4)) ^ (d ^ y))
            pwd[p] = (pwd[p] + (m & 0xFFFFFFFF) + (pwdk[(p & 3) ^ e] ^ z)) & 0xFFFFFFFF
            z = pwd[p]
        y = pwd[0]
        m = ((z >> 5) ^ (y << 2)) + (((y >> 3) ^ (z << 4)) ^ (d ^ y))
        pwd[n] = (pwd[n] + (m & 0xFFFFFFFF) + (pwdk[(n & 3) ^ e] ^ z)) & 0xFFFFFFFF
        z = pwd[n]
    return _lencode(pwd, False)


def xdecode(cipher, key):
    """xEncode 的逆运算，仅用于调试和自检。"""
    if not cipher:
        return ""
    if isinstance(cipher, bytes):
        cipher = cipher.decode("latin-1")
    pwd = _sencode(cipher, False)
    pwdk = _sencode(key, False)
    if len(pwdk) < 4:
        pwdk += [0] * (4 - len(pwdk))
    n = len(pwd) - 1
    rounds = math.floor(6 + 52 / (n + 1))
    d = (rounds * C) & 0xFFFFFFFF
    y = pwd[0]
    for _ in range(rounds):
        e = (d >> 2) & 3
        for p in range(n, 0, -1):
            z = pwd[p - 1]
            m = ((z >> 5) ^ (y << 2)) + (((y >> 3) ^ (z << 4)) ^ (d ^ y))
            pwd[p] = (pwd[p] - (m & 0xFFFFFFFF) - (pwdk[(p & 3) ^ e] ^ z)) & 0xFFFFFFFF
            y = pwd[p]
        z = pwd[n]
        m = ((z >> 5) ^ (y << 2)) + (((y >> 3) ^ (z << 4)) ^ (d ^ y))
        pwd[0] = (pwd[0] - (m & 0xFFFFFFFF) - (pwdk[(0 & 3) ^ e] ^ z)) & 0xFFFFFFFF
        y = pwd[0]
        d = (d - C) & 0xFFFFFFFF
    return _lencode(pwd, True)


# --------------------------------------------------------------------------
# 配置加载
# --------------------------------------------------------------------------
CONFIG_NAME = "srun.conf"
ENV_MAP = {
    "SRUN_PORTAL": "portal",
    "SRUN_USERNAME": "username",
    "SRUN_PASSWORD": "password",
    "SRUN_DOMAIN": "domain",
    "SRUN_AC_ID": "ac_id",
    "SRUN_IP": "ip",
}


def _config_candidates(explicit):
    if explicit:
        return [explicit]
    dirs = []
    # PyInstaller 打包成 exe 后，__file__ 指向临时解包目录，
    # 用户放的 srun.conf 在 exe 旁边，所以要优先看 sys.executable 所在目录
    if getattr(sys, "frozen", False):
        dirs.append(os.path.dirname(os.path.abspath(sys.executable)))
    dirs.append(os.path.dirname(os.path.abspath(__file__)))
    dirs.append(os.getcwd())
    dirs.append("/etc")
    return [os.path.join(d, CONFIG_NAME) for d in dirs]


def load_config(path=None):
    """读取 JSON 配置并叠加环境变量，返回 dict。"""
    config = dict(DEFAULT_CONFIG)
    for candidate in _config_candidates(path):
        if not os.path.isfile(candidate):
            continue
        try:
            with open(candidate, "r", encoding="utf-8") as handle:
                data = json.load(handle)
        except (OSError, ValueError) as exc:
            raise SrunConfigError("读取配置 %s 失败: %s" % (candidate, exc))
        if not isinstance(data, dict):
            raise SrunConfigError("配置文件 %s 必须是 JSON 对象" % candidate)
        # 以 "_" 开头的键是说明文字，忽略
        config.update({k: v for k, v in data.items() if not k.startswith("_")})
        config["_config_path"] = candidate
        break
    for env_name, key in ENV_MAP.items():
        value = os.environ.get(env_name)
        if value:
            config[key] = value
    return config


def _looks_like_home_nat(ip):
    """192.168.0.0/16 基本可以断定在自家路由器后面（校园网常用 10.x）。"""
    return str(ip).startswith("192.168.")


def full_username(config):
    """拼出带运营商后缀的账号；已带 @ 则原样返回。"""
    user = str(config.get("username") or "").strip()
    domain = str(config.get("domain") or "").strip()
    if not user:
        raise SrunConfigError("username 未配置")
    if "@" in user or not domain:
        return user
    return user + domain


def check_required(config):
    """必填字段自检。缺啥直接说清楚改哪儿，不要等到发请求才报错。"""
    missing_site = [k for k in SITE_FIELDS if not str(config.get(k) or "").strip()]
    missing_me = [k for k in PERSONAL_FIELDS if not str(config.get(k) or "").strip()]
    if not missing_site and not missing_me:
        return
    lines = []
    if missing_me:
        lines.append("还差账号密码，填上就能用：")
        for key in missing_me:
            lines.append("  %-9s %s" % (key, CONFIG_HINTS[key]))
    if missing_site:
        if lines:
            lines.append("")
        lines.append("站点参数缺失（学校还没适配）：%s" % "、".join(missing_site))
        for key in missing_site:
            lines.append("  %-9s %s" % (key, CONFIG_HINTS[key]))
        lines.append("同校同学直接用工整的 srun.conf.example 即可；"
                     "外校请参考 README 的「适配其他学校」一节")
    path = config.get("_config_path") or _config_candidates(None)[0]
    lines.append("")
    lines.append("配置文件: %s" % path)
    if missing_me:
        lines.append("不想手改就运行: python3 %s --setup"
                     % os.path.basename(sys.argv[0]))
    lines.append("也可用环境变量: %s"
                 % " / ".join("SRUN_" + k.upper() for k in missing_site + missing_me))
    raise SrunConfigError("\n".join(lines))


# --------------------------------------------------------------------------
# 小工具
# --------------------------------------------------------------------------
def _timestamp_ms():
    return str(int(time.time() * 1000))


def _callback(ts):
    return "jQuery%d_%s" % (int(ts) % 1000000, ts)


# 上次登录成功时用的认证 IP。放在配置文件旁边（不是 /tmp），重启后仍在，
# 用于识别「DHCP 换了 IP、旧会话还占着账号」这种情况。
LAST_IP_FILE = "/etc/srun.last_ip"      # 没有配置文件时的兜底位置


def _last_ip_file(config=None):
    """状态文件跟着配置文件走：放 /etc 的在 /etc，放 exe 旁边的就在旁边。

    文件名按配置名派生（srun.conf -> .srun.last_ip），
    这样同时用多个配置文件时状态不会互相覆盖。
    """
    path = (config or {}).get("_config_path")
    if path:
        stem = os.path.splitext(os.path.basename(path))[0]
        return os.path.join(os.path.dirname(os.path.abspath(path)),
                            "." + stem + ".last_ip")
    return LAST_IP_FILE


def _read_last_ip(path=None):
    try:
        with open(path or LAST_IP_FILE, "r") as fh:
            return fh.read().strip()
    except (IOError, OSError):
        return ""


def _write_last_ip(ip, path=None):
    try:
        with open(path or LAST_IP_FILE, "w") as fh:
            fh.write(str(ip).strip() + "\n")
    except (IOError, OSError):
        pass


def _brief(data, limit=200):
    try:
        text = json.dumps(data, ensure_ascii=False)
    except (TypeError, ValueError):
        text = str(data)
    return text if len(text) <= limit else text[:limit] + "..."


def parse_jsonp(text):
    """剥离 JSONP 外壳并解析 JSON。"""
    text = (text or "").strip()
    if not text:
        raise SrunProtocolError("portal 返回空响应")
    left, right = text.find("("), text.rfind(")")
    if left != -1 and right != -1:
        text = text[left + 1:right]
    try:
        return json.loads(text)
    except ValueError:
        raise SrunProtocolError("无法解析响应: %r" % text[:200])


# --------------------------------------------------------------------------
# 客户端
# --------------------------------------------------------------------------
class SrunClient(object):
    """一次认证会话：同一个 CookieJar 贯穿 get_challenge 与 srun_portal。"""

    def __init__(self, config):
        self.cfg = dict(config)
        self.username = full_username(self.cfg)
        self.password = str(self.cfg.get("password") or "")
        if not self.password:
            raise SrunConfigError("password 未配置")
        self.portal = str(self.cfg.get("portal") or "").rstrip("/")
        if not self.portal.startswith(("http://", "https://")):
            raise SrunConfigError("portal 需形如 https://172.31.8.202")
        self.ac_id = str(self.cfg.get("ac_id"))
        self.n = str(self.cfg.get("n"))
        self.type = str(self.cfg.get("type"))
        self.os = str(self.cfg.get("os") or "AndroidOS")
        self.device_name = str(self.cfg.get("device_name") or "Smartphones/PDAs/Tablets")
        self.timeout = float(self.cfg.get("timeout") or 8)
        self.verify_ssl = bool(self.cfg.get("verify_ssl"))
        self.use_proxy = bool(self.cfg.get("use_proxy"))
        self.ip = str(self.cfg.get("ip") or "").strip()
        self.verbose = bool(self.cfg.get("verbose"))

        context = ssl.create_default_context()
        if not self.verify_ssl:
            # 认证页通常是内网 IP + 自签证书，只能关闭校验
            context.check_hostname = False
            context.verify_mode = ssl.CERT_NONE

        self.cookies = http.cookiejar.CookieJar()
        handlers = []
        # 认证接口是校园网内网地址，走系统代理必然连不上。
        # 而 build_opener 默认会读 HTTP_PROXY 和 Windows 注册表里的 IE 代理设置——
        # 装了 Clash / v2rayN 之类的人一开代理认证就废，这里显式关掉。
        if not self.use_proxy:
            handlers.append(urllib.request.ProxyHandler({}))
        handlers.append(urllib.request.HTTPSHandler(context=context))
        handlers.append(urllib.request.HTTPCookieProcessor(self.cookies))
        self.opener = urllib.request.build_opener(*handlers)
        self.headers = {
            "User-Agent": USER_AGENT,
            "Referer": self.portal + "/",
            "Origin": self.portal,
        }

    # -- 基础 HTTP ---------------------------------------------------------
    def _get(self, path, params):
        url = "%s%s?%s" % (self.portal, path, urllib.parse.urlencode(params))
        request = urllib.request.Request(url, headers=self.headers)
        try:
            with self.opener.open(request, timeout=self.timeout) as response:
                raw = response.read()
        except urllib.error.HTTPError as exc:
            raise SrunNetworkError("HTTP %s: %s" % (exc.code, path))
        except SrunError:
            raise
        except Exception as exc:  # URLError、超时、SSL 错误……
            raise SrunNetworkError("%s: %s" % (type(exc).__name__, exc))
        return parse_jsonp(raw.decode("utf-8", "replace"))

    def log(self, message):
        if self.verbose:
            print("[*] %s" % message, file=sys.stderr)

    # -- 认证 IP -----------------------------------------------------------
    def resolve_ip(self):
        """优先用配置的 IP，否则取本机出口 IP（不实际发包）。"""
        if self.ip:
            return self.ip
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            try:
                sock.connect(("8.8.8.8", 80))
                self.ip = sock.getsockname()[0]
            finally:
                sock.close()
        except OSError:
            raise SrunProtocolError("获取本机 IP 失败，请用 --ip 指定")
        self.log("认证 IP: %s" % self.ip)
        return self.ip

    # -- 三个接口 ----------------------------------------------------------
    def online_check(self):
        """查当前 IP 是否已在线；接口异常时按「不在线」处理。

        rad_user_info 认的是「不带域名后缀」的学号：带 @cmcc 会返回
        some_parameter_error。这里先试裸学号，个别学校反过来时再退回全名。
        """
        ip = self.resolve_ip()
        ts = _timestamp_ms()
        bare = self.username.split("@", 1)[0]
        candidates = [bare]
        if self.username != bare:
            candidates.append(self.username)
        for uname in candidates:
            try:
                data = self._get("/cgi-bin/rad_user_info", {
                    "callback": "cb",
                    "username": uname,
                    "ip": ip,
                    "_": ts,
                })
            except SrunError as exc:
                self.log("在线检测失败（继续尝试登录）: %s" % exc)
                return False
            error = data.get("error")
            if error == "ok":
                return data.get("online_ip") == ip
            self.log("在线检测 username=%s 返回 %s" % (uname, error))
        return False

    def build_auth(self, token, ip):
        """计算 password / info / chksum 三个加密参数。"""
        hmd5 = hmac.new(token.encode(), self.password.encode(),
                        hashlib.md5).hexdigest()
        pwd_field = "{MD5}" + hmd5

        raw = json.dumps({"username": self.username, "password": self.password,
                          "ip": ip, "acid": self.ac_id, "enc_ver": "srun_bx1"},
                         separators=(",", ":"))
        info = "{SRBX1}" + qb64(xencode(raw, token).encode("latin-1"))
        chk = hashlib.sha1(
            (token + self.username + token + hmd5 + token + self.ac_id
             + token + ip + token + self.n + token + self.type
             + token + info).encode()).hexdigest()
        return {
            "hmd5": hmd5,
            "password": pwd_field,
            "info": info,
            "chksum": chk,
            "raw_info": raw,
        }

    def get_challenge(self, ip):
        ts = _timestamp_ms()
        cb = _callback(ts)
        data = self._get("/cgi-bin/get_challenge", {
            "callback": cb,
            "username": self.username,
            "ip": ip,
            "_": ts,
        })
        token = data.get("challenge")
        if not token:
            raise SrunProtocolError("get_challenge 未返回 challenge: %s" % _brief(data))
        self.log("challenge = %s...（%d 字符）" % (token[:12], len(token)))
        return token, cb, ts

    def login(self):
        """完整登录流程：取 token -> 本地加密 -> 提交。"""
        ip = self.resolve_ip()
        started = time.time()
        token, cb, ts = self.get_challenge(ip)
        auth = self.build_auth(token, ip)
        params = {
            "callback": cb,
            "action": "login",
            "username": self.username,
            "password": auth["password"],
            "os": self.os,
            "name": self.device_name,
            "double_stack": "0",
            "chksum": auth["chksum"],
            "info": auth["info"],
            "ac_id": self.ac_id,
            "ip": ip,
            "n": self.n,
            "type": self.type,
            "backup_auth": "0",
            "_": ts,
        }
        data = self._get("/cgi-bin/srun_portal", params)
        self.log("认证请求耗时 %.2fs，error = %s"
                 % (time.time() - started, data.get("error")))
        return data

    def logout(self, ip=None):
        """注销会话。默认注销本机 IP；传 ip 可注销别的 IP 上的旧会话。

        重启路由器后 DHCP 常换 IP，旧 IP 的会话会占着账号，
        导致新 IP 登录被 BAS 拒绝（E2620 already_online）。
        """
        ip = ip or self.resolve_ip()
        ts = _timestamp_ms()
        return self._get("/cgi-bin/srun_portal", {
            "callback": _callback(ts),
            "action": "logout",
            "username": self.username,
            "ip": ip,
            "ac_id": self.ac_id,
            "_": ts,
        })


# --------------------------------------------------------------------------
# 错误码提示
# --------------------------------------------------------------------------
ERROR_HINTS = {
    "sign_error": [
        "chksum 校验失败。依次检查：",
        "  1) 末尾是否拼了 + token + info",
        "  2) chksum 里的 hmd5 是否裸 hex（不带 {MD5} 前缀）",
        "  3) chksum 里 username 是否带域名",
        "可用 python3 srun_login_debug.py --dump 打印完整拼接串对照文档。",
    ],
    "challenge_expire_error": [
        "token 失效。检查：",
        "  1) get_challenge 与 srun_portal 是否用同一个 CookieJar",
        "  2) 两步之间是否超过 60 秒",
        "  3) 手机/路由器时间是否与服务器一致",
    ],
    "auth_info_error": [
        "info 解密失败。检查：",
        "  1) xEncode 是否保留了末尾的长度字（_sencode 的 key=True 分支）",
        "  2) quirk_base64 字母表是否用成了标准 Base64",
        "  3) info 里 password 是否为明文",
        "可运行 srun_login_debug.py --dump 对比抓包里的 info。",
    ],
    "password_error": [
        "账号或密码错误。注意 username 不要带 @cmcc（域名写在 domain 里）。",
    ],
    "user_already_online": [
        "账号已经在线，无需重复登录；如需重新认证先执行 --logout。",
    ],
    "login_error": [
        "BAS 拒绝上线。常见原因：账号已在线、ac_id 不对、短时间请求过多被限流。",
        "先 --logout 或等 10 分钟再试。",
    ],
    "no_challenge": [
        "get_challenge 没有返回 token，通常是 portal 地址或网络不对。",
    ],
}


def print_hint(error):
    for line in ERROR_HINTS.get(error, []):
        print("    " + line)


# --------------------------------------------------------------------------
# 自检
# --------------------------------------------------------------------------
# 由本文件 xencode 生成的固定向量，用于回归测试（改动算法会立刻报警）
CIPHER_VECTOR = ("e3cde2e9d09c5f8f1fb236e8a7777f8539cbf323a54e0e9527e2"
                 "8feda3b36d2708d6a2f8f398e5b6a7a9a45e3323efea8c846a5fd3058a5f3"
                 "91b88ad8e4a070ae39bf6fb966741c84c0650ea20d3b1744549a758dabf82311"
                 "9f626cebd32edadda5b3d4449eaa75d8e95e705")
CHKSUM_VECTOR = "6f2045061ac8dd35e87c026038d72c4f872125fb"


def selftest():
    """本地密码学自检，不需要网络和账号。"""
    failures = []

    def check(name, condition):
        print("  [%s] %s" % ("OK" if condition else "FAIL", name))
        if not condition:
            failures.append(name)

    payload = json.dumps({"username": "202500000000@cmcc", "password": "secret",
                          "ip": "172.31.8.99", "acid": "8",
                          "enc_ver": "srun_bx1"}, separators=(",", ":"))
    token = "a3b6595233c3e2934fb48868eb053fdf9ed91369"
    cipher = xencode(payload, token)
    check("xEncode 固定向量", cipher.encode("latin-1").hex() == CIPHER_VECTOR)
    check("xEncode/xDecode 往返", xdecode(cipher, token) == payload)
    check("密文长度为 4 的倍数", len(cipher) % 4 == 0)

    sample = b"\x00\x01\x02\xfe\xffhello"
    check("quirk_base64 字母表替换",
          qb64(sample) == base64.b64encode(sample).decode().translate(TRANS))

    check("HMAC-MD5 RFC2202 向量",
          hmac_md5(b"\x0b" * 16, "Hi There") == "9294727a3638bb1c13f48ef8158bfc9d")
    check("chksum 固定向量",
          make_chksum("abc", "user@cmcc", "deadbeef", "8", "1.2.3.4",
                      "200", "1", "{SRBX1}xyz") == CHKSUM_VECTOR)

    print("")
    if failures:
        print("[!] 自检失败 %d 项" % len(failures))
        return 1
    print("[+] 自检通过")
    return 0


def hmac_md5(key, message):
    """HMAC-MD5(key=token, msg=password)，返回 32 位 hex。"""
    if isinstance(key, str):
        key = key.encode()
    if isinstance(message, str):
        message = message.encode()
    return hmac.new(key, message, hashlib.md5).hexdigest()


def make_chksum(token, username, hmd5, ac_id, ip, n, type_, info):
    """SHA1(token+user+token+hmd5+token+acid+token+ip+token+n+token+type+token+info)。"""
    parts = [token, username, token, hmd5, token, ac_id,
             token, ip, token, n, token, type_, token, info]
    return hashlib.sha1("".join(parts).encode()).hexdigest()


# --------------------------------------------------------------------------
# 命令行
# --------------------------------------------------------------------------
def _is_interactive():
    """判断是不是「人在终端里敲」的场景。

    stdin 和 stdout 都得是终端才算。只看 stdin 不够——某些环境
    （比如 MSYS 下的 /dev/null 重定向）会把 stdin 也报成 tty，
    而 cron 里两个流都不是终端。
    """
    for stream in (sys.stdin, sys.stdout):
        try:
            if stream is None or not stream.isatty():
                return False
        except (AttributeError, ValueError):
            return False
    return True


def _ask(prompt, default="", secret=False):
    hint = " [%s]" % default if default else ""
    try:
        # 管道/重定向输入时没有 TTY，getpass 会去抢 /dev/tty 然后卡死，
        # 这种场景退化成普通 input
        if secret and sys.stdin is not None and sys.stdin.isatty():
            value = getpass.getpass("%s%s: " % (prompt, hint))
        else:
            value = input("%s%s: " % (prompt, hint))
    except (EOFError, KeyboardInterrupt):
        raise SystemExit("\n已取消")
    value = value.strip()
    return value or default


# 运营商后缀：同学用的套餐不同，这里列全，让选数字而不是背 @xxx
DOMAIN_CHOICES = [
    ("@cmcc", "中国移动"),
    ("@telecom", "中国电信"),
    ("@unicom", "中国联通"),
    ("", "不要后缀"),
]


def _ask_domain(default=""):
    """用菜单选运营商后缀。选错会认证失败，所以不能默认蒙一个。"""
    print("")
    print("运营商（决定账号后缀，选错会登录失败）：")
    for i, (value, label) in enumerate(DOMAIN_CHOICES, 1):
        shown = value if value else "（空）"
        mark = "   ← 预设" if value == default else ""
        print("  %d) %-8s %s%s" % (i, label, shown, mark))
    print("  %d) 其他（手动输入）" % (len(DOMAIN_CHOICES) + 1))

    default_idx = "1"
    for i, (value, _label) in enumerate(DOMAIN_CHOICES, 1):
        if value == default:
            default_idx = str(i)
    raw = _ask("选择", default_idx)

    if raw.isdigit():
        idx = int(raw)
        if 1 <= idx <= len(DOMAIN_CHOICES):
            return DOMAIN_CHOICES[idx - 1][0]
        if idx == len(DOMAIN_CHOICES) + 1:
            return _ask("输入后缀（如 @bnuz，留空表示不要）", "").strip()
    if raw.startswith("@"):
        return raw
    return default


def _example_candidates():
    """预设文件的查找顺序。

    打包成 exe 后 __file__ 指向临时解包目录，用户的 example 在 exe 旁边，
    而内置那份在 _MEIPASS 里，两个都要看。
    """
    dirs = []
    if getattr(sys, "frozen", False):
        dirs.append(os.path.dirname(os.path.abspath(sys.executable)))
        meipass = getattr(sys, "_MEIPASS", "")
        if meipass:
            dirs.append(meipass)
    dirs.append(os.path.dirname(os.path.abspath(__file__)))
    dirs.append(os.getcwd())
    dirs.append("/etc")
    return [os.path.join(d, CONFIG_NAME + ".example") for d in dirs if d]


def run_setup(target=None, assume_yes=False):
    """交互式生成配置：站点参数沿用 srun.conf.example，只问账号密码。

    同校同学拿到仓库后跑这一条即可，不用手改 JSON。
    """
    # 先拿到内置默认值（BNUZ 的 portal / ac_id / @cmcc），
    # 有 example 文件再覆盖——这样单文件分发也不会缺预设
    base = dict(DEFAULT_CONFIG)
    for example in _example_candidates():
        if not os.path.isfile(example):
            continue
        try:
            with open(example, "r", encoding="utf-8") as fh:
                data = json.load(fh)
        except (OSError, ValueError):
            continue
        if not isinstance(data, dict):
            continue
        base.update({k: v for k, v in data.items() if not k.startswith("_")})
        break

    target = target or os.path.join(os.getcwd(), CONFIG_NAME)
    if os.path.isfile(target) and not assume_yes:
        if _ask("%s 已存在，覆盖？(y/N)" % target, "N").lower() not in ("y", "yes"):
            print("已取消，未改动任何文件")
            return 0

    print("=== Srun 首次配置 ===")
    if base.get("portal"):
        print("认证地址: %s（预设，直接回车沿用）" % base["portal"])
    else:
        print("没有内置预设，需要手动填站点参数（外校请参考 README 的「适配其他学校」一节）")

    portal = _ask("认证地址", base.get("portal", ""))
    ac_id = _ask("ac_id", base.get("ac_id", ""))
    domain = _ask_domain(base.get("domain", ""))
    print("")
    username = _ask("学号")
    password = _ask("密码", secret=True)
    if not username or not password:
        print("[!] 学号或密码为空，未写入", file=sys.stderr)
        return 2

    config = dict(base)
    config.update({"portal": portal, "ac_id": ac_id, "domain": domain,
                   "username": username, "password": password})
    try:
        with open(target, "w", encoding="utf-8") as fh:
            json.dump(config, fh, indent=2, ensure_ascii=False)
            fh.write("\n")
    except OSError as exc:
        print("[!] 写入 %s 失败: %s" % (target, exc), file=sys.stderr)
        return 2
    try:
        os.chmod(target, 0o600)
    except OSError:
        pass
    print("")
    print("[+] 已写入 %s" % target)
    print("    现在运行: python3 %s --config %s"
          % (os.path.basename(sys.argv[0]), target))
    return 0


def build_parser():
    parser = argparse.ArgumentParser(
        prog="srun_login.py",
        description="BNUZ 校园网 Srun 认证自动登录（纯标准库）",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog="更多说明见 README.md 与 docs/PROTOCOL.md",
    )
    parser.add_argument("-c", "--config", metavar="FILE",
                        help="JSON 配置文件路径（默认找 srun.conf）")
    parser.add_argument("--portal", metavar="URL", help="认证接口地址，如 https://172.31.8.202")
    parser.add_argument("--username", help="学号（不带 @cmcc）")
    parser.add_argument("--password", help="密码（会出现在进程列表里，建议用配置文件）")
    parser.add_argument("--domain", help="运营商后缀，如 @cmcc / @telecom / @bnuz")
    parser.add_argument("--ac-id", dest="ac_id", help="认证设备号，抓包确认")
    parser.add_argument("--ip", help="本机认证 IP，留空自动探测")
    parser.add_argument("-f", "--force", action="store_true",
                        help="跳过在线检测，强制走一次登录")
    parser.add_argument("--logout", action="store_true", help="注销当前会话")
    parser.add_argument("--selftest", action="store_true", help="只跑本地密码学自检")
    parser.add_argument("--setup", action="store_true",
                        help="交互式生成配置文件（站点参数沿用预设，只需填账号密码）")
    parser.add_argument("-v", "--verbose", action="store_true", help="打印调试信息")
    parser.add_argument("-V", "--version", action="version",
                        version="%(prog)s " + __version__)
    return parser


def apply_cli(config, args):
    for arg_name, key in (("portal", "portal"), ("username", "username"),
                          ("password", "password"), ("domain", "domain"),
                          ("ac_id", "ac_id"), ("ip", "ip")):
        value = getattr(args, arg_name)
        if value is not None:
            config[key] = value
    config["verbose"] = bool(args.verbose)
    return config


def _offer_reconfigure(config=None, target=None):
    """失败了问一句要不要重填。返回新配置路径，没重填返回 None。

    只在终端里问（cron / 管道问了没人答），而且只问一次，不递归。
    config 可能还不存在（配置文件读坏了），所以 target 可以单独传。
    """
    if not _is_interactive():
        return None
    try:
        answer = _ask("\n    要重新填写吗？(y/N)", "N")
    except SystemExit:
        return None
    if answer.lower() not in ("y", "yes"):
        return None

    target = (target or (config or {}).get("_config_path")
              or os.path.join(os.getcwd(), CONFIG_NAME))
    rc = run_setup(target, assume_yes=True)
    if rc != 0:
        return None
    return target


def _retry_login(config_path, args):
    """重填之后自动再登录一次，省得用户再敲命令。"""
    try:
        config = load_config(config_path)
        if args is not None:
            config = apply_cli(config, args)
        check_required(config)
        client = SrunClient(config)
        data = client.login()
        error = data.get("error") or data.get("res")
        if error in ("ok", "user_already_online", "already_online"):
            print("[+] 登录成功")
            _write_last_ip(client.resolve_ip(), _last_ip_file(config))
            return True
        print("[!] 还是失败: %s" % error, file=sys.stderr)
        message = data.get("error_msg")
        if message:
            print("    %s" % message, file=sys.stderr)
        print_hint(error)
        return False
    except SrunError as exc:
        print("[!] 重试失败: %s" % exc, file=sys.stderr)
        return False


def main(argv=None):
    raw_argv = sys.argv[1:] if argv is None else list(argv)
    args = build_parser().parse_args(argv)

    if args.selftest:
        return selftest()

    if args.setup:
        return run_setup(args.config)

    try:
        config = apply_cli(load_config(args.config), args)
    except SrunConfigError as exc:
        print("[!] %s" % exc, file=sys.stderr)
        # 配置文件可能被手改坏了（少个逗号就解析失败），给个重填的出口
        target = _offer_reconfigure(target=args.config)
        if target:
            print("")
            print("[*] 用新配置重试登录...")
            if _retry_login(target, args):
                return 0
        return 2

    # 裸跑（没带任何参数）、找不到配置文件、而且是在终端里手动执行
    # → 直接进向导，和双击 exe 的行为保持一致
    if not raw_argv and not config.get("_config_path") and _is_interactive():
        print("第一次使用，填一下学号和密码就行，其他都配好了。")
        print("")
        rc = run_setup(None)
        if rc != 0:
            return rc
        print("")
        try:
            config = apply_cli(load_config(None), args)
        except SrunConfigError as exc:
            print("[!] %s" % exc, file=sys.stderr)
            return 2

    password = str(config.get("password") or "")
    if password == "REPLACE_ME":
        print("[!] 配置还是模板，password 仍是 REPLACE_ME", file=sys.stderr)
        target = _offer_reconfigure(config)
        if target:
            print("")
            print("[*] 用新配置重试登录...")
            if _retry_login(target, args):
                return 0
        return 2

    try:
        check_required(config)
    except SrunConfigError as exc:
        print("[!] %s" % exc, file=sys.stderr)
        target = _offer_reconfigure(config)
        if target:
            print("")
            print("[*] 用新配置重试登录...")
            if _retry_login(target, args):
                return 0
        return 2

    try:
        client = SrunClient(config)
        if args.logout:
            data = client.logout()
            if data.get("error") == "ok":
                print("[+] 已注销")
                return 0
            print("[!] 注销失败: %s" % data.get("error"), file=sys.stderr)
            return 1

        if not args.force and client.online_check():
            print("[=] 已在线，无需登录")
            _write_last_ip(client.resolve_ip(), _last_ip_file(config))
            return 0

        # 路由器重启后 DHCP 常换 IP，旧 IP 上的会话不会被自动回收，
        # 新 IP 上线就被 BAS 以 E2620 already_online 拒绝。
        # 这里记住上次成功的 IP，发现变了先把它注销掉再登录。
        cur_ip = client.resolve_ip()
        prev_ip = _read_last_ip(_last_ip_file(config))
        if prev_ip and prev_ip != cur_ip:
            print("[*] 认证 IP 变化 %s -> %s，先注销旧会话" % (prev_ip, cur_ip))
            try:
                r = client.logout(ip=prev_ip)
                print("[*] 旧会话注销结果: %s" % (r.get("error") or r.get("res")))
            except SrunError as exc:
                print("[*] 旧会话注销失败（忽略，继续登录）: %s" % exc)

        data = client.login()
        error = data.get("error") or data.get("res")
        if error in ("ok", "user_already_online", "already_online"):
            print("[+] 登录成功")
            _write_last_ip(cur_ip, _last_ip_file(config))
            return 0
        print("[!] 登录失败: %s" % error, file=sys.stderr)
        message = data.get("error_msg") or data.get("res")
        if message:
            print("    %s" % message, file=sys.stderr)
        if _looks_like_home_nat(cur_ip):
            print("", file=sys.stderr)
            print("    提示：当前认证 IP 是 %s，看着像在路由器/NAT 后面。" % cur_ip,
                  file=sys.stderr)
            print("         如果你已经用路由器共享上网，这台设备不用再登录；",
                  file=sys.stderr)
            print("         要单独认证请直连 BNUZ-Student。", file=sys.stderr)
        print_hint(error)
        target = _offer_reconfigure(config)
        if target:
            print("")
            print("[*] 用新配置重试登录...")
            if _retry_login(target, args):
                return 0
        return 1
    except SrunConfigError as exc:
        print("[!] %s" % exc, file=sys.stderr)
        return 2
    except SrunNetworkError as exc:
        print("[!] 网络错误: %s" % exc, file=sys.stderr)
        return 3
    except SrunProtocolError as exc:
        print("[!] 协议错误: %s" % exc, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
