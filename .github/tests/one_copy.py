#!/usr/bin/env python3
"""Files shows one file list, however it is opened: icon, Open button, a folder or a zip from another app, and mixes.

Usage: one_copy.py <asker apk> <pictures directory> [only these, by name, with commas]. Runs on the disposable CI emulator after smoke.py.
"""
import hashlib
import io
import re
import subprocess
import struct
import sys
import tempfile
import tarfile
import time
import zipfile
from pathlib import Path

from smoke import DIRECTORY, MAIN, PACKAGE, SERIAL, adb, eventually, key, nodes, resource, tap, visible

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


def open_performance_fixture(path):
    """Open only a uniquely named synthetic directory on the disposable emulator."""
    assert path.startswith(DIRECTORY + "/shomer-perf-") and re.fullmatch(r"[a-zA-Z0-9/_-]+", path)
    fresh()
    out = adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW",
              "-d", "file://" + path, "-t", "vnd.android.document/directory", "-p", PACKAGE)
    if "Status: ok" not in out:
        raise RuntimeError(f"fixture open: {out.strip()}")
    eventually("synthetic file list", lambda: on_top() == FILE_LIST)


def control(name, description=None):
    # Toolbar action items typically have a resource ID; the content description
    # is a legitimate touch affordance on themes using a different wrapper.
    return next((n for n in nodes() if n.get("resource-id", "").endswith(":id/" + name)
                 or description is not None and n.get("content-desc") == description), None)


def local_search_latest_query():
    """Only the latest local search may remain visible after rapid keypad edits."""
    root = DIRECTORY + "/shomer-perf-search-" + str(time.time_ns())
    adb("shell", "mkdir", "-p", root + "/nested")
    adb("shell", f"printf old > {root}/oldhit.txt; printf new > {root}/nested/newhit.txt; "
                 f"printf other > {root}/other.txt")
    open_performance_fixture(root)
    eventually("old local source row", lambda: visible("oldhit.txt"))
    eventually("unfiltered local source row", lambda: visible("other.txt"))

    # A flip phone has hardware input, so keep the 240x320 viewport unobscured
    # only during this test. Restore the emulator's original IME configuration.
    enabled_imes = adb("shell", "ime", "list", "-s").split()
    old_ime_setting = adb("shell", "settings", "get", "secure", "show_ime_with_hard_keyboard").strip()
    old_default_ime = adb("shell", "settings", "get", "secure", "default_input_method").strip()
    try:
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for ime in enabled_imes:
            adb("shell", "ime", "disable", ime)
        tap(eventually("native Search action", lambda: control("action_search", "Search")))
        field = eventually("native editable query", lambda: resource("search_src_text"))
        tap(field)
        adb("shell", "input", "text", "oldhit")
        eventually("first query actually returned its old match", lambda: visible("oldhit.txt"))
        eventually("first query excluded unrelated rows", lambda: not visible("other.txt"))
        shot("perf-search-first")

        # Consecutive edits are issued from one ADB shell; no UI dump or sleeps
        # between them. Don't assert latency, only that the final text owns the
        # actual result, including a match in a nested directory.
        erase_old = "input keyevent KEYCODE_MOVE_END " + " ".join(["KEYCODE_DEL"] * len("oldhit"))
        erase_middle = "input keyevent KEYCODE_MOVE_END " + " ".join(["KEYCODE_DEL"] * len("other"))
        adb("shell", f"{erase_old}; input text other; {erase_middle}; input text newhit")
        eventually("latest query text", lambda: (resource("search_src_text") or {}).get("text") == "newhit")

        def latest_rows():
            rows = {n.get("text") for n in nodes() if n.get("resource-id", "").endswith(":id/nameText")}
            return "newhit.txt" in rows and "oldhit.txt" not in rows and "other.txt" not in rows

        eventually("only the latest nested match", latest_rows)
        shot("perf-search-latest")
        # Multiple independent UI snapshots also reject any late old-query
        # publication after the latest result was already observed.
        for _ in range(3):
            if not latest_rows():
                raise RuntimeError("superseded or intermediate query replaced the latest result")
        clear = "input keyevent KEYCODE_MOVE_END " + " ".join(["KEYCODE_DEL"] * len("newhit"))
        adb("shell", clear)
        eventually("clear restores the unfiltered local folder", lambda: visible("oldhit.txt") and visible("other.txt"))
        if visible("newhit.txt"):
            raise RuntimeError("cleared search still shows the nested-only match")
        shot("perf-search-cleared")
    finally:
        for ime in enabled_imes:
            adb("shell", "ime", "enable", ime)
        if old_default_ime not in ("", "null") and old_default_ime in enabled_imes:
            adb("shell", "ime", "set", old_default_ime)
        if old_ime_setting in ("", "null"):
            adb("shell", "settings", "delete", "secure", "show_ime_with_hard_keyboard")
        else:
            adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", old_ime_setting)


