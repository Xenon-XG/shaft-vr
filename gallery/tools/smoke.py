#!/usr/bin/env python3
"""Exercise only Shaft VR's generated exhibition on an isolated, disposable Android emulator."""
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "io.xenon.shaftvr.gallery"
ACTIVITY = PACKAGE + "/io.xenon.shaftvr.GalleryActivity"
SERIAL = os.environ.get("ANDROID_SERIAL", "")
if not re.fullmatch(r"emulator-\d+", SERIAL):
    raise SystemExit("Set ANDROID_SERIAL to the disposable emulator, never a physical headset.")


def adb(*args, timeout=30):
    return subprocess.check_output(["adb", "-s", SERIAL, *args], timeout=timeout, text=True).strip()


def shell(*args):
    return adb("shell", *args)


def snapshot():
    path = "/data/local/tmp/shaft-quest-check.xml"
    shell("uiautomator", "dump", path)
    return [n.attrib for n in ET.fromstring(shell("cat", path)).iter("node")
            if n.get("package") == PACKAGE]


def find(label, seconds=30, hidden=False):
    deadline = time.monotonic() + seconds
    state = []
    while time.monotonic() < deadline:
        try:
            state = snapshot()
        except (ET.ParseError, subprocess.SubprocessError):
            time.sleep(.5)
            continue
        matches = [n for n in state if label.lower() in n.get("text", "").lower() or label == n.get("content-desc")]
        if matches and not hidden:
            return next((n for n in matches if n.get("text", "").lower() == label.lower()
                         or n.get("content-desc") == label), matches[0])
        if state and not matches and hidden:
            return None
        time.sleep(.35)
    raise AssertionError("Unexpected UI state while checking " + label + ": " +
                         repr([n.get("text") for n in state if n.get("text")]))


def tap(label):
    item = find(label)
    assert item["enabled"] == "true", label + " disabled"
    x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", item["bounds"]))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


if shell("getprop", "ro.kernel.qemu") != "1":
    raise SystemExit("Only the test emulator is supported")
apk = pathlib.Path(sys.argv[1]).resolve(strict=True)
assert "Success" in adb("install", "-r", "-t", str(apk), timeout=180)
print("Installed standalone gallery on API", shell("getprop", "ro.build.version.sdk"), flush=True)
shell("wm", "dismiss-keyguard")
shell("am", "start", "-W", "-n", ACTIVITY)
find("1 / 3")
find("Mono preview", seconds=110)
print("PASS · Local ONNX inference and mono fallback", flush=True)
tap("Depth 2/3")
find("Depth 3/3")
tap("Loupe")
tap("2×")
tap("4×")
find("Loupe")
print("PASS · Strength and 2x / 4x loupe", flush=True)
tap("Flat")
find("Flat ·")
tap("Next")
find("2 / 3")
tap("More")
tap("Right-to-left")
tap("Next")
find("3 / 3")
tap("Previous")
find("2 / 3")
print("PASS · Page boundaries, navigation and RTL mapping", flush=True)
tap("SBS")
tap("Open pair")
find("Mono · left image")
tap("More")
tap("Swap eyes")
find("Mono · right image")
tap("More")
tap("Half SBS")
find("Half SBS")
print("PASS · SBS left/right fallback and half-width option", flush=True)
tap("Flat")
tap("Hide")
find("Back", hidden=True)
shell("input", "keyevent", "KEYCODE_BUTTON_Y")
find("Back")
tap("AI depth")
tap("Next")
find("3 / 3")
find("Mono preview", seconds=110)
assert find("Next")["enabled"] == "false", "Wraparound at last page"
print("PASS · Hide/restore and no stale mode after page change", flush=True)
tap("Back")
time.sleep(.5)
assert not any(PACKAGE in row and "mResumedActivity" in row
               for row in shell("dumpsys", "activity", "activities").splitlines()), "Back did not close the gallery"
print("PASS · Exit", flush=True)
