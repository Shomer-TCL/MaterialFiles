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
    """Launcher resumes editing; an explicit folder opens above the same unsaved draft."""
    editor = "TextEditorActivity"
    fixture = f"{DIRECTORY}/one-copy/in-folder.txt"
    original = "text in the folder"

    def editor_text():
        return next((n.get("text", "") for n in nodes()
                     if n.get("class") == "android.widget.EditText" and "UNSAVED" in n.get("text", "")), None)

    def check_stack(expected_lists=None):
        stacks = screens()
        all_screens = [name for task in stacks for name in task]
        if all_screens.count(editor) != 1 or all_screens.count(FILE_LIST) > 1:
            raise RuntimeError(f"expected one editor and at most one file list: {stacks}")
        if expected_lists is not None and all_screens.count(FILE_LIST) != expected_lists:
            raise RuntimeError(f"expected {expected_lists} file lists: {stacks}")

    def unchanged():
        if adb("shell", "cat", fixture) != original:
            raise RuntimeError("unsaved text changed the file on disk")

    def button(label):
        return next((n for n in nodes() if n.get("text", "").casefold() == label.casefold()), None)

    # Exercise both an externally opened editor and the same entry with Files already open.
    for preopen in (False, True):
        fresh()
        suffix = "list-first" if preopen else "editor-first"
        if preopen:
            enter("icon")
            eventually("initial file list", lambda: on_top() == FILE_LIST)
        enter("text")
        eventually("the text file", lambda: on_top() == editor and any(
            original in n.get("text", "") for n in nodes()))
        into_the_text()
        adb("shell", "input", "text", "UNSAVED")
        draft = eventually("the new words", editor_text)
        unchanged()
        check_stack()

        enter("icon")
        eventually("launcher resumes the dirty editor",
                   lambda: on_top() == editor and editor_text() == draft)
        check_stack()
        unchanged()
        shot("unsaved-text-after-icon-" + suffix)

        enter("folder")
        eventually("the explicitly requested folder",
                   lambda: on_top() == FILE_LIST and visible(SHOWS["folder"]))
        check_stack(expected_lists=1)
        unchanged()
        shot("list-over-unsaved-text-folder-" + suffix)
        for _ in range(8):
            if on_top() == editor:
                break
            key("KEYCODE_BACK")
            time.sleep(1)
        eventually("Back returns to the same unsaved text",
                   lambda: on_top() == editor and editor_text() == draft)
        check_stack()
        unchanged()
        shot("unsaved-text-after-folder-" + suffix)

        key("KEYCODE_BACK")
        keep = eventually("unsaved-close choice", lambda: button("Keep editing"))
        tap(keep)
        eventually("Keep editing retains the draft",
                   lambda: on_top() == editor and editor_text() == draft)
        unchanged()
        key("KEYCODE_BACK")
        tap(eventually("explicit discard choice", lambda: button("Discard")))
        eventually("discard closes the editor", lambda: editor not in [
            name for task in screens() for name in task])
        unchanged()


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
