import os
import tempfile
import unittest

from voltplaces.registry import Registry


class RegistryTest(unittest.TestCase):
    def setUp(self):
        self.path = os.path.join(tempfile.mkdtemp(), "r.sqlite")
        self.r = Registry(self.path)

    def test_stable_across_runs_and_sources(self):
        v1, _ = self.r.assign(["ovt:a", "siret:1"], "FR-80", "2026-12-01")
        self.assertEqual(v1, "vn:FR-80:0000001")
        # Overture id disappears, SIRENE stays: same id.
        v2, _ = self.r.assign(["siret:1"], "FR-80", "2027-01-01")
        self.assertEqual(v1, v2)
        # New Overture id joins later: same id.
        v3, _ = self.r.assign(["ovt:b", "siret:1"], "FR-80", "2027-02-01")
        self.assertEqual(v1, v3)

    def test_merge_keeps_majority_and_aliases(self):
        a, _ = self.r.assign(["ovt:a", "siret:1"], "FR-80", "d1")
        b, _ = self.r.assign(["ovt:b"], "FR-80", "d1")
        c, absorbed = self.r.assign(["ovt:a", "siret:1", "ovt:b"], "FR-80", "d2")
        self.assertEqual(c, a)
        self.assertEqual(absorbed, [b])
        self.assertEqual(self.r.aliases(), [(b, a)])

    def test_numbers_never_reused(self):
        self.r.assign(["ovt:a"], "FR-62", "d1")
        v, _ = self.r.assign(["ovt:z"], "FR-62", "d2")
        self.assertEqual(v, "vn:FR-62:0000002")

    def test_missing_within_grace(self):
        v, _ = self.r.assign(["ovt:a"], "FR-80", "2026-12-01")
        self.r.seen(v, "2026-12-01", {"vid": v, "name": "X"})
        self.assertEqual([s["vid"] for s in self.r.missing("FR-80", "2026-12-20", set())], [v])
        self.assertEqual(self.r.missing("FR-80", "2027-03-01", set()), [])

    def test_filtered_place_is_not_stale(self):
        # Its source is still observed today but a rule (closed, unsigned office…) removed it: not "absent".
        v, _ = self.r.assign(["ovt:a", "siret:1"], "FR-80", "2026-12-01")
        self.r.seen(v, "2026-12-01", {"vid": v, "name": "X"})
        self.assertEqual(self.r.missing("FR-80", "2026-12-20", set(), live_keys={"siret:1"}), [])
        self.assertEqual([s["vid"] for s in self.r.missing("FR-80", "2026-12-20", set(), live_keys={"ovt:z"})], [v])
        # Not in the previous published generation (a trial build produced it): not kept either.
        self.assertEqual(self.r.missing("FR-80", "2026-12-20", set(), published={"vn:FR-80:0009999"}), [])


    def test_osm_only_place_later_matched_becomes_alias(self):
        import tempfile

        from voltplaces.registry import Registry
        r = Registry(tempfile.mktemp())
        osm_only, _ = r.assign(["osm:w1"], "FR-62", "2026-12-20")
        core, _ = r.assign(["ovt:9"], "FR-62", "2026-12-21")
        self.assertEqual(r.attach("osm:w1", core, "2026-12-21"), osm_only)
        # Found through OSM matching: published in the ODbL layer only, never in the core pack.
        self.assertIn((osm_only, core), r.aliases(osm=True))
        self.assertNotIn((osm_only, core), r.aliases())
        self.assertIsNone(r.attach("osm:w1", core, "2026-12-22"))

if __name__ == "__main__":
    unittest.main()


class RegistrySplitTest(unittest.TestCase):
    def test_split_group_gets_two_ids(self):
        r = Registry(os.path.join(tempfile.mkdtemp(), "r.sqlite"))
        a, _ = r.assign(["ovt:a", "ovt:b", "siret:1"], "FR-80", "d1")
        x, _ = r.assign(["ovt:a", "siret:1"], "FR-80", "d2")
        y, _ = r.assign(["ovt:b"], "FR-80", "d2")
        self.assertEqual(x, a)
        self.assertNotEqual(y, a)


class ZoneRegistriesTest(unittest.TestCase):
    def test_parallel_zones_and_border_move(self):
        import tempfile

        from voltplaces.registry import ZoneRegistries
        d = tempfile.mkdtemp()
        a = ZoneRegistries(d, ["FR-80"])
        v80, _ = a.assign(["ovt:1"], "FR-80", "2026-12-20")
        a.commit()
        b = ZoneRegistries(d, ["FR-62"])  # another process, other zone
        v62, _ = b.assign(["ovt:2"], "FR-62", "2026-12-20")
        b.commit()
        self.assertEqual((v80, v62), ("vn:FR-80:0000001", "vn:FR-62:0000001"))
        # next month the place of ovt:1 is attributed to FR-62: new id there, old id aliased
        c = ZoneRegistries(d, ["FR-62"])
        v, absorbed = c.assign(["ovt:1"], "FR-62", "2027-01-20")
        self.assertEqual(v, "vn:FR-62:0000002")
        self.assertIn("vn:FR-80:0000001", absorbed)
        self.assertIn(("vn:FR-80:0000001", "vn:FR-62:0000002"), c.aliases())

    def test_zone_keys_partly_known_here(self):
        import tempfile

        from voltplaces.registry import ZoneRegistries
        d = tempfile.mkdtemp()
        a = ZoneRegistries(d, ["FR-80", "FR-62"])
        v, _ = a.assign(["ovt:1"], "FR-80", "2026-12-20")
        a.commit()
        # one key known in this zone, one new: no other zone to look the new one up in is no error
        v2, _ = a.assign(["ovt:1", "siret:9"], "FR-80", "2026-12-21")
        self.assertEqual(v, v2)
