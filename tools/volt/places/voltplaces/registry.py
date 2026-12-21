"""Stable VoltNav identifiers (vn:<zone>:<n>), kept across generations in a small SQLite registry.

* every source key (ovt:…, siret:…, fuel:…, osm:…) points to the vn id it was last part of
* a group whose keys point to one vn id keeps it; to several (two places merged) keeps the one with most keys,
  the others become aliases (replaced_by) so that saved favourites can follow
* a new group gets the next number of its zone; numbers are never reused, even after a place disappears
* the last canonical record of each id is kept, so that a place whose sources all vanish at once stays in the
  packs, marked stale, for GRACE_DAYS instead of disappearing on one source's hiccup
The registry must be backed up with the packs: losing it breaks id stability (see PACK_FORMAT.md).
"""
from __future__ import annotations

import json
import sqlite3
from collections import Counter

GRACE_DAYS = 45


OSM_FIRST = 5_000_001  # first number of OSM-only places in a zone (core: 1 to 4 999 999)


class Registry:
    def __init__(self, path: str):
        self.db = sqlite3.connect(path)
        self.db.executescript("""
          CREATE TABLE IF NOT EXISTS vn(vid TEXT PRIMARY KEY, zone TEXT, created TEXT, last_seen TEXT,
                                        replaced_by TEXT, snapshot TEXT);
          CREATE TABLE IF NOT EXISTS key(src_key TEXT PRIMARY KEY, vid TEXT, first_seen TEXT, last_seen TEXT);
          CREATE TABLE IF NOT EXISTS seq(zone TEXT PRIMARY KEY, next INTEGER);
          CREATE TABLE IF NOT EXISTS run(day TEXT PRIMARY KEY, places INTEGER, new INTEGER, merged INTEGER);
          CREATE INDEX IF NOT EXISTS key_vid ON key(vid);
        """)
        # via = 'osm' when the alias comes from matching an OSM-only place to a core place: that fact is derived
        # from ODbL data and is published in the ODbL layer only (LICENSES.md).
        if "via" not in {r[1] for r in self.db.execute("PRAGMA table_info(vn)")}:
            self.db.execute("ALTER TABLE vn ADD COLUMN via TEXT")
            # Registries written before (q3f and earlier): an alias whose new place holds the OSM key that created
            # the old id the same day came from OSM matching.
            self.db.execute("""UPDATE vn SET via = 'osm' WHERE replaced_by IS NOT NULL AND EXISTS (
                                 SELECT 1 FROM key k WHERE k.vid = vn.replaced_by AND k.src_key LIKE 'osm:%'
                                 AND k.first_seen = vn.created)""")
            self.db.commit()

    _claimed: dict

    def _next(self, zone: str, layer: str = "core") -> str:
        # OSM-only places (ODbL layer) are numbered from their own sequence: otherwise the ids of the core would
        # depend on how many OSM places were numbered before them (LICENSES.md §7). Ids given before keep theirs.
        key = zone if layer == "core" else f"{zone}/osm"
        row = self.db.execute("SELECT next FROM seq WHERE zone = ?", (key,)).fetchone()
        n = row[0] if row else (1 if layer == "core" else OSM_FIRST)
        if layer == "core" and n >= OSM_FIRST:
            raise RuntimeError(f"{zone}: core numbering reached the ODbL layer range")
        self.db.execute("INSERT OR REPLACE INTO seq VALUES (?, ?)", (key, n + 1))
        return f"vn:{zone}:{n:07d}"

    def assign(self, keys: list[str], zone: str, day: str, layer: str = "core") -> tuple[str, list[str]]:
        """vn id for a group of source keys, and the ids it absorbs (aliases). layer: 'core' or 'osm' (an OSM-only
        place of the ODbL layer)."""
        q = f"SELECT vid FROM key WHERE src_key IN ({','.join('?' * len(keys))})"
        found = [r[0] for r in self.db.execute(q, keys)]
        # follow aliases
        resolved = []
        for v in found:
            seen = set()
            while v not in seen:
                seen.add(v)
                r = self.db.execute("SELECT replaced_by FROM vn WHERE vid = ?", (v,)).fetchone()
                if not r or not r[0]:
                    break
                v = r[0]
            resolved.append(v)
        absorbed = []
        # A group split since the last run: every part resolves to the same id. The first part keeps it, the
        # others get a new one (an id is never given to two places of one run).
        claimed = self.__dict__.setdefault("_claimed", {}).setdefault(day, set())
        resolved = [v for v in resolved if v not in claimed]
        if resolved:
            c = Counter(resolved)
            vid = sorted(c, key=lambda v: (-c[v], v))[0]
            absorbed = sorted(set(resolved) - {vid})
            for a in absorbed:
                self.db.execute("UPDATE vn SET replaced_by = ? WHERE vid = ?", (vid, a))
                claimed.add(a)
        else:
            vid = self._next(zone, layer)
            self.db.execute("INSERT INTO vn(vid, zone, created) VALUES (?, ?, ?)", (vid, zone, day))
        claimed.add(vid)
        for k in keys:
            self.db.execute("""INSERT INTO key VALUES (?, ?, ?, ?) ON CONFLICT(src_key)
                               DO UPDATE SET vid = excluded.vid, last_seen = excluded.last_seen""", (k, vid, day, day))
        return vid, absorbed

    def attach(self, key: str, vid: str, day: str) -> str | None:
        """A source key now part of place `vid` (an OSM-only place matched to a core place): its former id, if
        any, becomes an alias of `vid` so that favourites follow. Returns that former id."""
        r = self.db.execute("SELECT vid FROM key WHERE src_key = ?", (key,)).fetchone()
        old = r[0] if r else None
        claimed = self.__dict__.setdefault("_claimed", {}).setdefault(day, set())
        if old and old != vid and old not in claimed:
            self.db.execute("UPDATE vn SET replaced_by = ?, via = 'osm' WHERE vid = ? AND replaced_by IS NULL",
                            (vid, old))
            claimed.add(old)
        self.db.execute("""INSERT INTO key VALUES (?, ?, ?, ?) ON CONFLICT(src_key)
                           DO UPDATE SET vid = excluded.vid, last_seen = excluded.last_seen""", (key, vid, day, day))
        return old if old != vid else None

    def seen(self, vid: str, day: str, snapshot: dict) -> None:
        self.db.execute("UPDATE vn SET last_seen = ?, snapshot = ? WHERE vid = ?",
                        (day, json.dumps(snapshot, ensure_ascii=False, default=str), vid))

    def missing(self, zone: str, day: str, present: set, live_keys: set | None = None,
                published: set | None = None) -> list[dict]:
        """Snapshots of ids of `zone` not produced today but seen within GRACE_DAYS (kept as stale).
        live_keys: source keys observed today. An id one of whose keys is still observed is not absent from the
        sources: a rule filtered it (closed, unsigned office, excluded dataset) or it went into another group, so it
        is not kept as stale (that would publish again what a rule removed).
        published: ids of the previous published generation, when known. Only those can be kept as stale: a trial
        build that advanced the registry without being published must not bring back what it alone produced."""
        out = []
        for vid, last, snap in self.db.execute(
                """SELECT vid, last_seen, snapshot FROM vn WHERE zone = ? AND replaced_by IS NULL AND snapshot IS NOT NULL
                   AND julianday(?) - julianday(last_seen) <= ?""", (zone, day, GRACE_DAYS)):
            if published is not None and vid not in published:
                continue
            if live_keys is not None and any(k in live_keys for (k,) in self.db.execute(
                    "SELECT src_key FROM key WHERE vid = ?", (vid,))):
                continue
            if vid not in present and last != day:
                s = json.loads(snap)
                s["stale_since"] = last
                out.append(s)
        return out

    def aliases(self, osm: bool = False) -> list[tuple[str, str]]:
        """Aliases (old id, new id): those found through OSM matching (osm=True) or all the others."""
        cond = "via = 'osm'" if osm else "via IS NULL OR via <> 'osm'"
        return list(self.db.execute(f"SELECT vid, replaced_by FROM vn WHERE replaced_by IS NOT NULL AND ({cond})"))

    def commit(self):
        self.db.commit()


