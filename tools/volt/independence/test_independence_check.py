import unittest

import independence_check as ic


class IndependenceCheckTest(unittest.TestCase):
    def test_the_tree_passes(self):
        self.assertEqual([], ic.check_servers() + ic.check_terrain_isolation() + ic.check_no_redirects())

    def test_the_volt_branch_is_read(self):
        src = '#ifdef VOLT_MAPS_BASE_URL\n  a "https://cdn.organicmaps.app/"\n#else\n  b\n#endif\n'
        self.assertEqual(['  a "https://cdn.organicmaps.app/"'], ic.volt_branch(src))
        self.assertTrue(ic.FOREIGN.search(ic.volt_branch(src)[0]))

    def test_terrain_reads_are_spotted(self):
        self.assertTrue(ic.TERRAIN.search('#include "terrain/terrain_provider.hpp"'))
        self.assertTrue(ic.TERRAIN.search("auto t = terrain::TwmFile{};"))
        self.assertFalse(ic.TERRAIN.search("// altitudes come from the mwm"))


if __name__ == "__main__":
    unittest.main()
