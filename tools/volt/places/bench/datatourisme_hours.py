"""Measures what DATAtourisme weekly opening hours would add (study, not wired in the build).
Input: N-Triples lines kept from datatourisme.nt.zip (see SOURCES.md), the geo lines, and the packs.
Only specifications valid today (validFrom <= day <= validThrough, or open-ended) with a day of week, opens and
closes count. A place gets hours only if every day listed is consistent; nothing is guessed."""
import argparse
import glob
import math
import os
import re
import sqlite3
import sys
from collections import Counter, defaultdict

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from voltplaces.text import name_similarity  # noqa: E402

S = "http://schema.org/"
LINE = re.compile(r'^<([^>]+)> <([^>]+)> (?:<([^>]+)>|"((?:[^"\\]|\\.)*)"(?:@(\w+)|\^\^<[^>]+>)?) \.$')
DAYS = {"Monday": 0, "Tuesday": 1, "Wednesday": 2, "Thursday": 3, "Friday": 4, "Saturday": 5, "Sunday": 6}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("sel")
    ap.add_argument("geo")
    ap.add_argument("packs")
    ap.add_argument("--deps", default="80,62")
    ap.add_argument("--day", default="2026-12-20")
    a = ap.parse_args()
    deps = tuple(a.deps.split(","))
    loc, addr, cp, label, spec_of, geo_of, lat, lon, typ = {}, {}, {}, {}, defaultdict(list), {}, {}, {}, defaultdict(set)
    spec = defaultdict(dict)
    spec_days = defaultdict(list)
    for path in (a.sel, a.geo):
        for line in open(path, encoding="utf-8"):
            m = LINE.match(line.strip())
            if not m:
                continue
            s, p, o_iri, o_lit, lang = m.groups()
            o = o_iri or o_lit
            if p.endswith("core#isLocatedAt"):
                loc[s] = o
            elif p == S + "address":
                addr[s] = o
            elif p == S + "postalCode":
                cp[s] = o
            elif p == "http://www.w3.org/2000/01/rdf-schema#label" and (lang in (None, "fr")):
                label.setdefault(s, o)
            elif p == S + "openingHoursSpecification":
                spec_of[s].append(o)
            elif p == S + "geo":
                geo_of[s] = o
            elif p == S + "latitude":
                lat[s] = float(o)
            elif p == S + "longitude":
                lon[s] = float(o)
            elif p == S + "dayOfWeek":
                spec_days[s].append(o.rsplit("/", 1)[-1])
            elif p in (S + "opens", S + "closes", S + "validFrom", S + "validThrough"):
                spec[s][p[len(S):]] = o
            elif p.endswith("22-rdf-syntax-ns#type") and "datatourisme.fr/ontology/core#" in o:
                typ[s].add(o.rsplit("#", 1)[1])
    objs, stats = [], Counter()
    for obj, place in loc.items():
        c = cp.get(addr.get(place, ""), "")
        if not c.startswith(deps):
            continue
        stats["objects"] += 1
        g = geo_of.get(place)
        if g not in lat:
            continue
        specs = spec_of.get(place, []) + spec_of.get(obj, [])
        if specs:
            stats["with_spec"] += 1
        per_day, ok = defaultdict(set), True
        for sp in specs:
            d = spec[sp]
            if d.get("validThrough", "9999")[:10] < a.day or d.get("validFrom", "0000")[:10] > a.day:
                continue
            if not spec_days.get(sp) or not d.get("opens") or not d.get("closes"):
                continue
            for day in spec_days[sp]:
                if day in DAYS:
                    per_day[DAYS[day]].add(f"{d['opens'][:5]}-{d['closes'][:5]}")
        if per_day:
            stats["valid_today_weekly"] += 1
        objs.append((obj, label.get(obj, ""), lat[g], lon[g], bool(per_day), typ.get(obj, set())))
    # Match to the packs: same name (>= 0.85) within 150 m.
    places = []
    for core in glob.glob(os.path.join(a.packs, "places-FR-*.sqlite")):
        c = sqlite3.connect(core)
        c.execute("attach ? as osm", (core.replace("places-FR", "places-osm-FR"),))
        osm_h = {s for (s,) in c.execute("select sid from osm.attr where key='opening_hours'")}
        places += [(sid, n, la, lo, cat, bool(h) or sid in osm_h) for sid, n, la, lo, cat, h in
                   c.execute("select sid, name, lat, lon, cat, hours from place")]
    grid = defaultdict(list)
    for p in places:
        grid[(int(p[2] / 0.002), int(p[3] / 0.002))].append(p)
    gain, matched = Counter(), Counter()
    for obj, name, la, lo, has, types in objs:
        best = None
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for p in grid.get((int(la / 0.002) + dy, int(lo / 0.002) + dx), []):
                    d = math.hypot((p[2] - la) * 111320, (p[3] - lo) * 111320 * math.cos(math.radians(la)))
                    if d <= 150 and name and name_similarity(name, p[1]) >= 0.85:
                        best = p
        if best:
            matched[best[4].split(".")[0]] += 1
            if has and not best[5]:
                gain[best[4]] += 1
    print(dict(stats))
    print("rapprochés par groupe :", dict(matched))
    print("lieux du pack qui gagneraient des horaires :", sum(gain.values()), gain.most_common(15))


if __name__ == "__main__":
    main()
