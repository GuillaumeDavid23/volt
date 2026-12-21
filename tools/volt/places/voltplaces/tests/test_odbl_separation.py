"""Permanent ODbL separation tests (LICENSES.md §7): the core pack must be the same whether or not OSM was read,
over successive generations sharing a registry, incremental updates and the migration of an old registry.

Synthetic data only (no real OSM in the repository): one square commune, a few Overture and SIRENE observations,
a few OSM features. Each test builds packs with build.run in a temporary directory.
"""
from __future__ import annotations

import glob
import os
import pickle
import shutil
import sqlite3
import tempfile
import unittest

try:
    import duckdb  # noqa: F401
    import pyarrow  # noqa: F401
    HAVE_DEPS = True
except ImportError:  # pragma: no cover
    HAVE_DEPS = False

ZONE = "FR-80"
LAT, LON = 50.0, 2.0
# Core tables compared between the run with OSM and the run without (meta compared apart, without its build time).
CORE_TABLES = ("place", "source", "name", "ref", "attr", "alias", "commune", "charger_link")


def _ov(i, name, cat, dlat, dlon, conf=0.9):
    return dict(src="overture", src_id=f"ov{i}", license="CDLA-Permissive-2.0", name=name, brand=None, cat=cat,
                lat=LAT + dlat, lon=LON + dlon, street=f"{i} rue de test", postcode="80000", city="Testville",
                citycode="80001", phone=None, website=None, status="open", updated=1_700_000_000, conf=conf,
                provider="meta", names_alt=[], attrs=None)


def _osm(i, name, cat, dlat, dlon, extra_tags=None):
    tags = {"name": name, **(extra_tags or {})}
    return dict(src_id=f"osm:n{i}", cat=cat, lat=LAT + dlat, lon=LON + dlon, tags=tags)


# Day 1: three Overture places; OSM knows the bakery (matched, with opening hours) and a café nobody else knows.
DAY1_OV = [_ov(1, "Boulangerie Dupont", "food.bakery", 0.0010, 0.0010),
           _ov(2, "Pharmacie du Centre", "services.pharmacy", -0.0020, 0.0015),
           _ov(3, "Supermarché Test", "food.supermarket", 0.0030, -0.0025)]
DAY1_OSM = [_osm(10, "Boulangerie Dupont", "food.bakery", 0.00101, 0.00102, {"opening_hours": "Mo-Sa 07:00-19:00"}),
            _osm(11, "Café des Amis", "food.cafe", -0.0040, -0.0040)]
# Day 2: Overture now also has the café (the OSM-only place of day 1 gets a core place); a new restaurant appears.
DAY2_OV = DAY1_OV + [_ov(4, "Café des Amis", "food.cafe", -0.00401, -0.00398),
                     _ov(5, "Restaurant Le Test", "food.restaurant", 0.0045, 0.0040)]
DAY2_OSM = DAY1_OSM + [_osm(12, "Kiosque OSM", "food.convenience", -0.0045, 0.0045)]


def _write_work(work, ov, osm_pois):
    import duckdb

    from voltplaces.sources import write_obs
    os.makedirs(work, exist_ok=True)
    write_obs(ov, os.path.join(work, "obs_overture.parquet"))
    con = duckdb.connect()
    con.execute("INSTALL spatial; LOAD spatial")
    d = 0.05
    poly = f"POLYGON(({LON - d} {LAT - d}, {LON + d} {LAT - d}, {LON + d} {LAT + d}, {LON - d} {LAT + d}, " \
           f"{LON - d} {LAT - d}))"
    con.execute(f"""COPY (SELECT '80001' code_insee, 'Testville' nom, '80' dep, 5000 population,
                         '80000' code_postal, ST_AsWKB(ST_GeomFromText('{poly}')) wkb)
                    TO '{work}/communes.parquet' (FORMAT parquet)""")
    con.execute(f"""COPY (SELECT '80001' code_insee, 'Testville' nom, '80' dep, {LAT} lat, {LON} lon,
                         5000 population, 'commune' kind)
                    TO '{work}/commune_names.parquet' (FORMAT parquet)""")
    con.execute(f"""COPY (SELECT 'FRTST0001' station, 'Borne test' name, NULL::VARCHAR brand, 'Op' operator,
                         'Voirie' implantation, '1 rue de test' address, '80001' citycode, {LAT + 0.0011} lat,
                         {LON + 0.0011} lon, 2 pdc, 22.0 max_kw, false ccs)
                    TO '{work}/irve_stations.parquet' (FORMAT parquet)""")
    if osm_pois is not None:
        with open(os.path.join(work, "osm.pkl"), "wb") as f:
            pickle.dump({"pois": osm_pois, "parkings": [], "entrances": [], "roads": []}, f)


def _rows(path, table):
    db = sqlite3.connect(path)
    try:
        cols = [r[1] for r in db.execute(f"PRAGMA table_info({table})")]
        if not cols:
            return None
        # attr.updated is the source date of the attribute, not the build date: kept.
        return sorted(db.execute(f"SELECT * FROM {table}").fetchall(), key=repr)
    finally:
        db.close()


