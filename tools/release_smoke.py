#!/usr/bin/env python3
"""Drives the signed release APK on an emulator the way a person would.

Usage: release_smoke.py NEW.apk PREVIOUS_DIR
Installs the APK in PREVIOUS_DIR (or NEW if there is none), adds Korean, records and plays, then installs NEW over
it and checks the recording is still there. The emulator's microphone is silent, so this proves the release build
runs, not what it transcribes.
"""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "app.transy"
SHOTS = Path("screenshots")


def adb(*args, check=True):
    result = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=600)
    if check and result.returncode:
        sys.exit(f"adb {' '.join(args)} failed:\n{result.stdout}{result.stderr}")
    return result.stdout


def labels():
    """The app's visible texts and descriptions as (label, x, y). Retries while the screen is still changing."""
    for _ in range(10):
        if "dumped" in adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False):
            found, system = [], []
            for node in ET.fromstring(adb("shell", "cat", "/sdcard/ui.xml")).iter("node"):
                label = node.get("text") or node.get("content-desc")
                if label:
                    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                    entry = (label, (left + right) // 2, (top + bottom) // 2)
                    (found if node.get("package") == PACKAGE else system).append(entry)
            if not dismiss_frozen_system_app(system):
                return found
        time.sleep(0.5)
    return []


def dismiss_frozen_system_app(system):
    """Emulators sometimes freeze their own apps and cover the screen with a dialog. A frozen Transy still fails."""
    frozen = next((label for label, _, _ in system if label.endswith("isn't responding")), None)
    if frozen is None:
        return False
    if "Transy" in frozen:
        screenshot("failure")
        sys.exit(frozen)
    print("Emulator:", frozen)
    for label, x, y in system:
        if label == "Wait":
            adb("shell", "input", "tap", str(x), str(y))
    return True


def wait_for(pattern, seconds=60):
    """The nodes whose whole label matches, from top to bottom."""
    end = time.time() + seconds
    while time.time() < end:
        matches = sorted((n for n in labels() if re.fullmatch(pattern, n[0])), key=lambda n: n[2])
        if matches:
            return matches
        time.sleep(1)
    screenshot("failure")
    sys.exit(f"Timed out waiting for {pattern!r}. On screen: {[n[0] for n in labels()]}")


def tap(pattern, index=0, seconds=60):
    _, x, y = wait_for(pattern, seconds)[index]
    adb("shell", "input", "tap", str(x), str(y))


def screenshot(name):
    SHOTS.mkdir(exist_ok=True)
    with open(SHOTS / f"{name}.png", "wb") as out:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=out, check=True)


def launch():
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")


def check_alive():
    crashes = adb("logcat", "-d", "-b", "crash")
    if PACKAGE in crashes:
        sys.exit(f"The app crashed:\n{crashes}")
    if not adb("shell", "pidof", PACKAGE, check=False).strip():
        sys.exit("The app is not running")


def install(apk):
    print("Installing", apk)
    adb("install", "-r", str(apk))
    sdk = int(adb("shell", "getprop", "ro.build.version.sdk"))
    for permission in ("RECORD_AUDIO", "POST_NOTIFICATIONS")[: 2 if sdk >= 33 else 1]:
        adb("shell", "pm", "grant", PACKAGE, f"android.permission.{permission}")


def main():
    new = Path(sys.argv[1])
    previous = next(iter(sorted(Path(sys.argv[2]).glob("*.apk"))), new)
    print("Emulator processors:", adb("shell", "getprop", "ro.product.cpu.abilist").strip())
    adb("logcat", "-c")

    install(previous)
    launch()
    wait_for("Korean")
    # Let the opening animation and the status bar settle.
    time.sleep(3)
    screenshot("1-first-launch")
    tap("Download", index=-1)
    wait_for("Ready", seconds=300)
    tap("Get started")
    wait_for("No recordings yet")
    tap("Record")
    wait_for("Stop")
    time.sleep(8)
    screenshot("2-recording")
    check_alive()
    tap("Stop")
    wait_for("Play", seconds=240)
    screenshot("3-transcript")
    tap("Play")
    time.sleep(3)
    check_alive()

    adb("shell", "am", "force-stop", PACKAGE)
    install(new)
    launch()
    duration = wait_for(r"\d+:\d\d")[0][0]
    screenshot("4-after-update")
    tap(r"\d+:\d\d")
    tap("Play")
    time.sleep(3)
    screenshot("5-playing")
    check_alive()
    print(f"Recorded {duration}, updated the app and played it back. No crash.")


if __name__ == "__main__":
    main()
