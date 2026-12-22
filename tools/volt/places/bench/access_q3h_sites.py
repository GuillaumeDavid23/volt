"""Experimental q3h access table for a list of sites (study « destinations automobiles », corpus 7).

python3 access_q3h_sites.py SITES.tsv OSM.pkl PACKS_DIR IRVE_STATIONS.parquet CALIBRATION.json OSM_DATE OUT_DIR

Reads only the site list (id, lat, lon), the frozen OSM extract, the frozen q3h packs and the frozen calibration
(made on C6 only). Never reads any ground truth. Writes lot.tsv, lot_access.tsv, place_lot.tsv, charger.tsv
(PACK_FORMAT §4 bis). Every access here is derived from OpenStreetMap: provenance osm, licence ODbL-1.0, ODbL layer.
conf = calibrated rate of the candidate's bucket (0 when the bucket was never observed on C6). The pin is never
changed: a site without an access keeps its pin.
"""
import csv, json, math, os, pickle, sqlite3, sys

import duckdb

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.dirname(__file__))
from voltplaces import access as A  # noqa: E402
import topo_entrances as T  # noqa: E402
from access_calibration_build import topo_bucket  # noqa: E402

LICENSE = "ODbL-1.0"


def dist(a, b, c, e):
    k = math.pi / 180
    return 6371000 * math.hypot((e - b) * k * math.cos((a + c) / 2 * k), (c - a) * k)


def main():
    sites_tsv, pkl, packs, irve_pq, calib, osm_date, out = sys.argv[1:8]
    os.makedirs(out, exist_ok=True)
    cal = json.load(open(calib))["buckets"]

    def conf(bucket):
        b = cal.get(bucket)
        return (b["p"] if b and b["p"] is not None else 0.0), bucket

    sites = list(csv.DictReader(open(sites_tsv), delimiter="\t"))
    osm = pickle.load(open(pkl, "rb"))
    idx = A.Index(osm)
    topo = T.Topo(idx, osm["roads"])
    del osm
    irve = {r[0]: r[1:] for r in duckdb.sql(
        f"SELECT station, lat, lon, implantation, access_cond FROM '{irve_pq}'").fetchall()}
    links = {}
    for f in os.listdir(packs):
        if f.startswith("places-FR-") and f.endswith(".sqlite"):
            db = sqlite3.connect(f"file:{packs}/{f}?mode=ro", uri=True)
            for sid, st in db.execute("SELECT p.sid, c.station FROM charger_link c JOIN place p ON p.id = c.place"):
                links.setdefault(sid, []).append(st)
    lots, acc, plot, chg = {}, [], [], []
    for s in sites:
        sid, la, lo = s["id"], float(s["lat"]), float(s["lon"])
        n = 0
        for d, i in idx.parkings_near(la, lo)[:2]:
            pk = idx.parkings[i]
            lid = f"osm:w{pk['id']}"
            lots.setdefault(lid, dict(lid=lid, kind=pk.get("parking") or "surface", name=pk.get("name") or "",
                                      lat=round(pk["lat"], 7), lon=round(pk["lon"], 7), cap=pk.get("capacity") or "",
                                      height_max=pk.get("maxheight") or "", cond=pk.get("access") or "",
                                      src="osm", src_id=f"w{pk['id']}", src_date=osm_date, license=LICENSE))
            plot.append(dict(sid=sid, lid=lid, role="contient_lieu" if d == 0 else "proche", dist_m=round(d),
                             src="osm", license=LICENSE))
            for c in topo.entrances(i):
                dp = dist(la, lo, c["lat"], c["lon"])
                p, b = conf(topo_bucket(dp, c["restricted"]))
                n += 1
                acc.append(dict(sid=sid, aid=f"{sid}#{n}", lid=lid, lat=round(c["lat"], 7), lon=round(c["lon"], 7),
                                use="client_probable" if not c["restricted"] else "restreint", dir=c["dir"],
                                method="topologie", restrict="osm_access" if c["restricted"] else "",
                                src="osm", src_id=c["way"], src_date=osm_date, license=LICENSE, conf=p,
                                conf_bucket=b, dist_pin_m=round(dp)))
        for c in A.candidates(idx, {"lat": la, "lon": lo, "street": ""}):
            p, b = conf(f"osm_{c['kind']}_{c['conf']}")
            n += 1
            acc.append(dict(sid=sid, aid=f"{sid}#{n}", lid=f"osm:{c['way']}" if c["kind"] != "road" else "",
                            lat=round(c["lat"], 7), lon=round(c["lon"], 7), use="client_probable", dir="",
                            method=f"q3g_{c['kind']}", restrict="", src="osm", src_id=c["way"], src_date=osm_date,
                            license=LICENSE, conf=p, conf_bucket=b, dist_pin_m=round(dist(la, lo, c["lat"], c["lon"]))))
        stations = links.get(sid, []) + ([sid.split(":", 1)[1]] if sid.startswith("irve:") else [])
        for st in dict.fromkeys(stations):
            if st in irve:
                v = irve[st]
                chg.append(dict(irve_id=st, sid=sid, lat=v[0], lon=v[1], implantation=v[2], cond=v[3],
                                match="exacte", src="irve", license="Licence Ouverte 2.0"))
    for name, rows in (("lot", list(lots.values())), ("lot_access", acc), ("place_lot", plot), ("charger", chg)):
        with open(f"{out}/{name}.tsv", "w", newline="", encoding="utf-8") as f:
            if rows:
                w = csv.DictWriter(f, fieldnames=list(rows[0]), delimiter="\t")
                w.writeheader()
                w.writerows(rows)
    print({"sites": len(sites), "lots": len(lots), "accesses": len(acc), "place_lot": len(plot), "chargers": len(chg),
           "sites_with_access": len({a["sid"] for a in acc}),
           "accesses_conf_ge_0.8": sum(a["conf"] >= 0.8 for a in acc)})


if __name__ == "__main__":
    main()
