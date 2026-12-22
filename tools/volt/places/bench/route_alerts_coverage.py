"""Coverage of on-route alert data along motorways (study « alertes intelligentes sur le trajet », 22/12).

python3 route_alerts_coverage.py [--stops=STOPS.tsv] OUT.json FUEL_FLUX.json IRVE.csv REFS file.osm.pbf [...]
--stops writes every stop placed on a stretch (one line per source object, provisional area group within 400 m).
REFS: comma list of motorway refs (A16,A1,BP for the Paris périphérique).
For each ref, chains the one-way carriageways into directed stretches, then places on them, by nearest carriageway
within 300 m: fuel stations of the prix-carburants flux (pop A = declared on a motorway), IRVE stations (max power,
CCS), OSM services and rest areas, toilets. Reports per stretch the length, the counts and the largest gap between two
consecutive opportunities. The side comes from the nearest carriageway: a geometric approximation, the routing graph
of Maps is the reference for the real side and access. Nothing here is real-time.
"""
import collections, csv, json, math, sys

import osmium

R = 6371000.0


def xy(lat, lon, lat0):
    k = math.pi / 180
    return lon * k * R * math.cos(lat0 * k), lat * k * R


class H(osmium.SimpleHandler):
    def __init__(self, refs):
        super().__init__()
        self.refs = refs
        self.ways = []  # (ref, [(lat, lon)])
        self.poi = []  # (kind, lat, lon, tags)
        self.seen = set()  # extracts overlap at department borders

    def _ref(self, t):
        rs = [x.strip().replace(" ", "") for x in t.get("ref", "").split(";")]
        if t.get("name", "").lower().startswith("boulevard périphérique") or t.get("ref") == "BP":
            rs.append("BP")
        return [r for r in rs if r in self.refs]

    def way(self, w):
        if ("w", w.id) in self.seen:
            return
        self.seen.add(("w", w.id))
        t = w.tags
        hw = t.get("highway")
        if hw == "motorway" or (hw in ("trunk", "primary") and t.get("ref") == "BP") or \
                (hw in ("motorway", "trunk") and t.get("name", "").lower().startswith("boulevard périphérique")):
            rs = self._ref(t)
            if rs:
                try:
                    pts = [(n.lat, n.lon) for n in w.nodes]
                except osmium.InvalidLocationError:
                    return
                oneway = t.get("oneway") in ("yes", "1") or hw == "motorway" and t.get("oneway") != "no"
                for r in rs:
                    self.ways.append((r, [n.ref for n in w.nodes], pts, oneway))
        if hw in ("services", "rest_area") or t.get("amenity") in ("fuel", "charging_station", "toilets"):
            try:
                ls = [(n.lat, n.lon) for n in w.nodes]
            except osmium.InvalidLocationError:
                return
            la = sum(p[0] for p in ls) / len(ls); lo = sum(p[1] for p in ls) / len(ls)
            self.poi.append((hw if hw in ("services", "rest_area") else t["amenity"], la, lo, dict(t)))

    def node(self, n):
        t = n.tags
        k = t.get("highway") if t.get("highway") in ("services", "rest_area") else t.get("amenity")
        if k in ("services", "rest_area", "fuel", "charging_station", "toilets") and ("n", n.id) not in self.seen:
            self.seen.add(("n", n.id))
            self.poi.append((k, n.location.lat, n.location.lon, dict(t)))


def chains(ways):
    """Directed stretches: one-way carriageways linked end node -> start node."""
    start = collections.defaultdict(list)
    ends = set()
    for i, (_, nodes, _, _) in enumerate(ways):
        start[nodes[0]].append(i)
        ends.add(nodes[-1])
    used, out = set(), []
    order = [i for i, w in enumerate(ways) if w[1][0] not in ends] + list(range(len(ways)))
    for i in order:
        if i in used:
            continue
        pts = []
        while i is not None and i not in used:
            used.add(i)
            p = ways[i][2]
            pts.extend(p if not pts else p[1:])
            nxt = [j for j in start[ways[i][1][-1]] if j not in used]
            i = nxt[0] if nxt else None
        if len(pts) > 1:
            out.append(pts)
    return out


