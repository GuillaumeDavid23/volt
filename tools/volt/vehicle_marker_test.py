#!/usr/bin/env python3
"""The car drawn on the map comes from tools/volt/vehicle_marker.py and keeps the footprint that the engine expects."""
import math
import pathlib
import tempfile
import unittest

import vehicle_marker as marker

DATA = pathlib.Path(__file__).resolve().parents[2] / "data/symbols/default"


class VehicleMarkerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.mesh = marker.build_mesh()

    def test_the_meshes_in_data_are_the_generated_ones(self):
        with tempfile.TemporaryDirectory() as tmp:
            marker.write_meshes(tmp, self.mesh)
            for name in ("car.obj", "car_shadow.obj", "car_headlights.obj"):
                self.assertEqual((pathlib.Path(tmp) / name).read_text(), (DATA / name).read_text(),
                                 name + ": run tools/volt/vehicle_marker.py")

    def test_every_color_has_its_texture(self):
        self.assertEqual({"car_%s.png" % key for key in marker.COLORS}, {p.name for p in DATA.glob("car_*.png")})

    def test_the_car_stands_on_the_ground_in_its_footprint(self):
        xs, ys, zs = zip(*self.mesh.verts)
        self.assertAlmostEqual(max(xs), -min(xs), places=4)
        self.assertLess(max(xs), 0.75)
        # The routing offset keeps 1.2 units below the position.
        self.assertGreater(min(ys), -1.2)
        self.assertLess(max(ys), 2.27)
        self.assertAlmostEqual(max(zs), 0.0, delta=0.01)

    def test_the_mesh_is_light_and_clean(self):
        self.assertLess(len(self.mesh.faces), 6000)
        for n in self.mesh.normals:
            self.assertAlmostEqual(math.hypot(*n), 1.0, places=3)
        for u, v in self.mesh.uvs:
            self.assertTrue(0.0 <= u <= 1.0 and 0.0 <= v <= 1.0, (u, v))


if __name__ == "__main__":
    unittest.main()
