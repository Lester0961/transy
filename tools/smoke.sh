#!/usr/bin/env bash
# Runs the device tests on the running emulator and collects the screenshots they take.
set -euo pipefail
mkdir -p screenshots
adb logcat -G 16M
trap 'adb logcat -d > screenshots/logcat.txt' EXIT
gradle :asr:connectedDebugAndroidTest :app:connectedDebugAndroidTest
adb logcat -d -s System.out | grep "ASR " | tee screenshots/asr.txt
find app/build/outputs -name '*.png' -path '*additional_output*' -exec cp {} screenshots/ \;
adb pull /sdcard/Movies/tour.mp4 screenshots/tour.mp4
ffmpeg -v error -i screenshots/tour.mp4 -vf "fps=2,scale=240:-1,tile=10x8" -frames:v 1 -y screenshots/tour-sheet.png
# Fail if the device tests silently did not run.
ran=$(cat asr/build/outputs/androidTest-results/connected/debug/*.xml app/build/outputs/androidTest-results/connected/debug/*.xml | grep -o '<testcase ' | wc -l)
echo "device tests run: $ran, screenshots: $(ls screenshots/*.png | wc -l)"
test "$ran" -ge 11
