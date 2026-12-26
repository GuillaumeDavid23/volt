"""What 10, 50, 100 and 500 testers cost: python3 bench.py. Real servers and databases, in a temporary folder.

Measures the three calls that matter (access check of a private file, telemetry batch, back-office overview) with that
many phones registered, 16 at a time, then says what share of the measured capacity a busy hour uses. The load of a
busy hour is an assumption, written below; the timings are those of the machine that runs this, not of the VPS.
"""

import base64
import gzip
import http.client
import json
import os
import subprocess
import sys
import tempfile
import threading
import time
import uuid

import insights
from store import Store
from telemetry_link import TelemetryLink

HERE = os.path.dirname(os.path.abspath(__file__))
TEL = os.path.join(HERE, "..", "telemetry")
# Assumed busy hour: a third of the testers drive for the whole hour and send a batch of 120 records a minute; one in
# twenty downloads a 150 MB region, in 512 KB pieces, each of which asks for an access check.
DRIVING, BATCH, BATCHES_PER_H, DOWNLOADING, PIECES = 1 / 3, 120, 60, 1 / 20, 300


def batch(sid, first, t):
    evs = []
    for i in range(BATCH):
        f = {"speed_mps": 24.31, "nav": True} if i % 2 else {"soc_pct": 61.5, "power_kw": 14.2, "consumption_wh_km": 162, "soc_source": "obd2"}
        evs.append({"id": "%s:%d" % (sid, first + i), "sid": sid, "seq": first + i, "t": t + i * 500, "type": "gps" if i % 2 else "energy_sample", "f": f})
    return gzip.compress(json.dumps({"schema": 1, "events": evs}).encode())


def run(port, make, seconds=2.5, workers=16):
    """Requests per second and latencies (ms) of make(worker, n) -> (method, path, body, headers)."""
    took, stop, lock = [], time.monotonic() + seconds, threading.Lock()

    def work(w):
        c, mine, n = http.client.HTTPConnection("127.0.0.1", port, timeout=30), [], 0
        while time.monotonic() < stop:
            req = make(w, n)
            t0 = time.monotonic()
            c.request(*req)
            r = c.getresponse()
            r.read()
            if r.status != 200:
                raise SystemExit("status %d" % r.status)
            mine.append((time.monotonic() - t0) * 1000)
            n += 1
        with lock:
            took.extend(mine)
    ts = [threading.Thread(target=work, args=(w,)) for w in range(workers)]
    [t.start() for t in ts]
    [t.join() for t in ts]
    took.sort()
    return len(took) / seconds, took[len(took) // 2], took[int(len(took) * 0.95)]


def rss(pid):
    with open("/proc/%d/status" % pid) as f:
        return next(int(x.split()[1]) // 1024 for x in f if x.startswith("VmRSS"))


def main():
    print("| Testeurs | Contrôle d'accès (req/s, 95 %) | Lot de télémétrie (lots/s, 95 %) | Vue d'ensemble | Part utilisée en heure chargée (accès, télémétrie) | Mémoire (accès, télémétrie) | Télémétrie par jour |")
    print("|---|---|---|---|---|---|---|")
    for n, port in ((10, 18200), (50, 18210), (100, 18220), (500, 18230)):
        with tempfile.TemporaryDirectory() as d:
            db, tdb = os.path.join(d, "t.db"), os.path.join(d, "tel.db")
            tokens = subprocess.run([sys.executable, "-c", "import sys\nfrom store import Store\ns=Store(sys.argv[1])\nprint(s.add_client('r','reader')[1])\n"
                                     "for i in range(int(sys.argv[2])):\n print(s.add_client('d%d'%i,'device')[1])", tdb, str(n)],
                                    cwd=TEL, capture_output=True, text=True, check=True).stdout.split()
            st = Store(db)
            _, code = st.create_invitation("x", kind="group", max_uses=100)
            basics = []
            for i in range(n):
                if i % 100 == 0 and i:
                    _, code = st.create_invitation("x", kind="group", max_uses=100)
                dev, key, _ = st.enroll(code, str(uuid.uuid4()), "test%d" % i, age_15=True)
                basics.append("Basic " + base64.b64encode(("%s:%s" % (dev["id"], key)).encode()).decode())
            env = {**os.environ, "RATE_PER_MIN": "100000000"}
            a = subprocess.Popen([sys.executable, "server.py"], cwd=HERE, env={**env, "DB_PATH": db, "PORT": str(port)}, stderr=subprocess.DEVNULL)
            b = subprocess.Popen([sys.executable, "server.py"], cwd=TEL, env={**env, "DB_PATH": tdb, "PORT": str(port + 1), "LISTEN_HOST": "127.0.0.1"},
                                 stderr=subprocess.DEVNULL, stdout=subprocess.DEVNULL)
            try:
                time.sleep(1.5)
                acc = run(port, lambda w, k: ("GET", "/internal/auth", None, {"Authorization": basics[(w * 31 + k) % n], "X-Forwarded-Uri": "/maps/1/A.mwm"}))
                now, sent = int(time.time() * 1000) - 3_600_000, []

                def one(w, k):
                    body = batch("s%d-%d" % (w, k), 0, now)
                    sent.append(len(body))
                    return ("POST", "/v1/ingest", body, {"Authorization": "Bearer " + tokens[1 + (w * 31 + k) % n], "Content-Encoding": "gzip", "Content-Type": "application/json"})
                before = os.path.getsize(tdb)
                tel = run(port + 1, one)
                per_batch = (os.path.getsize(tdb) + os.path.getsize(tdb + "-wal") - before) / len(sent)
                link = TelemetryLink("http://127.0.0.1:%d" % (port + 1), None, tokens[0])
                t0 = time.monotonic()
                insights.overview(st, link)
                view = (time.monotonic() - t0) * 1000
                need_a, need_t = n * DOWNLOADING * PIECES / 3600, n * DRIVING * BATCHES_PER_H / 3600
                # Stored per day: every tester drives one hour a day.
                print("| %d | %d, %d ms | %d, %d ms | %d ms | %.2f %%, %.2f %% | %d Mo, %d Mo | %d Mo |" % (
                    n, acc[0], acc[2], tel[0], tel[2], view, 100 * need_a / acc[0], 100 * need_t / tel[0], rss(a.pid), rss(b.pid),
                    n * BATCHES_PER_H * per_batch / 1e6), flush=True)
            finally:
                a.terminate()
                b.terminate()
                a.wait()
                b.wait()


if __name__ == "__main__":
    main()
