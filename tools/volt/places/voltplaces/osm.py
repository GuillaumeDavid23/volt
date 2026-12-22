"""OpenStreetMap extraction (ODbL 1.0). Output only feeds the separate places-osm file, never the core pack.

One pass over each .osm.pbf collects:
  * pois: named (or useful unnamed) features of a mapped category, node or way centroid, with the tags drivers need
  * parkings: amenity=parking ways (outline kept) with access/fee/maxheight
  * entrances: amenity=parking_entrance and entrance=* nodes
  * roads: drivable highway ways (geometry, oneway, access, service) for car access points
"""
from __future__ import annotations

import json
import pickle

from array import array

import osmium

from .taxonomy import detect_brand, osm_category

KEEP_TAGS = ("name", "brand", "brand:wikidata", "operator", "opening_hours", "phone", "contact:phone", "website",
             "contact:website", "wheelchair", "toilets", "toilets:wheelchair", "changing_table", "drive_through",
             "fee", "parking", "maxheight", "capacity", "capacity:charging", "access", "cuisine", "takeaway",
             "outdoor_seating", "dog", "diet:vegetarian", "addr:housenumber", "addr:street", "addr:postcode",
             "addr:city", "ref:FR:SIRET", "ref:FR:prix-carburants", "ref:EU:EVSE", "ref:FR:FINESS", "check_date",
             "survey:date", "socket:type2_combo", "socket:type2", "socket:chademo", "motorcar", "amenity", "shop",
             "tourism", "leisure", "highway", "fuel:diesel", "self_service", "automated", "level", "disused:shop",
             "healthcare", "dispensing", "covered", "supervised", "maxstay", "park_ride", "historic", "natural",
             "railway", "aeroway", "office", "vending")
UNNAMED_OK = {"services.toilets", "services.drinking_water", "mobility.parking", "mobility.ev_charging",
              "mobility.rest_area", "mobility.service_area", "leisure.viewpoint", "leisure.picnic",
              "leisure.playground", "leisure.dog_park", "services.atm", "food.vending", "mobility.fuel",
              "mobility.car_wash", "services.parcel_locker", "mobility.carpool"}
DRIVABLE = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential", "service",
            "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link", "living_street", "road"}


# Land where a shop or a fuel station cannot stand: a pin inside is a data error (closed ways only; multipolygon
# fields and woods are missed, which only lowers recall).
OPEN_LAND = {"farmland", "meadow", "forest", "orchard", "vineyard", "wood", "scrub", "heath", "wetland",
             "water", "grassland"}


