#!/usr/bin/env python3
"""python3 tools/volt-e2e/chargers_mock_test.py"""

import gzip
import hashlib
import json
import tempfile
import threading
import unittest
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path

import chargers_mock as mock

KNOWN = [("A", 49.0, 2.0), ("B", 49.0005, 2.0), ("C", 49.1, 2.0)]


class ChargersMockTest(unittest.TestCase):
    def rows(self, mode):
        lines = mock.table(KNOWN, mode, 1_000_000)[0].splitlines()
        return lines[0], {f[0]: dict(zip(mock.COLUMNS[1:], map(int, f[1:]))) for f in (l.split("\t") for l in lines[2:])}

    def test_only_the_stations_of_the_place_are_out(self):
        _, rows = self.rows("out 49.0 2.0")
        self.assertEqual({"A": 4, "B": 4, "C": 0}, {name: row["out"] for name, row in rows.items()})
        self.assertEqual(2, rows["C"]["fast_free"])

    def test_the_stations_of_the_place_are_taken_since(self):
        _, rows = self.rows("busy 49.0 2.0")
        self.assertEqual({"A": (4, 2), "B": (4, 2), "C": (2, 30)}, {n: (r["fast_occupied"], r["changed_min"]) for n, r in rows.items()})

    def test_old_and_contradictory_files(self):
        self.assertIn(f"produced_s={1_000_000 - 10800}", self.rows("stale")[0])
        self.assertEqual(4320, self.rows("unmoved")[1]["A"]["changed_min"])
        self.assertGreater(self.rows("clash")[1]["A"]["fast_free"], self.rows("clash")[1]["A"]["free"])

    def test_the_app_reads_the_file_of_the_index(self):
        with tempfile.TemporaryDirectory() as folder:
            pack, mode = Path(folder, "pack"), Path(folder, "mode")
            pack.write_bytes(gzip.compress(b"# note\nA\t49.0\t2.0\t150\tCCS\n"))
            server = ThreadingHTTPServer(("127.0.0.1", 0), mock.make_handler(mode, mock.stations(pack)))
            threading.Thread(target=server.serve_forever, daemon=True).start()
            read = lambda name: urllib.request.urlopen(f"http://127.0.0.1:{server.server_port}/bornes/{name}").read()
            for said, same in (("free", True), ("broken", False)):
                mode.write_text(said)
                index = json.loads(read("chargers-FR.json"))
                self.assertRegex(index["file"], r"^chargers-FR-[0-9]{1,12}\.tsv\.gz$")
                self.assertEqual(same, hashlib.sha256(read(index["file"])).hexdigest() == index["sha256"])
            mode.write_text("503")
            with self.assertRaises(urllib.error.HTTPError) as down:
                read("chargers-FR.json")
            down.exception.close()
            server.shutdown()
            server.server_close()


if __name__ == "__main__":
    unittest.main()
