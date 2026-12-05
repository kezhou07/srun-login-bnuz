#!/bin/sh
# OpenWrt 一键部署：装依赖 + 部署脚本 + 生成配置 + 写 cron 保活
#
# 用法（先把仓库传到路由器，在仓库目录执行）：
#     ./openwrt/install.sh
#
# 可重复执行：已有 /etc/srun.conf 时不会覆盖，只补 cron。

set -eu

INSTALL_BIN="/usr/bin/srun_login.py"
CONFIG_FILE="/etc/srun.conf"
EXAMPLE="/usr/bin/srun.conf.example"
LOG_FILE="/tmp/srun.log"
CRON_LINE="*/5 * * * * /usr/bin/python3 ${INSTALL_BIN} --config ${CONFIG_FILE} >> ${LOG_FILE} 2>&1"

say() { printf '%s\n' "$*"; }
die() { printf '[!] %s\n' "$*" >&2; exit 1; }

[ -f /etc/openwrt_release ] || say "[!] 未检测到 OpenWrt，继续执行可能失败。"

# ---- 1. 依赖 --------------------------------------------------------------
# _ssl 在 python3-openssl 里，不是 python3-ssl（那个包不存在）。
# urllib / email / codecs 是 urllib.request 的依赖，缺了会 ImportError。
PKGS="python3-light python3-openssl python3-urllib python3-codecs python3-email"

if ! python3 -c 'import ssl, urllib.request' >/dev/null 2>&1; then
    say "[*] 安装 Python 运行时（约 8 MB）..."
    if opkg update >/dev/null 2>&1 && opkg install $PKGS; then
        say "[+] 依赖装好了"
    else
        say "[!] 在线安装失败（路由器可能还没有外网）。"
        say "    离线办法：把下面这些 ipk 传到 /tmp/ipk 后逐个 opkg install --nodeps"
        say ""
        say "      zlib  libbz2-1.0  libopenssl3  libpython3-3.11  python3-base"
        say "      python3-light  python3-codecs  python3-email  python3-urllib  python3-openssl"
        say ""
        say "    下载地址：https://downloads.openwrt.org/releases/<版本>/packages/<架构>/packages/"
        die "缺依赖，先解决 Python 再回来跑本脚本"
    fi
fi

python3 -c 'import ssl' >/dev/null 2>&1 || die "python3 已装但 import ssl 失败，检查 python3-openssl"

# ---- 2. 部署脚本 ----------------------------------------------------------
LOCAL_SCRIPT=""
for candidate in ./srun_login.py ./../srun_login.py; do
    if [ -f "$candidate" ]; then LOCAL_SCRIPT="$candidate"; break; fi
done
[ -n "$LOCAL_SCRIPT" ] || die "找不到 srun_login.py，请在仓库目录执行本脚本"

cp "$LOCAL_SCRIPT" "$INSTALL_BIN"
chmod 755 "$INSTALL_BIN"
say "[+] 脚本已安装到 $INSTALL_BIN"

# 预设跟着脚本走，--setup 才能带上 portal / ac_id
for candidate in ./srun.conf.example ./../srun.conf.example; do
    if [ -f "$candidate" ]; then
        cp "$candidate" "$EXAMPLE"
        chmod 644 "$EXAMPLE"
        break
    fi
done

# ---- 3. 配置 --------------------------------------------------------------
if [ ! -f "$CONFIG_FILE" ]; then
    say "[*] 还没有配置，现在问几个问题（学号、密码、运营商）"
    say ""
    if python3 "$INSTALL_BIN" --setup --config "$CONFIG_FILE"; then
        say ""
    else
        say ""
        say "[!] 向导没走完。可以手动改，或重跑本脚本。"
        die "配置未生成"
    fi
fi

chmod 600 "$CONFIG_FILE"

# ---- 4. 试跑 --------------------------------------------------------------
say "[*] 试跑一次 ..."
if python3 "$INSTALL_BIN" --config "$CONFIG_FILE"; then
    say "[*] 写入 cron（每 5 分钟保活，已在线时零开销退出）..."
    {
        crontab -l 2>/dev/null | grep -v "srun_login.py" || true
        echo "$CRON_LINE"
    } | crontab -
    /etc/init.d/cron restart >/dev/null 2>&1 || true
    say "[+] 完成。"
else
    say "[!] 试跑失败，暂不写入 cron。排查："
    say "    python3 $INSTALL_BIN --config $CONFIG_FILE -v"
    say "    参考 docs/TROUBLESHOOTING.md"
fi

say ""
say "    查看日志: tail -f $LOG_FILE"
say "    改配置  : python3 $INSTALL_BIN --setup --config $CONFIG_FILE"
say "    重新部署: sh openwrt/install.sh（不会覆盖已有配置）"
