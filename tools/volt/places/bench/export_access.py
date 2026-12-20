"""Export the car access candidates of the packs as a TSV for the Maps reach bench
(tools/volt/maps_pipeline/regression/reach_places.py): id, category, dept, kind, rank, confidence, lat, lon.
Kinds: parking_entrance -> entrance, parking -> edge (car park outline), road -> road (nearest drivable way).
These are candidates only: nothing here says that a car can actually get in."""
import argparse
import glob
import os
import sqlite3

KIND = {"parking_entrance": "entrance", "parking": "edge", "road": "road"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("packs")
    ap.add_argument("out")
    a = ap.parse_args()
    n = 0
    with open(a.out, "w") as f:
        f.write("id\tcategory\tdept\tkind\trank\tconfidence\tlat\tlon\n")
        for osm in sorted(glob.glob(os.path.join(a.packs, "places-osm-FR-*.sqlite"))):
            dep = osm.rsplit("-", 1)[1].split(".")[0]
            core = osm.replace("places-osm-", "places-")
            c = sqlite3.connect(osm)
            c.execute("attach ? as core", (core,))
            cat = dict(c.execute("select sid, cat from core.place"))
            cat.update(c.execute("select sid, cat from main.place"))
            rows = c.execute("select sid, kind, conf, lat, lon from access order by sid, conf desc, rowid")
            last, rank = None, 0
            for sid, kind, conf, lat, lon in rows:
                rank = rank + 1 if sid == last else 1
                last = sid
                f.write(f"{sid}\t{cat.get(sid) or ''}\t{dep}\t{KIND.get(kind, kind)}\t{rank}\t{conf:.2f}\t{lat:.7f}\t{lon:.7f}\n")
                n += 1
    print(n, "candidates ->", a.out)


if __name__ == "__main__":
    main()
