#!/usr/bin/env bash
# Runs the device tests on the running emulator and collects the screenshots and the film they make.
set -euo pipefail
mkdir -p screenshots
adb logcat -G 16M
collect() {
  adb logcat -d > screenshots/logcat.txt
  find app/build/outputs -name '*.png' -path '*additional_output*' -exec cp {} screenshots/ \;
  if adb pull /sdcard/Movies/tour.mp4 screenshots/tour.mp4; then
    ffmpeg -v error -i screenshots/tour.mp4 -vf "fps=2,scale=240:-1,tile=10x12" -frames:v 1 -y screenshots/tour-sheet.png
    ffmpeg -v error -ss 33 -t 8 -i screenshots/tour.mp4 -vf "fps=15,scale=180:-1,tile=15x8" -frames:v 1 -y screenshots/tour-end.png
  fi
}
trap collect EXIT
gradle :asr:connectedDebugAndroidTest :app:connectedDebugAndroidTest
adb logcat -d -s System.out | grep "ASR " | tee screenshots/asr.txt
# Fail if the device tests silently did not run.
ran=$(cat asr/build/outputs/androidTest-results/connected/debug/*.xml app/build/outputs/androidTest-results/connected/debug/*.xml | grep -o '<testcase ' | wc -l)
echo "device tests run: $ran"
test "$ran" -ge 23
