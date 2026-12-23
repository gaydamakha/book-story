#!/usr/bin/env python3
"""
Drives Reader Dict on an emulator through the main reading-to-Anki flow and saves
a screenshot plus UI hierarchy for every step, so changes can be checked without a phone.

Usage: run_qa.py <out_dir>   (adb must point at a booted emulator with both apps installed)
Steps are best-effort: a missing button is logged and the run continues, so one run
shows as much of the flow as possible.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = os.environ.get("APP_PKG", "io.github.gaydamakha.readerdict.debug")
ANKI = "com.ichi2.anki"
OUT = sys.argv[1] if len(sys.argv) > 1 else "qa-out"
os.makedirs(OUT, exist_ok=True)
step_no = 0
log_lines = []


def log(msg):
    line = f"[{time.strftime('%H:%M:%S')}] {msg}"
    print(line, flush=True)
    log_lines.append(line)


def adb(*args, check=False, capture=True):
    r = subprocess.run(["adb", *args], capture_output=capture, text=True)
    if check and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {r.stderr}")
    return r.stdout if capture else ""


def dump():
    for _ in range(6):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("exec-out", "cat", "/sdcard/ui.xml")
        if xml.strip().startswith("<?xml"):
            try:
                root = ET.fromstring(xml)
            except ET.ParseError:
                time.sleep(1)
                continue
            # A slow emulator shows "X isn't responding" dialogs; keep waiting.
            if find(root, "isn't responding") is not None:
                w = find(root, "Wait", exact=True)
                log("system ANR dialog: tapping Wait")
                if w is not None:
                    c = center(w)
                    adb("shell", "input", "tap", str(c[0]), str(c[1]))
                time.sleep(2)
                continue
            return root, xml
        time.sleep(1)
    return None, ""


def shot(name, with_dump=True):
    global step_no
    step_no += 1
    base = os.path.join(OUT, f"{step_no:02d}-{name}")
    with open(base + ".png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    if with_dump:
        _, xml = dump()
        with open(base + ".xml", "w") as f:
            f.write(xml)
    log(f"screenshot {base}.png")


def center(node):
    m = re.findall(r"\d+", node.get("bounds", ""))
    if len(m) != 4:
        return None
    x1, y1, x2, y2 = map(int, m)
    return (x1 + x2) // 2, (y1 + y2) // 2


def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))


def find(root, text, exact=False):
    if root is None:
        return None
    t = text.lower()
    for node in root.iter("node"):
        for attr in ("text", "content-desc"):
            v = (node.get(attr) or "").strip()
            if not v:
                continue
            if (v.lower() == t) if exact else (t in v.lower()):
                return node
    return None


def find_in_all_windows(text):
    adb("shell", "uiautomator", "dump", "--windows", "/sdcard/ui-all.xml")
    xml_all = adb("exec-out", "cat", "/sdcard/ui-all.xml")
    try:
        return find(ET.fromstring(xml_all), text, exact=True)
    except ET.ParseError:
        return None


def wait_for(texts, timeout=20, exact=False):
    """Wait until any of `texts` is on screen; returns (text, node) or (None, None)."""
    end = time.time() + timeout
    while time.time() < end:
        root, _ = dump()
        for t in texts:
            n = find(root, t, exact)
            if n is not None:
                return t, n
        time.sleep(1)
    return None, None


def tap_node(node):
    c = center(node)
    if c:
        adb("shell", "input", "tap", str(c[0]), str(c[1]))
        time.sleep(1.5)


def tap_text(text, timeout=15, exact=False):
    t, n = wait_for([text], timeout, exact)
    if n is None:
        log(f"NOT FOUND: {text!r}")
        return False
    log(f"tap {text!r}")
    tap_node(n)
    return True


def set_up_ankidroid():
    log("== AnkiDroid first launch")
    adb("shell", "monkey", "-p", ANKI, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(6)
    shot("ankidroid-first-launch")
    for _ in range(8):
        root, _ = dump()
        clicked = False
        for label in ("Get started", "GET STARTED", "Allow", "ALLOW", "Continue", "OK", "Skip", "Dismiss"):
            n = find(root, label, exact=True)
            if n is not None:
                log(f"ankidroid: tap {label!r}")
                tap_node(n)
                clicked = True
                break
        if not clicked:
            break
        time.sleep(2)
    shot("ankidroid-ready")
    adb("shell", "am", "force-stop", ANKI)


def onboarding():
    log("== Reader Dict onboarding")
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(5)
    shot("app-launch")
    granted = False
    in_download = False
    picker_steps = 0
    for i in range(25):
        root, _ = dump()
        pkg = root.find("node").get("package") if root is not None and root.find("node") is not None else ""
        if "documentsui" in pkg:
            # System folder picker (Android won't grant Download): open Documents, then "Use this folder", then "Allow".
            picker_steps += 1
            if picker_steps in (1, 4, 8):
                shot(f"picker-{picker_steps}")
            allow = find(root, "Allow", exact=True) or find(root, "ALLOW", exact=True)
            if allow is not None:
                tap_node(allow); granted = True; log("picker: allow")
            elif in_download and find(root, "Use this folder") is not None:
                tap_node(find(root, "Use this folder")); log("picker: use this folder")
            else:
                # Folder entries are list items; the drawer/breadcrumb may also say Download.
                items = [nd for nd in root.iter("node")
                         if (nd.get("text") or "").strip() in ("Documents",)
                         and (nd.get("resource-id") or "").endswith(":id/item_title")]
                target = items[0] if items else find(root, "Documents", exact=True)
                if target is None:
                    # The picker may still be loading its folder list.
                    _, target = wait_for(["Documents"], timeout=15, exact=True)
                if target is not None:
                    tap_node(target); in_download = True; log("picker: open Documents")
                else:
                    log("picker: no Documents folder visible")
                    adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(2)
            continue
        for label in ("Add folder", "Next", "Done", "Start"):
            if label == "Add folder" and granted:
                continue
            n = find(root, label, exact=True)
            if n is not None:
                log(f"onboarding: tap {label!r}")
                tap_node(n)
                break
        else:
            break
        time.sleep(1.5)
    shot("after-onboarding")


def add_book_and_open():
    log("== Browse and open the book")
    # Navigation labels may be hidden; the tabs' content descriptions are stable.
    tap_text("Add books", exact=True) or tap_text("Browse", timeout=3, exact=True)
    time.sleep(3)
    shot("browse")
    t, n = wait_for(["Pride", "book.epub", "book"], timeout=20)
    if n is None:
        log("book not listed in Browse")
        return False
    # Select the file, then look for an add action.
    c = center(n)
    adb("shell", "input", "swipe", str(c[0]), str(c[1]), str(c[0]), str(c[1]), "900")
    time.sleep(2)
    shot("browse-selected")
    tap_text("Add files", timeout=6, exact=True)
    time.sleep(2)
    shot("add-dialog")
    tap_text("OK", timeout=6, exact=True)
    time.sleep(4)
    tap_text("Your library", exact=True) or tap_text("Library", timeout=3, exact=True)
    time.sleep(2)
    shot("library")
    t, n = wait_for(["Pride", "book"], timeout=15)
    if n is None:
        log("book not in Library")
        return False
    tap_node(n)
    time.sleep(3)
    shot("book-info-or-reader")
    tap_text("Start", timeout=5, exact=True) or tap_text("Read", timeout=3)
    time.sleep(6)
    shot("reader")
    return True


def read_and_look_up():
    log("== Select a word and look it up")
    tap_text("Got it", timeout=4, exact=True)  # system "Viewing full screen" hint
    size = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    w, h = map(int, size[-1]) if size else (1080, 2400)

    def page_text():
        r, _ = dump()
        return "".join((n.get("text") or "") for n in r.iter("node")) if r is not None else ""

    # Volume-down should turn the page ("Page turns only" is on by default).
    before = page_text()
    adb("shell", "input", "keyevent", "KEYCODE_VOLUME_DOWN")
    time.sleep(2)
    log("volume-down turned the page: " + str(page_text() != before))
    shot("after-volume-down")
    adb("shell", "input", "keyevent", "KEYCODE_BACK") if find(dump()[0], "Automatically caption") else None

    # Then tap the right edge until a page with running text shows up.
    root = None
    for i in range(12):
        root, _ = dump()
        if root is not None and any(len(n.get("text") or "") > 200 for n in root.iter("node")):
            break
        adb("shell", "input", "tap", str(w * 92 // 100), str(h // 2))
        time.sleep(1.5)
    shot("reader-page")
    root, _ = dump()
    # Longest text node on screen = a paragraph.
    paras = [nd for nd in root.iter("node") if len(nd.get("text") or "") > 120] if root is not None else []
    if not paras:
        log("no paragraph found on screen")
        return False
    para = max(paras, key=lambda nd: len(nd.get("text")))
    x1, y1, x2, y2 = bounds(para)
    # A point in the middle of the second line, which is justified in most layouts.
    x, y = x1 + (x2 - x1) * 6 // 10, y1 + 90
    log(f"long-press at {x},{y} in paragraph {para.get('bounds')}")
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "1200")
    time.sleep(2)
    shot("selection")
    # The floating text toolbar is its own window, which a plain dump doesn't include.
    node = find_in_all_windows("Look up")
    if node is not None:
        log("tap 'Look up' (from all-windows dump)")
        tap_node(node)
    else:
        # Fall back to where the toolbar's first item sits: just above the selected word.
        log("tap 'Look up' by position")
        adb("shell", "input", "tap", str(x - 40), str(y - 125))
        time.sleep(1.5)
    time.sleep(2)
    shot("lookup-sheet")
    # The button, not the explanation above it (which also says "Download").
    if tap_text("Download dictionary", timeout=5):
        log("downloading dictionary")
        time.sleep(5)
        shot("dictionary-downloading")
        for _ in range(90):
            root, _ = dump()
            if find(root, "Downloading") is None and find(root, "Download dictionary") is None:
                break
            time.sleep(5)
        log("dictionary download finished or timed out")
    time.sleep(2)
    shot("lookup-results")
    return True


def add_to_anki():
    log("== Add to Anki")
    if not tap_text("Add to Anki", timeout=8, exact=True):
        return
    time.sleep(2)
    shot("anki-permission-or-result")
    for label in ("Allow", "ALLOW", "While using the app"):
        if tap_text(label, timeout=3, exact=True):
            break
    time.sleep(2)
    # The notice hides itself after a few seconds, so no slow UI dump before tapping it.
    shot("anki-added-notice", with_dump=False)
    # A non-focusable popup isn't in uiautomator dumps: tap where "Edit" sits (right end of the notice).
    log("tap 'Edit' by position")
    adb("shell", "input", "tap", "964", "2272")
    time.sleep(4)
    shot("anki-note-opened")


def select_on_wide_line():
    """Long-press words on a line with wide justified gaps (the selection drifts there on Android 15+)."""
    log("== Selection on a wide justified line")
    # Back from AnkiDroid to the reader: bring Reader Dict's task to the front.
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(5)
    root, _ = dump()
    para = None
    for node in (root.iter("node") if root is not None else []):
        if (node.get("text") or "").startswith("Credits"):
            para = node
            break
    if para is None:
        log("NOT FOUND: the 'Credits' paragraph")
        shot("wide-line-missing")
        return
    x1, y1, x2, y2 = bounds(para)
    y = y1 + 26  # middle of the first line
    # One word per run: a second long-press would extend the first selection.
    for name, x in (("right", x2 - 70),):
        log(f"long-press {name} word at {x},{y} in {para.get('bounds')}")
        adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "1200")
        time.sleep(2)
        shot(f"wide-line-{name}", with_dump=False)
        # Tap the same word again to collapse the selection without leaving the page.
        adb("shell", "input", "tap", str(x), str(y))
        time.sleep(2)


def main():
    adb("logcat", "-c")
    # Let the freshly booted emulator settle (launcher, package scans) before driving it.
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    # The Pixel launcher keeps hanging on CI emulators; apps are started directly instead.
    adb("shell", "pm", "disable-user", "--user", "0", "com.google.android.apps.nexuslauncher")
    adb("shell", "settings", "put", "global", "anr_show_background", "0")
    time.sleep(45)
    dump()
    set_up_ankidroid()
    onboarding()
    if add_book_and_open():
        if read_and_look_up():
            add_to_anki()
            select_on_wide_line()
    with open(os.path.join(OUT, "logcat.txt"), "w") as f:
        f.write(adb("logcat", "-d", "-v", "time"))
    with open(os.path.join(OUT, "steps.log"), "w") as f:
        f.write("\n".join(log_lines) + "\n")


if __name__ == "__main__":
    main()