class ZoneRegistries:
    """One registry file per zone (registry-FR-80.sqlite, …) so that zones can be generated by separate processes
    (France: one lot per département, several at once). Same interface as Registry.

    A source key is looked up in its zone first, then in the other zone files present (read only): a place that
    crossed a zone border gets a new id in its new zone and its old id is recorded there as an alias, so saved
    favourites still follow. Ids never collide: they carry their zone."""

    def __init__(self, directory: str, zones: list[str]):
        import glob
        import os
        self.dir = directory
        os.makedirs(directory, exist_ok=True)
        self.own = {z: Registry(os.path.join(directory, f"registry-{z}.sqlite")) for z in zones}
        self.others = []
        for path in sorted(glob.glob(os.path.join(directory, "registry-*.sqlite"))):
            z = os.path.basename(path)[len("registry-"):-len(".sqlite")]
            if z not in self.own:
                self.others.append(sqlite3.connect(f"file:{path}?mode=ro", uri=True))

    def assign(self, keys: list[str], zone: str, day: str, layer: str = "core") -> tuple[str, list[str]]:
        reg = self.own[zone]
        # Keys that another zone knows and this one does not: the place moved across the border.
        q = f"SELECT src_key, vid FROM key WHERE src_key IN ({','.join('?' * len(keys))})"
        known_here = {k for k, _ in reg.db.execute(q, keys)}
        moved = set()
        unknown = [k for k in keys if k not in known_here]
        if unknown:
            q2 = f"SELECT src_key, vid FROM key WHERE src_key IN ({','.join('?' * len(unknown))})"
            for db in [r.db for z, r in self.own.items() if z != zone] + self.others:
                for k, v in db.execute(q2, unknown):
                    moved.add(v)
        vid, absorbed = reg.assign(keys, zone, day, layer)
        for old in sorted(moved - {vid}):
            reg.db.execute("INSERT OR IGNORE INTO vn(vid, zone, created) VALUES (?, ?, ?)", (old, zone, day))
            reg.db.execute("UPDATE vn SET replaced_by = ? WHERE vid = ?", (vid, old))
            absorbed.append(old)
        return vid, absorbed

    def attach(self, key: str, vid: str, day: str) -> str | None:
        zone = vid.split(":")[1]
        got = self.own[zone].attach(key, vid, day)
        if got:
            return got
        # The former id may sit in another zone's file: the alias is recorded in the zone of `vid`.
        for db in [r.db for z, r in self.own.items() if z != zone] + self.others:
            r = db.execute("SELECT vid FROM key WHERE src_key = ?", (key,)).fetchone()
            if r and r[0] != vid:
                reg = self.own[zone]
                reg.db.execute("INSERT OR IGNORE INTO vn(vid, zone, created) VALUES (?, ?, ?)", (r[0], zone, day))
                reg.db.execute("UPDATE vn SET replaced_by = ?, via = 'osm' WHERE vid = ? AND replaced_by IS NULL",
                               (vid, r[0]))
                return r[0]
        return None

    def seen(self, vid: str, day: str, snapshot: dict) -> None:
        self.own[vid.split(":")[1]].seen(vid, day, snapshot)

    def missing(self, zone: str, day: str, present: set, live_keys: set | None = None,
                published: set | None = None) -> list[dict]:
        return self.own[zone].missing(zone, day, present, live_keys, published)

    def aliases(self, osm: bool = False) -> list[tuple[str, str]]:
        return [a for r in self.own.values() for a in r.aliases(osm)]

    def commit(self):
        for r in self.own.values():
            r.commit()


def split(path: str, directory: str) -> dict:
    """One-off migration: the single registry -> one file per zone (keys follow their id's zone)."""
    import os
    os.makedirs(directory, exist_ok=True)
    src = sqlite3.connect(path)
    zones = [z for (z,) in src.execute("SELECT DISTINCT zone FROM vn")]
    out = {}
    for z in zones:
        dst = os.path.join(directory, f"registry-{z}.sqlite")
        Registry(dst).commit()
        db = sqlite3.connect(dst)
        db.execute("ATTACH ? AS s", (path,))
        db.execute("INSERT INTO vn SELECT * FROM s.vn WHERE zone = ?", (z,))
        db.execute("INSERT INTO key SELECT k.* FROM s.key k JOIN s.vn v ON v.vid = k.vid WHERE v.zone = ?", (z,))
        db.execute("INSERT INTO seq SELECT * FROM s.seq WHERE zone = ?", (z,))
        db.execute("INSERT INTO run SELECT * FROM s.run")
        db.commit()
        out[z] = db.execute("SELECT count(*) FROM vn").fetchone()[0]
    return out
