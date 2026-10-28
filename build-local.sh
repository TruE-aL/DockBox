#!/usr/bin/env bash
# ============================================================
# sasaBox / DockBox 本地构建脚本（ARM aarch64 专用）
#
# 自动适配两种环境：
#   1. proot Ubuntu/Debian（如 Operit 沙箱、Termux proot-distro）
#   2. 原生 Termux（$PREFIX=/data/data/com.termux/files/usr）
#
# 用法：
#   ./build-local.sh              # 构建 debug APK
#   ./build-local.sh release      # 构建 release APK（未签名）
#   ./build-local.sh clean        # 清理后重新构建
#   ./build-local.sh check        # 只做环境自检，不构建
#
# 核心难点与解法（踩过的坑都记在这里）：
#   • AGP 从 Maven 拉的 aapt2 是 x86-64，ARM 上无法执行
#     → 必须用 android.aapt2FromMavenOverride 指向 aarch64 版 aapt2
#   • zipalign 在 Termux 没有、SDK 里是 x86-64
#     → 但 AGP 9 已不调用 zipalign（改用 apksigner v2/v3 自带对齐），无需处理
#   • d8 / apksigner 是 shell 脚本 + jar，只要有 JDK 就能跑，无需 aarch64 版本
#   • Gradle 9 + AGP 9 + Kotlin 2.4 编译峰值约 3GB
#     → Termux 无 swap，内存小的机器需下调 Xmx，脚本会自动探测
# ============================================================

set -uo pipefail

cd "$(dirname "$0")" || exit 1

