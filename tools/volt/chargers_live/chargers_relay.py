#!/usr/bin/env python3
"""VoltNav charger relay: the national « IRVE dynamique » file -> one small file per station (volt-chargers-1).

Runs on the VoltNav server, Python >= 3.9 standard library only. The app never sends its position, its trip or a
station: it downloads the whole national file and looks up its own stops.

  chargers_relay.py run   --out DIR --state DIR [--port N] poll for ever, and serve the files
  chargers_relay.py once  --out DIR --state DIR            one download, write, exit
  chargers_relay.py build DYNAMIC.csv STATIC.csv --out DIR [--now EPOCH_S]   from local files (tests, no network)
  chargers_relay.py check --out DIR                        monitoring: 0 fine, 1 warning, 2 failure

What the source says and does not say (measured on 28/12/2026, README.md): the time of a point is its last CHANGE,
not the last time it was checked. A charger free since the morning is normal. What tells whether it can be believed
is whether its network still reports: every row carries the newest report of its network, and the app decides.
"""
import argparse
import collections
import csv
import gzip
import hashlib
import io
import json
import os
import re
import sys
import threading
import time
import urllib.request
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from zoneinfo import ZoneInfo

FORMAT = "volt-chargers-1"
DYNAMIC = "https://proxy.transport.data.gouv.fr/resource/consolidation-nationale-irve-dynamique"
STATIC = "https://proxy.transport.data.gouv.fr/resource/consolidation-transport-irve-statique"
POLL_S = 180
STATIC_EVERY_S = 24 * 3600
STATIC_RETRY_S = 3600
KEEP_FILES = 3
KEEP_AGE_S = 3600
USER_AGENT = "VoltNav-chargers-relay/1"
ATTRIBUTION = "Données IRVE dynamiques, transport.data.gouv.fr (Licence Ouverte 2.0)"

# As in tools/volt/irve_pack.py: the station ids are those of the app's pack.
FAST_KW = 50
OPERATOR = 5

FREE, OCCUPIED, OUT, UNKNOWN = range(4)
DAY_S = 24 * 3600
# A free or occupied state that has not changed for longer is unknown, even while its network reports: nothing proves it
# any more. « Out of service » has no limit: a charger broken for a week must not be proposed again as merely unknown.
STATE_MAX_S = 2 * DAY_S
# No car charges fast for that long: the state was left behind by its network.
OCCUPIED_FAST_MAX_S = 6 * 3600
# A network silent for longer is left out: nothing it said is used.
NETWORK_MAX_S = DAY_S
# Clocks differ a little; further in the future, a time is wrong.
FUTURE_S = 120
# With tens of thousands of points, one changes every minute, at night too: an older newest report is a frozen source.
SOURCE_WARN_S = 1800
SOURCE_FAIL_S = 3600
# Half of the points gone at once is a broken file, not a change.
MIN_SHARE = 0.5

DATA_FILE = re.compile(r"chargers-FR-[0-9]{1,12}\.tsv\.gz")
PARIS = ZoneInfo("Europe/Paris")
COLUMNS = ["station", "free", "occupied", "out", "unknown", "fast_free", "fast_occupied", "fast_out", "fast_unknown",
           "changed_min", "network_min", "fast_changed_min"]

Report = collections.namedtuple("Report", "at state feed")


def when(text):
    """(epoch s, kind of writing), or None. Without an offset it is Paris time: the points published twice show it."""
    text = text.strip()
    try:
        t = datetime.fromisoformat(text.replace("Z", "+00:00"))
    except ValueError:
        return None
    kind = "local" if t.tzinfo is None else "Z" if text.endswith("Z") else text[10:11]
    if t.tzinfo is None:
        t = t.replace(tzinfo=PARIS)
    return int(t.timestamp()), kind


def state_of(service, use):
    if service == "hors_service":
        return OUT
    if service != "en_service":
        return UNKNOWN
    return {"libre": FREE, "occupe": OCCUPIED, "reserve": OCCUPIED}.get(use, UNKNOWN)


def read_dynamic(lines, now):
    """Newest report of each point, and the newest report of each feed.

    A feed is an operator (first characters of the point) in one writing of the time: the national file joins several
    sources, and the same operator can be up to date in one and late in another.
    """
    points, feeds = {}, {}
    for row in csv.DictReader(lines):
        point = (row.get("id_pdc_itinerance") or "").strip()
        t = when(row.get("horodatage") or "")
        if not point or t is None or t[0] > now + FUTURE_S:
            continue
        at, feed = min(t[0], now), (point[:OPERATOR], t[1])
        feeds[feed] = max(feeds.get(feed, 0), at)
        old = points.get(point)
        state = state_of(row.get("etat_pdc"), row.get("occupation_pdc"))
        if old is None or at > old.at:
            points[point] = Report(at, state, feed)
        elif at == old.at and state != old.state:  # two sources contradict each other: neither is believed
            points[point] = old._replace(state=UNKNOWN)
    return points, feeds


