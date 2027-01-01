import tempfile
import unittest
from pathlib import Path

try:
    from PIL import Image, ImageDraw

    import compare_screens
except ImportError:
    Image = None


@unittest.skipUnless(Image, "Pillow is missing")
class CompareScreensTest(unittest.TestCase):
    def screen(self, path, text="Arrivée 34 %", shade=0):
        path.parent.mkdir(parents=True, exist_ok=True)
        im = Image.new("RGB", (412, 915), (250 - shade, 250, 250))
        ImageDraw.Draw(im).text((20, 40), text, fill=(0, 0, 0))
        im.save(path)

    def test_what_moved_is_shown_and_noise_is_not(self):
        with tempfile.TemporaryDirectory() as d:
            before, after, out = (Path(d) / n for n in ("before", "after", "out"))
            for name in ("same", "noise", "text", "gone"):
                self.screen(before / "sweep" / (name + ".png"))
            self.screen(after / "sweep/same.png")
            self.screen(after / "sweep/noise.png", shade=5)
            self.screen(after / "sweep/text.png", text="Arrivée 12 %")
            self.screen(after / "sweep/fresh.png")
            r = compare_screens.compare(before, after, out)
            self.assertEqual(["sweep/noise.png", "sweep/same.png"], r["same"])
            self.assertEqual((["sweep/text.png"], ["sweep/gone.png"], ["sweep/fresh.png"]), (list(r["changed"]), r["gone"], r["new"]))
            with Image.open(out / "sweep/text.png") as sheet:
                self.assertEqual((3 * 412 + 32, 915), sheet.size)
            self.assertIn("**gone**", compare_screens.report(r))


if __name__ == "__main__":
    unittest.main()