def local_selection_copy_checksum():
    """A selected file remains exact across refresh, and local Copy preserves bytes."""
    root = DIRECTORY + "/shomer-perf-copy-" + str(time.time_ns())
    source, destination = root + "/from", root + "/to"
    filename, unselected = "selected.bin", "unselected.txt"
    adb("shell", "mkdir", "-p", source, destination)
    # More than 1 MiB plus a non-aligned tail covers many sendfile chunks.
    payload = bytes(range(256)) * 4096 + b"synthetic tail not aligned"
    expected = hashlib.sha256(payload).hexdigest()
    with tempfile.TemporaryDirectory() as temp:
        fixture = Path(temp) / "payload"
        fixture.write_bytes(payload)
        adb("push", str(fixture), source + "/" + filename)
    open_performance_fixture(root)
    tap(eventually("source directory row", lambda: visible("from")))
    eventually("sole selected-file candidate", lambda: visible(filename))
    tap(eventually("sole file's real select icon", lambda: (
        item if (item := resource("iconLayout")) and item.get("enabled") == "true" else None)))
    eventually("selection toolbar Copy action", lambda: control("action_copy", "Copy"))
    shot("perf-copy-selected")

    # A real local directory observer event arrives while the original row
    # is selected. The new, different file must not join that selection.
    adb("shell", f"printf other > {source}/{unselected}")
    eventually("observed directory update", lambda: visible(unselected))
    eventually("original file still listed", lambda: visible(filename))
    tap(eventually("Copy action retained across refreshed list", lambda: (
        item if (item := control("action_copy", "Copy")) and item.get("enabled") == "true" else None)))
    eventually("one selected file prepared for copying", lambda: visible("Copying 1"))
    key("KEYCODE_BACK")
    tap(eventually("destination directory row", lambda: visible("to")))
    tap(eventually("real Paste action", lambda: (
        item if (item := control("action_paste", "Paste")) and item.get("enabled") == "true" else None)))

    def checksum(path):
        output = adb("shell", "sha256sum", path, check=False).split()
        return output[0] if output else None

    eventually("copied file with exact SHA-256", lambda: checksum(destination + "/" + filename) == expected,
               seconds=60)
    eventually("copied filename in destination list", lambda: visible(filename))
    if checksum(source + "/" + filename) != expected:
        raise RuntimeError("Copy altered the source bytes")
    if adb("shell", "ls", destination + "/" + unselected, check=False):
        raise RuntimeError("Copy included an unselected file after refresh")
    if adb("shell", "cat", source + "/" + unselected) != "other":
        raise RuntimeError("Copy altered the unselected source file")
    shot("perf-copy-verified")


