"""Lambert-93 to WGS84, no dependency (IGN NTG_71 constants, GRS80)."""

import math

E = 0.0818191910428158
N = 0.7256077650532670
C = 11754255.426096
XS = 700000.0
YS = 12655612.049876
L0 = math.radians(3)


def to_wgs(x, y):
    dx, dy = x - XS, y - YS
    r = math.hypot(dx, dy)
    g = math.atan2(dx, -dy)
    lon = L0 + g / N
    iso = -math.log(r / C) / N
    phi = 2 * math.atan(math.exp(iso)) - math.pi / 2
    for _ in range(12):
        s = E * math.sin(phi)
        phi = 2 * math.atan(((1 + s) / (1 - s)) ** (E / 2) * math.exp(iso)) - math.pi / 2
    return math.degrees(phi), math.degrees(lon)
