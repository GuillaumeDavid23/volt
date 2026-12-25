#!/usr/bin/env python3
"""VoltNav traffic relay: Bison Futé DATEX II v2 feeds -> one national normalised file (volt-traffic-1).

Runs on the VoltNav server, Python >= 3.9 standard library only. The app never sends its position or destination:
it downloads the whole national file (small, ETag) and projects it on its route itself.

Licence (Action B/C agreements): an event may be used only while it lives. Nothing is archived: state is in memory,
a restart starts again from the feeds' snapshots, and only the last few output files are kept, for an hour at most.

Credentials: a file readable by the relay user only (chmod 600), one line "login:password", path given by
--credentials. Never on the command line, never logged, never in the repository or the app.

  traffic_relay.py run  --out DIR --credentials FILE [--open]   poll for ever (increments every 60 s, snapshot 5 min)
  traffic_relay.py once --out DIR [--credentials FILE] [--open]  one snapshot of each feed, write, exit
  traffic_relay.py convert FILE.xml... --out DIR                  normalise local DATEX files (tests, no network)
  traffic_relay.py check --out DIR                                monitoring: 0 fine, 1 warning, 2 failure
"""
import argparse
import base64
import gzip
import hashlib
import io
import json
import os
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

FORMAT = "volt-traffic-1"
RESTRICTED = "https://tipi.bison-fute.gouv.fr/bison-fute-restreint/publications-restreintes/grt"
OPEN = "https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN"
FEEDS = [  # id, base url, needs credentials; earlier feeds win a tie on the same record id and version
    ("bf-b", RESTRICTED + "/ACTION-B", True),
    ("bf-c", RESTRICTED + "/ACTION-C", True),
    ("dir-open", OPEN, False),
]
SNAPSHOT_S = 300
INCREMENT_S = 60
VALID_FOR_S = 20 * 60  # an app that holds no newer file shows events as stale after this
KEEP_FILES = 3
KEEP_AGE_S = 3600
MAX_INCREMENTS_PER_POLL = 400
USER_AGENT = "VoltNav-traffic-relay/1"

CATEGORY = {  # DATEX II record type -> what the app draws
    "RoadOrCarriagewayOrLaneManagement": "lanes", "MaintenanceWorks": "works", "ConstructionWorks": "works",
    "AbnormalTraffic": "queue", "Accident": "accident", "VehicleObstruction": "obstruction",
    "GeneralObstruction": "obstruction", "EnvironmentalObstruction": "obstruction",
    "AnimalPresenceObstruction": "obstruction", "InfrastructureDamageObstruction": "obstruction",
    "WeatherRelatedRoadConditions": "weather", "NonWeatherRelatedRoadConditions": "conditions",
    "WinterDrivingManagement": "winter", "SpeedManagement": "speed", "ReroutingManagement": "diversion",
    "GeneralNetworkManagement": "network", "GeneralInstructionOrMessageToRoadUsers": "message",
    "RoadsideServiceDisruption": "service",
}
CLOSED_KINDS = {"roadClosed", "carriagewayClosures", "closedPermanentlyForTheWinter"}
COLUMNS = ["id", "version", "source", "producer", "category", "kind", "closed", "certainty", "status", "start_s",
           "end_s", "severity", "road", "direction", "lanes_restricted", "points", "observed_s", "location"]


def local(tag):
    return tag.rsplit("}", 1)[-1]


def child(el, name):
    for c in el:
        if local(c.tag) == name:
            return c
    return None


def find(el, *path):
    for name in path:
        if el is None:
            return None
        el = child(el, name)
    return el


def text(el, *path):
    e = find(el, *path)
    return e.text.strip() if e is not None and e.text else ""


def epoch(iso):
    if not iso:
        return None
    return int(datetime.fromisoformat(iso.replace("Z", "+00:00")).timestamp())


def clean(s):
    return " ".join(s.replace("\t", " ").split())


