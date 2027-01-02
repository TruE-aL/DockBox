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
  grep -E "DockBox/Test|DockBox/Import|DockBox/DexLoader" "$LOG_DIR/${label}-logcat.txt" | tail -n 20 || true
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
run_case mihon-extensions \
  "com.sasa.box.MarketPluginRegressionTest#mihonExtensionsImportOnRelease" 0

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

echo "=== CRASH DIAGNOSTICS: TRIGGER UNCAUGHT CRASH ==="
adb logcat -c || true
set +e
adb shell am instrument -w -r \
  -e class "com.sasa.box.CrashDiagnosticsRegressionTest#triggerUncaughtCrash" \
  "$RUNNER" > "$LOG_DIR/crash-trigger.txt" 2>&1
CRASH_RC=$?
set -e
cat "$LOG_DIR/crash-trigger.txt" || true
adb logcat -d -v threadtime > "$LOG_DIR/crash-trigger-logcat.txt" 2>/dev/null || true
if grep -q "OK (" "$LOG_DIR/crash-trigger.txt"; then
  echo "::error::未捕获崩溃测试没有导致进程崩溃"
  exit 1
fi
if ! grep -q "DOCKBOX_TEST_CRASH_MARKER" "$LOG_DIR/crash-trigger-logcat.txt"; then
  echo "::error::logcat 未记录 DOCKBOX_TEST_CRASH_MARKER（rc=$CRASH_RC）"
  exit 1
fi
sleep 2
if adb shell pidof com.sasa.box 2>/dev/null | grep -q '[0-9]'; then
  echo "::error::崩溃后进程仍在运行"
  exit 1
fi
echo "崩溃已落盘，进程已退出；重新启动验证下次启动可读"
run_case crash-restart \
  "com.sasa.box.CrashDiagnosticsRegressionTest#crashRecordSurvivesRestart" 0
echo "=== CRASH DIAGNOSTICS REGRESSION PASSED ==="
