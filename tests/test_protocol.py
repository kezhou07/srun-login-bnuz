#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""协议实现层单元测试：加密、编码、校验和。

运行::

    python3 -m unittest discover -s tests -v
"""

import base64
import json
import os
import random
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import srun_login as srun  # noqa: E402


class TestXEncode(unittest.TestCase):
    def test_known_vector(self):
        """回归向量：锁定实测通过的加密实现。"""
        payload = json.dumps({"username": "202500000000@cmcc",
                              "password": "secret",
                              "ip": "172.31.8.99",
                              "acid": "8",
                              "enc_ver": "srun_bx1"},
                             separators=(",", ":"))
        token = "a3b6595233c3e2934fb48868eb053fdf9ed91369"
        cipher = srun.xencode(payload, token)
        self.assertEqual(cipher.encode("latin-1").hex(), srun.CIPHER_VECTOR)

    def test_roundtrip_random(self):
        rng = random.Random(20261203)
        for _ in range(200):
            message = "".join(chr(rng.randint(1, 126)) for _ in range(rng.randint(1, 300)))
            key = "".join(chr(rng.randint(0, 126)) for _ in range(rng.randint(0, 60)))
            self.assertEqual(srun.xdecode(srun.xencode(message, key), key), message)

    def test_empty(self):
        self.assertEqual(srun.xencode("", "key"), "")

    def test_length_word_is_encrypted(self):
        """实测版本会把明文长度作为最后一个字一起加密，密文因此多 4 字节。"""
        message = "x" * 10
        cipher = srun.xencode(message, "key")
        self.assertEqual(len(cipher), 4 * ((10 + 3) // 4 + 1))
        self.assertEqual(srun.xdecode(cipher, "key"), message)


class TestBase64(unittest.TestCase):
    def test_alphabet_translation(self):
        data = b"\x00\x01\x02\xfe\xffhello"
        expected = base64.b64encode(data).decode("ascii").translate(srun.TRANS)
        self.assertEqual(srun.qb64(data), expected)

    def test_srun_alphabet_differs_from_standard(self):
        self.assertNotEqual(srun.SRUN, srun.STD)
        self.assertEqual(len(set(srun.SRUN)), 64)
        self.assertEqual(len(set(srun.STD)), 64)


class TestChksum(unittest.TestCase):
    def test_known_vector(self):
        value = srun.make_chksum("abc", "user@cmcc", "deadbeef", "8",
                                 "1.2.3.4", "200", "1", "{SRBX1}xyz")
        self.assertEqual(value, "6f2045061ac8dd35e87c026038d72c4f872125fb")

    def test_info_is_last_component(self):
        base = srun.make_chksum("t", "u", "h", "8", "1.2.3.4", "200", "1", "info")
        changed = srun.make_chksum("t", "u", "h", "8", "1.2.3.4", "200", "1", "info!")
        self.assertNotEqual(base, changed)

    def test_hmac_md5_rfc2202(self):
        key = b"\x0b" * 16
        expected = "9294727a3638bb1c13f48ef8158bfc9d"
        self.assertEqual(srun.hmac_md5(key, "Hi There"), expected)


class TestConfig(unittest.TestCase):
    def test_load_json_and_env(self):
        with tempfile.NamedTemporaryFile("w", suffix=".conf",
                                         delete=False, encoding="utf-8") as handle:
            handle.write('{"portal": "https://192.0.2.1", "username": "202500000001",'
                         ' "password": "x", "ac_id": "9", "_note": "comments"}')
            path = handle.name
        try:
            config = srun.load_config(path)
            self.assertEqual(config["portal"], "https://192.0.2.1")
            self.assertEqual(config["ac_id"], "9")
            self.assertEqual(config["domain"], srun.DEFAULT_CONFIG["domain"])
            self.assertNotIn("_note", config)

            os.environ["SRUN_AC_ID"] = "10"
            try:
                self.assertEqual(srun.load_config(path)["ac_id"], "10")
            finally:
                del os.environ["SRUN_AC_ID"]
        finally:
            os.unlink(path)

    def test_full_username(self):
        self.assertEqual(srun.full_username({"username": "2025", "domain": "@cmcc"}),
                         "2025@cmcc")
        self.assertEqual(srun.full_username({"username": "2025@telecom", "domain": "@cmcc"}),
                         "2025@telecom")


if __name__ == "__main__":
    unittest.main()
