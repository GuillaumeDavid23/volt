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