def _meta(path):
    db = sqlite3.connect(path)
    try:
        # generated (wall-clock time) and build (random generation id) are the only values allowed to differ.
        return {k: v for k, v in db.execute("SELECT key, value FROM meta") if k not in ("generated", "build")}
    finally:
        db.close()


@unittest.skipUnless(HAVE_DEPS, "duckdb and pyarrow needed")
class OdblSeparationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        from voltplaces import build
        build.log = lambda *a: None
        cls.tmp = tempfile.mkdtemp(prefix="vp-odbl-")
        cls.out = {}
        # Two chains of two generations each, one registry per chain: with OSM and without.
        for chain in ("with", "without"):
            reg = os.path.join(cls.tmp, chain, "reg")
            os.makedirs(reg)
            for day, ov, osm_pois in (("2026-12-01", DAY1_OV, DAY1_OSM), ("2026-12-15", DAY2_OV, DAY2_OSM)):
                work = os.path.join(cls.tmp, chain, day, "work")
                out = os.path.join(cls.tmp, chain, day, "out")
                os.makedirs(out)
                _write_work(work, ov, osm_pois if chain == "with" else None)
                osm_pkl = os.path.join(work, "osm.pkl") if chain == "with" else None
                build.run(work, out, [ZONE], day, day, osm_pkl, registry_dir=reg)
                cls.out[(chain, day)] = out

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.tmp, ignore_errors=True)

    def core(self, chain, day):
        return os.path.join(self.out[(chain, day)], f"places-{ZONE}.sqlite")

    def layer(self, chain, day):
        return os.path.join(self.out[(chain, day)], f"places-osm-{ZONE}.sqlite")

    def test_core_identical_with_and_without_osm_each_generation(self):
        for day in ("2026-12-01", "2026-12-15"):
            for t in CORE_TABLES:
                self.assertEqual(_rows(self.core("with", day), t), _rows(self.core("without", day), t), (day, t))
            mw, mo = _meta(self.core("with", day)), _meta(self.core("without", day))
            self.assertEqual(mw, mo, day)

    def test_core_has_no_osm_trace(self):
        for day in ("2026-12-01", "2026-12-15"):
            db = sqlite3.connect(self.core("with", day))
            self.assertEqual(db.execute("SELECT count(*) FROM source WHERE license LIKE '%odbl%' OR src = 'osm'")
                             .fetchone()[0], 0)
            self.assertEqual(db.execute("SELECT count(*) FROM attr WHERE src = 'osm'").fetchone()[0], 0)
            self.assertEqual(db.execute("SELECT count(*) FROM ref WHERE ns = 'osm'").fetchone()[0], 0)
            # No id of the OSM-only range, as a place or as either side of an alias.
            n = db.execute("SELECT count(*) FROM place WHERE CAST(substr(sid, -7) AS INTEGER) >= 5000001").fetchone()
            self.assertEqual(n[0], 0)
            n = db.execute("SELECT count(*) FROM alias WHERE CAST(substr(old, -7) AS INTEGER) >= 5000001 "
                           "OR CAST(substr(new, -7) AS INTEGER) >= 5000001").fetchone()
            self.assertEqual(n[0], 0)
            db.close()

    def test_osm_only_place_numbered_in_its_own_range(self):
        db = sqlite3.connect(self.layer("with", "2026-12-01"))
        sids = [r[0] for r in db.execute("SELECT sid FROM place")]
        db.close()
        self.assertEqual(len(sids), 1)
        self.assertTrue(sids[0].startswith(f"vn:{ZONE}:5"), sids)

    def test_osm_only_place_later_matched_becomes_alias_in_layer_only(self):
        lay1 = sqlite3.connect(self.layer("with", "2026-12-01"))
        cafe_osm = lay1.execute("SELECT sid FROM place WHERE name = 'Café des Amis'").fetchone()[0]
        lay1.close()
        core2 = sqlite3.connect(self.core("with", "2026-12-15"))
        cafe_core = core2.execute("SELECT sid FROM place WHERE name = 'Café des Amis'").fetchone()[0]
        self.assertIsNone(core2.execute("SELECT new FROM alias WHERE old = ?", (cafe_osm,)).fetchone())
        core2.close()
        self.assertNotEqual(cafe_core, cafe_osm)
        lay2 = sqlite3.connect(self.layer("with", "2026-12-15"))
        self.assertEqual(lay2.execute("SELECT new FROM alias WHERE old = ?", (cafe_osm,)).fetchone(), (cafe_core,))
        # The new OSM-only place of day 2 follows in the OSM range.
        kiosk = lay2.execute("SELECT sid FROM place WHERE name = 'Kiosque OSM'").fetchone()[0]
        lay2.close()
        self.assertGreater(int(kiosk[-7:]), int(cafe_osm[-7:]))

    def test_ids_stable_across_generations(self):
        for chain in ("with", "without"):
            a = dict((n, s) for s, n in sqlite3.connect(self.core(chain, "2026-12-01")).execute(
                "SELECT sid, name FROM place"))
            b = dict((n, s) for s, n in sqlite3.connect(self.core(chain, "2026-12-15")).execute(
                "SELECT sid, name FROM place"))
            for name, sid in a.items():
                self.assertEqual(b.get(name), sid, (chain, name))

    def test_layer_paired_with_its_core_generation(self):
        from voltplaces import validate
        for day in ("2026-12-01", "2026-12-15"):
            self.assertEqual(validate.check_pairs([self.core("with", day), self.layer("with", day)]), [])
        # An ODbL layer left over from the previous generation next to a new core is refused.
        mixed = os.path.join(self.tmp, "mixed")
        os.makedirs(mixed, exist_ok=True)
        shutil.copy(self.core("with", "2026-12-15"), mixed)
        shutil.copy(self.layer("with", "2026-12-01"), mixed)
        errs = validate.check_pairs(sorted(glob.glob(os.path.join(mixed, "places-*.sqlite"))))
        self.assertEqual(len(errs), 1)
        self.assertIn("core build", errs[0])

    def test_matched_osm_attributes_only_in_layer(self):
        core = sqlite3.connect(self.core("with", "2026-12-01"))
        bakery = core.execute("SELECT sid FROM place WHERE name = 'Boulangerie Dupont'").fetchone()[0]
        self.assertEqual(core.execute("SELECT count(*) FROM attr WHERE key = 'opening_hours'").fetchone()[0], 0)
        core.close()
        lay = sqlite3.connect(self.layer("with", "2026-12-01"))
        self.assertEqual(lay.execute("SELECT count(*) FROM link WHERE sid = ? AND ns = 'osm'", (bakery,)).fetchone()[0],
                         1)
        self.assertEqual(lay.execute("SELECT value FROM attr WHERE sid = ? AND key = 'opening_hours'", (bakery,))
                         .fetchone(), ("Mo-Sa 07:00-19:00",))
        lay.close()