class _H(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.pois, self.parkings, self.entrances, self.roads = [], [], [], []
        # Buildings as compact columns (centroid, half-diagonal in degrees): millions of them.
        self.b_lat, self.b_lon, self.b_ext = array("f"), array("f"), array("f")
        self.land = []

    def _poi(self, kind, oid, tags, lat, lon):
        t = {tg.k: tg.v for tg in tags if tg.k in KEEP_TAGS}
        if t.get("amenity") == "parking_entrance":
            return
        cat = osm_category(t)
        if cat is None:
            return
        if not t.get("name") and cat not in UNNAMED_OK:
            return
        if cat == "food.vending" and tags.get("vending") not in ("food", "bread", "pizza", "meals", "sweets", "drinks"):
            return
        if cat == "mobility.parking" and tags.get("access") in ("private", "no"):
            return
        self.pois.append(dict(src_id=f"osm:{kind}{oid}", cat=cat, lat=lat, lon=lon, tags=t,
                              brand=detect_brand(t.get("name"), t.get("brand"), cat)))

    def node(self, n):
        tags = n.tags
        if not len(tags):
            return
        if tags.get("amenity") == "parking_entrance" or "entrance" in tags:
            self.entrances.append(dict(id=n.id, lat=n.location.lat, lon=n.location.lon,
                                       kind="parking" if tags.get("amenity") == "parking_entrance"
                                       else tags.get("entrance"), access=tags.get("access")))
        self._poi("n", n.id, tags, n.location.lat, n.location.lon)

    def way(self, w):
        tags = w.tags
        hw = tags.get("highway")
        try:
            pts = [(nd.location.lat, nd.location.lon) for nd in w.nodes]
        except osmium.InvalidLocationError:
            return
        if not pts:
            return
        if hw in DRIVABLE and tags.get("area") != "yes":
            self.roads.append(dict(id=w.id, hw=hw, pts=pts, oneway=tags.get("oneway"), access=tags.get("access"),
                                   motor=tags.get("motor_vehicle") or tags.get("motorcar"),
                                   service=tags.get("service"), name=tags.get("name"),
                                   junction=tags.get("junction")))
            return
        if not w.is_closed() and tags.get("amenity") != "parking":
            return
        if "building" in tags and len(pts) >= 4:
            las, los = [p[0] for p in pts], [p[1] for p in pts]
            self.b_lat.append((min(las) + max(las)) / 2)
            self.b_lon.append((min(los) + max(los)) / 2)
            self.b_ext.append(max(max(las) - min(las), (max(los) - min(los)) * 0.65) / 2)
        land = tags.get("landuse") or tags.get("natural")
        if land in OPEN_LAND and len(pts) >= 4 and "building" not in tags:
            self.land.append((land, pts))
        lat = sum(p[0] for p in pts[:-1] or pts) / max(1, len(pts[:-1] or pts))
        lon = sum(p[1] for p in pts[:-1] or pts) / max(1, len(pts[:-1] or pts))
        if tags.get("amenity") == "parking":
            self.parkings.append(dict(id=w.id, pts=pts, lat=lat, lon=lon, access=tags.get("access"),
                                      fee=tags.get("fee"), maxheight=tags.get("maxheight"),
                                      name=tags.get("name"), operator=tags.get("operator"),
                                      parking=tags.get("parking"), capacity=tags.get("capacity")))
        self._poi("w", w.id, tags, lat, lon)


def extract(pbfs: list[str], out_pickle: str) -> dict:
    h = _H()
    for p in pbfs:
        h.apply_file(p, locations=True, idx="flex_mem")
    # The same object appears in two overlapping extracts: keep one.
    seen, pois = set(), []
    for p in h.pois:
        if p["src_id"] not in seen:
            seen.add(p["src_id"])
            pois.append(p)
    data = dict(pois=pois, parkings=list({p["id"]: p for p in h.parkings}.values()),
                entrances=list({e["id"]: e for e in h.entrances}.values()),
                roads=list({r["id"]: r for r in h.roads}.values()),
                buildings=(h.b_lat, h.b_lon, h.b_ext), land=h.land)
    with open(out_pickle, "wb") as f:
        pickle.dump(data, f, protocol=5)
    return {k: len(v[0]) if k == "buildings" else len(v) for k, v in data.items()}


def to_obs(p: dict) -> dict:
    """OSM poi -> observation row (ODbL; for matching and the places-osm file only)."""
    t = p["tags"]
    attrs = {}
    for k_osm, k in (("opening_hours", "opening_hours"), ("wheelchair", "wheelchair"), ("toilets", "toilets"),
                     ("changing_table", "changing_table"), ("drive_through", "drive_through"), ("fee", "fee"),
                     ("maxheight", "maxheight"), ("capacity", "capacity"), ("cuisine", "cuisine"),
                     ("takeaway", "takeaway"), ("dog", "dog"), ("parking", "parking_type"),
                     ("ref:FR:SIRET", "siret"), ("ref:FR:prix-carburants", "fuel_id"), ("ref:FR:FINESS", "finess"),
                     ("capacity:charging", "ev_points"), ("park_ride", "park_ride"), ("covered", "covered")):
        if t.get(k_osm):
            attrs[k] = t[k_osm]
    street = " ".join(x for x in (t.get("addr:housenumber"), t.get("addr:street")) if x) or None
    return dict(src="osm", src_id=p["src_id"], license="odbl-1.0", name=t.get("name"), brand=p.get("brand"),
                cat=p["cat"], lat=p["lat"], lon=p["lon"], street=street, postcode=t.get("addr:postcode"),
                city=t.get("addr:city"), phone=t.get("phone") or t.get("contact:phone"),
                website=t.get("website") or t.get("contact:website"), status="open", updated=None, conf=None,
                provider="OpenStreetMap", names_alt=[], attrs=json.dumps(attrs, ensure_ascii=False) if attrs else None)