def local_directory_responsiveness():
    """Independent synthetic scales, exact route ownership and replacement invalidation."""
    root = DIRECTORY + "/shomer-perf-list-" + str(time.time_ns())
    adb("shell", "mkdir", "-p", root)
    with tempfile.TemporaryDirectory() as temp:
        archive = Path(temp) / "rows.tar"
        with tarfile.open(archive, "w") as tar:
            for count in (100, 1000, 10000):
                folder = f"scale-{count}"
                for name in (folder, folder + "/a-folder"):
                    info = tarfile.TarInfo(name)
                    info.type = tarfile.DIRTYPE
                    info.mode = 0o755
                    tar.addfile(info)
                for index in range(count):
                    info = tarfile.TarInfo(f"{folder}/row{index:05d}-{count}.txt")
                    info.size = 1
                    tar.addfile(info, io.BytesIO(b"x"))
        target = "/data/local/tmp/shomer-list-fixture.tar"
        adb("push", str(archive), target)
        try:
            # The 10,000-file fixture is untimed setup, not an app benchmark.
            # Android emulated-storage extraction can take over 35 seconds.
            subprocess.run(["adb", "-s", SERIAL, "shell", "tar", "-xf", target, "-C", root],
                           timeout=240, check=True, capture_output=True)
        finally:
            adb("shell", "rm", "-f", target)
    open_performance_fixture(root)
    for count in (100, 1000, 10000):
        label = f"scale-{count}"
        row = f"row00000-{count}.txt"
        start = time.monotonic()
        tap(eventually("exact synthetic directory", lambda: visible(label)))
        eventually("first real ordered directory", lambda: visible("a-folder"))
        print(f"Local synthetic scale {count}: first visible folder elapsed {time.monotonic()-start:.2f}s")
        eventually("first real file of the same route", lambda: visible(row), seconds=90)
        # On the largest folder return while metadata may still be loading.
        key("KEYCODE_BACK")
        eventually("parent route restored", lambda: visible(label))
        if visible(row):
            raise RuntimeError("Departed directory rows survived a route change")
        for _ in range(2):
            if visible(row):
                raise RuntimeError("Late directory scan replaced the current route")
    # Re-enter the warm 100-row directory, and replace a selected same-name
    # file with a new inode while preserving the original for verification.
    tap(eventually("warm directory", lambda: visible("scale-100")))
    row = "row00000-100.txt"
    node = eventually("real file row", lambda: visible(row))
    # The row itself is known exact, the first icon belongs to a folder, so
    # use the second item's icon rather than selecting the directory.
    def file_icon():
        current = visible(row)
        if not current:
            return None
        bounds = current["bounds"]
        y = int(re.findall(r"\d+", bounds)[1])
        for icon in nodes():
            if icon.get("resource-id", "").endswith(":id/iconLayout"):
                coords = list(map(int, re.findall(r"\d+", icon["bounds"])))
                if len(coords) == 4 and coords[1] <= y < coords[3] and icon.get("enabled") == "true":
                    return icon
        return None
    tap(eventually("file-specific selectable icon", file_icon, seconds=90))
    eventually("file selection toolbar", lambda: control("action_copy", "Copy"))
    source = root + "/scale-100/" + row
    adb("shell", f"mv {source} {source}.original; printf changed > {source}")
    eventually("same-name replacement dropped old selection", lambda: not control("action_copy", "Copy"))
    if adb("shell", "cat", source + ".original") != "x":
        raise RuntimeError("Original synthetic file was altered")
    if adb("shell", "cat", source) != "changed":
        raise RuntimeError("Replacement synthetic file was altered")
    shot("perf-list-replacement")


def focus_text_with_keys(text, directions, count=18):
    """Find the exact focused row (or focusable parent) before pressing physical OK."""
    def rect(node):
        result = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
        return result if len(result) == 4 else None
    for index in range(count + 1):
        current = nodes()
        target = next((node for node in current if node.get("text") == text), None)
        target_bounds = rect(target) if target else None
        focus = [rect(node) for node in current if node.get("focused") == "true"]
        if target_bounds and any(box and box[0] <= target_bounds[0] and box[1] <= target_bounds[1]
            and box[2] >= target_bounds[2] and box[3] >= target_bounds[3] for box in focus):
            key("KEYCODE_DPAD_CENTER")
            return
        if index < count:
            key(directions[index % len(directions)])
    raise RuntimeError("Never reached exact keypad focus for " + text)


