#!/usr/bin/env python3
"""python3 tools/volt/perf/map_frames_test.py"""
import unittest

import map_frames

DUMP = """SurfaceFlinger TimeStats:
layerName = SurfaceView[fr.hexoria.volt/x](BLAST)#12
totalFrames = 1000
droppedFrames = 3
present2present histogram is as below:
0ms=0 16ms=500 17ms=440 33ms=48 50ms=10 150ms=2 1000ms=0
latch2present histogram is as below:
500ms=1000
layerName = SurfaceView[fr.hexoria.volt/splash]#3
present2present histogram is as below:
16ms=20
layerName = StatusBar#1
present2present histogram is as below:
16ms=5000
"""


class MapFramesTest(unittest.TestCase):
    def test_only_the_map_is_measured(self):
        layer, = map_frames.layers(DUMP)
        self.assertEqual((16, 33, 50), (layer["p50_ms"], layer["p95_ms"], layer["p99_ms"]))
        self.assertEqual((1000, 3, 2), (layer["images"], layer["dropped"], layer["pauses_over_100ms"]))
        self.assertEqual(1.2, layer["over_34ms_percent"])

    def test_nothing_measured(self):
        self.assertEqual([], map_frames.layers("SurfaceFlinger TimeStats:\n"))


if __name__ == "__main__":
    unittest.main()
