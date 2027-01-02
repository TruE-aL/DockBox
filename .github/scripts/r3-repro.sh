#!/usr/bin/env bash
set -u
mkdir -p out/logs
adb install -r out/dockbox_0.2.0_release.apk

echo "### RELEASE / comic ###"
adb logcat -c
adb shell am start -W -n com.sasa.box/.ui.MainActivity
sleep 5
python3 .github/scripts/r3-ui.py install host.comic comic-release out/logs || true

echo "### RELEASE / novel ###"
adb shell pm clear com.sasa.box
adb logcat -c
adb shell am start -W -n com.sasa.box/.ui.MainActivity
sleep 5
python3 .github/scripts/r3-ui.py install host.novel novel-release out/logs || true

echo "### DEBUG / comic (contrast) ###"
adb uninstall com.sasa.box || true
DEBUG_APK="$(ls out/dockbox_*_debug.apk 2>/dev/null | head -n1 || true)"
if [ -n "$DEBUG_APK" ]; then
  adb install -r "$DEBUG_APK"
  adb logcat -c
  adb shell am start -W -n com.sasa.box/.ui.MainActivity
  sleep 5
  python3 .github/scripts/r3-ui.py install host.comic comic-debug out/logs || true
  adb shell am force-stop com.sasa.box
  sleep 1
  adb shell am start -W -n com.sasa.box/.ui.MainActivity
  sleep 4
  python3 .github/scripts/r3-ui.py check "漫画,Comic,看漫画,看漫画" check-debug out/logs || true
else
  echo "nightly debug APK unavailable" | tee out/logs/debug-missing.txt
fi

adb logcat -d -v threadtime > out/logs/full-logcat.txt || true
adb shell pm list packages | grep sasa || true
adb shell dumpsys package com.sasa.box | grep -E 'versionName|versionCode|debuggable' || true