def read_static(lines):
    """{point: (station, fast)}"""
    stations = {}
    for row in csv.DictReader(lines):
        point, station = row["id_pdc_itinerance"].strip(), row["id_station_itinerance"].strip()
        if not point or not station:
            continue
        try:
            kw = float(row["puissance_nominale"])
        except ValueError:
            kw = 0.0
        stations[point] = (station, (kw / 1000 if kw >= 1000 else kw) >= FAST_KW)
    return stations


def believed(report, fast, now):
    age = now - report.at
    if report.state == OCCUPIED and fast and age > OCCUPIED_FAST_MAX_S:
        return UNKNOWN
    if report.state in (FREE, OCCUPIED) and age > STATE_MAX_S:
        return UNKNOWN
    return report.state


def stations_of(points, feeds, static, now):
    """One row per station; its network time is the oldest of its points' feeds: no point is said fresher than it is."""
    rows = {}
    for point, report in points.items():
        place = static.get(point)
        if place is None:
            continue
        station, fast = place
        row = rows.setdefault(station, [0] * 8 + [0, now, 0])
        state = believed(report, fast, now)
        row[state] += 1
        if fast:
            row[4 + state] += 1
            row[10] = max(row[10], report.at)
        row[8] = max(row[8], report.at)
        row[9] = min(row[9], feeds[report.feed])
    # The points of the station that nobody reports on are not known: « 1 free of 1 » would hide the others.
    for point, (station, fast) in static.items():
        if point not in points and station in rows:
            rows[station][UNKNOWN] += 1
            if fast:
                rows[station][4 + UNKNOWN] += 1
    # Ages when the file was made, in minutes and never rounded down: shorter than times, and no clock to compare.
    return {station: row[:8] + [-((at - now) // 60) if at else 0 for at in row[8:]]
            for station, row in rows.items() if now - row[9] <= NETWORK_MAX_S}


def write(out, rows, now, newest):
    """Immutable data file, then the index last, so a reader never sees an index naming a missing file."""
    os.makedirs(out, exist_ok=True)
    body = io.StringIO()
    body.write("#%s\tproduced_s=%d\n" % (FORMAT, now))
    body.write("\t".join(COLUMNS) + "\n")
    for station in sorted(rows):
        body.write(station + "\t" + "\t".join(map(str, rows[station])) + "\n")
    data = gzip.compress(body.getvalue().encode("utf-8"), mtime=0)
    name = "chargers-FR-%d.tsv.gz" % now
    replace(os.path.join(out, name), data)
    index = {"format": FORMAT, "file": name, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
             "produced_s": now, "newest_s": newest, "stations": len(rows), "attribution": ATTRIBUTION}
    replace(os.path.join(out, "chargers-FR.json"), json.dumps(index, ensure_ascii=False, sort_keys=True).encode())
    files = sorted((int(f[12:-7]), f) for f in os.listdir(out)
                   if f.startswith("chargers-FR-") and f.endswith(".tsv.gz") and f[12:-7].isdigit())
    for i, (made, f) in enumerate(files):
        if f != name and (i < len(files) - KEEP_FILES or now - made > KEEP_AGE_S):
            os.remove(os.path.join(out, f))
    return index


def replace(path, data):
    tmp = path + ".tmp"
    with open(tmp, "wb") as f:
        f.write(data)
    os.replace(tmp, path)


def download(url, path):
    """To a file: the static one is 130 MB, too much for the memory of the container."""
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept-Encoding": "gzip"})
    tmp = path + ".tmp"
    with urllib.request.urlopen(req, timeout=60) as r, open(tmp, "wb") as f:
        body = gzip.GzipFile(fileobj=r) if r.headers.get("Content-Encoding") == "gzip" else r
        while True:
            block = body.read(1 << 16)
            if not block:
                break
            f.write(block)
    os.replace(tmp, path)


def read_file(path, reader, *args):
    with open(path, newline="", encoding="utf-8", errors="replace") as f:
        return reader(f, *args)


class Relay:
    def __init__(self, out, state, fetch=download):
        self.out, self.state, self.fetch = out, state, fetch
        self.static, self.static_at, self.static_tried = {}, 0, 0
        self.known = 0
        os.makedirs(state, exist_ok=True)

    def path(self, name):
        return os.path.join(self.state, name)

    def refresh_static(self, now):
        """The points of each station, kept as a small file: a restart does not download 130 MB again."""
        kept = self.path("points.tsv")
        if not self.static and os.path.exists(kept):
            with open(kept, encoding="utf-8") as f:
                self.static_at = int(f.readline())
                for line in f:
                    point, station, fast = line.rstrip("\n").split("\t")
                    self.static[point] = (station, fast == "1")
        if now - self.static_at < STATIC_EVERY_S or now - self.static_tried < STATIC_RETRY_S:
            return
        self.static_tried = now
        source = self.path("static.csv")
        try:
            self.fetch(STATIC, source)
            points = read_file(source, read_static)
            if len(points) < MIN_SHARE * len(self.static):
                raise ValueError("only %d points" % len(points))
            self.static, self.static_at = points, now
            lines = ["%d\n" % now] + ["%s\t%s\t%d\n" % (p, s, fast) for p, (s, fast) in points.items()]
            replace(kept, "".join(lines).encode("utf-8"))
        except Exception as e:  # yesterday's points still serve
            print("static file not used: %s" % type(e).__name__, flush=True)
        finally:
            if os.path.exists(source):
                os.remove(source)

    def cycle(self, now):
        self.refresh_static(now)
        source = self.path("dynamic.csv")
        self.fetch(DYNAMIC, source)
        points, feeds = read_file(source, read_dynamic, now)
        rows = stations_of(points, feeds, self.static, now)
        if not rows or len(rows) < MIN_SHARE * self.known:
            raise ValueError("only %d stations" % len(rows))
        self.known = len(rows)
        return write(self.out, rows, now, max(feeds.values()))


def run(relay, clock=time.time, sleep=time.sleep, once=False):
    while True:
        now = int(clock())
        try:
            index = relay.cycle(now)
            stamp = datetime.fromtimestamp(now, timezone.utc).isoformat(timespec="seconds")
            print("%s stations=%d size=%d" % (stamp, index["stations"], index["size"]), flush=True)
        except Exception as e:  # nothing is written: the last file grows old, and the app stops believing it
            print("not updated: %s" % type(e).__name__, flush=True)
            if once:
                return 1
        if once:
            return 0
        sleep(POLL_S)


class Server(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        """A reader that hangs up is not an error, and the default would write its address in the log."""


def handler(out):
    """Serves the index and the files it names, nothing else. Nothing about who asks is written."""
    class Handler(BaseHTTPRequestHandler):
        server_version = "VoltNavChargers/1"
        sys_version = ""
        timeout = 20

        def log_message(self, fmt, *args):
            pass

        def do_GET(self):
            name = self.path.split("?")[0].rsplit("/", 1)[-1]
            index = name == "chargers-FR.json"
            data = None
            if index or DATA_FILE.fullmatch(name):
                try:
                    with open(os.path.join(out, name), "rb") as f:
                        data = f.read()
                except OSError:
                    pass
            if data is None:
                return self.answer(404, b"", [])
            etag = '"%s"' % hashlib.sha256(data).hexdigest()[:32]
            headers = [("ETag", etag), ("Cache-Control", "no-cache" if index else "public, max-age=3600, immutable"),
                       ("Content-Type", "application/json" if index else "application/octet-stream")]
            if self.headers.get("If-None-Match") == etag:
                return self.answer(304, b"", headers)
            self.answer(200, data, headers)

        def answer(self, status, data, headers):
            self.send_response(status)
            for key, value in headers:
                self.send_header(key, value)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    return Handler


def check(out, now):
    try:
        with open(os.path.join(out, "chargers-FR.json"), encoding="utf-8") as f:
            index = json.load(f)
        with open(os.path.join(out, index["file"]), "rb") as f:
            data = f.read()
    except (OSError, ValueError, KeyError) as e:
        return 2, "FAIL no readable index or file: %s" % type(e).__name__
    if len(data) != index["size"] or hashlib.sha256(data).hexdigest() != index["sha256"]:
        return 2, "FAIL file does not match its index"
    age = now - index["produced_s"]
    if age > 5 * POLL_S:
        return 2, "FAIL produced %d s ago" % age
    source = now - index.get("newest_s", now)
    if source > SOURCE_FAIL_S:
        return 2, "FAIL newest report of the source %d s ago" % source
    if age > 2 * POLL_S or source > SOURCE_WARN_S:
        return 1, "WARN age %d s, newest report %d s ago" % (age, source)
    return 0, "OK %d stations, age %d s" % (index["stations"], age)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("mode", choices=["run", "once", "build", "check"])
    ap.add_argument("files", nargs="*")
    ap.add_argument("--out", required=True)
    ap.add_argument("--state")
    ap.add_argument("--now", type=int)
    ap.add_argument("--port", type=int, help="with run: also serve the files on this port")
    args = ap.parse_args(argv)
    now = args.now or int(time.time())
    if args.mode == "check":
        code, message = check(args.out, now)
        print(message)
        return code
    if args.mode == "build":
        if len(args.files) != 2:
            ap.error("build needs the dynamic and the static file")
        points, feeds = read_file(args.files[0], read_dynamic, now)
        rows = stations_of(points, feeds, read_file(args.files[1], read_static), now)
        print(json.dumps(write(args.out, rows, now, max(feeds.values(), default=0))))
        return 0
    if not args.state:
        ap.error("--state is needed")
    if args.port and args.mode == "run":
        server = Server(("0.0.0.0", args.port), handler(args.out))
        threading.Thread(target=server.serve_forever, daemon=True).start()
    return run(Relay(args.out, args.state), once=args.mode == "once")


if __name__ == "__main__":
    sys.exit(main())
