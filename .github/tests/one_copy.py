#!/usr/bin/env python3
"""Files shows one file list, however it is opened: icon, Open button, a folder or a zip from another app, and mixes.

Usage: one_copy.py <asker apk> <pictures directory> [only these, by name, with commas]. Runs on the disposable CI emulator after smoke.py.
"""
import io
import re
import subprocess
import sys
import tempfile
import time
import zipfile
from pathlib import Path

from smoke import DIRECTORY, MAIN, PACKAGE, SERIAL, adb, eventually, key, nodes, tap, visible

ASKER, SHOTS = sys.argv[1], Path(sys.argv[2])
ONLY = [name.strip() for name in "".join(sys.argv[3:]).split(",") if name.strip()]
SHOTS.mkdir(parents=True, exist_ok=True)
BASE = "me.zhanghai.android.files."
LAUNCH = f"-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {PACKAGE}/{MAIN}"
VIEW = "am start -a android.intent.action.VIEW -d file://" + DIRECTORY
WAYS = {
    "icon": f"am start -f 0x10200000 {LAUNCH}",  # as Shomer Launcher sends it
    "open": f"am start -f 0x10000000 -p {PACKAGE} {LAUNCH}",  # as an Open button sends it: names the package too
    "folder": f"{VIEW}/one-copy -t vnd.android.document/directory -p {PACKAGE}",
    "zip": f"{VIEW}/one-copy.zip -t application/zip -n {PACKAGE}/{MAIN}",
    "downloads": f"am start -a com.shomer.files.intent.action.VIEW_DOWNLOADS -n {PACKAGE}/{MAIN}",
    "ftp": f"su 0 am start -n {PACKAGE}/{BASE}ftpserver.FtpServerActivity",  # the FTP server's notification
    "settings": f"am start -a android.intent.action.APPLICATION_PREFERENCES -p {PACKAGE}",
    "text": f"{VIEW}/one-copy/in-folder.txt -t text/plain -n {PACKAGE}/{BASE}viewer.text.TextEditorActivity",
}
SHOWS = {"folder": "in-folder.txt", "zip": "in-zip.txt", "downloads": "one-copy.zip"}
LISTS = ("icon", "open", *SHOWS)
ORDERS = [f"{a} {b}" for a in ("icon", "folder", "zip") for b in LISTS] + [
    "folder icon open", "icon open icon", "zip icon folder icon", "folder icon folder icon", "icon folder open zip",
    "icon zip downloads open folder", "open icon zip", "settings icon open folder", "settings icon settings open",
    "ftp icon ftp folder", "icon settings icon folder", "text folder icon zip", "icon text folder open",
]
FILE_LIST = "FileListActivity"
failed = []


def dump():
    return adb("shell", "dumpsys", "activity", "activities").splitlines()


def screens():
    """Files' screens, bottom to top, for each task that holds any."""
    found = {}
    for line in dump():
        seen = re.search(r"^\s*\* Hist\s+#\d+: ActivityRecord\{\S+ \S+ (\S+)/(\S+) t(\d+)( f\})?", line)
        if seen and seen[1] == PACKAGE and not seen[4]:
            found.setdefault(seen[3], []).insert(0, seen[2].split(".")[-1])
    return list(found.values())


def on_top():
    for line in dump():
        if "mResumedActivity" in line:
            seen = re.search(r" (\S+)/([^\s}]+)", line)
            if seen:
                return seen[2].split(".")[-1] if seen[1] == PACKAGE else seen[1]
    return ""


def inside():
    return any("mResumedActivity" in line and f" {PACKAGE}/" in line for line in dump())


