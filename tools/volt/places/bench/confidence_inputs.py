"""Per-sid inputs of the destination confidence score. Usage: confidence_inputs.py PACKS WORK REGISTRY_DIR ZONES OUT.tsv"""
"""Per-sid confidence inputs for the destinations study: sources, agreement of source positions, pin, OSM checks."""
import sqlite3, sys, math, json, duckdb
from collections import defaultdict
packs, work, regdir, zones, out = sys.argv[1:6]
def dist(a, b, c, d): return math.hypot((c - a) * 111320, (d - b) * 111320 * math.cos(math.radians(a)))
con = duckdb.connect()
pos = {}
for n in ("overture", "sirene", "fuel", "annuaire"):
    try:
        for k, la, lo in con.execute(f"SELECT src_id, lat, lon FROM '{work}/obs_{n}.parquet' WHERE lat IS NOT NULL").fetchall():
            pos[k] = (la, lo, n)
    except duckdb.Error:
        pass
irve = {r[0]: r[1:] for r in con.execute(f"SELECT station, access_cond, implantation, opening FROM '{work}/irve_stations.parquet'").fetchall()}
f = open(out, "w", encoding="utf-8")
f.write("# Entrées du score de confiance par lieu (fil Places, 21/12). spread_m = écart max entre les positions des sources\n"
        "# du lieu (sources géolocalisées seulement) ; n_pos = nombre de sources géolocalisées ; pin = précision du pin ;\n"
        "# pin_check / pin_on_road = contrôles géométriques OSM (couche ODbL) ; irve_* = flux IRVE des stations liées.\n")
f.write("sid\tcat\tsources\tn_src\tn_pos\tspread_m\tpin\tpin_check\tpin_on_road\tirve_station\tirve_access_cond\tirve_implantation\tirve_opening\n")
for z in zones.split(","):
    core = sqlite3.connect(f"{packs}/places-{z}.sqlite")
    lay = sqlite3.connect(f"{packs}/places-osm-{z}.sqlite")
    reg = sqlite3.connect(f"file:{regdir}/registry-{z}.sqlite?mode=ro", uri=True)
    keys = defaultdict(list)
    for k, v in reg.execute("SELECT src_key, vid FROM key"):
        keys[v].append(k)
    attr = defaultdict(dict)
    for db in (core, lay):
        for s, k, v in db.execute("SELECT sid, key, value FROM attr WHERE key IN ('pin','pin_check','pin_on_road')"):
            attr[s][k] = v
    links = defaultdict(list)
    for s, st in core.execute("SELECT p.sid, c.station FROM charger_link c JOIN place p ON p.id = c.place"):
        links[s].append(st)
    for pid, sid, cat, srcs, lat, lon in core.execute("SELECT id, sid, cat, sources, lat, lon FROM place"):
        ps = [pos[k] for k in keys.get(sid, []) if k in pos]
        spread = max((dist(a[0], a[1], b[0], b[1]) for i, a in enumerate(ps) for b in ps[i + 1:]), default=0)
        n_src = core.execute("SELECT count(DISTINCT src) FROM source WHERE place = ?", (pid,)).fetchone()[0]
        st = links.get(sid, [])
        ir = [irve.get(x) for x in st if x in irve]
        a = attr.get(sid, {})
        f.write("\t".join(map(str, [sid, cat, srcs or "", n_src, len(ps), round(spread), a.get("pin", ""), a.get("pin_check", ""),
                a.get("pin_on_road", ""), ",".join(st), "|".join(str(x[0] or "") for x in ir), "|".join(str(x[1] or "") for x in ir),
                "|".join(str(x[2] or "") for x in ir)])) + "\n")
