#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""srun_login_debug.py —— Srun 登录参数调试工具。

用于在换学校、换 portal、或出现 `sign_error` / `auth_info_error` 时，
把本地算出的参数和浏览器抓包逐字节对比。

示例::

    # 用抓包里那个 token 重算一遍，直接和抓包 URL 对比
    python3 srun_login_debug.py --dump --token <抓包里的 challenge> --ip 172.31.8.99

    # 只用当前环境现场取 token，看看算出来的 info / chksum 长什么样
    python3 srun_login_debug.py --dump

    # 只查当前 IP 是否在线
    python3 srun_login_debug.py --check

注意：
  * --dump 不提交登录请求；--check 只调用 rad_user_info。
  * 工具只读配置，不会修改 srun.conf。
"""

from __future__ import print_function

import argparse
import sys

import srun_login as srun


def print_section(title):
    print("")
    print("== %s ==" % title)


def describe_config(config):
    print("配置文件 : %s" % config.get("_config_path", "(未使用，来自默认值/环境变量/命令行)"))
    print("portal   : %s" % config.get("portal"))
    print("username : %s" % srun.full_username(config))
    print("domain   : %s" % config.get("domain"))
    print("ac_id    : %s" % config.get("ac_id"))
    print("password : %s" % ("*" * len(str(config.get("password") or "")) or "(空)"))
    print("verify   : %s" % config.get("verify_ssl"))


def make_client(config, args):
    config = dict(config)
    if args.ip:
        config["ip"] = args.ip
    config["verbose"] = False
    return srun.SrunClient(config)


def dump(config, args):
    client = make_client(config, args)

    print_section("环境")
    describe_config(config)
    ip = client.resolve_ip()
    print("认证 IP  : %s" % ip)

    if args.token:
        token, cb, ts = args.token, "cb", srun._timestamp_ms()
        print("token    : %s（来自 --token，共 %d 字符）" % (token, len(token)))
    else:
        token, cb, ts = client.get_challenge(ip)
        print("token    : %s...（现场获取，共 %d 字符）" % (token[:16], len(token)))
    print("callback : %s" % cb)

    auth = client.build_auth(token, ip)

    print_section("1) password 字段")
    print("hmd5(裸) : %s" % auth["hmd5"])
    print("password : %s" % auth["password"])

    print_section("2) info 的明文 JSON（加密前）")
    print(auth["raw_info"])

    print_section("3) info 字段（xEncode + quirk_base64 后）")
    print(auth["info"])
    print("长度: %d 字符" % len(auth["info"]))

    print_section("4) chksum 的拼接串（SHA1 前）")
    raw = "%s%s%s%s%s%s%s%s%s%s%s%s%s%s" % (
        token, client.username,
        token, auth["hmd5"],
        token, client.ac_id,
        token, ip,
        token, client.n,
        token, client.type,
        token, auth["info"],
    )
    print(raw)
    print("")
    print("chksum   : %s" % auth["chksum"])

    print_section("5) 会话 Cookie")
    cookies = list(client.cookies)
    if cookies:
        for cookie in cookies:
            print("%s = %s (domain=%s path=%s)" % (cookie.name, cookie.value,
                                                   cookie.domain, cookie.path))
    else:
        print("CookieJar 为空（如果已经调用过 get_challenge，这就是 challenge_expire_error 的原因）")

    print("")
    print("提示：把上面 1)~4) 的值和抓包 URL 里的同名参数逐字节对比。")
    return 0


def check(config, args):
    client = make_client(config, args)
    ip = client.resolve_ip()
    online = client.online_check()
    print("认证 IP  : %s" % ip)
    print("在线状态 : %s" % ("已在线" if online else "不在线（需要登录）"))
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(
        prog="srun_login_debug.py",
        description="Srun 登录参数调试工具",
    )
    parser.add_argument("-c", "--config", metavar="FILE", help="JSON 配置文件")
    parser.add_argument("--portal", help="覆盖 portal")
    parser.add_argument("--username", help="覆盖学号")
    parser.add_argument("--password", help="覆盖密码")
    parser.add_argument("--domain", help="覆盖运营商后缀")
    parser.add_argument("--ac-id", dest="ac_id", help="覆盖 ac_id")
    parser.add_argument("--ip", help="指定认证 IP")
    parser.add_argument("--token", help="--dump 时使用抓包里的 challenge")
    parser.add_argument("--dump", action="store_true", help="打印加密参数，便于和抓包对比")
    parser.add_argument("--check", action="store_true", help="只查询在线状态")
    args = parser.parse_args(argv)

    if not args.dump and not args.check:
        parser.print_help()
        return 0

    try:
        config = srun.load_config(args.config)
    except srun.SrunConfigError as exc:
        print("[!] %s" % exc, file=sys.stderr)
        return 2

    for key in ("portal", "username", "password", "domain", "ac_id"):
        value = getattr(args, key, None)
        if value is not None:
            config[key] = value

    if not config.get("password"):
        print("[!] 没有密码：请先配置 srun.conf 或传 --password", file=sys.stderr)
        return 2

    try:
        if args.dump:
            return dump(config, args)
        return check(config, args)
    except srun.SrunError as exc:
        print("[!] %s" % exc, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
