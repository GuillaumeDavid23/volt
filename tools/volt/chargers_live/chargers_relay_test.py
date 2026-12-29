"""Tests on hand-written rows, no network. Run: python3 chargers_relay_test.py"""
import contextlib
import io
import gzip
import json
import os
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request

import chargers_relay as cr

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import irve_pack  # noqa: E402

NOW = cr.when("2027-01-15 12:00:00+00:00")[0]
HEAD = "id_pdc_itinerance,etat_pdc,occupation_pdc,horodatage,etat_prise_type_2"
STATIC_HEAD = "id_station_itinerance,id_pdc_itinerance,puissance_nominale"


def rows(dynamic, static, now=NOW):
    points, feeds = cr.read_dynamic([HEAD] + dynamic, now)
    return cr.stations_of(points, feeds, cr.read_static([STATIC_HEAD] + static), now)


def named(row):
    return dict(zip(cr.COLUMNS[1:], row))


class RelayTest(unittest.TestCase):
    def test_an_old_state_counts_while_its_network_reports(self):
        found = rows(
            ["FRAAAE1,en_service,libre,2027-01-15 05:00:00+00:00,",
             "FRAAAE2,en_service,occupe,2027-01-15 11:58:00+00:00,"],
            ["FRAAAP1,FRAAAE1,150", "FRAAAP2,FRAAAE2,22"])
        row = named(found["FRAAAP1"])
        self.assertEqual((1, 1), (row["free"], row["fast_free"]))
        self.assertEqual((420, 2), (row["changed_min"], row["network_min"]))
        self.assertEqual((1, 0), (found["FRAAAP2"][cr.OCCUPIED], found["FRAAAP2"][4 + cr.OCCUPIED]))

    def test_a_silent_network_is_not_covered_by_another(self):
        found = rows(
            ["FRAAAE1,en_service,libre,2027-01-15 11:59:00+00:00,",
             "FRBBBE1,en_service,libre,2027-01-15 02:00:00+00:00,",
             "FRCCCE1,en_service,libre,2027-01-13 02:00:00+00:00,"],
            ["A,FRAAAE1,50", "B,FRBBBE1,50", "C,FRCCCE1,50"])
        self.assertEqual(600, named(found["B"])["network_min"])
        self.assertNotIn("C", found)

    def test_the_same_operator_in_two_sources(self):
        # The second source stopped yesterday evening: what only it says is not made fresh by the first.
        found = rows(
            ["FRAAAE1,en_service,libre,2027-01-15 11:59:00+00:00,",
             "FRAAAE1,en_service,occupe,2027-01-14 20:00:00,",
             "FRAAAE2,en_service,libre,2027-01-14 21:00:00,"],
            ["A,FRAAAE1,50", "B,FRAAAE2,50"])
        self.assertEqual((1, 1), (named(found["A"])["free"], named(found["A"])["network_min"]))
        self.assertEqual(16 * 60, named(found["B"])["network_min"])

    def test_two_sources_that_contradict_each_other_are_not_believed(self):
        lines = ["FRAAAE1,en_service,libre,2027-01-15 11:59:00+00:00,",
                 "FRAAAE1,hors_service,inconnu,2027-01-15T11:59:00+00:00,",
                 "FRAAAE1,en_service,libre,2027-01-15 12:59:00,"]
        for dynamic in (lines, lines[::-1], lines[1:] + lines[:1]):
            self.assertEqual([0, 0, 0, 1], rows(dynamic, ["A,FRAAAE1,150"])["A"][:4])
        # The newest report settles it, whatever the order.
        later = "FRAAAE1,en_service,occupe,2027-01-15 11:59:30+00:00,"
        self.assertEqual(1, named(rows([later] + lines, ["A,FRAAAE1,150"])["A"])["occupied"])

    def test_a_frozen_source_is_reported(self):
        with tempfile.TemporaryDirectory() as out:
            for age, code in ((1700, 0), (1900, 1), (3700, 2)):
                cr.write(out, {"A": [1, 0, 0, 0, 1, 0, 0, 0, 1, 1, 1]}, NOW, NOW - age)
                self.assertEqual(code, cr.check(out, NOW)[0])

    def test_a_time_without_offset_is_paris_time(self):
        self.assertEqual(NOW, cr.when("2027-01-15 13:00:00")[0])
        self.assertEqual(cr.when("2027-07-01 10:00:00Z")[0], cr.when("2027-07-01 12:00:00")[0])
        self.assertEqual(NOW, cr.when("2027-01-15T13:00:00+01:00")[0])
        self.assertIsNone(cr.when(""))

    def test_a_state_that_lasts_too_long_is_unknown(self):
        fresh = "FRAAAE9,en_service,libre,2027-01-15 11:59:00+00:00,"
        found = rows(
            [fresh, "FRAAAE1,en_service,occupe,2027-01-15 04:00:00+00:00,",
             "FRAAAE2,en_service,occupe,2027-01-15 04:00:00+00:00,",
             "FRAAAE3,en_service,libre,2026-11-15 04:00:00+00:00,",
             "FRAAAE4,hors_service,inconnu,2026-11-15 04:00:00+00:00,"],
            ["FAST,FRAAAE1,150", "SLOW,FRAAAE2,22", "FREE,FRAAAE3,22", "OUT,FRAAAE4,22"])
        self.assertEqual(1, named(found["FAST"])["unknown"])
        self.assertEqual(1, named(found["SLOW"])["occupied"])
        self.assertEqual(1, named(found["FREE"])["unknown"])
        self.assertEqual(1, named(found["OUT"])["out"])

    def test_a_free_state_of_more_than_48_hours_is_unknown_on_an_active_network(self):
        fresh = "FRAAAE9,en_service,libre,2027-01-15 11:59:00+00:00,"
        found = rows(
            [fresh, "FRAAAE1,en_service,libre,2027-01-13 12:01:00+00:00,",
             "FRAAAE2,en_service,libre,2027-01-13 11:59:00+00:00,",
             "FRAAAE3,en_service,occupe,2027-01-13 11:59:00+00:00,"],
            ["YOUNG,FRAAAE1,150", "OLD,FRAAAE2,150", "BUSY,FRAAAE3,22"])
        self.assertEqual((1, 0), (named(found["YOUNG"])["fast_free"], named(found["YOUNG"])["unknown"]))
        self.assertEqual((0, 1, 1), (named(found["OLD"])["fast_free"], named(found["OLD"])["fast_unknown"],
                                     named(found["OLD"])["network_min"]))
        self.assertEqual((0, 1), (named(found["BUSY"])["occupied"], named(found["BUSY"])["unknown"]))

    def test_the_change_of_a_slow_plug_is_not_the_one_of_the_fast_plugs(self):
        found = rows(["FRAAAE1,en_service,libre,2027-01-15 05:00:00+00:00,",
                      "FRAAAE2,en_service,libre,2027-01-15 11:58:00+00:00,"], ["A,FRAAAE1,150", "A,FRAAAE2,22"])
        self.assertEqual((2, 2, 420), tuple(named(found["A"])[c] for c in cr.COLUMNS[9:]))

    def test_the_points_nobody_reports_on_are_unknown(self):
        found = rows(["FRAAAE1,en_service,libre,2027-01-15 11:59:00+00:00,"],
                     ["A,FRAAAE1,150", "A,FRAAAE2,150000", "A,FRAAAE3,"])
        self.assertEqual([1, 0, 0, 2, 1, 0, 0, 1], found["A"][:8])

    def test_a_time_in_the_future_is_dropped(self):
        self.assertEqual({}, rows(["FRAAAE1,en_service,libre,2027-01-15 13:00:00+00:00,"], ["A,FRAAAE1,150"]))

    def test_the_same_fast_chargers_as_the_pack(self):
        self.assertEqual(irve_pack.FAST_KW, cr.FAST_KW)

    def test_cycle_restart_and_failures(self):
        with tempfile.TemporaryDirectory() as d:
            out, state, asked = os.path.join(d, "out"), os.path.join(d, "state"), []
            files = {cr.STATIC: STATIC_HEAD + "\nA,FRAAAE1,150\n",
                     cr.DYNAMIC: HEAD + "\nFRAAAE1,en_service,libre,2027-01-15 11:59:00+00:00,\n"}

            def fetch(url, path):
                asked.append(url)
                with open(path, "w", encoding="utf-8") as f:
                    f.write(files[url])

            index = cr.Relay(out, state, fetch).cycle(NOW)
            self.assertEqual((0, "OK 1 stations, age 60 s"), cr.check(out, NOW + 60))
            with gzip.open(os.path.join(out, index["file"]), "rt", encoding="utf-8") as f:
                self.assertEqual(["#volt-chargers-1\tproduced_s=%d" % NOW, "\t".join(cr.COLUMNS),
                                  "A\t1\t0\t0\t0\t1\t0\t0\t0\t1\t1\t1"], f.read().splitlines())
            again = cr.Relay(out, state, fetch)
            again.cycle(NOW + 180)
            self.assertEqual([cr.STATIC, cr.DYNAMIC, cr.DYNAMIC], asked)
            # An empty file is a failure of the source: the last one stays, and grows old.
            files[cr.DYNAMIC] = HEAD + "\n"
            self.assertRaises(ValueError, again.cycle, NOW + 360)
            self.assertEqual(2, cr.check(out, NOW + 180 + 6 * cr.POLL_S)[0])
            # A static file cut short keeps the points known.
            files[cr.STATIC] = STATIC_HEAD + "\n"
            files[cr.DYNAMIC] = HEAD + "\nFRAAAE1,en_service,libre,2027-01-16 11:59:00+00:00,\n"
            self.assertEqual(1, again.cycle(NOW + cr.DAY_S)["stations"])

    def test_a_reader_that_hangs_up_leaves_no_address_in_the_log(self):
        with tempfile.TemporaryDirectory() as out, contextlib.redirect_stderr(io.StringIO()) as log:
            server = cr.Server(("127.0.0.1", 0), cr.handler(out))
            try:
                raise ConnectionResetError
            except ConnectionResetError:
                server.handle_error(None, ("203.0.113.7", 4242))
            server.server_close()
        self.assertEqual("", log.getvalue())

    def test_only_its_own_files_are_served(self):
        with tempfile.TemporaryDirectory() as out:
            index = cr.write(out, {"A": [1, 0, 0, 0, 1, 0, 0, 0, 1, 1]}, NOW, NOW)
            with open(os.path.join(out, "secret"), "w") as f:
                f.write("x")
            server = cr.Server(("127.0.0.1", 0), cr.handler(out))
            threading.Thread(target=server.serve_forever, daemon=True).start()
            opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
            base = "http://127.0.0.1:%d/" % server.server_port
            try:
                with opener.open(base + "chargers-FR.json") as r:
                    self.assertEqual(index, json.load(r))
                    etag = r.headers["ETag"]
                with opener.open(base + index["file"]) as r:
                    self.assertEqual(index["size"], len(r.read()))
                for path, status, headers in (("secret", 404, {}), ("..%2fsecret", 404, {}), ("", 404, {}),
                                              ("chargers-FR.json", 304, {"If-None-Match": etag})):
                    with self.assertRaises(urllib.error.HTTPError) as e:
                        opener.open(urllib.request.Request(base + path, headers=headers))
                    self.assertEqual(status, e.exception.code)
                    e.exception.close()
            finally:
                server.shutdown()
                server.server_close()


if __name__ == "__main__":
    unittest.main()
