#!/usr/bin/env python3
"""Drives the emulator along the route the app guides on, and listens to what the guidance says on the way.

  drive.py go KM      that many kilometres further, one fix a second, 600 m apart (a two hour trip in five minutes)
  drive.py exit       to the next motorway exit, then through it at real speed, with captures of the screen
  drive.py miss       to the next motorway exit, then straight on: a new route must come from where the car is
  drive.py miss road  the same at 108 km/h along the real motorway (OpenStreetMap), not a straight line
  drive.py near       to a car park 100 m or so from the destination, beside the road: the guidance must end by itself
  drive.py typed PCT  the level now is the one typed; own PCT: it is not the one typed for another car
  drive.py plan [kept]     notes the charging stops ahead, there must be one; kept: they are those noted
  drive.py replaced   the first of the stops noted by plan gave its place to another, and nothing else changed
  drive.py onward KM  drives off at once: the guidance never stops
  drive.py steady KM  slowly, on a route that stays: the arrival never climbs by many points
  drive.py fewer      one of the stops noted by plan is gone, the others are the same
  drive.py via N      at least N stops of any kind are ahead on the route
  drive.py cruise MIN MIN minutes at the speed the phone reads: the levels ahead must follow the level now
  drive.py drain PCT [M/S [S]]  so fast (430 km/h by default) that the battery falls to PCT in minutes: its
                      level must be said all along,
                      and the levels ahead never climb back to those of the plan. S: parked that many seconds at the
                      first charging stop, no charge started: no level may be told ahead until the car drives on
  drive.py axis       notes the route, before a stop is added to it
  drive.py added      a charging stop was added since: the levels at it and at the end are said, its way off the route
  drive.py kept N     N charging stops are ahead, and the way is still the one axis noted but around them
  drive.py alert MIN  within MIN minutes at that speed, the driver is told that the battery may not be enough
  drive.py levels [lower|higher|same]  notes the battery levels said; lower, higher: now and at the next stop did since;
                      same: none moved by more than 2 points since, the car standing still
  drive.py arrival PCT BY  the level said at the end is PCT, BY points apart at most, without a charge ahead
  drive.py reached PCT BY  the level now, close to the end, is the PCT told long before, BY points under it at most
  drive.py charging   the charge is still open, and its stop is behind
  drive.py leave      notes the way left, before the app is killed
  drive.py resumed    the way left is the one noted, once the trip is resumed
  drive.py charge [M] to the next charging stop, then parked M metres before it, with the battery levels said on the way
  drive.py beyond     without a position from before the next charging stop to after it: it must be passed
  drive.py vague S    S seconds of positions good to 500 m, after gps.sh silence: the guidance must not follow them
  drive.py noted NAME the route of now kept in route-NAME.json
  drive.py walk M     the phone carried M metres away on foot and back, the car staying at its charger
  drive.py arrive     to the destination, the last kilometre at real speed: the guidance must end by itself

VOLT_REAL=yes: go, charge and arrive at the speed the route counts on, 130 km/h at most; the speed said agrees with it.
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
import urllib.request
from pathlib import Path

PKG = os.environ.get("VOLT_PKG", "fr.hexoria.volt.debug")
RECEIVER = f"{PKG}/fr.hexoria.volt.app.VoltScenarioReceiver"
ROUTE_FILE = "files/volt_scenario_route.txt"
OUT = Path(os.environ.get("VOLT_OUT", "."))
GPS = Path(os.environ.get("VOLT_GPS_STATE")
           or Path.home() / f"voltnav-test/gps-{os.environ.get('ANDROID_SERIAL') or 'default'}")
FAST_M, FAST_KT = 600, 70
ROAD_WAIT_MPS, UNANSWERED_S, LOST_S = 36, 620, 120  # the app doubts after ten minutes
ROAD_MPS = 28  # about 100 km/h, on an exit or missing it
TOWN_MPS = 12
# The distance driven agrees with the speed said: the energy counted is then the one of the way driven.
REAL = os.environ.get("VOLT_REAL") == "yes"
REAL_MPS, REAL_LATE_S = 36, 3  # 130 km/h; a slow answer of the app is not made up for in one leap
KT_PER_MPS = 1.944
DRAIN_MPS, DRAIN_M, CLIMB_POINTS = 120, 72000, 8
SAME_STOP_M, SAME_END_M = 60, 200
SHORT_BATTERY = re.compile("batterie risque de ne pas suffire|battery may not", re.I)  # volt_a6_ask_risk
PACE_M, NEW_ROUTE_S = 2000, 60
SAME_POINTS = 2
UNKNOWN_LIMIT_MPS = 19  # 70 km/h
DRIFT_POINTS = 3  # what the level planned may move by on a way driven as planned
WALK_MPS = 1.2
MISSED_MPS = 12  # in heavy traffic: the straight line it is given must stay on a motorway that bends
MOTORWAY_MPS, ROAD_MIN_M = 30, 1500
NEAR_M, NEAR_BESIDE_M, NEAR_S = 140, 35, 240  # the arrival counts up to 150 m; a red light lasts 130 s at most
SLOW_BEFORE_EXIT_M = 1300
REROUTE_S = 120
LEFT_LEAP_M = 20_000  # a detour adds some, the whole route much more
LEFT_ROUNDING_M = 2_000  # a long distance is said to the kilometre
CARRIED_FILE, CARRIED_MPS = "carried.json", 30  # 108 km/h: a speed the car can hold
SAVED_S = 35
LEAST_PER_KM, MOST_PER_KM = 0.2, 0.7  # points of a battery of 48 kWh, from a slow road to a motorway in winter
LEFT_FILE, STOPS_FILE, LEVELS_FILE = "left-before.txt", "stops-before.json", "levels-before.json"
AXIS_FILE, ADDED_S, UNKNOWN_AFTER_S = "route-before.json", 90, 5
KEPT_EVERY_M, KEPT_M, KEPT_AROUND_M, KEPT_SHARE = 500, 60, 5000, 0.97
UNSEEN_M, UNSEEN_S = 1000, 60  # 2 km in a minute: the app does not believe a car faster than 60 m/s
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


def heading(a, b):
    """The way from a to b, in radians from the north."""
    return math.atan2((b[1] - a[1]) * math.cos(math.radians(a[0])), b[0] - a[0])


def motorway(elements, place, towards):
    """The motorway a car at [place] going to [towards] stays on when it takes no exit, as a Route; None without one.
    [elements]: nodes and ways of the OpenStreetMap API."""
    nodes = {e["id"]: (e["lat"], e["lon"]) for e in elements if e["type"] == "node"}
    ways = [e["nodes"] for e in elements if e["type"] == "way"
            and e.get("tags", {}).get("highway") in ("motorway", "trunk") and all(n in nodes for n in e["nodes"])]

    def turned(a, b):
        return abs((a - b + math.pi) % (2 * math.pi) - math.pi)

    going, best = heading(place, towards), None
    for way in ways:
        for i in range(1, len(way)):
            a, b = nodes[way[i - 1]], nodes[way[i]]
            off = Route([a, b]).nearest(place)[1]
            if turned(heading(a, b), going) < math.pi / 4 and (best is None or off < best[0]):
                best = (off, way, i)
    if best is None or best[0] > 50:
        return None
    points, way = [place] + [nodes[n] for n in best[1][best[2]:]], best[1]
    for _ in ways:
        now = heading(nodes[way[-2]], nodes[way[-1]])
        after = [w for w in ways if w[0] == way[-1] and turned(heading(nodes[w[0]], nodes[w[1]]), now) < math.pi / 2]
        if not after:
            break
        way = min(after, key=lambda w: turned(heading(nodes[w[0]], nodes[w[1]]), now))
        points += [nodes[n] for n in way[1:]]
    return Route(points)


def osm_around(place):
    box = f"{place[1] - .022:.4f},{place[0] - .015:.4f},{place[1] + .022:.4f},{place[0] + .015:.4f}"
    for wait in (5, 20, 0):
        try:
            with urllib.request.urlopen(f"https://api.openstreetmap.org/api/0.6/map.json?bbox={box}", timeout=60) as f:
                return json.load(f)["elements"]
        except OSError as e:
            print(f"OpenStreetMap: {e}")
            time.sleep(wait)
    return []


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


def percent(text):
    """The level in « ≈ 14 % », NaN without any: no comparison holds then."""
    found = re.search(r"(\d+)\s?%", text)
    return int(found[1]) if found else math.nan


def cruising_speed(limit_mps):
    """Metres per second of a car that follows the limit told; on a road without one, those of an open road."""
    return limit_mps if limit_mps and limit_mps > 0 else UNKNOWN_LIMIT_MPS


def received_speed():
    """Metres per second, as the phone got them: the unit the emulator gives to « geo fix » is not told."""
    found = re.search(r"Location\[gps [^]]*? vel=([\d.]+)", adb("shell", "dumpsys", "location").decode(errors="replace"))
    return float(found[1]) if found else 0.0


def received_ways():
    """The whole of each position kept, with its provider and age: an old one of another provider is not the last fix."""
    return sorted(set(re.findall(r"Location\[[^\]]*\]", adb("shell", "dumpsys", "location").decode(errors="replace"))))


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


def gps(*order):
    subprocess.run([str(Path(__file__).with_name("gps.sh")), *order], check=True, stdout=subprocess.DEVNULL)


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
        self.wrong, self.said, self.paced, self.left, self.places = 0, {}, [], None, {}
        self.t0 = self.last = time.time()
        if off > 1000:
            shot("route-away")
            begins = metres(self.route.points[0], (float(lat), float(lon)))
            say("INFO", f"the route: {self.route.length / 1000:.1f} km, begins {begins:.0f} m from the car")
            raise SystemExit(not say("FAIL", f"drive: the route is {off / 1000:.1f} km away from the car"))

    def fix(self, place, speed_kt, way=None):
        """One position, then the time of a fix, then what the guidance says of it."""
        new = GPS / "pos.new"
        new.write_text(f"{place[0]:.6f} {place[1]:.6f} {speed_kt:.0f}"
                       + ("" if way is None else f" {math.degrees(way) % 360:.0f}") + "\n")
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
        by_m = min([by_m] + [at - self.m for at in self.stops_at() if at > self.m + 1])
        now = time.time()
        late, self.last = min(max(now - self.last, 1.0), REAL_LATE_S), now
        if REAL and by_m > 0:
            by_m = min(by_m, self.pace() * late)
            speed_kt = by_m / late * KT_PER_MPS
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

    def stops_at(self):
        """Where the charging stops ahead are on the route: driven to the metre, or the app goes back to one jumped over."""
        for stop in (s for s in self.said.get("stops", []) if not s["passed"]):
            key = (self.route.length, stop["lat"], stop["lon"])
            if key not in self.places:
                self.places[key] = self.route.nearest(key[1:])[0]
            yield self.places[key]

    def pace(self):
        """Metres per second the route counts on, from its time left over the last kilometres: the energy of the plan is
        the one of that speed, and a car kept at the limit uses more."""
        left_s, limit = self.said.get("left_s", 0), self.said.get("limit_mps", 0)
        if self.paced and left_s > self.paced[-1][1] + NEW_ROUTE_S:
            self.paced = []  # another route
        self.paced = [p for p in self.paced if self.m - p[0] <= PACE_M] + [(self.m, left_s)]
        (m, s) = self.paced[0]
        if self.m - m < PACE_M / 2 or s <= left_s:
            return min(REAL_MPS, limit if limit > 0 else ROAD_MPS)
        return min(REAL_MPS, max(TOWN_MPS / 2, (self.m - m) / (s - left_s)))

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

    def miss(self, along=""):
        at = self.to_exit()
        if at is None:
            return say("FAIL", "missed exit: no motorway exit found on the way")
        while self.m < at - 40:
            if not self.step(min(ROAD_MPS, at - 40 - self.m), ROAD_MPS * 1.944):
                return False
        mps, road = MISSED_MPS, None
        if along:
            here = self.route.place(at - 40)
            mps, road = MOTORWAY_MPS, motorway(osm_around(here), here, self.route.place(at))
            if not road or road.length < ROAD_MIN_M:
                return say("FAIL", "missed exit: the motorway after the exit is not known, nothing is proven")
        old, begun, left = self.route, time.time(), self.said.get("left_m", 0)
        blind, unseen = 0, None
        for i in range(1, REROUTE_S):
            here = road.place(i * mps) if road else old.straight_on(at - 40, i * mps)
            self.fix(here, mps * 1.944)
            if self.said.get("turn_m", -1) < 0:
                blind += 1
                # The old route is dropped here: before, the car was still taken for being on it.
                unseen = unseen or (time.time() - begun, i * mps - 40, old.nearest(here)[1])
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
                if unseen:
                    say("INFO", f"missed exit: seen after {unseen[0]:.0f} s and {unseen[1]} m at {mps} m/s, "
                                f"{unseen[2]:.0f} m beside the old route; the rest is the calculation")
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

    def charge(self, before_m=0):
        stops = [s for s in guidance().get("stops", []) if not s["passed"]]
        if not stops:
            return say("FAIL", "charge: no charging stop ahead on the route")
        stop = stops[0]["lat"], stops[0]["lon"]
        at, off = self.route.nearest(stop)
        if off > 300:
            return say("FAIL", f"charge: the route goes no closer than {off:.0f} m to the stop")
        at -= before_m
        levels = []
        while self.m < at:
            left = at - self.m
            near = left <= SLOW_BEFORE_EXIT_M
            by = min(TOWN_MPS, left) if near else min(FAST_M, left - SLOW_BEFORE_EXIT_M + 1)
            if not self.step(by, TOWN_MPS * 1.944 if near else FAST_KT):
                return False
            now = [self.said.get(k) for k in ("now", "next", "dest")]
            if not levels or levels[-1] != now:
                levels.append(now)
        say("INFO", "charge: levels now, at the stop, at the end: "
                    + ", ".join("/".join(str(v).replace("\xa0", "") for v in line) for line in levels))
        known = [line for line in levels if line[0] is not None]
        lost = bool(known) and None in [line[0] for line in levels[levels.index(known[0]):]]
        for _ in range(5):
            self.fix(self.route.place(at), 0)
        shot("charge-arrived")
        if lost:
            say("FAIL", f"charge: the level now was lost on the way, after {known[-1][0]}")
        if self.said.get("state") != "navigating":
            return say("FAIL", f"charge: the guidance stopped ({self.said.get('state')})")
        passed = [s["passed"] for s in self.said.get("stops", []) if metres((s["lat"], s["lon"]), stop) < 5]
        if passed != [True]:
            if not before_m:
                return say("FAIL", "charge: parked at the stop, it is not reached")
            say("INFO", f"charge: parked {before_m:.0f} m before the stop, still ahead until the charge is started")
        if len({line[0] for line in levels}) < 2:
            return say("FAIL", f"charge: the level now never moved on the way ({levels[0][0]})")
        return say("PASS", f"charge: arrived, parked {before_m:.0f} m before the stop")

    def beyond(self):
        """Without a position from before the next charging stop to well after it: it is behind, and nobody is sent back."""
        stops = [s for s in guidance().get("stops", []) if not s["passed"]]
        if not stops:
            return say("FAIL", "beyond: no charging stop ahead on the route")
        stop = stops[0]["lat"], stops[0]["lon"]
        at, _ = self.route.nearest(stop)
        while self.m < at - UNSEEN_M:
            if not self.step(min(FAST_M, at - UNSEEN_M - self.m), FAST_KT):
                return False
        plain = received_ways()
        gps("silence")
        time.sleep(UNSEEN_S)
        self.m = min(at + UNSEEN_M, self.route.length)
        gps("start", *map(str, self.route.place(self.m)))
        for i in range(UNSEEN_S):
            before = self.route.place(self.m)
            self.m = min(self.m + ROAD_MPS, self.route.length)
            here = self.route.place(self.m)
            # Which way it goes tells the road it is on from the one it came by.
            self.fix(here, ROAD_MPS * KT_PER_MPS, heading(before, here))
            passed = [s["passed"] for s in self.said.get("stops", []) if metres((s["lat"], s["lon"]), stop) < 5]
            if passed in ([], [True]):
                break
        shot("stop-gone-by-unseen")
        say("INFO", f"beyond: the car goes {math.degrees(heading(before, here)) % 360:.0f} degrees from the north, "
                    f"the phone received {received_ways()}; from geo fix alone {plain}")
        left, there = self.said.get("left_m", math.nan), self.route.length - self.m
        text = f"beyond: the stop gone by without a position, passed: {passed}, {left} m left, {there:.0f} m on the route"
        return say("PASS" if False not in passed and left < there + LEFT_ROUNDING_M else "FAIL", text)

    def vague(self, seconds):
        """Only positions good to 500 m and beside the road, the receiver being silenced (gps.sh silence): not followed."""
        lat, lon = self.route.place(self.m)
        before, begun, told = guidance().get("left_m", math.nan), time.time(), []
        while time.time() - begun < seconds:
            # As the shell user, the one allowed to pretend.
            adb("shell", "su", "shell", "cmd", "location", "providers", "set-test-provider-location", "gps", "--location",
                f"{lat + 0.02:.5f},{lon + 0.02:.5f}", "--accuracy", "500")
            told.append(guidance().get("left_m", math.nan))
            time.sleep(1)
        shot("vague")
        moved = max(abs(left - before) for left in told)
        return say("PASS" if moved <= LEFT_ROUNDING_M / 2 else "FAIL",
                   f"vague: {len(told)} positions good to 500 m, {before} m left before, moved by {moved:.0f} m at most")

    def noted(self, name):
        """The route of now, kept to be compared."""
        (OUT / f"route-{name}.json").write_text(json.dumps(self.route.points))
        return say("INFO", f"route {name}: {self.route.length / 1000:.0f} km")

    def walk(self, m):
        lat, lon = map(float, (GPS / "pos").read_text().split()[:2])
        before, points = guidance(), self.route.points
        steps = int(m / WALK_MPS)
        away = [i * WALK_MPS for i in range(1, steps + 1)]
        for d in away + [m] * 20 + away[::-1] + [0] * 5:
            self.fix((lat - d / 111_320, lon), 0 if d in (0, m) else WALK_MPS * 1.944)
            if self.said.get("state") != "navigating":
                return say("FAIL", f"walk: the guidance stopped {d:.0f} m away")
            if self.said.get("charging") != before.get("charging"):
                return say("FAIL", f"walk: the charge was closed {d:.0f} m away")
        shot("walk-back")
        if app_route().points != points:
            return say("FAIL", "walk: the route was worked out again while the car was parked")
        return say("PASS", f"walk: {m:.0f} m on foot and back, same route, still charging")

    def via(self, count):
        self.fix(self.route.place(self.m), 0)
        ahead = self.said.get("via", 0)
        return say("PASS" if ahead >= int(count) else "FAIL", f"via: {ahead} stop(s) ahead on the route")

    def plan(self, kept=""):
        self.fix(self.route.place(self.m), 0)
        stops = [[s["lat"], s["lon"]] for s in self.said.get("stops", []) if not s["passed"]]
        noted = OUT / STOPS_FILE
        if kept:
            before = json.loads(noted.read_text())
            if [[round(x, 4) for x in s] for s in stops] != [[round(x, 4) for x in s] for s in before]:
                return say("FAIL", f"plan: charging stops {before} before, {stops} now")
            return say("PASS", f"plan: the {len(stops)} charging stop(s) ahead are kept")
        noted.write_text(json.dumps(stops))
        return say("PASS" if stops else "FAIL", f"plan: {len(stops)} charging stop(s) ahead")

    def steady(self, km):
        """Slowly along the same route: a few kilometres never give the arrival back many points."""
        told = []
        for _ in range(int(km * 1000 / TOWN_MPS)):
            if self.route.length - self.m < 1500 or not self.step(TOWN_MPS, TOWN_MPS * 1.944):
                break
            level = percent(str(self.said.get("dest")))
            if not math.isnan(level) and (not told or told[-1] != level):
                told.append(level)
        climb = max((b - min(told[:i + 1]) for i, b in enumerate(told)), default=math.nan)
        shot("steady")
        return say("PASS" if climb <= CLIMB_POINTS else "FAIL", f"steady: {km:g} km slowly, arrival "
                   + ", ".join(f"{level:g}" for level in told) + f" %, up by {climb:g} at most")

    def carried(self, km):
        """The app is closed and the car drives on: nothing may be asked meanwhile, that would start the app."""
        # The way before went faster than any car: the app keeps where it is every 30 s, at the latest.
        for _ in range(SAVED_S):
            self.fix(self.route.place(self.m), 0)
            time.sleep(1)
        kept = {"now": self.said.get("now"), "km": km}
        (OUT / CARRIED_FILE).write_text(json.dumps(kept))
        adb("shell", "am", "force-stop", PKG)
        end = min(self.m + km * 1000, self.route.length - 5000)
        place = self.route.place(self.m)
        while self.m < end:
            self.m = min(self.m + CARRIED_MPS, end)
            place = self.route.place(self.m)
            (GPS / "pos").write_text(f"{place[0]:.6f} {place[1]:.6f} {CARRIED_MPS * KT_PER_MPS:.0f}\n")
            time.sleep(1)
        (GPS / "pos").write_text(f"{place[0]:.6f} {place[1]:.6f} 0\n")
        time.sleep(2)
        if adb("shell", "pidof", PKG).strip():
            return say("FAIL", "carried: the app started again by itself, nothing is proven")
        return say("INFO", f"carried: {km:g} km with the app closed, {kept['now']} before")

    def fallen(self):
        """The level went down by the way driven while the app was closed (carried)."""
        before = json.loads((OUT / CARRIED_FILE).read_text())
        for _ in range(4):
            self.fix(self.route.place(self.m), 0)
        shot(f"fallen-{before['km']:g}")
        km, fell = before["km"], percent(str(before["now"])) - percent(str(self.said.get("now")))
        right = max(1, km * LEAST_PER_KM - 0.5) <= fell <= km * MOST_PER_KM + 1
        return say("PASS" if right else "FAIL", f"fallen: {before['now']} before, {self.said.get('now')} after {km:g} km "
                   f"with the app closed, {self.said.get('dest')} at the end")

    def typed(self, level):
        """The level typed while the route was calculated is the one said: only standing since may have taken a point."""
        for _ in range(4):
            self.fix(self.route.place(self.m), 0)
        shot("typed")
        now = percent(str(self.said.get("now")))
        return say("PASS" if level - 1 <= now <= level else "FAIL", f"typed: {level:g} % typed, {now:g} % now")

    def own(self, other):
        """The car has its own level again, lower than before it was driven, nothing of the [other] car's level."""
        before = percent(str(json.loads((OUT / CARRIED_FILE).read_text())["now"]))
        for _ in range(4):
            self.fix(self.route.place(self.m), 0)
        shot("own")
        now = percent(str(self.said.get("now")))
        return say("PASS" if other + 10 < now < before else "FAIL",
                   f"own: {before:g} % before, {now:g} % now, {other:g} % typed for the other car")

    def onward(self, km):
        """Drives off at once, whatever is being worked out: the guidance is there at every fix."""
        fixes = 0
        # Counted by the fixes: the route changes on the way, and the place along it with it.
        while fixes * TOWN_MPS < km * 1000 and self.route.length - self.m > 1500:
            if not self.step(TOWN_MPS, TOWN_MPS * 1.944):
                return False
            fixes += 1
            if self.said.get("state") != "navigating":
                shot("onward")
                return say("FAIL", f"onward: the guidance stopped ({self.said.get('state')}) {fixes} fixes after leaving")
        return say("PASS", f"onward: {km:g} km driven at once, guided at each of the {fixes} fixes")

    def fewer(self):
        """At least one of the chargers noted by plan is gone, the others are the same: which one the app decides, and is said."""
        before, begun, stops = json.loads((OUT / STOPS_FILE).read_text()), time.time(), []
        while time.time() - begun < ADDED_S:
            self.fix(self.route.place(self.m), 0)
            stops = [(s["lat"], s["lon"]) for s in self.said.get("stops", []) if not s["passed"]]
            if len(stops) < len(before):
                break
        shot("fewer")
        old = [i for i, b in enumerate(before, 1) if not any(metres(s, b) < SAME_STOP_M for s in stops)]
        same = len(stops) == len(before) - len(old)
        text = f"fewer: {len(stops)} charge(s) ahead, {len(before)} before, gone: {old}, {'the others kept' if same else 'others came'}"
        return say("PASS" if old and same and len(stops) < len(before) else "FAIL", text)

    def replaced(self):
        """The next charger noted by plan gave its place to another one: the guidance never stopped, the other stops and
        the destination are the same, and the levels ahead are known."""
        before, end = json.loads((OUT / STOPS_FILE).read_text()), self.route.points[-1]
        begun, car, wrong = time.time(), self.route.place(self.m), []
        while time.time() - begun < ADDED_S:
            self.fix(car, 0)
            if self.said.get("state") != "navigating":
                return say("FAIL", f"replaced: the guidance stopped ({self.said.get('state')})")
            stops = [(s["lat"], s["lon"]) for s in self.said.get("stops", []) if not s["passed"]]
            route = app_route() or self.route
            wrong = [text for text, bad in (
                ("the charger is still there", any(metres(s, before[0]) < SAME_STOP_M for s in stops)),
                (f"{len(stops)} charge(s) for {len(before)}", len(stops) != len(before)),
                ("another stop changed", any(all(metres(s, b) >= SAME_STOP_M for s in stops) for b in before[1:])),
                ("the destination changed", metres(route.points[-1], end) > SAME_END_M),
                ("the route misses it", bool(stops) and route.nearest(stops[0])[1] > 300),
                ("a level is unknown", any(math.isnan(percent(str(self.said.get(k)))) for k in ("next", "dest"))),
            ) if bad]
            if not wrong:
                break
        self.route, (self.m, _) = route, route.nearest(car)
        shot("replaced")
        text = (f"replaced: {', '.join(wrong) or 'another charger'}, {len(stops)} charge(s) ahead, "
                f"{self.said.get('next')} there, {self.said.get('dest')} at the end, after {time.time() - begun:.0f} s")
        return say("FAIL" if wrong else "PASS", text)

    def levels(self, since=""):
        for _ in range(4):  # the panel is written again every second or two
            self.fix(self.route.place(self.m), 0)
        now = {k: str(self.said.get(k)).replace("\xa0", "") for k in ("now", "next", "dest")}
        noted, text = OUT / LEVELS_FILE, "now {now}, next stop {next}, arrival {dest}".format(**now)
        before = json.loads(noted.read_text()) if noted.exists() else {}
        noted.write_text(json.dumps(now))
        if not since:
            return say("INFO", f"levels: {text}")
        # Without a stop left, "next" is a street both times.
        street = math.isnan(percent(now["next"])) and math.isnan(percent(before["next"]))
        if since == "same":
            # A level lost is a failure too: nan compares false.
            moved = [k for k in now if not abs(percent(now[k]) - percent(before[k])) <= SAME_POINTS
                     and not (k == "next" and street)]
            return say("FAIL" if moved else "PASS", f"levels: {text}; before " + "/".join(before.values())
                       + (f", moved: {', '.join(moved)}" if moved else ""))
        way = -1 if since == "higher" else 1
        stuck = [k for k in ("now", "next") if not percent(now[k]) * way < percent(before[k]) * way
                 and not (k == "next" and street)]
        return say("FAIL" if stuck else "PASS", f"levels: {text}; before " + "/".join(before.values())
                   + (f", stuck: {', '.join(stuck)}" if stuck else ""))

    def arrival(self, wanted, by, stops="none"):
        """The level said at the end is the one [wanted], a few points apart, and no charge is ahead unless [stops] is
        « any »."""
        for _ in range(4):
            self.fix(self.route.place(self.m), 0)
        level, ahead = percent(str(self.said.get("dest"))), [s for s in self.said.get("stops", []) if not s["passed"]]
        right = abs(level - float(wanted)) <= float(by) and (stops == "any" or not ahead)
        text = f"arrival: {level} % said, {wanted} % planned, {len(ahead)} charge(s) ahead"
        return say("PASS" if right else "FAIL", text)

    def reached(self, told, by):
        for _ in range(4):
            self.fix(self.route.place(self.m), 0)
        level, left = percent(str(self.said.get("now"))), (self.route.length - self.m) / 1000
        text = f"reached: {level} % now, {left:.1f} km before the end, {told} % told when leaving the charger"
        return say("PASS" if level >= float(told) - float(by) else "FAIL", text)

    def read_speed(self):
        """The first position said with a speed may come after the phone is asked."""
        for _ in range(5):
            self.step(0, FAST_KT)
            speed = received_speed()
            if speed:
                return speed
        return 0.0

    def cruise(self, minutes):
        """At the speed the phone reads and the road allows, as planned, unlike go: the energy counted is then the one
        of the way driven."""
        speed, seen, begun = self.read_speed(), [], time.time()
        if not speed:
            return say("FAIL", "cruise: the phone reads no speed")
        last = begun
        while last - begun < minutes * 60:
            now = time.time()
            pace = min(speed, cruising_speed(self.said.get("limit_mps")))
            by, last = pace * (now - last), now
            if not self.step(by, FAST_KT * pace / speed):
                return False
            levels = [percent(str(self.said.get(k))) for k in ("now", "next", "dest")]
            if not seen or seen[-1] != levels:
                seen.append(levels)
        text = (f"cruise: {minutes:g} min at {speed * 3.6:.0f} km/h at most and within the limits, "
                "levels now, at the stop, at the end: "
                + ", ".join("/".join(map(str, line)) for line in seen))
        # What is planned follows the level now, so on the way as planned neither moves much.
        # Past the last stop "next" is a street, never a level.
        said = [2] if all(math.isnan(line[1]) for line in seen) else [1, 2]
        drift = [max(line[i] for line in seen) - min(line[i] for line in seen) for i in said]
        steady = all(d <= DRIFT_POINTS for d in drift)  # false without a level: nan compares false
        return say("PASS" if steady and seen[-1][0] < seen[0][0] else "FAIL", text)

    def axis(self):
        (OUT / AXIS_FILE).write_text(json.dumps(self.route.points))
        return True

    def added(self):
        """The route goes through the stop the driver accepted, and nothing told ahead is unknown."""
        before = Route([tuple(p) for p in json.loads((OUT / AXIS_FILE).read_text())])
        ahead, begun = [], time.time()
        while time.time() - begun < ADDED_S:
            self.fix(self.route.place(self.m), 0)
            ahead = [s for s in self.said.get("stops", []) if not s["passed"]]
            levels = [percent(str(self.said.get(k))) for k in ("next", "dest")]
            if ahead and not any(map(math.isnan, levels)):
                break
        shot("stop-added")
        if not ahead:
            return say("FAIL", f"added: no charging stop on the route after {ADDED_S} s")
        off = before.nearest((ahead[0]["lat"], ahead[0]["lon"]))[1]
        text = (f"added: {len(ahead)} charging stop(s), the first {off:.0f} m off the route before, "
                f"{levels[0]} % there, {levels[1]} % at the end, after {time.time() - begun:.0f} s")
        return say("FAIL" if any(map(math.isnan, levels)) else "PASS", text)

    def kept(self, stops):
        """The way ahead is still the one noted by axis, [stops] charges on it: only the way in and out of them may differ."""
        before = Route([tuple(p) for p in json.loads((OUT / AXIS_FILE).read_text())])
        begun, wanted, car = time.time(), int(stops), self.route.place(self.m)
        while True:
            self.fix(car, 0)
            ahead = [s for s in self.said.get("stops", []) if not s["passed"]]
            # The stop leaves the list before the route without it is there: looked at again until both agree.
            route = app_route() or self.route
            looked = [route.place(m) for m in range(0, int(route.length), KEPT_EVERY_M)]
            looked = [p for p in looked if all(metres(p, (s["lat"], s["lon"])) > KEPT_AROUND_M for s in ahead)]
            same = sum(before.nearest(p)[1] <= KEPT_M for p in looked) / max(len(looked), 1)
            right = len(ahead) == wanted and same >= KEPT_SHARE
            if right or time.time() - begun > ADDED_S:
                break
        self.route, (self.m, _) = route, route.nearest(car)
        text = (f"route kept: {same:.0%} of the way is the one chosen, {len(ahead)} charge(s) ahead, {wanted} expected, "
                f"{route.length / 1000:.0f} km for {before.length / 1000:.0f} km, after {time.time() - begun:.0f} s")
        return say("PASS" if right else "FAIL", text)

    def parked(self, seconds):
        """At a charger without a charge: how much was taken is not known, so no level may be told ahead."""
        told, begun = [], time.time()
        while time.time() - begun < seconds:
            self.fix(self.route.place(self.m), 0)
            line = [str(self.said.get(k)).replace("\xa0", " ") for k in ("now", "next", "dest")]
            if time.time() - begun > UNKNOWN_AFTER_S and line not in told:
                told.append(line)
        shot("drain-parked")
        known = [line for line in told if not all(math.isnan(percent(v)) for v in line[1:])]
        return say("FAIL" if known else "PASS", f"parked {seconds:.0f} s at the charger, no charge: now, at the stop, "
                   "at the end: " + ", ".join("/".join(line) for line in told))

    def unanswered(self, floor, park_s):
        """Parked long enough at a charging stop to be asked whether it charged, then ten minutes of road without an
        answer: the level stays said and goes down. That it was asked is looked at on the screen (after-charge-asked)."""
        if not self.drain(floor, ROAD_WAIT_MPS, park_s):
            return False
        for _ in range(4):
            self.fix(self.route.place(self.m), 0)
        road, now = time.time() - (self.left or time.time()), self.said.get("now")
        text = f"unanswered: {now} now, {road:.0f} s after leaving the charger"
        if road < UNANSWERED_S:
            return say("FAIL", text + ": too soon, nothing is proven")
        return say("FAIL" if math.isnan(percent(str(now))) else "PASS", text)

    def drain(self, floor, mps=DRAIN_MPS, park_s=0):
        seen, best, begun, wrong = [], {}, time.time(), []
        end = min(self.m + DRAIN_M, self.route.length - 5000)
        park_at = math.inf
        if park_s:
            stops = [s for s in guidance().get("stops", []) if not s["passed"]]
            if not stops:
                return say("FAIL", "drain: no charging stop ahead to park at")
            park_at = self.route.nearest((stops[0]["lat"], stops[0]["lon"]))[0]
        while self.m < end:
            self.m += mps
            if self.m >= park_at:
                self.m, park_at = park_at, math.inf
                if not self.parked(park_s):
                    wrong.append("parked")
                self.left = time.time()
                continue
            self.fix(self.route.place(self.m), mps * KT_PER_MPS)
            if self.said.get("state") != "navigating":
                return say("FAIL", f"drain: the guidance stopped ({self.said.get('state')})")
            now = {k: percent(str(self.said.get(k))) for k in ("now", "next", "dest")}
            if not seen or list(seen[-1].values()) != list(now.values()):
                seen.append(now)
            if math.isnan(now["now"]) and "lost" not in wrong and len(seen) > 1:
                wrong.append("lost")
                shot("drain-lost")
                lost_at = time.time()
            if "lost" in wrong and time.time() - lost_at > LOST_S:
                break  # it does not come back
            for k in ("next", "dest"):
                if now[k] > best.get(k, math.inf) + CLIMB_POINTS and k not in wrong:
                    wrong.append(k)
                    shot(f"drain-{k}-climbs")
                best[k] = min(best.get(k, math.inf), now[k])
            if now["now"] <= float(floor):
                break
        shot("drain-end")
        say("INFO", "drain: levels now, at the stop, at the end: "
            + ", ".join("/".join(str(v) for v in line.values()) for line in seen))
        low = seen[-1]["now"] <= float(floor)
        text = "the level is said all along" if not wrong else (
            ("the level now is lost; " if "lost" in wrong else "")
            + "; ".join("a level told at the charger" if k == "parked" else f"{k} climbs back"
                        for k in wrong if k != "lost"))
        return say("PASS" if low and not wrong else "FAIL", f"drain: {text}, {seen[-1]['now']} % at last, "
                   f"{time.time() - begun:.0f} s")

    def alert(self, minutes):
        speed, begun = self.read_speed(), time.time()
        if not speed:
            return say("FAIL", "alert: the phone reads no speed")
        last = begun
        while last - begun < minutes * 60:
            told = str(self.said.get("question", "")).replace("\xa0", " ")
            if SHORT_BATTERY.search(told):
                shot("battery-alert")
                return say("PASS", f"alert: « {told} » after {last - begun:.0f} s, {self.said.get('dest')} at the end")
            now = time.time()
            by, last = speed * (now - last), now
            if not self.step(by, FAST_KT):
                return False
        shot("battery-alert-missing")
        return say("FAIL", f"alert: nothing said in {minutes:g} min, {self.said.get('now')} now, "
                   f"{self.said.get('dest')} at the end")

    def charging(self):
        self.fix(self.route.place(self.m), 0)
        ahead = [s for s in self.said.get("stops", []) if not s["passed"]
                 and metres((s["lat"], s["lon"]), self.route.place(self.m)) < 300]
        if "charging" not in self.said:
            return say("FAIL", "charging: no charge open any more")
        return say("FAIL" if ahead else "PASS",
                   "charging: still open" + (", but its stop is ahead again" if ahead else ", its stop is behind"))

    def leave(self):
        self.fix(self.route.place(self.m), 0)
        if "left_m" not in self.said:
            return say("FAIL", "leave: the guidance says nothing")
        (OUT / LEFT_FILE).write_text(str(self.said["left_m"]))
        return True

    def resumed(self):
        before = float((OUT / LEFT_FILE).read_text())
        for _ in range(SETTLE_FIXES):
            self.fix(self.route.place(self.m), 0)
            now = self.said.get("left_m")
            if now is not None and abs(now - before) <= LEFT_ROUNDING_M:
                return say("PASS", f"resumed: {now / 1000:.0f} km left, {before / 1000:.0f} km before")
        return say("FAIL", f"resumed: {self.said.get('left_m')} m left, {before:.0f} m before")

    def near(self):
        end = self.route.points[-1]
        while self.route.length - self.m > 1000:
            if not self.step(min(FAST_M, self.route.length - self.m - 1000), FAST_KT):
                return False
        # The last place of the road from which a car park beside it is still close to the destination.
        park = None
        for before in range(NEAR_M, 0, -10):
            at = self.route.length - before
            (a, b), (c, d) = self.route.place(at - 5), self.route.place(at)
            size, shrink = max(metres((a, b), (c, d)), 0.1), math.cos(math.radians(c))
            for aside in (45, -45, 60, -60):
                spot = c - (d - b) * shrink * aside / size, d + (c - a) / shrink * aside / size
                if 60 < metres(spot, end) <= NEAR_M and self.route.nearest(spot)[1] >= NEAR_BESIDE_M:
                    park = park or (before, spot)
        if not park:
            return say("FAIL", "near: no place for a car park close to this destination, nothing is proven")
        while self.route.length - self.m > park[0]:
            self.m = min(self.m + TOWN_MPS / 2, self.route.length - park[0])
            self.fix(self.route.place(self.m), TOWN_MPS / 2 * KT_PER_MPS)
        road, off = self.route.place(self.m), metres(self.route.place(self.m), park[1])
        for i in range(1, 11):
            self.fix(tuple(r + (p - r) * i / 10 for r, p in zip(road, park[1])), off / 10 * KT_PER_MPS)
        begun, text = time.time(), f"near: parked {metres(park[1], end):.0f} m from the destination, {off:.0f} m aside"
        while time.time() - begun < NEAR_S:
            if self.said.get("state") == "none":
                shot("near-ended")
                return say("PASS", f"{text}: the guidance ended after {time.time() - begun:.0f} s")
            self.fix(park[1], 0)
        shot("near-not-ended")
        return say("FAIL", f"{text}: still guided after {NEAR_S} s")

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
    if what == "charge":
        return drive.charge(float(args[1]) if len(args) > 1 else 0)
    if what == "cruise":
        return drive.cruise(float(args[1]))
    if what == "drain":
        return drive.drain(args[1], *map(float, args[2:]))
    if what == "alert":
        return drive.alert(float(args[1]))
    if what == "reached":
        return drive.reached(*args[1:])
    if what == "walk":
        return drive.walk(float(args[1]))
    if what == "kept":
        return drive.kept(args[1])
    if what == "vague":
        return drive.vague(float(args[1]))
    if what == "unanswered":
        return drive.unanswered(*map(float, args[1:]))
    if what == "steady":
        return drive.steady(float(args[1]))
    if what in ("typed", "own"):
        return getattr(drive, what)(float(args[1]))
    if what == "carried":
        return drive.carried(float(args[1]))
    if what == "onward":
        return drive.onward(float(args[1]))
    if what in ("exit", "miss", "plan", "via", "levels", "axis", "added", "charging", "leave", "resumed", "arrival",
                "arrive", "near", "beyond", "noted", "replaced", "fewer", "fallen"):
        return getattr(drive, what)(*args[1:])
    raise SystemExit(__doc__)


if __name__ == "__main__":
    sys.exit(0 if main(sys.argv[1:]) else 1)
