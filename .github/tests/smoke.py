#!/usr/bin/env python3
"""Run one private, synthetic smoke test on the disposable CI emulator."""

import subprocess
import time

SERIAL = "emulator-5554"


def adb(*args, check=True):
    result = subprocess.run(
        ["adb", "-s", SERIAL, *args], text=True, capture_output=True,
        timeout=35, check=False,
    )
    if check and result.returncode:
        raise RuntimeError(f"adb {args!r} failed: {result.stderr.strip()}")
    return result.stdout if result.returncode == 0 else ""


def eventually(label, probe, seconds=40):
    until = time.monotonic() + seconds
    while time.monotonic() < until:
        if value := probe():
            return value
        time.sleep(0.6)
    raise RuntimeError(f"Timed out waiting for {label}")


def active(activity):
    return any(
        "resumedactivity" in line.lower() and f"{PACKAGE}/{activity}" in line
        for line in adb("shell", "dumpsys", "activity", "activities").splitlines()
    )


def start(activity):
    result = adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{activity}")
    if "Status: ok" not in result:
        raise RuntimeError(f"App launch failed: {result.strip()}")
    eventually(activity, lambda: active(activity))


def key(code):
    adb("shell", "input", "keyevent", code)


def app_file(name):
    return adb("shell", "run-as", PACKAGE, "cat", f"files/{name}", check=False)


import xml.etree.ElementTree as ET


def nodes():
    path = "/data/local/tmp/shomer-test-ui.xml"
    adb("shell", "rm", "-f", path)
    adb("shell", "uiautomator", "dump", path, check=False)
    try:
        return [n.attrib for n in ET.fromstring(
            adb("shell", "cat", path, check=False)).iter("node")]
    except ET.ParseError:
        return []


def visible(text):
    return next((n for n in nodes() if n.get("text") == text), None)


import re

PACKAGE = "com.shomer.files"
MAIN = "me.zhanghai.android.files.filelist.FileListActivity"
ORIGINAL = "shomer-ci-input.txt"
RENAMED = "shomer-ci-renamed.txt"
DIRECTORY = "/sdcard/Download"
PAYLOAD = "synthetic-ci-file"


def tap(node):
    bounds = [int(n) for n in re.findall(r"\d+", node.get("bounds", ""))]
    if len(bounds) != 4 or bounds[0] >= bounds[2] or bounds[1] >= bounds[3]:
        raise RuntimeError("UI element has no tappable bounds")
    adb("shell", "input", "tap", str((bounds[0] + bounds[2]) // 2),
        str((bounds[1] + bounds[3]) // 2))


def resource(name):
    return next((n for n in nodes() if n.get("resource-id", "").endswith(":id/" + name)), None)


def main():
    # This one app's normal Android 11 special access, only on the disposable emulator.
    adb("shell", "appops", "set", "--uid", PACKAGE, "MANAGE_EXTERNAL_STORAGE", "allow")
    adb("shell", "mkdir", "-p", DIRECTORY)
    adb("shell", f"printf %s {PAYLOAD} > {DIRECTORY}/{ORIGINAL}")
    out = adb(
        "shell", "am", "start", "-W", "-n", f"{PACKAGE}/{MAIN}",
        "-a", "com.shomer.files.intent.action.VIEW_DOWNLOADS",
    )
    if "Status: ok" not in out:
        raise RuntimeError(out.strip())
    eventually("local Downloads filename", lambda: visible(ORIGINAL))
    # The AOSP emulator has a touchscreen, so it exposes the normal row's actions button.
    tap(eventually("file actions button", lambda: resource("menuButton")))
    tap(eventually("Rename command", lambda: visible("Rename")))
    eventually("rename text field", lambda: resource("nameEdit"))
    key("KEYCODE_MOVE_END")
    adb("shell", "input", "keyevent", *(["KEYCODE_DEL"] * len(ORIGINAL)))
    adb("shell", "input", "text", RENAMED)
    tap(eventually("confirm rename", lambda: resource("button1")))
    eventually("renamed file in Downloads", lambda: visible(RENAMED))
    actual = adb("shell", "cat", f"{DIRECTORY}/{RENAMED}")
    if actual != PAYLOAD or adb("shell", "ls", f"{DIRECTORY}/{ORIGINAL}", check=False):
        raise RuntimeError("Rename did not preserve bytes and remove the source name")
    print("Material Files smoke passed: browsed and renamed a local synthetic file without a network service.")


if __name__ == "__main__":
    main()