@unittest.skipUnless(HAVE_DEPS, "duckdb and pyarrow needed")
class RegistryMigrationTest(unittest.TestCase):
    """A registry written before 21/12/2026 (no vn.via, OSM-only places numbered in the core sequence) keeps its ids;
    the OSM aliases it already holds are recognised by the migration and leave the core."""

    def test_old_registry(self):
        from voltplaces.registry import OSM_FIRST, Registry
        tmp = tempfile.mkdtemp(prefix="vp-mig-")
        try:
            path = os.path.join(tmp, "registry.sqlite")
            db = sqlite3.connect(path)
            db.executescript("""
              CREATE TABLE vn(vid TEXT PRIMARY KEY, zone TEXT, created TEXT, last_seen TEXT, replaced_by TEXT,
                              snapshot TEXT);
              CREATE TABLE key(src_key TEXT PRIMARY KEY, vid TEXT, first_seen TEXT, last_seen TEXT);
              CREATE TABLE seq(zone TEXT PRIMARY KEY, next INTEGER);
              INSERT INTO vn VALUES ('vn:FR-80:0000001', 'FR-80', '2026-11-15', '2026-12-01', NULL, NULL);
              INSERT INTO vn VALUES ('vn:FR-80:0000002', 'FR-80', '2026-11-15', '2026-12-01',
                                     'vn:FR-80:0000001', NULL);
              INSERT INTO vn VALUES ('vn:FR-80:0000003', 'FR-80', '2026-12-01', '2026-12-01',
                                     'vn:FR-80:0000001', NULL);
              INSERT INTO key VALUES ('overture:ov1', 'vn:FR-80:0000001', '2026-11-15', '2026-12-01');
              INSERT INTO key VALUES ('overture:ov2', 'vn:FR-80:0000001', '2026-12-01', '2026-12-01');
              -- OSM-only place numbered 3 on 01/12 (shared sequence then), matched to place 1 the same run.
              INSERT INTO key VALUES ('osm:n11', 'vn:FR-80:0000001', '2026-12-01', '2026-12-01');
              INSERT INTO seq VALUES ('FR-80', 4);
            """)
            db.commit()
            db.close()
            reg = Registry(path)
            self.assertEqual(reg.aliases(), [("vn:FR-80:0000002", "vn:FR-80:0000001")])
            self.assertEqual(reg.aliases(osm=True), [("vn:FR-80:0000003", "vn:FR-80:0000001")])
            # Existing ids keep their numbers; new ones continue each sequence.
            self.assertEqual(reg.assign(["overture:ov1"], "FR-80", "2026-12-15")[0], "vn:FR-80:0000001")
            self.assertEqual(reg.assign(["overture:ov9"], "FR-80", "2026-12-15")[0], "vn:FR-80:0000004")
            self.assertEqual(reg.assign(["osm:n12"], "FR-80", "2026-12-15", layer="osm")[0],
                             f"vn:FR-80:{OSM_FIRST:07d}")
            reg.commit()
        finally:
            shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    unittest.main()
