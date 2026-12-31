#!/usr/bin/env bash
# Installs the debug app on the running emulator, checks that the home screen shows, and saves screenshots.
set -euo pipefail
mkdir -p screenshots
gradle :asr:connectedDebugAndroidTest :app:installDebug
for mode in light dark; do
  adb shell cmd uimode night "$([ "$mode" = dark ] && echo yes || echo no)"
  adb shell am force-stop app.transy
  adb logcat -c
  adb shell am start -W -n app.transy/.MainActivity
  sleep 5
  adb exec-out screencap -p > "screenshots/home-$mode.png"
  adb shell uiautomator dump /sdcard/ui.xml
  adb shell cat /sdcard/ui.xml | grep -q "No recordings yet"
  if adb logcat -d -b crash | grep -q app.transy; then adb logcat -d -b crash; exit 1; fi
done
