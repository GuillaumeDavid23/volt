"""Car access points (ODbL: computed from OpenStreetMap, stored only in the places-osm file).

For each place, up to 3 candidates, best first:
  parking_entrance  an amenity=parking_entrance node of a public/customer car park serving the place      conf 0.9
  parking           the edge of that car park closest to a public road (no entrance node mapped)            conf 0.7
  road              closest point of a public drivable road, +0.2 if the road carries the address street   conf 0.4-0.6
Excluded roads: motorways and trunk roads (and their links), access=private/no/delivery/forestry/agricultural,
motor_vehicle=no, service=parking_aisle/emergency_access, drive-through lanes. Notes record oneway and dual
carriageways, so the router can choose the candidate reachable from the driver's direction. When there is no
candidate the place pin is the fallback (conf 0.2), as before; the app must treat it as approximate.
"""
from __future__ import annotations

import math
from collections import defaultdict

from .text import fold

CELL = 0.002
_BAD_HW = {"motorway", "motorway_link", "trunk", "trunk_link"}
_BAD_ACCESS = {"private", "no", "delivery", "forestry", "agricultural", "customers_no"}
_BAD_SERVICE = {"parking_aisle", "emergency_access", "drive-through"}
_MAX_ROAD_M = 150.0
_MAX_PARKING_M = 120.0


def _xy(lat0, lat, lon):
    k = math.cos(math.radians(lat0))
    return (math.radians(lon) * k * 6371000.0, math.radians(lat) * 6371000.0)


def _proj(p, a, b):
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    L = dx * dx + dy * dy
    t = 0.0 if L == 0 else max(0.0, min(1.0, ((p[0] - ax) * dx + (p[1] - ay) * dy) / L))
    q = (ax + t * dx, ay + t * dy)
    return math.hypot(p[0] - q[0], p[1] - q[1]), t


def _inside(pt, poly):
    x, y = pt
    inside = False
    for i in range(len(poly) - 1):
        (x1, y1), (x2, y2) = poly[i], poly[i + 1]
        if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1 + 1e-12) + x1:
            inside = not inside
    return inside


