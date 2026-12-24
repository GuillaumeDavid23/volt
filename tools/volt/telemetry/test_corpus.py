"""Tests of the private replay corpus (corpus.py): who agreed, what is kept, who reads it, what erases it."""

import json
import os
import shutil

import corpus
from store import DAY_MS, Store, now_ms
from test_server import ServerBase

HOUR = 3600000
LEVELS = ["nav", "energy", "trace", "corpus"]


class CorpusTest(ServerBase):
    def choose(self, *levels, **more):
        return self.call("POST", "/v1/me/consents", self.dev_token, {"levels": list(levels), "t": now_ms(), "text_version": 2, **more})[1]

    def drive(self, trip="t1", start=None, engine=False):
        """A trip of 20 minutes with everything a phone may send, positions included."""
        t0, sid = start or now_ms() + 1000, "s-" + trip
        rec = lambda n, dt, kind, **f: {"id": "%s:%d" % (sid, n), "sid": sid, "seq": n, "t": t0 + dt, "type": kind, "f": f}  # noqa: E731
        car = {"powertrain": "DIESEL", "fuel": "DIESEL", "fuel_pred_l": 1.2, "fuel_source": "MEASURED"} if engine else {"powertrain": "ELECTRIC"}
        events = [rec(1, 0, "session_start", vehicle="pseudo-7", vehicle_profile="e208", device_model="S26"),
                  rec(2, 1, "trip_start", trip=trip, vehicle="pseudo-7", vehicle_profile="e208", usable_kwh=46.3, temp_c=6.4, **car),
                  rec(3, 2, "gps", lat=49.89412, lon=2.30211, speed_mps=20, alt_m=33.3)]
        for i in range(0 if engine else 41):
            events += [rec(10 + 2 * i, 3 + i * 30000, "energy_sample", trip=trip, kwh_used=0.1 * i, kwh_regen=0.0, battery_temp_c=6.2),
                       rec(11 + 2 * i, 4 + i * 30000, "energy_prediction", trip=trip, soc_pct=60 - i * 0.2, soc_source="MEASURED",
                           remaining_kwh=4 - i * 0.1, kwh_per_point=0.463, soc_arrival_pct=51.0)]
        end = {"fuel_used_l": 1.3, "fuel_source": "MEASURED"} if engine else {}
        events.append(rec(200, 1200010, "trip_end", trip=trip, distance_m=24380, duration_ms=1200000, reason="arrived", **end))
        self.assertEqual(len(events), self.ingest(events)[1]["accepted"])

    def settle(self, days=0):
        self.store.purge(now_ms() + 2 * HOUR + days * DAY_MS)
        return corpus.read(self.store)["trips"]

    def test_kept_only_with_its_own_agreement_and_from_then_on(self):
        self.choose("nav", "energy", "trace")
        self.drive("before", start=now_ms())
        self.assertEqual([], self.settle())
        self.choose(*LEVELS)
        self.assertEqual([], self.settle())  # the earlier trip stays out
        self.drive("after")
        self.assertEqual(1, len(self.settle()))
        self.assertEqual(1, len(self.settle()))  # once per trip

    def test_needs_the_energy_level(self):
        self.assertEqual(["nav"], self.choose("nav", "corpus")["levels"])

    def test_no_place_no_date_no_person(self):
        self.choose(*LEVELS)
        self.drive()
        got = self.settle()[0]
        self.assertEqual((41, 24, 6, "e208", 0, 5, 0.463), (len(got["rows"]), got["distance_km"], got["temp_c"], got["vehicle_profile"], got["group"], got["battery_temp_c"], got["kwh_per_point"]))
        self.assertEqual([0.0, 4, 60, 0.0, 0, 51.0], got["rows"][0])
        text = json.dumps(got)
        for word in ("49.89", "2.302", "33.3", "pseudo-7", "S26", "s-t1", self.dev, str(now_ms())[:6]):
            self.assertNotIn(word, text)

    def test_a_car_with_an_engine_gives_its_litres(self):
        self.choose(*LEVELS)
        self.drive(engine=True)
        got = self.settle()[0]
        self.assertEqual(("DIESEL", 1.2, 1.3, "MEASURED", []), tuple(got[k] for k in ("powertrain", "fuel_pred_l", "fuel_used_l", "fuel_source", "rows")))

    def test_the_test_bench_reads_nothing_else(self):
        self.choose(*LEVELS)
        self.drive()
        self.settle()
        _, bench = self.store.add_client("bench", "tests")
        self.assertEqual(1, len(self.call("GET", "/v1/corpus", bench)[1]["trips"]))
        for path in ("/v1/sessions", "/v1/trips", "/v1/stats", "/v1/analysis/sheets", "/v1/me/export"):
            self.assertEqual(403, self.call("GET", path, bench)[0], path)
        self.assertEqual(403, self.call("DELETE", "/v1/devices/%s/data" % self.dev, bench)[0])
        for other in (self.reader, self.dev_token):
            self.assertEqual(403, self.call("GET", "/v1/corpus", other)[0])

    def test_kept_a_year_after_the_records_are_gone(self):
        self.choose(*LEVELS)
        self.drive()
        self.assertEqual(1, len(self.settle()))
        self.store.db().execute("UPDATE clients SET last_seen_ms=?", (now_ms() + 300 * DAY_MS,))
        self.store.db().commit()
        self.assertEqual(1, len(self.settle(days=300)))
        self.assertEqual(0, self.store.db().execute("SELECT count(*) FROM events").fetchone()[0])
        self.assertEqual([], self.settle(days=366))

    def test_every_way_out_erases_it_even_after_a_restore(self):
        for out in (lambda: self.choose("nav", "energy"), lambda: self.call("DELETE", "/v1/me/data", self.dev_token),
                    lambda: self.store.delete_session("s-t1"), lambda: self.store.forget_device(self.dev)):
            self.tearDown()
            self.setUp()
            self.choose(*LEVELS)
            self.drive()
            self.assertEqual(1, len(self.settle()))
            self.store.db().execute("UPDATE corpus SET made_ms=?", (now_ms(),))
            self.store.db().commit()
            self.store.db().execute("PRAGMA wal_checkpoint(TRUNCATE)")
            backup = self.store.path + ".backup"
            shutil.copy(self.store.path, backup)
            out()
            self.assertEqual([], corpus.read(self.store)["trips"])
            restored = os.path.join(self.tmp.name, "r.db")
            shutil.copy(backup, restored)
            shutil.copy(self.store.path + ".erasures", restored + ".erasures")
            self.assertEqual([], corpus.read(Store(restored))["trips"])

    def test_the_owner_gets_it_in_their_export(self):
        self.choose(*LEVELS)
        self.drive()
        self.settle()
        self.assertIn('"kind": "corpus_trip"', self.call("GET", "/v1/me/export", self.dev_token)[1])
