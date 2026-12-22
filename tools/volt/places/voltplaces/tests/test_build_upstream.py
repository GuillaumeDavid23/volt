import unittest

from voltplaces.build import exclude_upstream


class ExcludeUpstreamTest(unittest.TestCase):
    def test_drops_every_overture_record_citing_the_dataset(self):
        recs = [dict(src="overture", provider="AllThePlaces"), dict(src="overture", provider="AllThePlaces+meta"),
                dict(src="overture", provider="meta"), dict(src="sirene", provider="SIRENE")]
        kept, n = exclude_upstream(recs, ("AllThePlaces",))
        self.assertEqual(n, 2)
        self.assertEqual([r["provider"] for r in kept], ["meta", "SIRENE"])


if __name__ == "__main__":
    unittest.main()


class VerifiedPositionsTest(unittest.TestCase):
    def test_file_loads_and_applies(self):
        from voltplaces import build
        v = build.load_verified()
        self.assertGreaterEqual(len(v), 12)
        moved = {"vid": "vn:FR-80:0008100", "lat": 50.1567, "lon": 2.3434, "attrs": {"pin": "lieu"}, "attr_src": {}}
        bad = {"vid": "vn:FR-80:0016932", "lat": 50.0, "lon": 2.0, "attrs": {"pin": "lieu"}, "attr_src": {}}
        other = {"vid": "vn:FR-80:0000001", "lat": 50.0, "lon": 2.0, "attrs": {"pin": "lieu"}, "attr_src": {}}
        self.assertEqual(build.apply_verified([moved, bad, other], v), 2)
        self.assertEqual((moved["lat"], moved["attrs"]["pin"]), (50.156513, "releve_ortho"))
        self.assertEqual(moved["attrs"]["pin_original"], [50.1567, 2.3434])
        self.assertEqual((bad["lat"], bad["attrs"]["pin"]), (50.0, "douteuse"))
        self.assertEqual(other["attrs"], {"pin": "lieu"})

    def test_matches_by_source_key(self):
        from voltplaces import build
        v = {"siret:123": {"lat": None, "lon": None, "entrances": [], "date": "2026-12-21", "note": "test"}}
        p = {"vid": "vn:FR-14:0000001", "keys": ["ovt:x", "siret:123"], "lat": 49.0, "lon": 0.5, "attrs": {"pin": "lieu"}, "attr_src": {}}
        self.assertEqual(build.apply_verified([p], v), 1)
        self.assertEqual(p["attrs"]["pin"], "douteuse")