class Index:
    def __init__(self, osm):
        self.roads = [r for r in osm["roads"] if self._public(r)]
        self.seg = defaultdict(list)
        for ri, r in enumerate(self.roads):
            pts = r["pts"]
            for k in range(len(pts) - 1):
                (la1, lo1), (la2, lo2) = pts[k], pts[k + 1]
                for cy in range(int(min(la1, la2) / CELL), int(max(la1, la2) / CELL) + 1):
                    for cx in range(int(min(lo1, lo2) / CELL), int(max(lo1, lo2) / CELL) + 1):
                        self.seg[(cy, cx)].append((ri, k))
        self.parkings = [p for p in osm["parkings"] if (p.get("access") or "yes") not in _BAD_ACCESS]
        self.pgrid = defaultdict(list)
        for i, p in enumerate(self.parkings):
            self.pgrid[(int(p["lat"] / CELL), int(p["lon"] / CELL))].append(i)
        self._poly = {}
        self._entry = {}
        self.egrid = defaultdict(list)
        for e in osm["entrances"]:
            if e["kind"] == "parking" and (e.get("access") or "yes") not in _BAD_ACCESS:
                self.egrid[(int(e["lat"] / CELL), int(e["lon"] / CELL))].append(e)

    @staticmethod
    def _public(r):
        if r["hw"] in _BAD_HW or (r.get("access") or "") in _BAD_ACCESS or (r.get("motor") or "") in ("no",):
            return False
        return (r.get("service") or "") not in _BAD_SERVICE

    def nearest_roads(self, lat, lon, radius_m=_MAX_ROAD_M, k=3):
        p = _xy(lat, lat, lon)
        cells = int(radius_m / 220) + 1
        best = {}
        cy0, cx0 = int(lat / CELL), int(lon / CELL)
        for dy in range(-cells, cells + 1):
            for dx in range(-cells, cells + 1):
                for ri, si in self.seg.get((cy0 + dy, cx0 + dx), []):
                    r = self.roads[ri]
                    a, b = r["pts"][si], r["pts"][si + 1]
                    d, t = _proj(p, _xy(lat, *a), _xy(lat, *b))
                    if d <= radius_m and (ri not in best or d < best[ri][0]):
                        qa = (a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1]))
                        best[ri] = (d, qa)
        out = sorted(((d, q, self.roads[ri]) for ri, (d, q) in best.items()), key=lambda x: x[0])
        return out[:k]

    def poly(self, i):
        """Car park outline projected around its own centre (cached: car parks serve many places)."""
        if i not in self._poly:
            pk = self.parkings[i]
            self._poly[i] = [_xy(pk["lat"], a, b) for a, b in pk["pts"]]
        return self._poly[i]

    def entry(self, i):
        """(entrance nodes on the outline, edge point closest to a public road) of car park i, cached."""
        if i in self._entry:
            return self._entry[i]
        pk = self.parkings[i]
        poly = self.poly(i)
        ents = []
        for dy in range(-1, 2):
            for dx in range(-1, 2):
                for e in self.egrid.get((int(pk["lat"] / CELL) + dy, int(pk["lon"] / CELL) + dx), []):
                    ep = _xy(pk["lat"], e["lat"], e["lon"])
                    if len(poly) > 1 and min(_proj(ep, poly[j], poly[j + 1])[0] for j in range(len(poly) - 1)) < 25:
                        ents.append(e)
        best = None
        if not ents:
            for vla, vlo in pk["pts"]:
                rr = self.nearest_roads(vla, vlo, radius_m=30, k=1)
                if rr and rr[0][2]["hw"] != "service" and (best is None or rr[0][0] < best[0]):
                    best = (rr[0][0], (vla, vlo))
        self._entry[i] = (ents, best)
        return self._entry[i]

    def parkings_near(self, lat, lon):
        out = []
        cy0, cx0 = int(lat / CELL), int(lon / CELL)
        for dy in range(-2, 3):
            for dx in range(-2, 3):
                for i in self.pgrid.get((cy0 + dy, cx0 + dx), []):
                    pk = self.parkings[i]
                    p = _xy(pk["lat"], lat, lon)
                    poly = self.poly(i)
                    if len(poly) >= 4 and _inside(p, poly):
                        d = 0.0
                    else:
                        d = min(_proj(p, poly[j], poly[j + 1])[0] for j in range(len(poly) - 1)) if len(poly) > 1 \
                            else math.hypot(p[0] - poly[0][0], p[1] - poly[0][1])
                    if d <= _MAX_PARKING_M:
                        out.append((d, i))
        return sorted(out, key=lambda x: x[0])


def _road_note(r, others):
    notes = [r["hw"]]
    if r.get("name"):
        notes.append(f"name={r['name']}")
    if r.get("oneway") in ("yes", "1", "-1") or r.get("junction") == "roundabout":
        notes.append("oneway")
        if any(o is not r and o.get("oneway") in ("yes", "1", "-1") and o.get("name") == r.get("name")
               and r.get("name") for _, _, o in others):
            notes.append("dual_carriageway")
    return ";".join(notes)


