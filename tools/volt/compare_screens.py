#!/usr/bin/env python3
"""Compares two folders of captures of the app's screens (VOLT_SCREENSHOTS_DIR) and shows what a change moved.

  compare_screens.py BEFORE AFTER --out FOLDER [--strict]

Writes in FOLDER, for each screen that differs, one image: before, after, and the pixels that changed. --strict fails
when a screen changed or disappeared: for a version whose screens are frozen. New screens are only listed.
"""

import argparse
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from PIL import Image, ImageChops

NOISE = 24  # difference of one colour channel (0-255) that the eye does not see: antialiasing
PIXELS = 30  # fewer changed pixels than one digit of the smallest text
CLOCK = {"s09-recharge": 2500}  # screens that show the time of the run: digits may change, nothing more
# Android keeps the drawing of an icon from one screen to the next: its edge differs by one pixel after other tests.
CLOCK |= {"s10-guidage": 320, "s11-guidage": 320}


def allowed(name):
    return next((n for start, n in CLOCK.items() if Path(name).name.startswith(start)), PIXELS)


def changed(before, after):
    """(pixels that changed, mask of them); with another size, all of them."""
    if before.size != after.size:
        return after.width * after.height, None
    r, g, b = ImageChops.difference(before.convert("RGB"), after.convert("RGB")).split()
    mask = ImageChops.lighter(ImageChops.lighter(r, g), b).point(lambda v: 255 if v > NOISE else 0)
    return mask.histogram()[255], mask


def side_by_side(before, after, mask):
    parts = [before.convert("RGB"), after.convert("RGB")]
    if mask:
        pale = Image.blend(parts[1], Image.new("RGB", after.size, "white"), 0.7)
        pale.paste((220, 0, 60), mask=mask)
        parts.append(pale)
    sheet = Image.new("RGB", (sum(p.width for p in parts) + 16 * (len(parts) - 1), max(p.height for p in parts)), (128, 128, 128))
    x = 0
    for p in parts:
        sheet.paste(p, (x, 0))
        x += p.width + 16
    return sheet


def compare_one(job):
    name, before, after, out = job
    with Image.open(before) as b, Image.open(after) as a:
        count, mask = changed(b, a)
        if count > allowed(name):
            target = out / name
            target.parent.mkdir(parents=True, exist_ok=True)
            side_by_side(b, a, mask).save(target)
    return name, count


def compare(before, after, out):
    names = [{str(p.relative_to(d)) for p in d.rglob("*.png")} for d in (before, after)]
    jobs = [(n, before / n, after / n, out) for n in sorted(names[0] & names[1])]
    with ProcessPoolExecutor() as pool:
        counts = dict(pool.map(compare_one, jobs, chunksize=8))
    return {
        "same": sorted(n for n, s in counts.items() if s <= allowed(n)),
        "changed": {n: s for n, s in sorted(counts.items(), key=lambda x: -x[1]) if s > allowed(n)},
        "gone": sorted(names[0] - names[1]),
        "new": sorted(names[1] - names[0]),
    }


def report(r):
    lines = ["### Screens: %d changed, %d gone, %d new, %d identical" % tuple(len(r[k]) for k in ("changed", "gone", "new", "same"))]
    lines += ["- %s: %d pixels" % (n, s) for n, s in r["changed"].items()]
    lines += ["- %s: **gone**" % n for n in r["gone"]] + ["- %s: new" % n for n in r["new"]]
    return "\n".join(lines) + "\n"


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("before", type=Path)
    p.add_argument("after", type=Path)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--strict", action="store_true")
    a = p.parse_args()
    r = compare(a.before, a.after, a.out)
    print(report(r))
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(report(r))
    if not r["same"] and not r["changed"]:
        sys.exit("No screen in common: nothing was compared.")
    if a.strict and (r["changed"] or r["gone"]):
        sys.exit(1)


if __name__ == "__main__":
    main()