MODE="${1:-debug}"
BLUE='\033[0;34m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; RED='\033[0;31m'; NC='\033[0m'
info()  { printf "${BLUE}[*]${NC} %s\n" "$*"; }
ok()    { printf "${GREEN}[+]${NC} %s\n" "$*"; }
warn()  { printf "${YELLOW}[!]${NC} %s\n" "$*"; }
die()   { printf "${RED}[x]${NC} %s\n" "$*" >&2; exit 1; }

# ── 环境探测 ────────────────────────────────────────────────
ARCH="$(uname -m)"
if [ "$ARCH" != "aarch64" ] && [ "$ARCH" != "arm64" ]; then
  warn "当前架构是 $ARCH，不是 aarch64。脚本按 ARM 逻辑处理，可能不适用。"
fi

if [ -n "${TERMUX_VERSION:-}" ] || { [ -d /data/data/com.termux ] && [ "${PREFIX:-}" = "/data/data/com.termux/files/usr" ]; }; then
  ENV_KIND="termux"
elif [ -n "${PROOT_TMP_DIR:-}" ] || grep -qa proot /proc/self/maps 2>/dev/null; then
  ENV_KIND="proot"
else
  ENV_KIND="linux"
fi
info "架构: $ARCH   环境: $ENV_KIND"

# $PREFIX 只在 Termux 有，这里给个安全的默认值，避免 set -u 报错
PREFIX="${PREFIX:-}"

# ── 1. 找 JDK 21 ────────────────────────────────────────────
info "检查 JDK 21..."
JAVA_BIN=""
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  VER="$("$JAVA_HOME/bin/java" -version 2>&1 | head -1 | grep -oE '[0-9]+' | head -1)"
  [ "${VER:-0}" -ge 21 ] 2>/dev/null && JAVA_BIN="$JAVA_HOME/bin/java"
fi
if [ -z "$JAVA_BIN" ]; then
  for d in /usr/lib/jvm/java-21-openjdk-* /usr/lib/jvm/openjdk-21* \
           "$PREFIX/opt/openjdk" /data/data/com.termux/files/usr/lib/jvm/openjdk-21; do
    [ -x "$d/bin/java" ] && { JAVA_BIN="$d/bin/java"; break; }
  done
fi
if [ -z "$JAVA_BIN" ]; then
  die "找不到 JDK 21。
  proot/Debian:  apt-get install -y openjdk-21-jdk-headless
  Termux:        pkg install openjdk-21"
fi
export JAVA_HOME="$(dirname "$(dirname "$JAVA_BIN")")"
export PATH="$JAVA_HOME/bin:$PATH"
ok "JAVA_HOME=$JAVA_HOME"
"$JAVA_BIN" -version 2>&1 | head -1 | sed 's/^/    /'

# ── 2. 找 Android SDK ───────────────────────────────────────
info "检查 Android SDK..."
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_DIR" ] || [ ! -d "$SDK_DIR" ]; then
  for d in "$HOME/Android" "$HOME/Android/Sdk" /root/Android \
           "$PREFIX/opt/android-sdk" /opt/android-sdk; do
    [ -d "$d/platforms" ] && { SDK_DIR="$d"; break; }
  done
fi
[ -n "$SDK_DIR" ] && [ -d "$SDK_DIR" ] || die "找不到 Android SDK。
  Termux 下没有官方 sdkmanager，需要手动放 android.jar：
    mkdir -p \$HOME/Android/platforms/android-37.0
    # 从任意 android-37 platform 包中取出 android.jar 放进去
  或设置 ANDROID_HOME 指向已有 SDK。"
ok "SDK_DIR=$SDK_DIR"

# 写 local.properties（不提交，已在 .gitignore）
echo "sdk.dir=$SDK_DIR" > local.properties

# ── 3. 找 aarch64 版 aapt2（最关键的一步）────────────────────
info "查找 aarch64 版 aapt2..."
AAPT2=""
# 优先用 SDK build-tools 里的（35/36 是 aarch64，37 是 x86-64，别用 37）
if [ -d "$SDK_DIR/build-tools" ]; then
  for v in 36.0.0 35.0.0 34.0.0 33.0.1; do
    f="$SDK_DIR/build-tools/$v/aapt2"
    [ -x "$f" ] || continue
    # 校验架构，避免误用 x86-64
    if file "$f" 2>/dev/null | grep -qE 'ARM aarch64|aarch64'; then
      AAPT2="$f"; break
    fi
  done
  # 兜底：任意能跑起来的 aapt2
  if [ -z "$AAPT2" ]; then
    for f in "$SDK_DIR"/build-tools/*/aapt2; do
      [ -x "$f" ] || continue
      if "$f" version >/dev/null 2>&1; then AAPT2="$f"; break; fi
    done
  fi
fi
# Termux 的 pkg install aapt2
if [ -z "$AAPT2" ] && command -v aapt2 >/dev/null 2>&1; then
  AAPT2="$(command -v aapt2)"
fi
[ -n "$AAPT2" ] || die "找不到可执行的 aapt2。
  Termux:  pkg install aapt2
  Debian:  确保 \$SDK_DIR/build-tools/36.0.0/aapt2 存在且是 aarch64"
ok "aapt2=$AAPT2"
"$AAPT2" version 2>&1 | head -1 | sed 's/^/    /'

# ── 4. 探测内存，决定 Xmx ───────────────────────────────────
MEM_KB="$(awk '/MemTotal/{print $2}' /proc/meminfo 2>/dev/null || echo 4000000)"
MEM_MB=$((MEM_KB / 1024))
SWAP_KB="$(awk '/SwapTotal/{print $2}' /proc/meminfo 2>/dev/null || echo 0)"
SWAP_MB=$((SWAP_KB / 1024))
AVAIL_MB="$(awk '/MemAvailable/{print int($2/1024)}' /proc/meminfo 2>/dev/null || echo 2000)"

# Gradle 需要 2.5-3GB 才能稳过；总内存 + swap 不够就降 Xmx 并提示
if [ $((MEM_MB + SWAP_MB)) -ge 8000 ]; then
  XMX="3072m"
elif [ $((MEM_MB + SWAP_MB)) -ge 5500 ]; then
  XMX="2560m"
else
  XMX="2048m"
  warn "内存偏小（${MEM_MB}MB + swap ${SWAP_MB}MB），Xmx 降到 ${XMX}，可能 OOM。"
fi
info "内存: 总 ${MEM_MB}MB / 可用 ${AVAIL_MB}MB / swap ${SWAP_MB}MB → Xmx=${XMX}"

# ── 5. 自检模式直接返回 ─────────────────────────────────────
if [ "$MODE" = "check" ]; then
  echo
  ok "环境自检通过，可以构建。"
  echo "    JAVA_HOME = $JAVA_HOME"
  echo "    SDK_DIR   = $SDK_DIR"
  echo "    aapt2     = $AAPT2"
  echo "    Xmx       = $XMX"
  exit 0
fi

# ── 6. 构建 ─────────────────────────────────────────────────
chmod +x gradlew 2>/dev/null

GRADLE_ARGS=(
  "--no-daemon"
  "--stacktrace"
  "-Pandroid.aapt2FromMavenOverride=$AAPT2"
  "-Dorg.gradle.jvmargs=-Xmx$XMX -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8"
)

case "$MODE" in
  debug)   TASK=":app:assembleDebug" ;;
  release) TASK=":app:assembleRelease" ;;
  clean)   TASK="clean :app:assembleDebug" ;;
  *)       die "未知模式：$MODE（可选 debug / release / clean / check）" ;;
esac

info "开始构建：$TASK"
echo "    ./gradlew $TASK ${GRADLE_ARGS[*]}"
echo

START=$(date +%s)
./gradlew "$TASK" "${GRADLE_ARGS[@]}"
RC=$?
END=$(date +%s)

echo
if [ $RC -ne 0 ]; then
  die "构建失败（退出码 $RC），耗时 $((END - START)) 秒。完整日志见上方输出。"
fi

ok "构建成功，耗时 $((END - START)) 秒"

# ── 7. 汇总产物 ─────────────────────────────────────────────
echo
info "产物："
find app/build/outputs/apk -name '*.apk' -type f 2>/dev/null | while read -r f; do
  printf "    %-60s %s\n" "$f" "$(du -h "$f" | cut -f1)"
done

# Termux 下自动复制到共享存储，方便直接点开安装
if [ "$ENV_KIND" = "termux" ] && [ -d /sdcard/Download ]; then
  mkdir -p /sdcard/Download/sasaBox
  find app/build/outputs/apk -name '*.apk' -type f 2>/dev/null | while read -r f; do
    cp "$f" "/sdcard/Download/sasaBox/$(basename "$f")" && \
      ok "已复制到 /sdcard/Download/sasaBox/$(basename "$f")"
  done
fi