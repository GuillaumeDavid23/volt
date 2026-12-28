#!/usr/bin/env python3
"""Drives the emulator along the route the app guides on, and listens to what the guidance says on the way.

  drive.py go KM      that many kilometres further, one fix a second, 600 m apart (a two hour trip in five minutes)
  drive.py exit       to the next motorway exit, then through it at real speed, with captures of the screen
  drive.py miss       to the next motorway exit, then straight on: a new route must come from where the car is
  drive.py arrive     to the destination, the last kilometre at real speed: the guidance must end by itself

The route is the one of the app (VoltScenarioReceiver, debug build), so any map, vehicle or variant can be driven. Needs
gps.sh started. Results in $VOLT_OUT/summary.txt, what the guidance said in $VOLT_OUT/drive.tsv. Exit 1 on a failure.
"""

import json
import math
import os
import re
import subprocess
import sys
import time
from pathlib import Path

PKG = os.environ.get("VOLT_PKG", "fr.hexoria.volt.debug")
RECEIVER = f"{PKG}/fr.hexoria.volt.app.VoltScenarioReceiver"
ROUTE_FILE = "files/volt_scenario_route.txt"
OUT = Path(os.environ.get("VOLT_OUT", "."))
GPS = Path(os.environ.get("VOLT_GPS_STATE")
           or Path.home() / f"voltnav-test/gps-{os.environ.get('ANDROID_SERIAL') or 'default'}")
FAST_M, FAST_KT = 600, 70
ROAD_MPS = 28  # about 100 km/h, on an exit or missing it
TOWN_MPS = 12
MISSED_MPS = 12  # in heavy traffic: the straight line it is given must stay on a motorway that bends
SLOW_BEFORE_EXIT_M = 1300
REROUTE_S = 120
LEFT_LEAP_M = 20_000  # a detour adds some, the whole route much more
LATE_M = SLOW_BEFORE_EXIT_M + 4 * FAST_M  # what a late answer can hide
SETTLE_FIXES = 10
SHOTS_M = (1000, 500, 250, 100)


def metres(a, b):
    """Distance between two (lat, lon), good enough under a few hundred kilometres."""
    x = math.radians(b[1] - a[1]) * math.cos(math.radians((a[0] + b[0]) / 2))
    return 6371000 * math.hypot(x, math.radians(b[0] - a[0]))


class Route:
    def __init__(self, points):
        if len(points) < 2:
            raise ValueError("no route")
        self.points, self.at_m = points, [0.0]
        for a, b in zip(points, points[1:]):
            self.at_m.append(self.at_m[-1] + metres(a, b))
        self.length = self.at_m[-1]

    def place(self, m):
        """(lat, lon) at m metres from the start."""
        m = min(max(m, 0.0), self.length)
        i = next(i for i in range(1, len(self.at_m)) if self.at_m[i] >= m)
        step = self.at_m[i] - self.at_m[i - 1]
        k = (m - self.at_m[i - 1]) / step if step else 0.0
        (a, b), (c, d) = self.points[i - 1], self.points[i]
        return a + (c - a) * k, b + (d - b) * k

    def nearest(self, place):
        """(metres from the start, distance to the route) of the closest point of the route."""
        best = (0.0, math.inf)
        for i in range(1, len(self.points)):
            (a, b), (c, d) = self.points[i - 1], self.points[i]
            shrink = math.cos(math.radians(place[0]))
            dx, dy = (d - b) * shrink, c - a
            px, py = (place[1] - b) * shrink, place[0] - a
            size = dx * dx + dy * dy
            k = min(max((px * dx + py * dy) / size, 0.0), 1.0) if size else 0.0
            off = metres(place, (a + dy * k, b + (d - b) * k))
            if off < best[1]:
                best = (self.at_m[i - 1] + k * (self.at_m[i] - self.at_m[i - 1]), off)
        return best

    def straight_on(self, m, further):
        """Where a car that did not turn is, further metres after m: along the road it was on 150 m before."""
        a, b = self.place(m - 150), self.place(m)
        k = further / max(metres(a, b), 1.0)
        return b[0] + (b[0] - a[0]) * k, b[1] + (b[1] - a[1]) * k


def is_exit(said):
    return str(said.get("turn", "")).startswith("ExitHighway")


def problem(said, left_m):
    """What is wrong in the guidance of a car that has left_m metres to go, None when it is right."""
    if said.get("state") != "navigating":
        return f"the guidance stopped ({said.get('state')})"
    if "left_m" not in said:
        return "the guidance says nothing"
    # A fix is a second old at most when the answer comes: one fast step, and the rounding of a long distance.
    if abs(said["left_m"] - left_m) > 2 * FAST_M + 0.02 * left_m:
        return f"{said['left_m'] / 1000:.1f} km left said, {left_m / 1000:.1f} km really"
    return None


