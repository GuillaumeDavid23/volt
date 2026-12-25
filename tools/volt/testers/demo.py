"""Back office with invented testers, to look at the pages: python3 demo.py EMPTY_FOLDER [PORT]. Never for a real server.

For the app on an emulator of the same computer: debug APK built with -Pvolt.testServer=PORT (docs/volt/TESTERS.md).

Starts the telemetry service and this one on 127.0.0.1 and prints a login. Every name and figure is made up.
"""

import base64
import os
import random
import subprocess
import sys
import time
import uuid

import codes
import server
from store import DAY_MS, Store
from telemetry_link import TelemetryLink

HERE = os.path.dirname(os.path.abspath(__file__))
SEED = r"""
import random, sys, time
from store import Store
clients = []
st, rnd, now = Store(sys.argv[1]), random.Random(4), int(time.time() * 1000)
_, prov = st.add_client("testers", "provisioner"); _, reader = st.add_client("back office", "reader")
for d in range(9):
    cid, _ = st.add_client("demo-%d" % d, "device")
    clients.append(cid)
    for s in range(6):
        vc, sid = (30520100 if s > 2 else 30512010), "demo%d-%d" % (d, s)
        t0, seq, trip = now - rnd.randrange(1, 12) * 86400000, 0, "t%d%d" % (d, s)
        def ev(t, etype, **f):
            global seq
            seq += 1
            return {"id": "%s:%d" % (sid, seq), "sid": sid, "seq": seq, "t": t0 + t * 1000, "type": etype, "f": f}
        soc = rnd.randrange(55, 95); pred = soc - 22; end = pred + rnd.choice([-4, -3, -2, -1, 0, 1, 2]) * (1 if s > 2 else 2)
        evs = [ev(0, "session_start", app_version="5.1-demo" if s > 2 else "5.0-demo", version_code=vc, android_sdk=36, device_model="Demo",
                  vehicle="v%d" % d, vehicle_profile=["peugeot_e208_2020", "hyundai_kona_48"][d % 2], usable_kwh=46.0),
               ev(5, "route_built", outcome="ready", route_ms=rnd.randrange(700, 1500) if s > 2 else rnd.randrange(1200, 2600)),
               ev(6, "search_quality", first_ms=rnd.randrange(60, 240), results=rnd.randrange(0, 9)),
               ev(10, "trip_start", trip=trip, vehicle="v%d" % d, vehicle_profile=["peugeot_e208_2020", "hyundai_kona_48"][d % 2],
                  usable_kwh=46.0, powertrain="ELECTRIC", soc_start_pct=soc, soc_source="MEASURED" if d % 3 else "MANUAL", distance_m=61000),
               ev(11, "energy_prediction", trip=trip, reason="initial", soc_pct=soc, soc_arrival_pct=pred, soc_arrival_prudent_pct=pred - 3),
               ev(12, "energy_contrib", trip=trip, reason="initial", predicted_wh=(soc - pred) * 460),
               ev(2700, "trip_end", trip=trip, soc_end_pct=end, soc_source="MEASURED" if d % 3 else "MANUAL", distance_m=rnd.randrange(30000, 90000), duration_ms=2700000,
                  reason="arrived", prediction_comparable=True, driven_observed_kwh=10.2, driven_predicted_kwh=9.8 + rnd.random())]
        if d == 3 and s == 1:
            evs.append(ev(2800, "crash", exception="IllegalStateException", stack="fr.hexoria.volt.Demo.run(Demo.kt:1)", message="exemple"))
        st.ingest(cid, {"schema": 1, "events": evs})
    if d < 5:
        st.set_consents(cid, {"levels": [["tech", "nav", "energy"], ["energy"], ["tech", "nav"]][d % 3], "t": now, "text_version": 2})
print(prov); print(reader); print(",".join(clients))
"""