def parse(xml_bytes, source, now):
    """Returns (records by id, feed increment number or None)."""
    root = ET.fromstring(xml_bytes)
    feed = None
    records = {}
    for el in root.iter():
        name = local(el.tag)
        if name == "feedType" and el.text and el.text.strip().isdigit():
            feed = int(el.text.strip())
        if name != "situation":
            continue
        severity = text(el, "overallSeverity")
        for rec in el:
            if local(rec.tag) != "situationRecord":
                continue
            r = record(rec, source, severity, now)
            if r is not None:
                records[r["id"]] = r
    return records, feed


def record(rec, source, severity, now):
    xtype = ""
    for k, v in rec.attrib.items():
        if local(k) == "type":
            xtype = v.split(":")[-1]
    rid = rec.attrib.get("id")
    if not rid:
        return None
    kinds = [c.text.strip() for c in rec if local(c.tag).endswith("Type") and c.text and c.text.strip()]
    validity = child(rec, "validity")
    start = epoch(text(validity, "validityTimeSpecification", "overallStartTime"))
    end = epoch(text(validity, "validityTimeSpecification", "overallEndTime"))
    if end is not None and end <= now:
        return None
    if text(validity, "validityStatus") == "suspended":
        status = "suspended"
    elif start is not None and start > now:
        status = "planned"
    else:
        status = "active"
    points = []
    loc = child(rec, "groupOfLocations")
    if loc is not None:
        # DATEX II writes a linear location's "to" before its "from": keep from -> to, the travel direction the app
        # checks against tpegDirection.
        ends = [e for e in loc.iter() if local(e.tag) in ("from", "to")]
        ends.sort(key=lambda e: local(e.tag) != "from")
        for pc in [pc for e in ends for pc in e.iter()] + list(loc.iter()):
            if local(pc.tag) == "pointCoordinates":
                lat, lon = text(pc, "latitude"), text(pc, "longitude")
                if lat and lon:
                    p = "%.5f,%.5f" % (float(lat), float(lon))
                    if p not in points:
                        points.append(p)
    if not points:
        return None  # nothing the app can place
    road, direction, place = "", "", ""
    if loc is not None:
        for e in loc.iter():
            n = local(e.tag)
            if n == "roadNumber" and not road and e.text:
                road = e.text.strip()
            elif n in ("tpegDirection", "alertCDirectionCoded") and not direction and e.text:
                direction = e.text.strip()
    for c in rec:
        if local(c.tag) == "generalPublicComment" and text(c, "commentType") == "locationDescriptor":
            v = find(c, "comment", "values", "value")
            if v is not None and v.text:
                place = clean(v.text)[:160]
                break
    lanes = ""
    impact = child(rec, "impact")
    if impact is not None:
        lanes = text(impact, "numberOfLanesRestricted")
    producer = text(rec, "source", "sourceIdentification").rsplit("/", 1)[-1] or "Bison Futé"
    kind = kinds[-1] if kinds else ""
    return {
        "id": rid, "version": rec.attrib.get("version", "0"), "source": source, "producer": clean(producer),
        "category": CATEGORY.get(xtype, "other"), "kind": kind, "closed": "1" if kind in CLOSED_KINDS else "0",
        "certainty": {"certain": "certain", "probable": "probable", "riskOf": "risk"}.get(
            text(rec, "probabilityOfOccurrence"), "unknown"),
        "status": status, "start_s": "" if start is None else str(start), "end_s": "" if end is None else str(end),
        "severity": severity, "road": clean(road), "direction": direction, "lanes_restricted": lanes,
        "points": "|".join(points), "observed_s": str(epoch(text(rec, "situationRecordObservationTime")) or ""),
        "location": place,
    }


def merge(per_source):
    """One record per id: the highest version wins, then the earlier feed in FEEDS."""
    order = {f[0]: i for i, f in enumerate(FEEDS)}
    best = {}
    for source in sorted(per_source, key=lambda s: order.get(s, 99)):
        for rid, r in per_source[source].items():
            old = best.get(rid)
            if old is None or int(r["version"]) > int(old["version"]):
                best[rid] = r
    return [best[k] for k in sorted(best)]


