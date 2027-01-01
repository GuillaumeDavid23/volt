#!/usr/bin/env python3
"""Does the map keep up with the guidance, however slowly it is drawn?

  map_moves.py <still s> <late s> -- <command that drives>

The screen is captured while the command drives, then while the car stands still. PASS when the map never stayed the same
for more than <still s> on the way, and stopped moving at most <late s> after the car: what it was still catching up with
is how late it was. Results in $VOLT_OUT/summary.txt, the times in map-moves.tsv, the last screen in map-moves.png.
Once the car stands still, one screen out of four is kept (map-late-*.raw.gz, as screencap writes it): the car catching
up, or only its map being completed, is told by looking at them.
"""

import gzip
import os
import subprocess
import sys
import time
from pathlib import Path

from guidance_look import MAP, MAP_TOP, pixels_of

BOTTOM = 0.62  # above the car and the sheet
STEP_PX, NEAR, CHANGED = 12, 24, 0.01
QUIET, GIVE_UP_S = 4, 240


def look(raw):
    """A coarse copy of the map between the banner and the sheet."""
    width, height, pixels = pixels_of(raw)
    left, right = (int(s * width) for s in MAP)
    found = []
    for y in range(int(MAP_TOP * height), int(BOTTOM * height), STEP_PX):
        row = pixels[(y * width + left) * 4:(y * width + right) * 4]
        found.append(tuple(bytes(row[i:i + 3]) for i in range(0, len(row), STEP_PX * 4)))
    return found


def moved(before, after):
    pairs = [(a, b) for rows in zip(before, after) for a, b in zip(*rows)]
    other = sum(any(abs(x - y) > NEAR for x, y in zip(a, b)) for a, b in pairs)
    return other >= CHANGED * len(pairs)


def verdict(looks, ended, still_s, late_s):
    """[looks]: (seconds, whether the map had changed since the look before). (right, what to say)."""
    longest, last, changes, late = 0, looks[0][0], 0, 0
    for at, changed in looks:
        if at <= ended:
            longest = max(longest, at - last)
            changes += changed
        elif changed:
            late = at - ended
        if changed:
            last = at
    text = (f"the map on the way: {changes} changes seen, never still for more than {longest:.0f} s; "
            f"it stopped {late:.0f} s after the car")
    return changes > 0 and longest <= still_s and late <= late_s, text


def main(args):
    still_s, late_s, command = float(args[0]), float(args[1]), args[args.index("--") + 1:]
    out = Path(os.environ.get("VOLT_OUT", "."))
    capture = lambda: subprocess.run(["adb", "exec-out", "screencap"], capture_output=True, check=True).stdout
    begun, looks, before, ended, quiet, late = time.time(), [], None, None, 0, 0
    driving = subprocess.Popen(command)
    while True:
        done = driving.poll() is not None
        at, raw = time.time() - begun, capture()
        now = look(raw)
        if done and ended is None:
            ended = at
        if ended is not None:
            if late % 4 == 0:
                name = f"map-late-{int(begun)}-{at - ended:03.0f}.raw.gz"
                (out / name).write_bytes(gzip.compress(raw, 1))
            late += 1
        changed = before is not None and moved(before, now)
        looks.append((at, changed))
        before, quiet = now, 0 if changed or ended is None else quiet + 1
        if ended is not None and (quiet >= QUIET or at - ended > GIVE_UP_S):
            break
        time.sleep(1)
    with open(out / "map-moves.tsv", "a", encoding="utf-8") as f:
        f.writelines(f"{at:.1f}\t{int(changed)}\t{'driving' if at <= ended else 'stopped'}\n" for at, changed in looks)
    (out / "map-moves.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    right, text = verdict(looks, ended, still_s, late_s)
    line = f"{'PASS' if right else 'FAIL'} {text}"
    print(line)
    with open(out / "summary.txt", "a", encoding="utf-8") as f:
        f.write(line + "\n")
    return driving.returncode == 0 and right


if __name__ == "__main__":
    sys.exit(0 if main(sys.argv[1:]) else 1)
