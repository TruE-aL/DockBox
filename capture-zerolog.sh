#!/data/data/com.termux/files/usr/bin/bash
# ════════════════════════════════════════════════════════════════
# 在 Termux 里抓取 DockBox 的 Python 运行时自检日志
#
# 用法（在 Termux 中执行）：
#   bash capture-zerolog.sh
#
# 前置：
#   1. 已安装 zerobox-rebuild-test.apk
#   2. Termux 有 adb 且配对成功（adb devices 能看到设备）
# ════════════════════════════════════════════════════════════════

set -o pipefail

PKG="com.sasa.box"
TAG="ZeroBridge"
OUT="$HOME/zerolog-$(date +%Y%m%d-%H%M%S).txt"

echo "════════════════════════════════════════════════════"
echo " DockBox Python 运行时自检日志抓取"
echo "════════════════════════════════════════════════════"
echo

# ── 0. 检查 adb ──────────────────────────────────────────
if ! command -v adb >/dev/null 2>&1; then
    echo "[!] 未找到 adb。请先安装："
    echo "    pkg install android-tools"
    exit 1
fi

if ! adb devices | grep -qw "device"; then
    echo "[!] adb 没有可用设备。请先："
    echo "    1. 设置 → 开发者选项 → 无线调试 → 开启"
    echo "    2. adb pair <IP>:<端口>"
    echo "    3. adb connect <IP>:<端口>"
    echo
    adb devices
    exit 1
fi
echo "[✓] adb 设备就绪"
adb devices | grep -w device

# ── 1. 清空旧日志 ────────────────────────────────────────
echo
echo "[1/5] 清空 logcat 缓冲"
adb logcat -c

# ── 2. 卸载旧版（确保是全新安装）──────────────────────────
echo
echo "[2/5] 卸载旧版本（如存在）"
adb uninstall "$PKG" 2>/dev/null && echo "    已卸载旧版" || echo "    无旧版本"

# ── 3. 安装新 APK ────────────────────────────────────────
APK="$HOME/storage/downloads/zerobox/zerobox-rebuild-test.apk"
if [ ! -f "$APK" ]; then
    # 尝试几个常见路径
    for p in \
        "$HOME/storage/downloads/zerobox/zerobox-rebuild-test.apk" \
        "/sdcard/Download/zerobox/zerobox-rebuild-test.apk" \
        "$HOME/zerobox-rebuild-test.apk"; do
        [ -f "$p" ] && APK="$p" && break
    done
fi

if [ ! -f "$APK" ]; then
    echo "[!] 找不到 APK。请把 zerobox-rebuild-test.apk 放到："
    echo "    /sdcard/Download/zerobox/"
    echo "    然后重跑本脚本，或用 adb install <路径> 手动安装"
    exit 1
fi

echo
echo "[3/5] 安装 $APK"
adb install -r "$APK" || { echo "[!] 安装失败"; exit 1; }

# ── 4. 后台开始抓日志 ────────────────────────────────────
echo
echo "[4/5] 开始抓日志 -> $OUT"
adb logcat -v time "$TAG":V AndroidRuntime:E "*:S" > "$OUT" 2>&1 &
LOGPID=$!
sleep 1

# ── 5. 启动 App ──────────────────────────────────────────
echo
echo "[5/5] 启动 App"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1

echo
echo "════════════════════════════════════════════════════"
echo " 已启动。等待 Python 自检（约 15 秒）..."
echo "════════════════════════════════════════════════════"

for i in $(seq 15 -1 1); do
    printf "\r  剩余 %2d 秒 " "$i"
    sleep 1
done
echo

kill $LOGPID 2>/dev/null
wait $LOGPID 2>/dev/null

echo
echo "════════════════════════════════════════════════════"
echo " 自检输出"
echo "════════════════════════════════════════════════════"
if [ -s "$OUT" ]; then
    cat "$OUT"
else
    echo "(无 ZeroBridge 日志)"
    echo
    echo "可能原因："
    echo "  1. 插件未启用 —— 需在 App 内进入「插件」页启用「影视」"
    echo "  2. App 没启动到主界面"
    echo "  3. Python 启动前就崩了，看下面的崩溃日志："
    echo
    adb logcat -d -v time AndroidRuntime:E "*:S" | tail -40
fi

echo
echo "════════════════════════════════════════════════════"
echo " 完整日志已保存：$OUT"
echo " 查看全部 logcat：adb logcat -d | grep -i zero"
echo "════════════════════════════════════════════════════"

# 附：关键包名如需确认
echo
echo "提示：如需确认包名，运行：adb shell pm list packages | grep -i sasa"