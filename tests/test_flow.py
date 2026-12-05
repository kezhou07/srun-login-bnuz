#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""端到端测试：用本地假 portal 跑一遍完整登录流程。

假 portal 按真实 Srun 的规则校验：
  * Cookie 会话  -> challenge_expire_error
  * chksum       -> sign_error
  * info         -> auth_info_error（要求能解密且字段一致）
  * password     -> password_error

这样可以在不接触校园网的情况下验证请求拼接、JSONP 解析、Cookie 复用和
错误码处理是否正确。

运行::

    python3 -m unittest discover -s tests -v
"""

import base64
import json
import os
import sys
import threading
import unittest
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import srun_login as srun  # noqa: E402

SRUN_TO_STD = str.maketrans(srun.SRUN, srun.STD)


class FakePortal(object):
    """最小可用的 Srun 服务端模拟。"""

    def __init__(self):
        self.username = "202500000000@cmcc"
        self.password = "secret"
        self.ac_id = "8"
        self.token = ""
        self.online = False
        self.calls = []

    def issue_challenge(self):
        self.token = "a3b6595233c3e2934fb48868eb053fdf9ed91369"
        return self.token

    def login(self, query, headers):
        if "SF_cookie_12=" not in (headers.get("Cookie") or ""):
            return {"error": "challenge_expire_error", "res": "challenge_expire_error"}

        info = query.get("info", "")
        if not info.startswith("{SRBX1}"):
            return {"error": "auth_info_error", "res": "auth_info_error"}

        password = query.get("password", "")
        if not password.startswith("{MD5}"):
            return {"error": "sign_error", "res": "sign_error"}
        hmd5_sent = password[len("{MD5}"):]

        expected = srun.make_chksum(
            self.token, query.get("username", ""), hmd5_sent,
            query.get("ac_id", ""), query.get("ip", ""),
            query.get("n", ""), query.get("type", ""), info)
        if expected != query.get("chksum"):
            return {"error": "sign_error", "res": "sign_error"}

        try:
            cipher = base64.b64decode(
                info[len("{SRBX1}"):].translate(SRUN_TO_STD)).decode("latin-1")
            payload = json.loads(srun.xdecode(cipher, self.token))
        except (ValueError, UnicodeDecodeError):
            return {"error": "auth_info_error", "res": "auth_info_error"}

        if payload.get("acid") != query.get("ac_id") or payload.get("ip") != query.get("ip"):
            return {"error": "auth_info_error", "res": "auth_info_error"}
        if payload.get("enc_ver") != "srun_bx1":
            return {"error": "auth_info_error", "res": "auth_info_error"}
        if payload.get("username") != self.username:
            return {"error": "auth_info_error", "res": "auth_info_error"}

        if payload.get("password") != self.password:
            return {"error": "password_error", "res": "password_error"}
        if srun.hmac_md5(self.token, self.password) != hmd5_sent:
            return {"error": "password_error", "res": "password_error"}

        self.online = True
        return {"error": "ok", "res": "ok"}


class Handler(BaseHTTPRequestHandler):
    portal = None  # 由测试注入

    def log_message(self, fmt, *args):  # 静默
        pass

    def _send(self, payload, cookie=None):
        callback = self.query.get("callback")
        body = json.dumps(payload)
        if callback:
            body = "%s(%s)" % (callback, body)
        data = body.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/javascript; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        if cookie:
            self.send_header("Set-Cookie", "SF_cookie_12=%s; path=/" % cookie)
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        parsed = urllib.parse.urlsplit(self.path)
        self.query = {k: v[0] for k, v in urllib.parse.parse_qs(parsed.query).items()}
        portal = Handler.portal
        portal.calls.append(parsed.path)

        if parsed.path == "/cgi-bin/get_challenge":
            token = portal.issue_challenge()
            self._send({"challenge": token, "expire": "60", "error": "ok"},
                       cookie="cookie-value")
            return

        if parsed.path == "/cgi-bin/rad_user_info":
            self._send({"error": "ok" if portal.online else "not_online",
                        "online_ip": self.query.get("ip", "")})
            return

        if parsed.path == "/cgi-bin/srun_portal":
            if self.query.get("action") == "logout":
                portal.online = False
                self._send({"error": "ok", "res": "ok"})
                return
            self._send(portal.login(self.query, self.headers))
            return

        self._send({"error": "not_found"})


class FlowTestCase(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        cls.port = cls.server.server_address[1]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self):
        Handler.portal = FakePortal()

    def config(self, **overrides):
        config = dict(srun.DEFAULT_CONFIG)
        config.update({
            "portal": "http://127.0.0.1:%d" % self.port,
            "username": "202500000000",
            "password": "secret",
            "domain": "@cmcc",
            "ac_id": "8",
            "ip": "172.31.8.99",
            "timeout": 5,
        })
        config.update(overrides)
        return config

    def test_login_success(self):
        client = srun.SrunClient(self.config())
        self.assertFalse(client.online_check())

        data = client.login()
        self.assertEqual(data["error"], "ok")
        self.assertTrue(Handler.portal.online)

        self.assertTrue(client.online_check())

    def test_challenge_and_portal_are_called(self):
        client = srun.SrunClient(self.config())
        client.login()
        self.assertTrue(any("get_challenge" in path for path in Handler.portal.calls))
        self.assertTrue(any("srun_portal" in path for path in Handler.portal.calls))

    def test_wrong_password(self):
        client = srun.SrunClient(self.config(password="wrong"))
        data = client.login()
        self.assertEqual(data["error"], "password_error")

    def test_logout(self):
        client = srun.SrunClient(self.config())
        client.login()
        data = client.logout()
        self.assertEqual(data["error"], "ok")
        self.assertFalse(Handler.portal.online)

    def test_parse_jsonp(self):
        self.assertEqual(srun.parse_jsonp('cb({"error":"ok"})'), {"error": "ok"})
        self.assertEqual(srun.parse_jsonp('{"error":"ok"}'), {"error": "ok"})
        with self.assertRaises(srun.SrunProtocolError):
            srun.parse_jsonp("<html>login page</html>")


if __name__ == "__main__":
    unittest.main()
