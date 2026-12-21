"""Extract from OSM extracts what the charger classification needs and the access pickle lacks.

python3 osm_barriers.py OUT.json file1.osm.pbf [...]
barrier nodes (lift_gate, gate, swing_gate, sliding_gate, toll_booth, entrance, bollard...), motorway service and
rest areas (centroid), charging stations with their access/fee tags. ODbL: measurement only.
"""
import json, sys
import osmium

BARRIERS = {"lift_gate", "gate", "swing_gate", "sliding_gate", "toll_booth", "barrier_board", "full-height_turnstile",
            "chain", "bollard", "entrance"}


class H(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.barriers, self.areas, self.chargers = [], [], []

    def node(self, n):
        t = n.tags
        b = t.get("barrier")
        if b in BARRIERS:
            self.barriers.append([n.location.lat, n.location.lon, b, t.get("access"), t.get("motor_vehicle")])
        if t.get("amenity") == "charging_station":
            self.chargers.append([n.location.lat, n.location.lon, t.get("access"), t.get("fee"), t.get("ref:EU:EVSE"),
                                  t.get("level"), t.get("location")])

    def area(self, a):
        t = a.tags
        if t.get("highway") in ("services", "rest_area"):
            try:
                ring = next(iter(a.outer_rings()))
                pts = [(p.lat, p.lon) for p in ring]
                self.areas.append([sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts),
                                   t.get("highway"), t.get("name"), pts])
            except Exception:  # noqa: BLE001 (broken multipolygon)
                pass


def main():
    out, files = sys.argv[1], sys.argv[2:]
    h = H()
    for f in files:
        h.apply_file(f, locations=True)
    json.dump({"barriers": h.barriers, "areas": h.areas, "chargers": h.chargers}, open(out, "w"))
    print(len(h.barriers), len(h.areas), len(h.chargers))


if __name__ == "__main__":
    main()
