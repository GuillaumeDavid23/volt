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

    _claimed: dict

    def _next(self, zone: str) -> str:
        row = self.db.execute("SELECT next FROM seq WHERE zone = ?", (zone,)).fetchone()
        n = row[0] if row else 1
        self.db.execute("INSERT OR REPLACE INTO seq VALUES (?, ?)", (zone, n + 1))
        return f"vn:{zone}:{n:07d}"

    def assign(self, keys: list[str], zone: str, day: str) -> tuple[str, list[str]]:
        """vn id for a group of source keys, and the ids it absorbs (aliases)."""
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
            vid = self._next(zone)
            self.db.execute("INSERT INTO vn(vid, zone, created) VALUES (?, ?, ?)", (vid, zone, day))
        claimed.add(vid)
        for k in keys:
            self.db.execute("""INSERT INTO key VALUES (?, ?, ?, ?) ON CONFLICT(src_key)
                               DO UPDATE SET vid = excluded.vid, last_seen = excluded.last_seen""", (k, vid, day, day))
        return vid, absorbed

    def seen(self, vid: str, day: str, snapshot: dict) -> None:
        self.db.execute("UPDATE vn SET last_seen = ?, snapshot = ? WHERE vid = ?",
                        (day, json.dumps(snapshot, ensure_ascii=False, default=str), vid))

    def missing(self, zone: str, day: str, present: set) -> list[dict]:
        """Snapshots of ids of `zone` not produced today but seen within GRACE_DAYS (kept as stale)."""
        out = []
        for vid, last, snap in self.db.execute(
                """SELECT vid, last_seen, snapshot FROM vn WHERE zone = ? AND replaced_by IS NULL AND snapshot IS NOT NULL
                   AND julianday(?) - julianday(last_seen) <= ?""", (zone, day, GRACE_DAYS)):
            if vid not in present and last != day:
                s = json.loads(snap)
                s["stale_since"] = last
                out.append(s)
        return out

    def aliases(self) -> list[tuple[str, str]]:
        return list(self.db.execute("SELECT vid, replaced_by FROM vn WHERE replaced_by IS NOT NULL"))

    def commit(self):
        self.db.commit()
