#!/usr/bin/env python3
"""Second access campaign: destination quality of the arrivals computed by `volt_routing_bench --reach`.

  campaign2.py --runs o0.jsonl o1.jsonl ... --pins pins.tsv --context ctx.pkl --out DIR
               [--entrances corpus_entrances.tsv] [--label ours]

Input lines are the bench output in --reach_compass_m mode (one line per target,
"arrivals" = one route per start direction, with the projection on the road graph
and the last ~300 m driven). kind=pin lines route to the Places pin itself (what
Organic Maps does with a search result); other kinds are Places access candidates.

The arrival point is never assumed to be an entrance. Each arrival is checked
against OSM around it:
  - between arrival and pin: another car road (parallel road, opposite carriageway),
    a fence/wall/hedge/guard rail, a railway, a river or canal;
  - arrival road: motorway/trunk, access private/no/delivery, track/pedestrian;
  - last 300 m: barrier nodes (gate, bollard, lift gate...), private or delivery roads,
    driving against a oneway (should never happen; counted as a sanity check);
  - customer parking: when the place has an amenity=parking within 60 m, does the
    arrival reach it (inside or within 15 m)?
  - motorway or trunk within 60 m of the pin (informative).

Levels (exclusive, best first):
  verified  every direction arrives within 30 m of an entrance surveyed by hand, or
            drives in through a surveyed customer entrance and stops in the customer
            parking (an amenity=parking polygon; with --aisle_counts_as_parking, or a
            service=parking_aisle road) (corpus only); never when the place is beyond the opposite carriageway;
  probable  >= 3 of 4 directions arrive within 50 m of the pin, they agree
            (spread <= 60 m), and no arrival has a blocking finding;
  nearby    at least one direction arrives within 150 m (= "route atteignable");
  uncertain otherwise.
"""

import argparse
import collections
import csv
import json
import math
import os
import pickle

THRESHOLDS = (10, 25, 50, 100, 150)
FAST = {"motorway", "trunk", "motorway_link", "trunk_link"}
WEAK_ROADS = {"track", "pedestrian"}
NO_ACCESS = {"private", "no", "delivery", "agricultural", "forestry"}
BLOCKING_LINEAR = {"fence", "wall", "hedge", "guard_rail", "jersey_barrier", "retaining_wall", "city_wall"}
GATE_BARRIERS = {"gate", "lift_gate", "bollard", "swing_gate", "chain", "barrier_board", "block", "jersey_barrier",
                 "sliding_gate", "turnstile", "full-height_turnstile", "spikes", "kissing_gate", "debris"}
PARKING_CATEGORIES = ("food.supermarket", "shop.", "mobility.charging", "mobility.fuel", "food.fast_food",
                      "leisure.", "health.", "food.restaurant")
LAT0 = 50.3  # local metric frame for the pilot area; scale error < 2 % across 80/62
KX = 111320.0 * math.cos(math.radians(LAT0))
G = 50.0  # grid cell (m)


def set_lat0(lat):
    """Moves the local metric frame to latitude lat. Every Index built afterwards, and xy/dist, use it."""
    global LAT0, KX
    LAT0 = lat
    KX = 111320.0 * math.cos(math.radians(lat))


def dist_local(a, b):
    """Metres between two (lat, lon) points, scaled at their own latitude (any region)."""
    k = 111320.0 * math.cos(math.radians((a[0] + b[0]) / 2))
    return math.hypot((a[1] - b[1]) * k, (a[0] - b[0]) * 111320.0)


def xy(lat, lon):
    return lon * KX, lat * 111320.0


def dist(a, b):
    ax, ay = xy(*a)
    bx, by = xy(*b)
    return math.hypot(ax - bx, ay - by)


def seg_point_dist(p, a, b):
    vx, vy = b[0] - a[0], b[1] - a[1]
    wx, wy = p[0] - a[0], p[1] - a[1]
    L = vx * vx + vy * vy
    t = 0 if L == 0 else max(0.0, min(1.0, (wx * vx + wy * vy) / L))
    return math.hypot(wx - t * vx, wy - t * vy), t