def main(folder, port):
    if os.listdir(folder):
        sys.exit("the folder must be empty")
    tel_dir, tel_db = os.path.join(HERE, "..", "telemetry"), os.path.join(folder, "telemetry.db")
    prov, reader, clients = subprocess.run([sys.executable, "-c", SEED, tel_db], cwd=tel_dir, check=True, capture_output=True, text=True).stdout.split()
    tel = subprocess.Popen([sys.executable, "server.py"], cwd=tel_dir, env={**os.environ, "DB_PATH": tel_db, "PORT": str(port + 1), "LISTEN_HOST": "127.0.0.1"})
    try:
        time.sleep(1)
        st, rnd = Store(os.path.join(folder, "testers.db")), random.Random(4)
        api = server.Api(st, TelemetryLink("http://127.0.0.1:%d" % (port + 1), prov, reader), play_url="https://play.google.com/apps/internaltest/demo")
        for vc, name, state, grp, pc in ((30520100, "Alpha 5.1 (démo)", "active", ["famille"], 50), (30512010, "Alpha 5 (démo)", "active", [], 100)):
            st.put_release({"version_code": vc, "name": name, "channel": "alpha", "state": state, "groups": grp, "percent": pc, "size": 190_000_000,
                            "sha256": "0" * 64, "file": "VoltNav-%d-demo-arm64.apk" % vc, "notes": "Exemple de notes\nRecherche plus rapide"})
        st.put_release({"version_code": 30520110, "name": "Test Google Play (démo)", "channel": "play", "state": "active", "notes": "Exemple"})
        words = {"exit": ("Sortie annoncée trop tard sur l'autoroute", "Annonce de sortie"), "voice": ("La voix a coupé la musique sans la reprendre", "Voix et musique"),
                 "range": ("5 % de moins que prévu à l'arrivée", None), "charging": ("Borne indiquée libre, elle était en panne", "Borne en panne"),
                 "suggestion": ("Pouvoir enregistrer un trajet régulier", None)}
        for i, name in enumerate(("Camille", "Lou", "Sacha", "Alix", "Charlie", "Noa", "Maxime")):
            _, code = st.create_invitation(name, "famille" if i < 3 else "amis", "play" if i > 4 else "alpha")
            d = api.enroll({"code": code, "install_id": str(uuid.uuid4()), "username": name + "_demo", "age_15": True, "platform": "ios" if i == 2 else "android", "version_code": 30520100 if i < 3 else 30512010})
            dev = st.device(d["device"])
            st.set_telemetry_client(dev["id"], clients.split(",")[i])
            st.seen(dev, 30520100 if i < 3 else 30512010)
            for cat in rnd.sample(sorted(words), 2):
                rid = str(uuid.uuid4())
                st.add_report(dev, {"id": rid, "t": st.clock() - rnd.randrange(1, 9 * DAY_MS), "category": cat, "consent": 1, "comment": words[cat][0],
                                    "source": rnd.choice(["form", "marker", "trip"]), "context": {"phone": "Téléphone %d" % (i % 3), "vehicle": ["peugeot_e208_2020", "hyundai_kona_48"][i % 2], "route": {"distance_km": 61, "recalculs": 1}, "reseau": "4G"}})
                st.update_report(dev["id"], rid, {"topic": words[cat][1], "status": rnd.choice(["new", "new", "confirmed", "in_progress"])})
        _, invitation = st.create_invitation("Dominique", "amis")
        st.create_mission({"kind": "search", "title": "Chercher un lieu avant de partir", "body": "À l'arrêt, cherchez un commerce que vous connaissez et dites s'il est au bon endroit."})
        password = base64.b32encode(os.urandom(10)).decode().lower()
        secret = st.set_admin("demo", password)
        print("http://127.0.0.1:%d/admin/ demo %s %s" % (port, password, secret), flush=True)
        print("invitation for the app: " + codes.show_code(invitation), flush=True)
        print("code now: " + codes.totp(secret, int(time.time()) // 30), flush=True)
        server.Server(("127.0.0.1", port), server.make_handler(api, server.Limiter(6000), False, False)).serve_forever()
    finally:
        tel.terminate()


if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 8191)