def candidates(idx: Index, place: dict) -> list[dict]:
    lat, lon = place["lat"], place["lon"]
    out = []
    street = fold(place.get("street") or "")
    for d, i in idx.parkings_near(lat, lon)[:2]:
        pk = idx.parkings[i]
        ents, best = idx.entry(i)
        note = ";".join(x for x in (f"parking={pk.get('parking') or 'surface'}",
                                    f"fee={pk['fee']}" if pk.get("fee") else None,
                                    f"maxheight={pk['maxheight']}" if pk.get("maxheight") else None,
                                    "contains_place" if d == 0 else f"dist={round(d)}") if x)
        if ents:
            for e in ents[:2]:
                out.append(dict(kind="parking_entrance", lat=e["lat"], lon=e["lon"], conf=0.9 if d == 0 else 0.8,
                                way=f"w{pk['id']}", note=note))
        elif best:
            # Edge of the car park closest to a public road (not a parking aisle): where cars come in.
            out.append(dict(kind="parking", lat=best[1][0], lon=best[1][1], conf=0.7 if d == 0 else 0.6,
                            way=f"w{pk['id']}", note=note))
    roads = idx.nearest_roads(lat, lon)
    for d, q, r in roads:
        named_like_address = bool(r.get("name") and street and fold(r["name"]) in street)
        conf = 0.4 + (0.2 if named_like_address else 0.0) - (0.1 if d > 80 else 0.0)
        out.append(dict(kind="road", lat=q[0], lon=q[1], conf=round(conf, 2), way=f"w{r['id']}",
                        note=_road_note(r, roads) + f";dist={round(d)}"))
        if len([c for c in out if c["kind"] == "road"]) >= 2:
            break
    out.sort(key=lambda c: -c["conf"])
    return out[:3]


def compute(places: list[dict], osm: dict) -> dict:
    idx = Index(osm)
    return {p["vid"]: c for p in places if (c := candidates(idx, p))}


# A pin closer than this to a road's centre line lies on the roadway itself (half a typical width of that class).
ON_ROAD_M = {"motorway": 10.0, "trunk": 8.0, "primary": 6.0, "secondary": 5.0, "tertiary": 4.0,
             "motorway_link": 5.0, "trunk_link": 5.0, "primary_link": 4.0, "secondary_link": 4.0,
             "tertiary_link": 3.5, "unclassified": 3.0, "residential": 3.0}
RING_M = 6.0


def pins_on_road(places: list[dict], osm: dict) -> dict:
    """vid -> 'roundabout' (pin inside or on a roundabout) or 'carriageway' (pin on the roadway of a road), from
    OSM geometry only. Generic rule, no per-place exception: such a pin is a geocoding or data error, and routing
    to it ends in the middle of traffic. ODbL-derived: goes to the OSM layer."""
    cell = 0.002
    seg = defaultdict(list)
    roads = [r for r in osm["roads"] if r["hw"] in ON_ROAD_M or r.get("junction") in ("roundabout", "circular")]
    for ri, r in enumerate(roads):
        pts = r["pts"]
        for k in range(len(pts) - 1):
            (la1, lo1), (la2, lo2) = pts[k], pts[k + 1]
            for cy in range(int(min(la1, la2) / cell), int(max(la1, la2) / cell) + 1):
                for cx in range(int(min(lo1, lo2) / cell), int(max(lo1, lo2) / cell) + 1):
                    seg[(cy, cx)].append((ri, k))
    out = {}
    for p in places:
        lat, lon = p["lat"], p["lon"]
        xy = _xy(lat, lat, lon)
        cy, cx = int(lat / cell), int(lon / cell)
        hit = None
        near = set()
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for ri, k in seg.get((cy + dy, cx + dx), []):
                    near.add(ri)
                    r = roads[ri]
                    d, _ = _proj(xy, _xy(lat, *r["pts"][k]), _xy(lat, *r["pts"][k + 1]))
                    ring = r.get("junction") in ("roundabout", "circular")
                    if ring and d <= RING_M:
                        hit = "roundabout"
                    elif not ring and d <= ON_ROAD_M.get(r["hw"], 0.0) and hit is None:
                        hit = "carriageway"
        if hit != "roundabout":
            for ri in near:
                r = roads[ri]
                if r.get("junction") in ("roundabout", "circular") and len(r["pts"]) > 3 and r["pts"][0] == r["pts"][-1]:
                    if _inside(xy, [_xy(lat, *q) for q in r["pts"]]):
                        hit = "roundabout"
                        break
        if hit:
            out[p["vid"]] = hit
    return out


