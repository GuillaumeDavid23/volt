#!/usr/bin/env python3
"""python3 -m unittest tools/volt/maps_pipeline/vps/irve_daily_test.py — real build scripts, file:// sources."""

import csv
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import irve_daily  # noqa: E402

TOOLS = os.path.normpath(os.path.join(HERE, "..", ".."))
COLS = ["id_station_itinerance", "id_pdc_itinerance", "condition_acces", "consolidated_latitude",
        "consolidated_longitude", "datagouv_last_modified", "nom_enseigne", "nom_operateur", "nom_station",
        "tarification", "puissance_nominale", "prise_type_combo_ccs", "prise_type_2", "prise_type_chademo",
        "paiement_cb"]


def irve_csv(path, n):
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, COLS)
        w.writeheader()
        for i in range(n):
            w.writerow({"id_station_itinerance": f"FRXXXP{i:05d}", "id_pdc_itinerance": f"FRXXXE{i:05d}",
                        "condition_acces": "Accès libre", "consolidated_latitude": 50.2 + i * 1e-3,
                        "consolidated_longitude": 2.0, "datagouv_last_modified": "2026-12-18",
                        "nom_enseigne": "Test", "nom_operateur": "Test", "nom_station": f"S{i}", "tarification": "",
                        "puissance_nominale": "50", "prise_type_combo_ccs": "true", "prise_type_2": "false",
                        "prise_type_chademo": "false", "paiement_cb": "true"})


class IrveDailyTest(unittest.TestCase):
    def setUp(self):
        self.d = tempfile.mkdtemp()
        self.key, self.pub = os.path.join(self.d, "k"), os.path.join(self.d, "k.pub")
        subprocess.check_call(["openssl", "genpkey", "-algorithm", "ed25519", "-out", self.key])
        subprocess.check_call(["openssl", "pkey", "-in", self.key, "-pubout", "-out", self.pub])
        self.csv = os.path.join(self.d, "irve.csv")
        self.root = os.path.join(self.d, "publish")

    def tearDown(self):
        shutil.rmtree(self.d)

    def day(self, version, n):
        irve_csv(self.csv, n)
        return irve_daily.run(self.root, TOOLS, self.key, self.pub, version, {"irve.csv": "file://" + self.csv})

    def test_publish_then_hold_back_a_collapsed_file(self):
        self.assertEqual(self.day("261217", 100), 0)
        self.assertEqual(self.day("261218", 98), 0)  # normal daily churn
        self.assertEqual(self.day("261219", 40), 3)  # broken upstream file: yesterday's pack stays
        cur = os.path.realpath(os.path.join(self.root, "irve", "current"))
        self.assertTrue(cur.endswith("261218"))
        self.assertEqual(irve_daily.rows(os.path.join(cur, "irve_stations.pack")), 98)


if __name__ == "__main__":
    unittest.main()