def local_photo_warm_return():
    """An actual viewer return must not rescan an unchanged folder or block the next image."""
    import struct
    import zlib
    root = DIRECTORY + "/shomer-perf-photo-" + str(time.time_ns())
    adb("shell", "mkdir", "-p", root)
    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))
    with tempfile.TemporaryDirectory() as temp:
        for name, rgb in (("a-photo.png", b"\x99\x22\x44"), ("b-photo.png", b"\x22\x66\x99")):
            image = Path(temp) / name
            image.write_bytes(b"\x89PNG\r\n\x1a\n" +
                chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 2, 0, 0, 0)) +
                chunk(b"IDAT", zlib.compress((b"\0" + 16 * rgb) * 16)) + chunk(b"IEND", b""))
            adb("push", str(image), root + "/" + name)
    open_performance_fixture(root)
    def ready_row(name):
        row = visible(name)
        if not row:
            return None
        y = int(re.findall(r"\d+", row["bounds"])[1])
        return row if any(n.get("resource-id", "").endswith(":id/iconLayout") and
            n.get("enabled") == "true" and
            int(re.findall(r"\d+", n["bounds"])[1]) <= y < int(re.findall(r"\d+", n["bounds"])[3])
            for n in nodes()) else None
    first = eventually("authoritative first photo", lambda: ready_row("a-photo.png"), seconds=90)
    eventually("second photo present", lambda: ready_row("b-photo.png"))
    pid = adb("shell", "pidof", PACKAGE).strip()
    def logs():
        return adb("logcat", "-d", "--pid", pid, "-s", "FilesWarm:D")
    def scans():
        return logs().count("directory scan")
    baseline = scans()
    if baseline < 1:
        raise RuntimeError("No initial scan evidence")
    verified_native_viewer = False
    def open_native_photo(row):
        nonlocal verified_native_viewer
        tap(row)
        eventually("photo viewer or Android resolver", lambda:
            on_top() == "ImageViewerActivity" or visible("Image viewer") or visible("Just once"))
        selected_explicitly = False
        if on_top() != "ImageViewerActivity" and visible("Image viewer"):
            focus_text_with_keys("Image viewer", ["KEYCODE_DPAD_UP"], 8)
            selected_explicitly = True
            eventually("selected image viewer or one-time confirmation", lambda:
                on_top() == "ImageViewerActivity" or visible("Just once"))
        if on_top() != "ImageViewerActivity":
            # Android may preselect the previously verified Files component on later opens.
            if not (selected_explicitly or verified_native_viewer):
                raise RuntimeError("Unverified preselected image viewer")
            eventually("internal viewer confirmation", lambda: visible("Just once"))
            focus_text_with_keys("Just once", ["KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_RIGHT"], 12)
        eventually("native photo viewer", lambda: on_top() == "ImageViewerActivity")
        verified_native_viewer = True
    open_native_photo(first)
    key("KEYCODE_BACK")
    eventually("return to same file list", lambda: on_top() == FILE_LIST)
    # The first visible row must already be actionable, not a disabled Loading preview.
    next_row = eventually("retained actionable second photo", lambda: ready_row("b-photo.png"))
    open_native_photo(next_row)
    key("KEYCODE_BACK")
    eventually("unchanged resume verification", lambda: logs().count("unchanged resume: retained snapshot") >= 1)
    if adb("shell", "pidof", PACKAGE).strip() != pid or scans() != baseline:
        raise RuntimeError("Warm image return replaced process or rescanned directory")
    open_native_photo(eventually("first image still actionable", lambda: ready_row("a-photo.png")))
    adb("shell", f"printf changed > {root}/new.txt")
    key("KEYCODE_BACK")
    eventually("actual background mutation appears", lambda: visible("new.txt"), seconds=45)
    if scans() <= baseline:
        raise RuntimeError("Mutation did not cause fresh enumeration")
    print("PASS: unchanged photo returns retained exact actionable rows without enumeration; actual mutation refreshed.")


def local_cross_folder_selection():
    """Selection intentionally spans folders, and Copy validates each exact source."""
    root = DIRECTORY + "/shomer-perf-cross-" + str(time.time_ns())
    adb("shell", f"mkdir -p {root}/child {root}/target; printf first > {root}/parent.txt; "
                 f"printf second > {root}/child/child.txt")
    open_performance_fixture(root)

    def select_named(name):
        def icon():
            row = visible(name)
            if not row:
                return None
            y = int(re.findall(r"\d+", row["bounds"])[1])
            for n in nodes():
                if n.get("resource-id", "").endswith(":id/iconLayout"):
                    b = list(map(int, re.findall(r"\d+", n["bounds"])))
                    if len(b) == 4 and b[1] <= y < b[3] and n.get("enabled") == "true":
                        return n
            return None
        tap(eventually("exact file selectable", icon, seconds=90))

    select_named("parent.txt")
    eventually("first selection toolbar", lambda: control("action_copy", "Copy"))
    folder = eventually("child directory", lambda: visible("child"))
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", folder["bounds"]))
    x, y = (x1+x2)//2, (y1+y2)//2
    # Existing selection-mode long press opens a folder rather than toggling it.
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "850")
    eventually("child list reached", lambda: visible("child.txt"))
    select_named("child.txt")
    tap(eventually("Copy across folders enabled", lambda:
        item if (item := control("action_copy", "Copy")) and item.get("enabled") == "true" else None))
    eventually("both exact sources on clipboard", lambda: visible("Copying 2"))
    key("KEYCODE_BACK")
    tap(eventually("destination directory", lambda: visible("target")))
    tap(eventually("Paste both sources", lambda:
        item if (item := control("action_paste", "Paste")) and item.get("enabled") == "true" else None))
    eventually("both original contents copied", lambda:
        adb("shell", "cat", root + "/target/parent.txt", check=False) == "first" and
        adb("shell", "cat", root + "/target/child.txt", check=False) == "second", seconds=60)