def cross(p1, p2, q1, q2):
    def o(a, b, c):
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    d1, d2, d3, d4 = o(q1, q2, p1), o(q1, q2, p2), o(p1, p2, q1), o(p1, p2, q2)
    return (d1 > 0) != (d2 > 0) and (d3 > 0) != (d4 > 0)


class Index:
    """Segment grid over polylines (roads, linear features, parking rings), in local metres."""

    def __init__(self, items):
        self.items = items
        self.grid = collections.defaultdict(list)
        for i, it in enumerate(items):
            it["xy"] = [xy(*q) for q in it["pts"]]
            for k in range(len(it["xy"]) - 1):
                (x1, y1), (x2, y2) = it["xy"][k], it["xy"][k + 1]
                for cx in range(math.floor(min(x1, x2) / G), math.floor(max(x1, x2) / G) + 1):
                    for cy in range(math.floor(min(y1, y2) / G), math.floor(max(y1, y2) / G) + 1):
                        self.grid[(cx, cy)].append((i, k))

    def segs(self, x1, y1, x2, y2):
        out = set()
        for cx in range(math.floor(min(x1, x2) / G), math.floor(max(x1, x2) / G) + 1):
            for cy in range(math.floor(min(y1, y2) / G), math.floor(max(y1, y2) / G) + 1):
                out.update(self.grid.get((cx, cy), ()))
        return out

    def around(self, p, r):
        return self.segs(p[0] - r, p[1] - r, p[0] + r, p[1] + r)

    def closest(self, p, r, only=None):
        """(distance, item, segment index) of the nearest segment within r."""
        best = (1e18, None, -1)
        for i, k in self.around(p, r):
            it = self.items[i]
            if only is not None and not only(it):
                continue
            d, _ = seg_point_dist(p, it["xy"][k], it["xy"][k + 1])
            if d < best[0]:
                best = (d, it, k)
        return best

    def crossing(self, a, b):
        """Items whose geometry crosses segment a-b."""
        out = {}
        for i, k in self.segs(a[0], a[1], b[0], b[1]):
            it = self.items[i]
            if cross(a, b, it["xy"][k], it["xy"][k + 1]):
                out[i] = it
        return list(out.values())


def inside(poly, p):
    c = False
    for k in range(len(poly) - 1):
        (x1, y1), (x2, y2) = poly[k], poly[k + 1]
        if (y1 > p[1]) != (y2 > p[1]) and p[0] < (x2 - x1) * (p[1] - y1) / (y2 - y1 + 1e-12) + x1:
            c = not c
    return c


def no_access(tags):
    for k in ("motor_vehicle", "motorcar", "vehicle", "access"):
        if tags.get(k):
            return tags[k] in NO_ACCESS
    return False


class BandedChecker:
    """Checkers per 0.5 degree latitude band, each in a frame centred on its band (scale error < 0.5 %).

    The fixed pilot frame (LAT0 50.3) shrinks east-west distances by up to 16 % in southern France. Call
    `for_lat(lat)` before judging a place: it moves the frame to the band and returns that band's checker."""

    BAND = 0.5
    MARGIN = 0.05  # degrees of context kept beyond the band (about 5 km)

    def __init__(self, ctx):
        self.ctx = ctx
        self.cache = {}

    def for_lat(self, lat):
        b = round(lat / self.BAND)
        lo, hi = (b - 0.5) * self.BAND - self.MARGIN, (b + 0.5) * self.BAND + self.MARGIN
        set_lat0(b * self.BAND)
        if b not in self.cache:
            def keep(it):
                if "pts" in it:
                    return any(lo <= q[0] <= hi for q in it["pts"])
                return lo <= it["lat"] <= hi
            self.cache[b] = Checker({k: [dict(it) for it in v if keep(it)] for k, v in self.ctx.items()})
        return self.cache[b]


