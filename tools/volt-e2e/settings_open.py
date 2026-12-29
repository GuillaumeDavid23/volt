#!/usr/bin/env python3
"""settings_open.py: taps every row of the settings, screens inside screens and lists included, and goes back each time.

A row that closes the app is a failure, named by its path. The switches are not touched. Android's own screens and the
browser count as opened. Needs adb as root (the settings are not exported). VOLT_PKG, VOLT_OUT: see trip.sh.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree
from pathlib import Path

PKG = os.environ.get("VOLT_PKG", "fr.hexoria.volt")
OUT = Path(os.environ.get("VOLT_OUT", "."))
SETTINGS = "app.organicmaps.settings.SettingsActivity"
CLEAR_TASK = "0x10008000"  # the settings from their top, the app still running
MAX_DEPTH, MAX_SCROLLS, MIN_ROWS = 3, 12, 30


def rows(dump):
    """(title, (x, y)) of the settings on the screen, but for the switches."""
    end = dump.rfind("</hierarchy>")
    if end < 0:
        return []
    root = ElementTree.fromstring(dump[dump.find("<hierarchy"):end + len("</hierarchy>")])
    found = []

    def visit(node, clickable, switch):
        if node.get("clickable") == "true":
            clickable = node.get("enabled") == "true"
            switch = any(n.get("checkable") == "true" for n in node.iter("node"))
        if node.get("resource-id") == "android:id/title" and clickable and not switch and node.get("text"):
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
            if y2 - y1 > 10:
                found.append((node.get("text"), ((x1 + x2) // 2, (y1 + y2) // 2)))
        for child in node:
            visit(child, clickable, switch)

    visit(root, False, False)
    return found


def adb(*args):
    return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=60, check=False).stdout


def screen():
    for _ in range(4):
        dump = adb("exec-out", "uiautomator", "dump", "/dev/tty")
        if "</hierarchy>" in dump:
            return dump
        time.sleep(1)
    return ""


def crashes():
    log = adb("logcat", "-d", "-b", "crash")
    return log.count(f"Process: {PKG}, PID") + log.count(f">>> {PKG} <<<")


def swipe(up):
    ends = ("540", "1700", "540", "900") if up else ("540", "900", "540", "2100")
    adb("shell", "input", "swipe", *ends, "300")
    time.sleep(0.8)


def say(text):
    print(text, flush=True)
    with open(OUT / "summary.txt", "a", encoding="utf-8") as f:
        f.write(text + "\n")


def look_for(title):
    for _ in range(MAX_SCROLLS):
        at = dict(rows(screen())).get(title)
        if at:
            return at
        swipe(True)
    return None


def go_to(path):
    """From the top of the settings: false when a row of [path] is not found."""
    adb("shell", "am", "start", "-W", "-f", CLEAR_TASK, "-n", f"{PKG}/{SETTINGS}")
    time.sleep(2)
    for title in path:
        at = look_for(title)
        if not at:
            return False
        adb("shell", "input", "tap", *map(str, at))
        time.sleep(1.5)
    return True


def titles():
    """Every row of the screen, top to bottom, scrolled to its end."""
    found, before = [], None
    for _ in range(MAX_SCROLLS):
        now = [title for title, _ in rows(screen())]
        found += [t for t in now if t not in found]
        if now == before:
            break
        before = now
        swipe(True)
    return found


def in_settings():
    """The settings themselves are in front, without a dialog of theirs."""
    focus = re.search(r"mCurrentFocus=.*", adb("shell", "dumpsys", "window"))
    return bool(focus) and SETTINGS in focus[0]


def visit(path, tried):
    if not go_to(path):
        tried.append((path, "not found again"))
        return
    here = titles()
    for title in here:
        way = path + [title]
        before = crashes()
        if not (go_to(way) or go_to(way)):  # once more: a slow phone may still be drawing the row
            tried.append((way, "not found again"))
            continue
        name = re.sub(r"\W+", "-", "-".join(way))[:80]
        with open(OUT / "settings" / f"{len(tried):02d}-{name}.png", "wb") as f:
            subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60, check=False)
        closed = crashes() > before
        tried.append((way, "closes the app" if closed else ""))
        if closed:
            say(f"FAIL settings: « {' > '.join(way)} » closes the app")
        elif len(way) < MAX_DEPTH and in_settings():
            inside = [t for t, _ in rows(screen())]
            if inside and not set(inside) & set(here):
                visit(way, tried)


def main():
    (OUT / "settings").mkdir(parents=True, exist_ok=True)
    tried = []
    visit([], tried)
    (OUT / "settings" / "rows.txt").write_text("".join(f"{' > '.join(w)}\t{r or 'opened'}\n" for w, r in tried), "utf-8")
    lost = [" > ".join(w) for w, r in tried if r == "not found again"]
    if lost:
        say(f"FAIL settings: {len(lost)} row(s) not found again: {', '.join(lost)}")
    if len(tried) < MIN_ROWS:
        say(f"FAIL settings: only {len(tried)} rows tapped, {MIN_ROWS} expected at least")
        return 1
    bad = [w for w, r in tried if r]
    if not bad:
        say(f"PASS settings: {len(tried)} rows opened, none closes the app")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