def local_properties_refresh():
    """Expose a real keypad-reachable refresh instead of a swipe-only gesture."""
    root = DIRECTORY + "/shomer-perf-details-" + str(time.time_ns())
    adb("shell", "mkdir", "-p", root)
    adb("shell", f"printf fixture > {root}/details.txt")
    open_performance_fixture(root)
    eventually("file row", lambda: visible("details.txt"))
    tap(eventually("exact row overflow", lambda: (
        item if (item := resource("menuButton")) and item.get("enabled") == "true" else None)))
    # The full contextual menu extends beyond a 240x320 screen; use the
    # physical Down key to expose later choices instead of assuming visible.
    focus_text_with_keys("Properties", ["KEYCODE_DPAD_DOWN"])
    eventually("file properties title", lambda: visible("Basic"))
    selector = eventually("native compact tab selector", lambda: resource("tabSelector"))
    if selector.get("focused") != "true":
        for _ in range(12):
            if (resource("tabSelector") or {}).get("focused") == "true":
                break
            key("KEYCODE_DPAD_UP")
    if (resource("tabSelector") or {}).get("focused") != "true":
        raise RuntimeError("Compact property tab selector is not keypad-focusable")
    key("KEYCODE_DPAD_RIGHT")
    eventually("alternate properties tab", lambda: (resource("tabSelector") or {}).get("text") not in (None, "", "Basic"))
    key("KEYCODE_DPAD_LEFT")
    eventually("return to Basic via physical Left", lambda: visible("Basic"))
    button = eventually("visible Refresh dialog button", lambda: resource("button3"))
    tap(button)
    eventually("details remain open after refresh", lambda: visible("Basic"))
    key("KEYCODE_BACK")
    eventually("file list restored after closing properties", lambda: visible("details.txt"))


def shomer_card_geometry_and_themes():
    """Exercise actual compact file cards in the two system looks, not a palette-only assertion."""
    root = DIRECTORY + "/shomer-perf-cards-" + str(time.time_ns())
    adb("shell", "mkdir", "-p", root)
    for name in ("alpha.txt", "beta.txt", "gamma.txt"):
        adb("shell", f"printf fixture > {root}/{name}")
    try:
        for night, card in (("no", (241, 247, 253)), ("yes", (22, 27, 34))):
            adb("shell", "cmd", "uimode", "night", night)
            open_performance_fixture(root)
            eventually("all three test files", lambda: visible("gamma.txt"))
            rows = [n for n in nodes() if n.get("resource-id", "").endswith(":id/itemLayout")]
            boxes = sorted([list(map(int, re.findall(r"\d+", n["bounds"]))) for n in rows],
                           key=lambda box: box[1])
            if len(boxes) < 3 or any(len(box) != 4 for box in boxes):
                raise RuntimeError(f"Missing compact card rows: {boxes}")
            if any(box[0] < 4 or box[2] > 236 or box[3] - box[1] < 36 for box in boxes[:3]):
                raise RuntimeError(f"Cards do not use inset phone geometry: {boxes}")
            if boxes[1][1] - boxes[0][3] < 3:
                raise RuntimeError(f"No visible gap between rounded phone cards: {boxes}")
            shot("shomer-cards-" + night)
            # Read actual composited pixels from a disposable emulator (raw screencap
            # includes a 12-byte header, and some Android builds a 16-byte header).
            raw = subprocess.run(["adb", "-s", SERIAL, "exec-out", "screencap"],
                                 capture_output=True, check=True, timeout=35).stdout
            width, height, fmt = struct.unpack_from("<III", raw)
            if fmt not in (1, 2) or len(raw) - width * height * 4 not in (12, 16):
                raise RuntimeError("Unexpected emulator screencap format")
            pixels = raw[len(raw) - width * height * 4:]
            matching = sum(1 for j in range(0, len(pixels), 4) if pixels[j:j+3] == bytes(card))
            if matching < 100:
                raise RuntimeError(f"Expected phone card surface {card}, got {matching} matching pixels")
    finally:
        adb("shell", "cmd", "uimode", "night", "no")
        fresh()


CHECKS = (picking_for_another_app, picker_left_open, folder_in_another_apps_task, zip_by_every_name,
          unsaved_text_is_kept, second_window, local_search_latest_query, local_selection_copy_checksum, local_directory_responsiveness, local_cross_folder_selection, local_photo_warm_return, local_properties_refresh, shomer_card_geometry_and_themes)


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