# Categories whose place is a building: a pin far from any building, or inside a field or a wood, is incoherent.
BUILDING_CATS = {c for c in (
    "food.restaurant", "food.fast_food", "food.cafe", "food.bar", "food.bakery", "food.supermarket",
    "food.hypermarket", "food.convenience", "food.butcher", "food.greengrocer", "food.specialty", "mobility.fuel",
    "mobility.car_repair", "mobility.car_dealer", "mobility.car_rental", "services.pharmacy", "services.hospital",
    "services.doctor", "services.dentist", "services.veterinary", "services.bank", "services.post_office",
    "services.townhall", "services.public_service", "services.police", "services.laundry", "services.hairdresser",
    "services.beauty", "services.estate_agent", "services.travel_agency", "lodging.hotel", "lodging.guest_house",
    "leisure.museum", "leisure.cinema", "leisure.theatre", "leisure.library")} | {
    "shop.mall", "shop.diy", "shop.electronics", "shop.clothes", "shop.garden", "shop.pet", "shop.furniture",
    "shop.sports", "shop.books", "shop.tobacco", "shop.florist", "shop.optician", "shop.beauty_shop", "shop.discount",
    "shop.car_parts", "shop.other"}
NO_BUILDING_M = 80.0


def pins_incoherent(places: list[dict], osm: dict) -> dict:
    """vid -> 'open_land' (pin inside a field, meadow, wood, water) or 'no_building' (no building within 80 m) for
    places that are buildings. Generic rule; ODbL-derived (OSM buildings and land use), so OSM layer only. Needs
    osm['buildings'] and osm['land'] (voltplaces.osm since 20/12/2026 evening); returns {} without them."""
    if "buildings" not in osm or "land" not in osm:
        return {}
    cell = 0.001
    grid = defaultdict(list)
    b_lat, b_lon, b_ext = osm["buildings"]
    for i in range(len(b_lat)):
        grid[(int(b_lat[i] / cell), int(b_lon[i] / cell))].append(i)
    lcell = 0.01
    lgrid = defaultdict(list)
    for kind, pts in osm["land"]:
        if kind == "grass":  # urban lawns and roundabout islands: not a sign of a wrong pin (osm.pkl of 20/12 has them)
            continue
        las, los = [p[0] for p in pts], [p[1] for p in pts]
        box = (min(las), max(las), min(los), max(los))
        for cy in range(int(box[0] / lcell), int(box[1] / lcell) + 1):
            for cx in range(int(box[2] / lcell), int(box[3] / lcell) + 1):
                lgrid[(cy, cx)].append((box, pts))
    out = {}
    for p in places:
        if p.get("cat") not in BUILDING_CATS:
            continue
        lat, lon = p["lat"], p["lon"]
        xy = _xy(lat, lat, lon)
        on_land = False
        for (a, b, c, d), pts in lgrid.get((int(lat / lcell), int(lon / lcell)), []):
            if a <= lat <= b and c <= lon <= d and _inside(xy, [_xy(lat, *q) for q in pts]):
                on_land = True
                break
        near = False
        cy, cx = int(lat / cell), int(lon / cell)
        for dy in (-2, -1, 0, 1, 2):
            for dx in (-2, -1, 0, 1, 2):
                for i in grid.get((cy + dy, cx + dx), []):
                    d = math.hypot((b_lat[i] - lat) * 111_320, (b_lon[i] - lon) * 111_320 * math.cos(math.radians(lat)))
                    if d - b_ext[i] * 111_320 <= NO_BUILDING_M:
                        near = True
                        break
                if near:
                    break
            if near:
                break
        if on_land:
            out[p["vid"]] = "open_land"
        elif not near:
            out[p["vid"]] = "no_building"
    return out