class Checker:
    # "followed": private, one-way and barrier findings only on the ways the route really follows (both ends of a
    # tail segment on the way, same direction). "nearby" (corpora 1-7): any way within 2 m of a tail segment's middle,
    # which also caught parallel bus lanes, crossing tracks and barriers of side ways.
    tail_match = "followed"

    def nearby_ways(self, T):
        out = []
        for i in range(len(T) - 1):
            dx, dy = T[i + 1][0] - T[i][0], T[i + 1][1] - T[i][1]
            if math.hypot(dx, dy) < 1:
                continue
            mid = ((T[i][0] + T[i + 1][0]) / 2, (T[i][1] + T[i + 1][1]) / 2)
            d, r, kk = self.roads.closest(mid, 5)
            if r and d <= 2:
                out.append((r, (i, kk)))
        return out

    def followed_ways(self, T, tol=3.0, cos_min=0.94):
        out = []
        for i in range(len(T) - 1):
            a, b = T[i], T[i + 1]
            dx, dy = b[0] - a[0], b[1] - a[1]
            L = math.hypot(dx, dy)
            if L < 1:
                continue
            mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
            best = None
            for ri, kk in self.roads.around(mid, L / 2 + tol):
                r = self.roads.items[ri]
                p, q = r["xy"][kk], r["xy"][kk + 1]
                ux, uy = q[0] - p[0], q[1] - p[1]
                lu = math.hypot(ux, uy)
                if lu < 0.5 or abs(ux * dx + uy * dy) / (lu * L) < cos_min:
                    continue
                d = max(min(seg_point_dist(a, r["xy"][k], r["xy"][k + 1])[0] for k in range(len(r["xy"]) - 1)),
                        min(seg_point_dist(b, r["xy"][k], r["xy"][k + 1])[0] for k in range(len(r["xy"]) - 1)),
                        seg_point_dist(mid, p, q)[0])
                if d <= tol and (best is None or d < best[0]):
                    best = (d, r, kk)
            if best:
                out.append((best[1], (i, best[2])))
        return out

    def __init__(self, ctx):
        self.roads = Index(ctx["roads"])
        self.linear = Index(ctx["linear"])
        self.parkings = Index(ctx["parkings"])
        self.barriers = collections.defaultdict(list)
        for b in ctx["barriers"]:
            b["xy"] = xy(b["lat"], b["lon"])
            self.barriers[(math.floor(b["xy"][0] / G), math.floor(b["xy"][1] / G))].append(b)

    def barriers_near(self, p, r):
        for cx in range(math.floor((p[0] - r) / G), math.floor((p[0] + r) / G) + 1):
            for cy in range(math.floor((p[1] - r) / G), math.floor((p[1] + r) / G) + 1):
                yield from self.barriers.get((cx, cy), ())

    def parking_dist(self, pk, p):
        if len(pk["xy"]) > 3 and inside(pk["xy"], p):
            return 0.0
        return min(seg_point_dist(p, pk["xy"][k], pk["xy"][k + 1])[0] for k in range(len(pk["xy"]) - 1))

    def place(self, pin):
        """Findings that depend on the place only."""
        P = xy(*pin)
        d_fast = self.roads.closest(P, 60, lambda r: r["tags"].get("highway") in FAST)[0]
        parks = {}
        for i, _ in self.parkings.around(P, 300):
            pk = self.parkings.items[i]
            if i not in parks and not no_access(pk["tags"]) and self.parking_dist(pk, P) <= 60:
                parks[i] = pk
        return {"fast_within_60m": d_fast <= 60, "parkings": list(parks.values())}

    def arrival(self, pin, arr, place):
        f = []
        P = xy(*pin)
        A = xy(*arr["proj"])
        d_road, road, _ = self.roads.closest(A, 10)
        rtags = road["tags"] if road and d_road < 5 else {}
        hw = rtags.get("highway") or arr.get("road")
        if hw in FAST or arr.get("road") in FAST:
            f.append("arrival_fast_road")
        if rtags and no_access(rtags):
            f.append("arrival_private_or_delivery")
        if hw in WEAK_ROADS:
            f.append("arrival_track_or_pedestrian")
        # Between the arrival and the place.
        if math.hypot(A[0] - P[0], A[1] - P[1]) > 3:
            for r in self.roads.crossing(A, P):
                if r is road or r["tags"].get("highway") in WEAK_ROADS:
                    continue
                if any(math.hypot(q[0] - A[0], q[1] - A[1]) < 3 for q in r["xy"]):
                    continue  # touches the arrival point: a junction, not an obstacle
                if road and r["tags"].get("oneway") in ("yes", "-1") and rtags.get("oneway") in ("yes", "-1"):
                    f.append("crosses_opposite_carriageway")
                else:
                    f.append("crosses_other_road")
                break
            kinds = {ln["kind"] for ln in self.linear.crossing(A, P)}
            if kinds & BLOCKING_LINEAR:
                f.append("crosses_fence_or_wall")
            if "railway" in kinds:
                f.append("crosses_railway")
            if "waterway" in kinds:
                f.append("crosses_waterway")
        # Last metres driven.
        T = [xy(*q) for q in arr.get("tail") or []]
        followed = self.followed_ways(T) if self.tail_match == "followed" else None
        seen = set()
        for b in self.barriers_near(A, 320):
            kind = b["tags"].get("barrier")
            if kind not in GATE_BARRIERS or b["id"] in seen:
                continue
            if followed is not None:
                # Only a barrier node of a way the route follows (not one on a side way or a footpath nearby).
                on_route = any(b["id"] in (r.get("nodes") or ()) for r, _ in followed) and \
                    any(seg_point_dist(b["xy"], T[i], T[i + 1])[0] < 2 for i in range(len(T) - 1))
            else:
                on_route = any(seg_point_dist(b["xy"], T[i], T[i + 1])[0] < 2 for i in range(len(T) - 1))
            if on_route:
                seen.add(b["id"])
                open_ = b["tags"].get("access") in ("yes", "customers", "permissive", "destination") or \
                    b["tags"].get("motor_vehicle") in ("yes", "customers", "permissive", "destination")
                f.append("tail_open_gate" if open_ else "tail_barrier_" + kind)
        wrong_way = private_tail = False
        steps = followed if followed is not None else self.nearby_ways(T)
        for r, (i, kk) in steps:
            dx, dy = T[i + 1][0] - T[i][0], T[i + 1][1] - T[i][1]
            if no_access(r["tags"]):
                private_tail = True
            ow = r["tags"].get("oneway")
            if ow in ("yes", "-1") or (r["tags"].get("junction") == "roundabout" and ow != "no"):
                (x1, y1), (x2, y2) = r["xy"][kk], r["xy"][kk + 1]
                dot = (x2 - x1) * dx + (y2 - y1) * dy
                if (dot < 0) == (ow != "-1"):
                    wrong_way = True
        if private_tail:
            f.append("tail_private_or_delivery")
        if wrong_way:
            f.append("tail_against_oneway")
        # Customer parking.
        if place["parkings"]:
            ok = any(self.parking_dist(pk, A) <= 15 for pk in place["parkings"])
            f.append("parking_reached" if ok else "parking_not_reached")
        return f