def adb(*args, **kwargs):
    return subprocess.run(["adb", *args], capture_output=True, timeout=60, check=False, **kwargs).stdout


def ask(what):
    said = adb("shell", "am", "broadcast", "-n", RECEIVER, "--es", "ask", what).decode(errors="replace")
    found = re.search(r'data="(.*)"', said, re.S)
    return found[1] if found else ""


def guidance():
    try:
        return json.loads(ask("guidance"))
    except ValueError:
        return {}


def app_route():
    if ask("route") in ("", "0"):
        return None
    # run-as only opens a debug build; the delivered one is read as root, on the emulator.
    reader = ["run-as", PKG, "cat", ROUTE_FILE] if PKG.endswith(".debug") else ["cat", f"/data/data/{PKG}/{ROUTE_FILE}"]
    text = adb("exec-out", *reader).decode()
    points = [tuple(map(float, line.split())) for line in text.splitlines() if line.strip()]
    return Route(points) if len(points) > 1 else None


def say(result, text):
    line = f"{result} {text}"
    print(line, flush=True)
    with open(OUT / "summary.txt", "a", encoding="utf-8") as f:
        f.write(line + "\n")
    return result != "FAIL"


def shot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


class Drive:
    def __init__(self):
        self.route = app_route()
        if not self.route:
            raise SystemExit(not say("FAIL", "drive: the app has no route to follow"))
        lat, lon = (GPS / "pos").read_text().split()[:2]
        self.m, off = self.route.nearest((float(lat), float(lon)))
        self.wrong, self.said = 0, {}
        self.t0 = time.time()
        if off > 1000:
            raise SystemExit(not say("FAIL", f"drive: the route is {off / 1000:.1f} km away from the car"))

    def fix(self, place, speed_kt):
        """One position, then the time of a fix, then what the guidance says of it."""
        new = GPS / "pos.new"
        new.write_text(f"{place[0]:.6f} {place[1]:.6f} {speed_kt:.0f}\n")
        new.replace(GPS / "pos")
        begun = time.time()
        time.sleep(0.9)
        self.said = guidance()
        time.sleep(max(0.0, 1.1 - (time.time() - begun)))
        with open(OUT / "drive.tsv", "a", encoding="utf-8") as f:
            f.write(f"{time.time() - self.t0:.0f}\t{self.m:.0f}\t{place[0]:.5f}\t{place[1]:.5f}\t"
                    f"{json.dumps(self.said, ensure_ascii=False)}\n")

    def step(self, by_m, speed_kt):
        """False once the guidance has been wrong five fixes in a row: one is a new route, or a slow answer."""
        turn = self.said.get("turn_m", -1)
        if turn >= 0:  # in town, a fast step would jump over a turn, or over a charging stop
            by_m = min(by_m, max(turn / 2, ROAD_MPS))
        self.m = min(self.m + by_m, self.route.length)
        self.fix(self.route.place(self.m), speed_kt)
        wrong = problem(self.said, self.route.length - self.m)
        self.wrong = self.wrong + 1 if wrong else 0
        if self.wrong == 3 and self.said.get("state") == "navigating":
            # A better route or a charging stop was taken on the way: the route to follow is the new one.
            route = app_route()
            if route:
                self.route, (self.m, _) = route, route.nearest(self.route.place(self.m))
        if self.wrong >= 5:
            say("FAIL", f"drive: {wrong}, {self.m / 1000:.1f} km after the start")
            return False
        return True

    def go(self, km):
        end = min(self.m + km * 1000, self.route.length - 1500)
        while self.m < end:
            if not self.step(min(FAST_M, end - self.m), FAST_KT):
                return False
        left = self.said.get("left_m", 0) / 1000
        return say("PASS", f"drive: {km:g} km guided, {left:.0f} km and {self.said.get('left_s', 0) // 60} min left")

    def settle(self):
        """Stands still until the next turn is the one of here: after a fast step, the answer is a few fixes late."""
        same, last = 0, None
        for _ in range(SETTLE_FIXES):
            if not self.step(0, FAST_KT):
                return False
            now = (self.said.get("turn"), self.said.get("turn_m"))
            same, last = (same + 1 if now == last else 0), now
            if same >= 2:
                break
        return True

    def to_exit(self):
        """Fast to 1.3 km before the next motorway exit; None when there is none before the arrival."""
        settled = self.settle()
        while settled and self.route.length - self.m > 3000:
            turn = self.said.get("turn_m", 0)
            if is_exit(self.said) and turn <= SLOW_BEFORE_EXIT_M + 100:
                return self.m + turn
            by = turn - SLOW_BEFORE_EXIT_M if is_exit(self.said) else turn + 30
            if not self.step(min(FAST_M, max(by, 60)), FAST_KT):
                return None
            # Close to it by the last answer: look again, standing still, before going any further.
            if turn < LATE_M:
                settled = self.settle()
        return None

    def exit(self):
        at = self.to_exit()
        if at is None:
            return say("FAIL", "exit: no motorway exit found on the way")
        shots, seen, lanes = list(SHOTS_M), False, 0
        while self.m < at + 400:
            if not self.step(ROAD_MPS, ROAD_MPS * 1.944):
                return False
            seen, lanes = seen or bool(self.said.get("junction")), max(lanes, self.said.get("lanes", 0))
            if shots and at - self.m <= shots[0]:
                shot(f"exit-{shots.pop(0)}m")
        say("PASS" if seen else "WARN", f"exit: 3D view {'prepared' if seen else 'not proposed'}, {lanes} lanes told")
        return say("PASS", "exit: taken, the guidance goes on")

    def miss(self):
        at = self.to_exit()
        if at is None:
            return say("FAIL", "missed exit: no motorway exit found on the way")
        while self.m < at - 40:
            if not self.step(min(ROAD_MPS, at - 40 - self.m), ROAD_MPS * 1.944):
                return False
        old, begun, left = self.route, time.time(), self.said.get("left_m", 0)
        blind = 0
        for i in range(1, REROUTE_S):
            here = old.straight_on(at - 40, i * MISSED_MPS)
            self.fix(here, MISSED_MPS * 1.944)
            blind += self.said.get("turn_m", -1) < 0
            # Until the new route comes, the way left is the last one known, never the whole route.
            if self.said.get("left_m", left) > left + LEFT_LEAP_M:
                shot("missed-exit-wrong-left")
                return say("FAIL", f"missed exit: {self.said['left_m'] / 1000:.0f} km left said, {left / 1000:.0f} "
                                   "before it")
            if old.nearest(here)[1] < 100:
                continue
            route = app_route()
            if route and route.points[-1] and route.nearest(here)[1] < 100:
                shot("missed-exit-new-route")
                self.route, (self.m, _) = route, route.nearest(here)
                more, after = (route.length - self.m - (old.length - at)) / 1000, time.time() - begun
                if not self.guided_again():
                    return False
                return say("PASS", f"missed exit: new route {after:.0f} s after, {more:+.1f} km, {blind} fixes "
                                   "without an instruction")
        shot("missed-exit-no-route")
        return say("FAIL", f"missed exit: no new route after {REROUTE_S} s")

    def guided_again(self):
        """The new route is followed: the right way left and a next turn, within a few fixes."""
        for _ in range(SETTLE_FIXES):
            self.m = min(self.m + ROAD_MPS, self.route.length)
            self.fix(self.route.place(self.m), ROAD_MPS * 1.944)
            wrong = problem(self.said, self.route.length - self.m)
            if not wrong and self.said.get("turn_m", -1) >= 0:
                return True
        shot("missed-exit-not-guided")
        return say("FAIL", f"missed exit: not guided on the new route, {wrong or 'no next turn'}")

    def arrive(self):
        while self.route.length - self.m > 1000:
            if not self.step(min(FAST_M, self.route.length - self.m - 1000), FAST_KT):
                return False
        shot("arrival-1km")
        while self.route.length - self.m > 1:
            self.m = min(self.m + TOWN_MPS, self.route.length)
            self.fix(self.route.place(self.m), TOWN_MPS * 1.944)
            if self.said.get("state") == "none":
                break
        for _ in range(30):
            if self.said.get("state") == "none":
                shot("arrival")
                return say("PASS", f"arrival: the guidance ended {self.route.length - self.m:.0f} m before the point")
            self.fix(self.route.place(self.m), 0)
        shot("arrival-not-said")
        return say("FAIL", f"arrival: still {self.said.get('left_m')} m left, stopped at the destination")


def main(args):
    drive = Drive()
    what = args[0] if args else ""
    if what == "go":
        return drive.go(float(args[1]))
    if what in ("exit", "miss", "arrive"):
        return getattr(drive, what)()
    raise SystemExit(__doc__)


if __name__ == "__main__":
    sys.exit(0 if main(sys.argv[1:]) else 1)
