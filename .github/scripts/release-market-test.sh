#!/usr/bin/env bash
# Release APK + 真实市场插件 emulator 回归。
# 每个场景独立 pm clear / am instrument；批次安装后强杀进程再验证重启加载。
set -u

APK="${1:-app/build/outputs/apk/release/dockbox_release.apk}"
TEST_APK="${2:-$(find app/build/outputs/apk/androidTest -name '*.apk' -type f 2>/dev/null | head -n1)}"

if [ ! -f "$APK" ]; then
  echo "::error::Release APK 不存在：$APK"
  exit 1
fi
if [ -z "$TEST_APK" ] || [ ! -f "$TEST_APK" ]; then
  echo "::error::Release androidTest APK 不存在"
  find app/build/outputs -maxdepth 4 -type f || true
  exit 1
fi

mkdir -p out/release-test-logs
LOG_DIR="out/release-test-logs"
echo "Release APK: $APK"
echo "Test APK: $TEST_APK"
ls -lh "$APK" "$TEST_APK"

adb install -r "$APK"
adb install -r -t "$TEST_APK"
adb shell pm list instrumentation | tee "$LOG_DIR/instrumentation.txt"

RUNNER="com.sasa.box.test/androidx.test.runner.AndroidJUnitRunner"

run_case() {
  local label="$1"
  local test_class="$2"
  local clear_data="$3"
  if [ "$clear_data" = "1" ]; then
    adb shell pm clear com.sasa.box >/dev/null || true
    sleep 1
  fi
  adb logcat -c || true
  local out="$LOG_DIR/${label}.txt"
  echo "=== RUN $label ($test_class) ==="
  adb shell am instrument -w -r -e class "$test_class" "$RUNNER" | tee "$out"
  adb logcat -d -v threadtime > "$LOG_DIR/${label}-logcat.txt" 2>/dev/null || true
  if grep -q "FAILURES!!!" "$out" || ! grep -q "OK (" "$out"; then
    echo "::error::Release instrumented test failed: $label"
    tail -n 120 "$out" || true
    exit 1
  fi
}

run_case comic-alone \
  "com.sasa.box.MarketPluginRegressionTest#comicAloneInstallsOnRelease" 1
run_case novel-alone \
  "com.sasa.box.MarketPluginRegressionTest#novelAloneInstallsOnRelease" 1
run_case batch-both \
  "com.sasa.box.MarketPluginRegressionTest#batchInstallBothOnRelease" 1

echo "=== KILL PROCESS & RESTART ==="
adb shell am force-stop com.sasa.box
sleep 2
if adb shell pidof com.sasa.box | grep -q '[0-9]'; then
  echo "::error::force-stop 后进程仍在运行"
  exit 1
fi
echo "主进程已停止，重新启动 instrumentation 验证磁盘扫描重载"
run_case restart-reload \
  "com.sasa.box.MarketPluginRegressionTest#restartReloadsInstalledHostsAndLifecycleWorks" 0

echo "=== RELEASE MARKET PLUGIN REGRESSION PASSED ==="
adb shell dumpsys package com.sasa.box | grep -E 'versionName|versionCode' || true