BLOCKING = {"arrival_fast_road", "arrival_private_or_delivery", "arrival_track_or_pedestrian",
            "crosses_opposite_carriageway", "crosses_other_road", "crosses_fence_or_wall", "crosses_railway",
            "crosses_waterway", "tail_private_or_delivery", "tail_against_oneway", "parking_not_reached"}


def blocking(findings):
    return [x for x in findings if x in BLOCKING or x.startswith("tail_barrier_")]


def load_pins(path):
    pins, alias = {}, {}
    for r in csv.DictReader(open(path), delimiter="\t"):
        pins[r["id"]] = (float(r["lat"]), float(r["lon"]), r.get("name", ""))
        for o in (r.get("old_ids") or "").split(","):
            if o:
                alias[o] = r["id"]
    return pins, alias


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--runs", nargs="+", required=True)
    ap.add_argument("--pins", required=True)
    ap.add_argument("--context", required=True)
    ap.add_argument("--entrances")
    ap.add_argument("--out", required=True)
    ap.add_argument("--label", default="ours")
    ap.add_argument("--aisle_counts_as_parking", action="store_true",
                    help="criterion v2: after a surveyed customer entrance, stopping on an OSM parking aisle counts as "
                         "in the customer parking even without an amenity=parking polygon (default: polygon required)")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    pins, alias = load_pins(a.pins)
    chk = Checker(pickle.load(open(a.context, "rb")))
    entrances = collections.defaultdict(list)
    status = {}
    if a.entrances:
        for r in csv.DictReader(open(a.entrances), delimiter="\t"):
            if r["lat"]:
                entrances[r["id"]].append((r["kind"], (float(r["lat"]), float(r["lon"]))))
            else:
                status[r["id"]] = r["kind"]

    rows = []
    for path in a.runs:
        for line in open(path):
            try:
                rows.append(json.loads(line))
            except json.JSONDecodeError:
                continue

    places = {}
    out = open(os.path.join(a.out, f"arrivals-{a.label}.tsv"), "w")
    out.write("id\tkind\trank\tcategory\tfrom\tstatus\troad\tcand_snap_m\tpin_to_arrival_m\t"
              "arrival_lat\tarrival_lon\tentrance_m\tfindings\n")
    for r in rows:
        pid = alias.get(r["id"], r["id"])
        if pid not in pins:
            continue
        pin = pins[pid][:2]
        if pid not in places:
            places[pid] = {"category": r.get("category", ""), "ctx": chk.place(pin), "targets": []}
        pl = places[pid]
        arrs = []
        for arr in r.get("arrivals", []):
            item = {"status": arr.get("status"), "road": arr.get("road", "")}
            if arr.get("status") == "Ok" and arr.get("proj"):
                item["pin_m"] = dist(pin, arr["proj"])
                item["snap_m"] = arr.get("snap_m")
                item["findings"] = chk.arrival(pin, arr, pl["ctx"])
                item["proj"] = arr["proj"]
                ent = [dist(arr["proj"], e) for k, e in entrances.get(pid, []) if k in ("client", "client?", "urbain")]
                item["entrance_m"] = min(ent) if ent else None
                # Drove in through a surveyed customer entrance and stopped in the customer parking.
                T = [xy(*q) for q in arr.get("tail") or []]
                through = any(seg_point_dist(xy(*e), T[i], T[i + 1])[0] <= 15
                              for k, e in entrances.get(pid, []) if k in ("client", "client?")
                              for i in range(len(T) - 1))
                in_site = "parking_reached" in item["findings"] or (
                    a.aisle_counts_as_parking and arr.get("road") == "service-parking_aisle")
                item["entrance_ok"] = bool(ent) and "crosses_opposite_carriageway" not in item["findings"] and (
                    min(ent) <= 30 or (through and in_site))
            arrs.append(item)
            out.write("\t".join(str(x) for x in (
                pid, r.get("kind"), r.get("rank"), pl["category"], ",".join(f"{c:.5f}" for c in arr.get("from", [])),
                item["status"], item["road"], "" if item.get("snap_m") is None else f"{item['snap_m']:.1f}",
                "" if "pin_m" not in item else f"{item['pin_m']:.1f}",
                *(arr["proj"] if item.get("proj") else ("", "")),
                "" if item.get("entrance_m") is None else f"{item['entrance_m']:.1f}",
                ",".join(item.get("findings", [])))) + "\n")
        pl["targets"].append({"kind": r.get("kind"), "rank": int(r.get("rank") or 0), "arrivals": arrs})
    out.close()

    def level(arrs, pid):
        ok = [x for x in arrs if "pin_m" in x]
        if pid in entrances and len(ok) >= 3 and all(x["entrance_ok"] for x in ok):
            return "verified"
        good = [x for x in ok if x["pin_m"] <= 50 and not blocking(x["findings"])]
        spread = max((dist(x["proj"], y["proj"]) for x in good for y in good), default=0)
        if len(good) >= 3 and len(good) == len(ok) and spread <= 60:
            return "probable"
        if any(x["pin_m"] <= 150 for x in ok):
            return "nearby"
        return "uncertain"

    def best_candidate(pl):
        cands = sorted([t for t in pl["targets"] if t["kind"] != "pin"], key=lambda t: t["rank"])
        return cands[0] if cands else None

    summary = {"label": a.label, "places": len(places), "modes": {}}
    per_place = open(os.path.join(a.out, f"places-{a.label}.tsv"), "w")
    per_place.write("id\tname\tcategory\tmode\tlevel\tok_dirs\tbest_pin_m\tworst_pin_m\tspread_m\t"
                    "entrance_best_m\tentrance_worst_m\tentrance_ok_dirs\tfindings\n")
    for mode in ("pin", "candidate"):
        lv = collections.Counter()
        thr_best = collections.Counter()
        thr_all = collections.Counter()
        thr_snap = collections.Counter()
        finds = collections.Counter()
        finds_places = collections.Counter()
        n = 0
        cat_lv = collections.defaultdict(collections.Counter)
        dirs_agree = 0
        corpus = collections.Counter()
        for pid, pl in sorted(places.items()):
            t = next((x for x in pl["targets"] if x["kind"] == "pin"), None) if mode == "pin" else best_candidate(pl)
            if not t:
                continue
            n += 1
            ok = [x for x in t["arrivals"] if "pin_m" in x]
            L = level(t["arrivals"], pid)
            lv[L] += 1
            cat_lv[pl["category"].split(".")[0]][L] += 1
            if ok:
                best = min(x["pin_m"] for x in ok)
                worst = max(x["pin_m"] for x in ok)
                spread = max(dist(x["proj"], y["proj"]) for x in ok for y in ok)
                dirs_agree += spread <= 25
                for th in THRESHOLDS:
                    thr_best[th] += best <= th
                    thr_all[th] += worst <= th and len(ok) == len(t["arrivals"])
                    thr_snap[th] += min(x["snap_m"] for x in ok) <= th
            else:
                best = worst = spread = None
            fs = collections.Counter(f for x in ok for f in x["findings"])
            for f_, c in fs.items():
                finds[f_] += c
                finds_places[f_] += 1
            if pl["ctx"]["fast_within_60m"]:
                finds_places["place_fast_road_within_60m"] += 1
            ent = [x["entrance_m"] for x in ok if x.get("entrance_m") is not None]
            if pid in entrances or pid in status:
                corpus["sites"] += 1
                corpus["level_" + L] += 1
                if pid in status and not entrances.get(pid):
                    corpus["status_" + status[pid]] += 1
                elif ent:
                    corpus["surveyed"] += 1
                    good = sum(x["entrance_ok"] for x in ok)
                    corpus["any_dir_at_entrance"] += good > 0
                    corpus["all_dirs_at_entrance"] += good == len(t["arrivals"])
                    auto = "probable" if L in ("verified", "probable") and all(
                        x["pin_m"] <= 50 and not blocking(x["findings"]) for x in ok) else L
                    # How the automatic rule (without the survey) compares with the survey.
                    if auto == "probable":
                        corpus["auto_probable"] += 1
                        corpus["auto_probable_and_verified"] += all(x["entrance_ok"] for x in ok)
                    elif auto == "nearby":
                        corpus["auto_nearby"] += 1
                        corpus["auto_nearby_but_wrong"] += not all(x["entrance_ok"] for x in ok)
            per_place.write("\t".join(str(x) for x in (
                pid, pins[pid][2], pl["category"], mode, L, f"{len(ok)}/{len(t['arrivals'])}",
                "" if best is None else f"{best:.1f}", "" if worst is None else f"{worst:.1f}",
                "" if spread is None else f"{spread:.1f}", f"{min(ent):.1f}" if ent else "",
                f"{max(ent):.1f}" if ent else "", sum(bool(x.get("entrance_ok")) for x in ok) if ent else "",
                ",".join(sorted(fs)))) + "\n")
        pct = (lambda c: round(100.0 * c / n, 1)) if n else (lambda c: 0)
        summary["modes"][mode] = {
            "places": n,
            "levels": {k: [lv[k], pct(lv[k])] for k in ("verified", "probable", "nearby", "uncertain")},
            "best_direction_pin_to_arrival_le": {th: pct(thr_best[th]) for th in THRESHOLDS},
            "all_directions_pin_to_arrival_le": {th: pct(thr_all[th]) for th in THRESHOLDS},
            "target_to_road_snap_le": {th: pct(thr_snap[th]) for th in THRESHOLDS},
            "directions_agree_25m": pct(dirs_agree),
            "findings_places": {k: [v, pct(v)] for k, v in finds_places.most_common()},
            "levels_by_category": {c: dict(v) for c, v in sorted(cat_lv.items())},
            "corpus": dict(corpus),
        }
    per_place.close()
    json.dump(summary, open(os.path.join(a.out, f"summary-{a.label}.json"), "w"), indent=1, ensure_ascii=False)
    print(json.dumps(summary, indent=1, ensure_ascii=False))


if __name__ == "__main__":
    main()
