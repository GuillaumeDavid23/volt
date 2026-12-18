"""Builds the two Roboto Flex WOFF2 files served by the site (OFL 1.1).

Keeps the axes the design uses (opsz 14-72, wght 400-800, wdth 75-100), pins the others to their default and
subsets to Latin (+ a Latin Extended file loaded only when such a character appears).
Run from website/: python3 tools/fonts/subset.py   (needs: pip install fonttools brotli)
"""
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

SRC = "node_modules/@fontsource-variable/roboto-flex/files/roboto-flex-latin{ext}-full-normal.woff2"
RANGES = {
    "": "U+0000-00FF,U+0131,U+0152-0153,U+02BB-02BC,U+02C6,U+02DA,U+02DC,U+0304,U+0308,U+0329,U+2000-206F,"
        "U+20AC,U+2122,U+2190-2193,U+2212,U+2215,U+2248,U+2264-2265,U+FEFF,U+FFFD",
    "-ext": "U+0100-0130,U+0132-0151,U+0154-024F,U+1E00-1EFF,U+20A0-20AB,U+20AD-20C0,U+2C60-2C7F,U+A720-A7FF",
}
LIMITS = {"opsz": (14, 72), "wght": (400, 800), "wdth": (75, 100), "GRAD": 0, "slnt": 0, "XOPQ": None,
          "YOPQ": None, "XTRA": None, "YTUC": None, "YTLC": None, "YTAS": None, "YTDE": None, "YTFI": None}


def parse(r):
    out = []
    for part in r.split(","):
        a, _, b = part[2:].partition("-")
        out.extend(range(int(a, 16), int(b or a, 16) + 1))
    return out


for ext, rng in RANGES.items():
    font = TTFont(SRC.format(ext=ext), lazy=False)
    opts = subset.Options()
    opts.flavor = "woff2"
    opts.layout_features = ["kern", "liga", "calt", "tnum", "lnum", "case", "ss01"]
    opts.name_IDs = [0, 1, 2, 3, 4, 5, 6]
    opts.notdef_outline = True
    sub = subset.Subsetter(opts)
    cmap = font.getBestCmap()
    sub.populate(unicodes=[u for u in parse(rng) if u in cmap])
    sub.subset(font)
    limits = dict(LIMITS)  # None pins an axis to its default
    font = instancer.instantiateVariableFont(font, limits)
    out = f"public/fonts/roboto-flex-latin{ext}.woff2"
    font.flavor = "woff2"
    font.save(out)
    print(out)