def write(out, events, sources, now):
    """Immutable data file, then the index last, so a reader never sees an index naming a missing file."""
    os.makedirs(out, exist_ok=True)
    body = io.StringIO()
    body.write("#%s\tproduced_s=%d\n" % (FORMAT, now))
    body.write("\t".join(COLUMNS) + "\n")
    for e in events:
        body.write("\t".join(e[c] for c in COLUMNS) + "\n")
    data = gzip.compress(body.getvalue().encode("utf-8"), mtime=0)
    name = "traffic-FR-%d.tsv.gz" % now
    tmp = os.path.join(out, "." + name + ".tmp")
    with open(tmp, "wb") as f:
        f.write(data)
    os.replace(tmp, os.path.join(out, name))
    index = {
        "format": FORMAT, "file": name, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
        "produced_s": now, "valid_until_s": now + VALID_FOR_S, "events": len(events), "sources": sources,
        "attribution": "Information fournie par Bison Futé et les directions interdépartementales des routes",
    }
    tmp = os.path.join(out, ".traffic-FR.json.tmp")
    with open(tmp, "w") as f:
        json.dump(index, f, ensure_ascii=False, sort_keys=True)
    os.replace(tmp, os.path.join(out, "traffic-FR.json"))
    prune(out, name, now)
    return index


def prune(out, current, now):
    """Keeps the newest few files, none older than KEEP_AGE_S (age read from the name, not the clock of the disk)."""
    files = sorted((int(f[11:-7]), f) for f in os.listdir(out)
                   if f.startswith("traffic-FR-") and f.endswith(".tsv.gz") and f[11:-7].isdigit())
    for i, (made, f) in enumerate(files):
        if f != current and (i < len(files) - KEEP_FILES or now - made > KEEP_AGE_S):
            os.remove(os.path.join(out, f))


class Fetcher:
    def __init__(self, credentials):
        self.auth = None
        if credentials:
            with open(credentials, "rb") as f:
                secret = f.read().strip()
            self.auth = "Basic " + base64.b64encode(secret).decode("ascii")
            del secret

    def get(self, url, auth, etag=None):
        """Returns (status, body bytes or None, etag)."""
        req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept-Encoding": "gzip"})
        if auth:
            if not self.auth:
                raise RuntimeError("credentials needed for " + url)
            req.add_header("Authorization", self.auth)
        if etag:
            req.add_header("If-None-Match", etag)
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                body = r.read()
                if r.headers.get("Content-Encoding") == "gzip":
                    body = gzip.decompress(body)
                return r.status, body, r.headers.get("ETag")
        except urllib.error.HTTPError as e:
            if e.code in (304, 404):
                return e.code, None, etag
            raise


class Feed:
    def __init__(self, fid, base, auth):
        self.id, self.base, self.auth = fid, base, auth
        self.records = {}
        self.etag = None
        self.next_increment = None
        self.snapshot_at = 0
        self.ok = False
        self.last_success_s = None
        self.error = ""

    def status(self):
        return {"id": self.id, "ok": self.ok, "last_success_s": self.last_success_s, "records": len(self.records),
                "error": self.error}

    def snapshot(self, fetch, now):
        code, body, etag = fetch.get(self.base + "/content.xml", self.auth, self.etag)
        self.snapshot_at = now
        if code == 304:
            return False
        if code != 200 or not body:
            raise RuntimeError("snapshot HTTP %d" % code)
        self.records, feed = parse(body, self.id, now)
        self.etag = etag
        if feed is not None:
            self.next_increment = feed + 1
        return True

    def increments(self, fetch, now):
        if self.next_increment is None:
            return False
        code, body, _ = fetch.get(self.base + "/index.txt", self.auth)
        if code != 200 or not body:
            return False
        last = int(body.strip()) - 1
        changed = False
        for n in range(self.next_increment, min(last, self.next_increment + MAX_INCREMENTS_PER_POLL - 1) + 1):
            code, body, _ = fetch.get("%s/%d.xml" % (self.base, n), self.auth)
            if code == 404:
                break
            recs, _ = parse(body, self.id, now)
            self.records.update(recs)
            self.next_increment = n + 1
            changed = True
        return changed


