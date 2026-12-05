#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""配置层测试：必填校验、运营商菜单、状态文件、打包路径。

这些是 1.1.x 新增的逻辑，之前只有协议层和流程层测试，
改配置相关代码时没有回归保护。
"""

import json
import os
import sys
import unittest
import uuid
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

import srun_login as S  # noqa: E402


def _cfg(**kw):
    base = {
        "portal": "https://172.31.8.202",
        "ac_id": "8",
        "domain": "@cmcc",
        "username": "202500000000",
        "password": "secret",
        "_config_path": "/etc/srun.conf",
    }
    base.update(kw)
    return base


class TestCheckRequired(unittest.TestCase):

    def test_all_present(self):
        S.check_required(_cfg())          # 不抛异常即通过

    def test_missing_personal_only(self):
        for key in S.PERSONAL_FIELDS:
            with self.assertRaises(S.SrunConfigError) as ctx:
                S.check_required(_cfg(**{key: ""}))
            msg = str(ctx.exception)
            self.assertIn("还差账号密码", msg)
            self.assertIn(key, msg)
            self.assertIn("--setup", msg)
            # 不该把站点参数也报出来
            self.assertNotIn("站点参数缺失", msg)

    def test_missing_site_only(self):
        for key in S.SITE_FIELDS:
            with self.assertRaises(S.SrunConfigError) as ctx:
                S.check_required(_cfg(**{key: ""}))
            msg = str(ctx.exception)
            self.assertIn("站点参数缺失", msg)
            self.assertNotIn("还差账号密码", msg)

    def test_missing_both(self):
        with self.assertRaises(S.SrunConfigError) as ctx:
            S.check_required(_cfg(username="", password="", ac_id=""))
        msg = str(ctx.exception)
        self.assertIn("还差账号密码", msg)
        self.assertIn("站点参数缺失", msg)

    def test_whitespace_counts_as_empty(self):
        with self.assertRaises(S.SrunConfigError):
            S.check_required(_cfg(username="   "))


class TestAskDomain(unittest.TestCase):
    """运营商菜单：选错后缀是同学最常犯的错，这里把每条分支都钉住。"""

    def _run(self, inputs, default="@cmcc"):
        with mock.patch("builtins.input", side_effect=inputs):
            return S._ask_domain(default)

    def test_mobile(self):
        self.assertEqual(self._run(["1"]), "@cmcc")

    def test_telecom(self):
        self.assertEqual(self._run(["2"]), "@telecom")

    def test_unicom(self):
        self.assertEqual(self._run(["3"]), "@unicom")

    def test_no_suffix(self):
        self.assertEqual(self._run(["4"]), "")

    def test_other_manual(self):
        self.assertEqual(self._run(["5", "@bnuz"]), "@bnuz")

    def test_other_blank(self):
        self.assertEqual(self._run(["5", ""]), "")

    def test_direct_at_input(self):
        self.assertEqual(self._run(["@telecom"]), "@telecom")

    def test_enter_keeps_default(self):
        self.assertEqual(self._run([""]), "@cmcc")
        self.assertEqual(self._run([""], default="@unicom"), "@unicom")

    def test_garbage_keeps_default(self):
        self.assertEqual(self._run(["abc"]), "@cmcc")

    def test_out_of_range_keeps_default(self):
        self.assertEqual(self._run(["9"]), "@cmcc")


class TestHomeNat(unittest.TestCase):

    def test_home_ranges(self):
        for ip in ("192.168.1.1", "192.168.31.155", "192.168.0.2"):
            self.assertTrue(S._looks_like_home_nat(ip), ip)

    def test_campus_not_flagged(self):
        # 校园网常用 10.x，不能误报
        for ip in ("10.8.0.10", "172.31.8.202", "223.5.5.5", "", "abc"):
            self.assertFalse(S._looks_like_home_nat(ip), ip)


class TestStateFile(unittest.TestCase):

    def setUp(self):
        # 有的沙箱禁止往「进程新建的目录」写文件，所以直接用已有的 tests/ 目录
        self.cfg_path = os.path.join(HERE, "srun-test-%s.conf" % uuid.uuid4().hex)
        with open(self.cfg_path, "w", encoding="utf-8") as fh:
            json.dump(_cfg(), fh)

    def tearDown(self):
        stem = os.path.splitext(os.path.basename(self.cfg_path))[0]
        for p in (self.cfg_path, os.path.join(HERE, "." + stem + ".last_ip")):
            if os.path.exists(p):
                os.remove(p)

    def test_state_file_sits_next_to_config(self):
        path = S._last_ip_file({"_config_path": self.cfg_path})
        self.assertEqual(os.path.dirname(path), HERE)

    def test_state_file_fallback(self):
        self.assertEqual(S._last_ip_file(None), S.LAST_IP_FILE)
        self.assertEqual(S._last_ip_file({}), S.LAST_IP_FILE)

    def test_write_then_read(self):
        path = S._last_ip_file({"_config_path": self.cfg_path})
        S._write_last_ip("10.8.0.10", path)
        self.assertEqual(S._read_last_ip(path), "10.8.0.10")

    def test_read_missing_returns_empty(self):
        self.assertEqual(S._read_last_ip(os.path.join(HERE, "nope-" + uuid.uuid4().hex)), "")

    def test_write_unwritable_is_silent(self):
        S._write_last_ip("1.2.3.4", os.path.join(HERE, "no-" + uuid.uuid4().hex, "x"))


class TestExampleCandidates(unittest.TestCase):

    def test_script_dir_first(self):
        cands = S._example_candidates()
        self.assertTrue(cands)
        self.assertTrue(all(c.endswith(".example") for c in cands))
        self.assertIn(ROOT, [os.path.dirname(c) for c in cands])

    def test_frozen_prepends_exe_dir(self):
        fake_exe = os.path.join("C:\\", "somewhere", "srun-login.exe")
        with mock.patch.object(sys, "frozen", True, create=True), \
                mock.patch.object(sys, "executable", fake_exe, create=True):
            cands = S._example_candidates()
        self.assertEqual(os.path.dirname(cands[0]),
                         os.path.dirname(os.path.abspath(fake_exe)))


class TestRunSetupWritesConfig(unittest.TestCase):

    def setUp(self):
        self.target = os.path.join(HERE, "srun-setup-%s.conf" % uuid.uuid4().hex)

    def tearDown(self):
        if os.path.exists(self.target):
            os.remove(self.target)

    def test_wizard_uses_preset_and_writes(self):
        # portal 回车 / ac_id 回车 / 运营商选 2 / 学号 / 密码
        inputs = ["", "", "2", "202500000001", "pw123456"]
        with mock.patch("builtins.input", side_effect=inputs), \
                mock.patch.object(sys.stdin, "isatty", return_value=False):
            rc = S.run_setup(self.target)
        self.assertEqual(rc, 0)

        with open(self.target, "r", encoding="utf-8") as fh:
            data = json.load(fh)
        self.assertEqual(data["portal"], "https://172.31.8.202")
        self.assertEqual(data["ac_id"], "8")
        self.assertEqual(data["domain"], "@telecom")
        self.assertEqual(data["username"], "202500000001")
        self.assertEqual(data["password"], "pw123456")
        self.assertIn("n", data)

    def test_empty_credentials_abort(self):
        inputs = ["", "", "1", "", ""]
        with mock.patch("builtins.input", side_effect=inputs), \
                mock.patch.object(sys.stdin, "isatty", return_value=False):
            rc = S.run_setup(self.target)
        self.assertEqual(rc, 2)
        self.assertFalse(os.path.exists(self.target))


if __name__ == "__main__":
    unittest.main()

class TestInteractive(unittest.TestCase):

    def test_both_streams_tty(self):
        with mock.patch.object(sys.stdin, "isatty", return_value=True), \
                mock.patch.object(sys.stdout, "isatty", return_value=True):
            self.assertTrue(S._is_interactive())

    def test_stdout_not_tty(self):
        # cron 的典型情形：两个流都不是终端
        with mock.patch.object(sys.stdin, "isatty", return_value=True), \
                mock.patch.object(sys.stdout, "isatty", return_value=False):
            self.assertFalse(S._is_interactive())

    def test_stdin_not_tty(self):
        with mock.patch.object(sys.stdin, "isatty", return_value=False), \
                mock.patch.object(sys.stdout, "isatty", return_value=True):
            self.assertFalse(S._is_interactive())


class TestBareRunBootstrap(unittest.TestCase):
    """裸跑且没有配置时，应该和双击 exe 一样自动进向导。

    非交互场景（cron / 管道）不能弹向导，否则会卡住。
    """

    def test_bare_run_enters_setup(self):
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch.object(S, "load_config", return_value={}), \
                mock.patch.object(S, "run_setup", return_value=2) as setup:
            rc = S.main([])
        self.assertEqual(rc, 2)
        setup.assert_called_once()

    def test_args_present_skips_setup(self):
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch.object(S, "load_config", return_value={}), \
                mock.patch.object(S, "run_setup") as setup:
            S.main(["--verbose"])
        setup.assert_not_called()

    def test_non_interactive_skips_setup(self):
        with mock.patch.object(S, "_is_interactive", return_value=False), \
                mock.patch.object(S, "load_config", return_value={}), \
                mock.patch.object(S, "run_setup") as setup:
            rc = S.main([])
        setup.assert_not_called()
        self.assertEqual(rc, 2)      # 仍走原来的「缺配置」报错

    def test_config_found_skips_setup(self):
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch.object(S, "load_config", return_value=_cfg()), \
                mock.patch.object(S, "run_setup") as setup, \
                mock.patch.object(S, "SrunClient", side_effect=RuntimeError("stop")):
            self.assertRaises(RuntimeError, S.main, [])
        setup.assert_not_called()


if __name__ == "__main__":
    unittest.main()

class TestBuiltinDefaults(unittest.TestCase):
    """没有 example 文件时，也得有 BNUZ 的默认 portal / ac_id。

    这是之前单文件分发的坑：预设只存在 srun.conf.example 里，
    只拷一个 .py 出来，--setup 会要求手填 portal 和 ac_id。
    """

    def setUp(self):
        self.target = os.path.join(HERE, "srun-def-%s.conf" % uuid.uuid4().hex)

    def tearDown(self):
        if os.path.exists(self.target):
            os.remove(self.target)

    def test_defaults_present_in_config(self):
        cfg = dict(S.DEFAULT_CONFIG)
        self.assertEqual(cfg["portal"], "https://172.31.8.202")
        self.assertEqual(cfg["ac_id"], "8")
        self.assertEqual(cfg["domain"], "@cmcc")
        # 账号密码必须是空的，不能内置任何人的凭据
        self.assertEqual(cfg["username"], "")
        self.assertEqual(cfg["password"], "")

    def test_wizard_without_any_example_file(self):
        # 全部回车 + 只填账号密码，站点参数应当来自内置默认值
        inputs = ["", "", "", "202500000002", "pw654321"]
        with mock.patch.object(S, "_example_candidates", return_value=[]), \
                mock.patch("builtins.input", side_effect=inputs), \
                mock.patch.object(sys.stdin, "isatty", return_value=False):
            rc = S.run_setup(self.target)
        self.assertEqual(rc, 0)

        with open(self.target, "r", encoding="utf-8") as fh:
            data = json.load(fh)
        self.assertEqual(data["portal"], "https://172.31.8.202")
        self.assertEqual(data["ac_id"], "8")
        self.assertEqual(data["domain"], "@cmcc")
        self.assertEqual(data["username"], "202500000002")

    def test_example_overrides_defaults(self):
        tmp_example = os.path.join(HERE, "srun-ex-%s.conf.example" % uuid.uuid4().hex)
        with open(tmp_example, "w", encoding="utf-8") as fh:
            json.dump({"portal": "https://10.0.0.1", "ac_id": "99",
                       "domain": "@telecom", "_说明": "ignore me"}, fh)
        try:
            inputs = ["", "", "", "202500000003", "pw"]
            with mock.patch.object(S, "_example_candidates", return_value=[tmp_example]), \
                    mock.patch("builtins.input", side_effect=inputs), \
                    mock.patch.object(sys.stdin, "isatty", return_value=False):
                S.run_setup(self.target)
            with open(self.target, "r", encoding="utf-8") as fh:
                data = json.load(fh)
            self.assertEqual(data["portal"], "https://10.0.0.1")
            self.assertEqual(data["ac_id"], "99")
            self.assertEqual(data["domain"], "@telecom")
        finally:
            os.remove(tmp_example)

class TestReconfigureOffer(unittest.TestCase):
    """填错了要给重填机会，但只在终端里问，而且只问一次。"""

    def test_non_interactive_never_asks(self):
        with mock.patch.object(S, "_is_interactive", return_value=False), \
                mock.patch.object(S, "run_setup") as setup:
            self.assertIsNone(S._offer_reconfigure({"username": ""}))
        setup.assert_not_called()

    def test_answer_no(self):
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch("builtins.input", side_effect=["n"]), \
                mock.patch.object(S, "run_setup") as setup:
            self.assertIsNone(S._offer_reconfigure({"username": ""}))
        setup.assert_not_called()

    def test_enter_means_no(self):
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch("builtins.input", side_effect=[""]), \
                mock.patch.object(S, "run_setup") as setup:
            self.assertIsNone(S._offer_reconfigure({"username": ""}))
        setup.assert_not_called()

    def test_answer_yes_runs_setup_without_confirm(self):
        target = os.path.join(HERE, "srun-rc-%s.conf" % uuid.uuid4().hex)
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch("builtins.input", side_effect=["y"]), \
                mock.patch.object(S, "run_setup", return_value=0) as setup:
            got = S._offer_reconfigure({"_config_path": target})
        self.assertEqual(got, target)
        setup.assert_called_once()
        self.assertTrue(setup.call_args.kwargs.get("assume_yes"))

    def test_setup_aborted_returns_none(self):
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch("builtins.input", side_effect=["y"]), \
                mock.patch.object(S, "run_setup", return_value=2):
            self.assertIsNone(S._offer_reconfigure({"username": ""}))


class TestRunSetupAssumeYes(unittest.TestCase):

    def setUp(self):
        self.target = os.path.join(HERE, "srun-ay-%s.conf" % uuid.uuid4().hex)
        with open(self.target, "w", encoding="utf-8") as fh:
            json.dump({"portal": "https://1.1.1.1", "ac_id": "1"}, fh)

    def tearDown(self):
        for p in (self.target,
                  os.path.join(HERE, "." + os.path.splitext(
                      os.path.basename(self.target))[0] + ".last_ip")):
            if os.path.exists(p):
                os.remove(p)

    def test_assume_yes_skips_overwrite_question(self):
        # 只有 5 个输入（portal/ac_id/运营商/学号/密码），没有第 6 个确认
        inputs = ["", "", "1", "202500000009", "pw"]
        with mock.patch("builtins.input", side_effect=inputs), \
                mock.patch.object(sys.stdin, "isatty", return_value=False):
            rc = S.run_setup(self.target, assume_yes=True)
        self.assertEqual(rc, 0)
        with open(self.target, "r", encoding="utf-8") as fh:
            data = json.load(fh)
        self.assertEqual(data["username"], "202500000009")

class TestProxyDisabled(unittest.TestCase):
    """校园网认证是内网地址，不能被系统代理劫持。

    装过 Clash / v2rayN 的机器会改系统代理（Windows 还会写注册表），
    urllib 默认会读这些设置，认证请求就发到代理去了。
    """

    def _client(self, **cfg):
        base = {"portal": "https://172.31.8.202", "username": "2025",
                "password": "x", "ac_id": "8", "domain": "@cmcc"}
        base.update(cfg)
        return S.SrunClient(base)

    def test_proxy_handler_injected_with_empty_map(self):
        # ProxyHandler 不会出现在 opener.handlers 里（urllib 对 proxy_open 有特判），
        # 所以直接看传给 build_opener 的参数
        real = S.urllib.request.build_opener
        with mock.patch.object(S.urllib.request, "build_opener",
                               side_effect=real) as bo:
            self._client()
        passed = bo.call_args.args
        proxies = [a for a in passed if isinstance(a, S.urllib.request.ProxyHandler)]
        self.assertEqual(len(proxies), 1)
        self.assertEqual(proxies[0].proxies, {})     # 空 map = 不走代理

    def test_no_proxy_handler_when_opted_in(self):
        real = S.urllib.request.build_opener
        with mock.patch.object(S.urllib.request, "build_opener",
                               side_effect=real) as bo:
            self._client(use_proxy=True)
        passed = bo.call_args.args
        proxies = [a for a in passed if isinstance(a, S.urllib.request.ProxyHandler)]
        self.assertEqual(proxies, [])

    def test_use_proxy_flag(self):
        self.assertFalse(self._client().use_proxy)
        self.assertTrue(self._client(use_proxy=True).use_proxy)


class TestReconfigureOnBrokenConfig(unittest.TestCase):
    """配置读坏了 / 还是模板，也要给重填机会。"""

    def setUp(self):
        self.target = os.path.join(HERE, "srun-bad-%s.conf" % uuid.uuid4().hex)

    def tearDown(self):
        if os.path.exists(self.target):
            os.remove(self.target)

    def test_broken_json_offers_reconfigure(self):
        with open(self.target, "w", encoding="utf-8") as fh:
            fh.write('{"portal": "https://x", broken')
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch.object(S, "_offer_reconfigure", return_value=None) as offer:
            rc = S.main(["--config", self.target])
        self.assertEqual(rc, 2)
        offer.assert_called_once()

    def test_template_password_offers_reconfigure(self):
        with open(self.target, "w", encoding="utf-8") as fh:
            json.dump({"portal": "https://172.31.8.202", "ac_id": "8",
                       "username": "2025", "password": "REPLACE_ME"}, fh)
        with mock.patch.object(S, "_is_interactive", return_value=True), \
                mock.patch.object(S, "_offer_reconfigure", return_value=None) as offer:
            rc = S.main(["--config", self.target])
        self.assertEqual(rc, 2)
        offer.assert_called_once()

    def test_non_interactive_broken_json_does_not_hang(self):
        with open(self.target, "w", encoding="utf-8") as fh:
            fh.write("{not json")
        with mock.patch.object(S, "_is_interactive", return_value=False), \
                mock.patch("builtins.input") as inp:
            rc = S.main(["--config", self.target])
        self.assertEqual(rc, 2)
        inp.assert_not_called()


class TestRetryLogin(unittest.TestCase):
    """重填后自动重试一次登录。"""

    def setUp(self):
        self.target = os.path.join(HERE, "srun-retry-%s.conf" % uuid.uuid4().hex)
        with open(self.target, "w", encoding="utf-8") as fh:
            json.dump({"portal": "https://172.31.8.202", "ac_id": "8",
                       "domain": "@cmcc", "username": "2025", "password": "pw"}, fh)

    def tearDown(self):
        for p in (self.target,
                  os.path.join(HERE, "." + os.path.splitext(
                      os.path.basename(self.target))[0] + ".last_ip")):
            if os.path.exists(p):
                os.remove(p)

    def test_success(self):
        class FakeClient:
            def __init__(self, cfg): pass
            def login(self): return {"error": "ok"}
            def resolve_ip(self): return "10.8.0.10"

        with mock.patch.object(S, "SrunClient", FakeClient):
            self.assertTrue(S._retry_login(self.target, None))

    def test_failure(self):
        class FakeClient:
            def __init__(self, cfg): pass
            def login(self): return {"error": "password_error"}

        with mock.patch.object(S, "SrunClient", FakeClient):
            self.assertFalse(S._retry_login(self.target, None))

    def test_network_error(self):
        with mock.patch.object(S, "SrunClient", side_effect=S.SrunNetworkError("boom")):
            self.assertFalse(S._retry_login(self.target, None))
