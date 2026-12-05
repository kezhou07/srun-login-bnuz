#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Windows 便携版入口：给 PyInstaller 打包用，双击即用。

和 `srun_login.py` 的区别只有一个——双击场景要照顾：
  * 配置文件跟着 exe 走（不是跟着脚本走）
  * 第一次运行时自动引导填账号密码
  * 跑完停住，不然窗口一闪就没了
"""

import os
import sys

_HERE = os.path.dirname(os.path.abspath(__file__))
if _HERE not in sys.path:
    sys.path.insert(0, _HERE)

import srun_login  # noqa: E402


def _exe_dir():
    """exe 所在目录；没打包时退化成脚本目录。"""
    if getattr(sys, "frozen", False):
        return os.path.dirname(os.path.abspath(sys.executable))
    return _HERE


def main():
    argv = list(sys.argv[1:])
    cfg_path = os.path.join(_exe_dir(), srun_login.CONFIG_NAME)

    has_config_arg = any(a in ("-c", "--config") or a.startswith("--config=")
                         for a in argv)

    # 双击进来、还没配置过 → 直接进向导，省得用户去翻文档
    if not argv and not os.path.isfile(cfg_path):
        print("第一次使用，填一下学号和密码就行，其他都配好了。\n")
        rc = srun_login.run_setup(cfg_path)
        print()
        if rc != 0:
            _pause()
            return rc

    if not has_config_arg and os.path.isfile(cfg_path):
        argv += ["--config", cfg_path]

    try:
        rc = srun_login.main(argv)
    except SystemExit as exc:
        rc = exc.code if isinstance(exc.code, int) else 0
    except KeyboardInterrupt:
        rc = 130

    _pause()
    return rc


def _pause():
    try:
        input("按回车键退出...")
    except (EOFError, KeyboardInterrupt):
        pass


if __name__ == "__main__":
    sys.exit(main())