def expire(feed, now):
    for rid in [k for k, r in feed.records.items() if r["end_s"] and int(r["end_s"]) <= now]:
        del feed.records[rid]


def cycle(feeds, fetch, out, now, last_write):
    changed = False
    for f in feeds:
        try:
            if now - f.snapshot_at >= SNAPSHOT_S:
                changed |= f.snapshot(fetch, now)
            else:
                changed |= f.increments(fetch, now)
            expire(f, now)
            f.ok, f.error, f.last_success_s = True, "", now
        except Exception as e:  # one broken feed never stops the others; its events age out by valid_until_s
            f.ok, f.error = False, type(e).__name__
            if f.last_success_s is None or now - f.last_success_s > VALID_FOR_S:
                f.records = {}
    if changed or now - last_write >= SNAPSHOT_S:
        merged = merge({f.id: f.records for f in feeds})
        idx = write(out, merged, [f.status() for f in feeds], now)
        print("%s events=%d %s" % (datetime.now(timezone.utc).isoformat(timespec="seconds"), idx["events"],
              " ".join("%s=%s" % (s["id"], "ok" if s["ok"] else s["error"]) for s in idx["sources"])), flush=True)
        return now
    return last_write


def check(out, now):
    """Index readable, its file present with the right size and hash, recent; every feed fresh."""
    try:
        with open(os.path.join(out, "traffic-FR.json")) as f:
            idx = json.load(f)
        with open(os.path.join(out, idx["file"]), "rb") as f:
            data = f.read()
    except (OSError, ValueError, KeyError) as e:
        return 2, "FAIL no readable index or file: %s" % type(e).__name__
    if len(data) != idx["size"] or hashlib.sha256(data).hexdigest() != idx["sha256"]:
        return 2, "FAIL file does not match its index"
    age = now - idx["produced_s"]
    if age > VALID_FOR_S:
        return 2, "FAIL produced %d s ago" % age
    late = [s["id"] for s in idx["sources"] if not s.get("ok")]
    stale = [s["id"] for s in idx["sources"] if s.get("last_success_s") and now - s["last_success_s"] > VALID_FOR_S]
    if stale:
        return 2, "FAIL no success for over %d s: %s" % (VALID_FOR_S, ",".join(stale))
    if late or age > 2 * SNAPSHOT_S:
        return 1, "WARN age %d s, failing now: %s" % (age, ",".join(late) or "-")
    return 0, "OK %d events, age %d s" % (idx["events"], age)


def feeds_for(args):
    return [Feed(fid, base, auth) for fid, base, auth in FEEDS if (auth and args.credentials) or (not auth and args.open)]


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("mode", choices=["run", "once", "convert", "check"])
    ap.add_argument("files", nargs="*")
    ap.add_argument("--out", required=True)
    ap.add_argument("--credentials")
    ap.add_argument("--open", action="store_true", help="also read the open DIR feed (no credentials)")
    args = ap.parse_args(argv)
    now = int(time.time())
    if args.mode == "check":
        code, message = check(args.out, now)
        print(message)
        return code
    if args.mode == "convert":
        per = {}
        for path in args.files:
            with open(path, "rb") as f:
                recs, _ = parse(f.read(), os.path.basename(path), now)
            per[os.path.basename(path)] = recs
        idx = write(args.out, merge(per), [{"id": k, "ok": True, "records": len(v)} for k, v in per.items()], now)
        print(json.dumps(idx, ensure_ascii=False))
        return 0
    feeds = feeds_for(args)
    if not feeds:
        ap.error("no feed: give --credentials and/or --open")
    fetch = Fetcher(args.credentials)
    last = cycle(feeds, fetch, args.out, now, 0)
    if args.mode == "once":
        return 0 if all(f.ok for f in feeds) else 1
    while True:
        time.sleep(INCREMENT_S)
        last = cycle(feeds, fetch, args.out, int(time.time()), last)


if __name__ == "__main__":
    sys.exit(main())