def shot(name):
    (SHOTS / f"{name}.png").write_bytes(subprocess.run(
        ["adb", "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True, timeout=35, check=True).stdout)


def go_home():
    key("KEYCODE_HOME")
    eventually("the home screen", lambda: not inside())
    time.sleep(0.5)


def enter(way):
    go_home()
    out = adb("shell", WAYS[way])
    if "Error" in out or "Exception" in out:
        raise RuntimeError(f"{way}: {out.strip()}")
    eventually(f"{way} opening Files", inside)
    time.sleep(1.5)


def leave():
    path = []
    while inside() and len(path) < 12:
        path.append(on_top())
        key("KEYCODE_BACK")
        time.sleep(1)
    return path


def fresh():
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    adb("shell", "am", "force-stop", PACKAGE)
    time.sleep(0.5)


def one(order, alone):
    fresh()
    steps = order.split()
    for step in steps:
        enter(step)
        if step in SHOWS:
            eventually(f"{order}: what {step} asked for", lambda: visible(SHOWS[step]))
    there = screens()
    shot("one-copy-" + order.replace(" ", "-"))
    path = leave()
    print("one copy:", order, "| screens", there, "| Back:", path, flush=True)
    lists = [name for task in there for name in task if name == FILE_LIST]
    if len(lists) != (1 if set(steps) & set(LISTS) else 0):
        raise RuntimeError(f"{len(lists)} file lists: {there}")
    if any(len(set(task)) != len(task) for task in there):
        raise RuntimeError(f"a screen is there twice: {there}")
    # In the list, Back goes up from the folder last asked for, as when that folder is opened alone.
    if alone is not None:
        asked = [step for step in steps if step in SHOWS] or ["icon"]
        if path.count(FILE_LIST) > alone[asked[-1]]:
            raise RuntimeError(f"{path.count(FILE_LIST)} Backs in the list, {alone[asked[-1]]} when {asked[-1]} is opened alone")
    return path.count(FILE_LIST)


def picking_for_another_app():
    """Files opens to choose a file while its own list is open: the file goes to the app that asked, and the list stays."""
    for ask in ("GET_CONTENT", "OPEN_DOCUMENT"):
        fresh()
        enter("folder")
        go_home()
        adb("logcat", "-c")
        adb("shell", "am", "start", "-S", "-n", "com.shomer.test.asker/.Asker", "--es", "ask", "android.intent.action." + ask)
        file = eventually("the file to choose", lambda: visible("pick-me.txt"))
        shot("picking-" + ask.lower())
        tap(file)
        eventually(f"{ask}: the chosen file in the app that asked",
                   lambda: "GOT [picked by another app]" in adb("logcat", "-d", "-s", "Asker"))
        eventually(f"{ask}: back in the app that asked", lambda: on_top() == "com.shomer.test.asker")
        enter("icon")
        eventually("Files' own list as it was", lambda: visible(SHOWS["folder"]))
        if screens() != [[FILE_LIST]]:
            raise RuntimeError(f"after choosing: {screens()}")


def picker_left_open():
    """A list that is still choosing for another app is not taken over by the icon."""
    fresh()
    adb("logcat", "-c")
    adb("shell", "am", "start", "-S", "-n", "com.shomer.test.asker/.Asker", "--es", "ask", "android.intent.action.GET_CONTENT")
    eventually("the file to choose", lambda: visible("pick-me.txt"))
    enter("icon")
    enter("folder")
    eventually("the folder asked for", lambda: visible(SHOWS["folder"]))
    leave()
    # Back to the app that asked, by its own task.
    adb("shell", "am", "start", "-n", "com.shomer.test.asker/.Asker", "-f", "0x10000000", "--es", "ask", "android.intent.action.GET_CONTENT")
    tap(eventually("the file still to choose", lambda: visible("pick-me.txt")))
    eventually("the chosen file in the app that asked",
               lambda: "GOT [picked by another app]" in adb("logcat", "-d", "-s", "Asker"))


def folder_in_another_apps_task():
    """An app that opens a folder as its own next screen gets Back to itself."""
    fresh()
    enter("icon")
    go_home()
    adb("shell", "am", "start", "-S", "-n", "com.shomer.test.asker/.Asker", "--ez", "folder", "true")
    eventually("Files over the other app", inside)
    eventually("the folder it asked for", lambda: visible("pick-me.txt"))
    shot("folder-in-another-apps-task")
    leave()
    if on_top() != "com.shomer.test.asker":
        raise RuntimeError(f"Back led to {on_top()}")


def zip_by_every_name():
    """The phone's storage has more than one name. A zip opens under each of them."""
    for storage in ("/sdcard", "/storage/self/primary", "/storage/emulated/0"):
        fresh()
        go_home()
        adb("shell", WAYS["zip"].replace("file:///sdcard", "file://" + storage))
        eventually(f"what is in the zip under {storage}", lambda: visible(SHOWS["zip"]))
        shot("zip-by-name" + storage.replace("/", "-"))


def into_the_text():
    """The keys start on the Back arrow at the top, so go down into the text, as on the phone."""
    for _ in range(6):
        if any(n.get("class") == "android.widget.EditText" and n.get("focused") == "true" for n in nodes()):
            return
        key("KEYCODE_DPAD_DOWN")
        time.sleep(0.5)
    raise RuntimeError("the keys never got into the text")


def unsaved_text_is_kept():
    """Text being written is still there under the list that the icon or a folder opens."""
    for way in ("icon", "folder"):
        fresh()
        enter("text")
        eventually("the text file", lambda: any("text in the folder" in n.get("text", "") for n in nodes()))
        into_the_text()
        adb("shell", "input", "text", "UNSAVED")
        eventually("the new words", lambda: any("UNSAVED" in n.get("text", "") for n in nodes()))
        enter(way)
        eventually("the file list", lambda: on_top() == FILE_LIST)
        shot("list-over-unsaved-text-" + way)
        for _ in range(8):
            if on_top() == "TextEditorActivity":
                break
            key("KEYCODE_BACK")
            time.sleep(1)
        eventually("the words still there", lambda: any("UNSAVED" in n.get("text", "") for n in nodes()))
        shot("unsaved-text-after-" + way)


def second_window():
    """A second window opened on purpose stays a second window."""
    fresh()
    enter("icon")
    # What "Open in new task" sends: NEW_DOCUMENT and MULTIPLE_TASK
    adb("shell", f"{WAYS['folder']} -f 0x18080000")
    eventually("the second window", lambda: visible(SHOWS["folder"]))
    if sorted(map(len, screens())) != [1, 1]:
        raise RuntimeError(f"windows: {screens()}")


CHECKS = (picking_for_another_app, picker_left_open, folder_in_another_apps_task, zip_by_every_name,
          unsaved_text_is_kept, second_window)


def attempt(name, action):
    if ONLY and name not in ONLY:
        return
    try:
        action()
        print("PASS", name, flush=True)
    except Exception as error:
        print("FAIL", name, "|", error, flush=True)
        failed.append(name)
        try:
            shot("failed-" + name.replace(" ", "-"))
        except Exception:
            pass


def main():
    unknown = set(ONLY) - {*WAYS, *ORDERS, *(check.__name__ for check in CHECKS)}
    if unknown:
        raise SystemExit(f"no such check: {unknown}")
    adb("install", "-r", ASKER)
    adb("shell", "mkdir", "-p", DIRECTORY + "/one-copy")
    archive = io.BytesIO()
    with zipfile.ZipFile(archive, "w") as made:
        made.writestr("in-zip.txt", "text in the zip")
    with tempfile.TemporaryDirectory() as temp:
        for name, content in (("one-copy.zip", archive.getvalue()), ("one-copy/in-folder.txt", b"text in the folder"),
                              ("pick-me.txt", b"picked by another app")):
            made = Path(temp) / "fixture"
            made.write_bytes(content)
            adb("push", str(made), f"{DIRECTORY}/{name}")
    alone = {}
    for way in WAYS:
        def single(way=way):
            alone[way] = one(way, None)
        attempt(way, single)
    for order in ORDERS:
        attempt(order, lambda: one(order, alone))
    for check in CHECKS:
        attempt(check.__name__, check)
    if failed:
        raise SystemExit("FAILED: " + ", ".join(failed))
    print("Only these passed: " + ", ".join(ONLY) if ONLY else "Files opens one list by every way in")


if __name__ == "__main__":
    main()