def main():
    stops_p = sys.argv.pop(1)[8:] if sys.argv[1].startswith("--stops=") else None
    out_p, fuel_p, irve_p, refs = sys.argv[1:5]
    refs = refs.split(",")
    h = H(set(refs))
    for f in sys.argv[5:]:
        h.apply_file(f, locations=True, idx="flex_mem")
    lat0 = 50.0
    poi = [("osm_" + k, la, lo, t) for k, la, lo, t in h.poi]
    for s in json.load(open(fuel_p)):
        g = s.get("geom") or {}
        if g.get("lat"):
            sv = json.loads(s["services"]).get("service", []) if s.get("services") else []
            sv = [sv] if isinstance(sv, str) else sv
            poi.append(("fuel_" + s.get("pop", "R"), g["lat"], g["lon"], {"id": s["id"], "services": sv,
                        "h24": "automate-24-24" in (s.get("horaires") or "") and '"1"' in (s.get("horaires") or "")}))
    st = {}
    for r in csv.DictReader(open(irve_p, encoding="utf-8")):
        i = r["id_station_itinerance"]
        try:
            la, lo = float(r["consolidated_latitude"]), float(r["consolidated_longitude"])
            p = float(r["puissance_nominale"] or 0)
        except ValueError:
            continue
        p = p / 1000 if p > 1000 else p
        e = st.setdefault(i, {"lat": la, "lon": lo, "kw": 0, "ccs": False, "imp": r["implantation_station"],
                              "acc": r["condition_acces"], "pdc": 0})
        e["kw"] = max(e["kw"], p); e["pdc"] += 1
        e["ccs"] |= r["prise_type_combo_ccs"].lower() in ("true", "1", "vrai")
    for i, e in st.items():
        poi.append(("irve", e["lat"], e["lon"], dict(e, id=i)))
    res = {}
    stops = []
    for ref in refs:
        ws = [w for w in h.ways if w[0] == ref and w[3]]
        cs = chains(ws)
        segs = []  # (chain, cumulative start, x1, y1, x2, y2)
        grid = collections.defaultdict(list)
        lens = []
        for ci, pts in enumerate(cs):
            acc = 0.0
            P = [xy(a, b, lat0) for a, b in pts]
            for (x1, y1), (x2, y2) in zip(P, P[1:]):
                l = math.hypot(x2 - x1, y2 - y1)
                si = len(segs); segs.append((ci, acc, x1, y1, x2, y2, l)); acc += l
                for gx in range(int(min(x1, x2) // 500) - 1, int(max(x1, x2) // 500) + 2):
                    for gy in range(int(min(y1, y2) // 500) - 1, int(max(y1, y2) // 500) + 2):
                        grid[(gx, gy)].append(si)
            lens.append(acc)
        keep = [i for i, l in enumerate(lens) if l >= 5000]  # stretches shorter than 5 km: ramps, gaps in mapping
        on = collections.defaultdict(list)  # chain -> [(chainage, kind, tags)]
        for k, la, lo, t in poi:
            x, y = xy(la, lo, lat0)
            best = None
            for si in set(grid.get((int(x // 500), int(y // 500)), ())):
                ci, a0, x1, y1, x2, y2, l = segs[si]
                u = 0 if l == 0 else max(0, min(1, ((x - x1) * (x2 - x1) + (y - y1) * (y2 - y1)) / (l * l)))
                d = math.hypot(x - (x1 + u * (x2 - x1)), y - (y1 + u * (y2 - y1)))
                if best is None or d < best[0]:
                    best = (d, ci, a0 + u * l)
            if best and best[0] <= 300 and best[1] in keep:
                on[best[1]].append((best[2], k, t, round(best[0]), la, lo))
        stretches = []
        for ci in keep:
            L = lens[ci]; v = sorted(on[ci], key=lambda x: x[0])
            g, last = 0, None
            for km, k, t, dm, la, lo in v:
                if last is None or km - last > 400:
                    g += 1
                last = km
                stops.append([ref, f"{ref}-s{keep.index(ci) + 1}-g{g}", round(km / 1000, 2), k, t.get("id", ""), round(la, 6), round(lo, 6),
                              t.get("name", t.get("brand", "")), dm, ";".join(t.get("services", [])) if "services" in t
                              else "", t.get("kw", ""), t.get("ccs", ""), t.get("acc", "")])

            def gap(sel):
                c = sorted({round(x[0] / 1000, 1) for x in v if sel(x)})
                g = [b - a for a, b in zip(c, c[1:])]
                return {"n": len(c), "max_gap_km": round(max(g), 1) if g else None,
                        "start_km": c[0] if c else None, "end_gap_km": round(L / 1000 - c[-1], 1) if c else None}
            fuel = lambda x: x[1].startswith("fuel_")  # noqa: E731
            stretches.append({
                "length_km": round(L / 1000, 1),
                "fuel": gap(fuel),
                "fuel_on_motorway_declared": gap(lambda x: x[1] == "fuel_A"),
                "fuel_with_toilets": gap(lambda x: fuel(x) and any("Toilettes" in s for s in x[2]["services"])),
                "fuel_with_food": gap(lambda x: fuel(x) and any("Restauration" in s for s in x[2]["services"])),
                "irve_any": gap(lambda x: x[1] == "irve"),
                "irve_ge_50kw_ccs": gap(lambda x: x[1] == "irve" and x[2]["kw"] >= 50 and x[2]["ccs"]),
                "irve_ge_150kw_ccs": gap(lambda x: x[1] == "irve" and x[2]["kw"] >= 150 and x[2]["ccs"]),
                "osm_services": gap(lambda x: x[1] == "osm_services"),
                "osm_rest_area": gap(lambda x: x[1] == "osm_rest_area"),
                "osm_toilets": gap(lambda x: x[1] == "osm_toilets"),
            })
        res[ref] = {"ways": len(ws), "stretches_ge_5km": len(keep), "km": round(sum(lens[i] for i in keep) / 1000),
                    "stretches": sorted(stretches, key=lambda s: -s["length_km"])}
    json.dump(res, open(out_p, "w"), ensure_ascii=False, indent=1)
    if stops_p:
        with open(stops_p, "w", encoding="utf-8") as f:
            f.write("axis\tgroup\tkm\tkind\tsource_id\tlat\tlon\tname\tdist_carriageway_m\tservices\tkw\tccs\taccess_cond\n")
            for r in stops:
                f.write("\t".join(str(x).replace("\t", " ") for x in r) + "\n")
    for ref, r in res.items():
        print(ref, r["km"], "km", r["stretches_ge_5km"], "tronçons")
        for s in r["stretches"][:2]:
            print("  ", s["length_km"], {k: (v["n"], v["max_gap_km"]) for k, v in s.items() if isinstance(v, dict)})


if __name__ == "__main__":
    main()
