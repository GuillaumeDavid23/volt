#!/usr/bin/env python3
"""Draws an IGN orthophoto (Licence Ouverte 2.0) of a site with the OSM roads, barriers and parkings
over it, the place's pin and a lettered 20 m grid, for the manual check of car entrances.

  render_site.py --ctx context.pkl --corpus corpus.tsv --out dir/ [--size 320] [--only id]

The grid cell of an entrance (e.g. "F7") is converted back to WGS84 by grid_to_latlon()."""

import argparse
import csv
import io
import math
import os
import pickle
import urllib.request

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
from PIL import Image  # noqa: E402

WMS = ("https://data.geopf.fr/wms-r?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&LAYERS=ORTHOIMAGERY.ORTHOPHOTOS"
       "&CRS=EPSG:4326&BBOX={s},{w},{n},{e}&WIDTH={px}&HEIGHT={px}&FORMAT=image/jpeg&STYLES=")
STEP = 13.0
COLORS = {"motorway": "#ff3b30", "trunk": "#ff3b30", "motorway_link": "#ff9500", "trunk_link": "#ff9500",
          "primary": "#ffcc00", "secondary": "#ffcc00", "tertiary": "#ffffff", "service": "#5ac8fa",
          "track": "#a2845e", "pedestrian": "#bf5af2"}


def bbox(lat, lon, size):
    dlat = size / 2 / 111320.0
    dlon = dlat / math.cos(math.radians(lat))
    return lat - dlat, lon - dlon, lat + dlat, lon + dlon


def grid_to_latlon(lat, lon, size, cell):
    """'F7' -> centre of that 13 m cell (letters west→east, numbers north→south)."""
    s, w, n, e = bbox(lat, lon, size)
    col = ord(cell[0].upper()) - ord("A")
    row = int(cell[1:]) - 1
    x = (col + 0.5) * STEP / size
    y = (row + 0.5) * STEP / size
    return n - y * (n - s), w + x * (e - w)


def render(site, ctx, out, size, px=900):
    lat, lon = float(site["lat"]), float(site["lon"])
    s, w, n, e = bbox(lat, lon, size)
    path = os.path.join(out, site["id"].replace(":", "_") + ".jpg")
    raw = os.path.join(out, "raw_" + site["id"].replace(":", "_") + ".jpg")
    if not os.path.exists(raw):
        with urllib.request.urlopen(WMS.format(s=s, w=w, n=n, e=e, px=px), timeout=60) as r:
            open(raw, "wb").write(r.read())
    img = Image.open(raw)
    fig = plt.figure(figsize=(9, 9), dpi=100)
    ax = fig.add_axes([0, 0, 1, 1])
    ax.imshow(img, extent=(w, e, s, n), aspect="auto")
    inside = lambda pts: any(s <= a <= n and w <= b <= e for a, b in pts)  # noqa: E731
    for r in ctx["parkings"]:
        if inside(r["pts"]):
            ax.plot([p[1] for p in r["pts"]], [p[0] for p in r["pts"]], color="#0a84ff", lw=1.2, ls="--")
    for r in ctx["linear"]:
        if inside(r["pts"]):
            ax.plot([p[1] for p in r["pts"]], [p[0] for p in r["pts"]], color="#ff2d55", lw=1.5)
    for r in ctx["roads"]:
        if inside(r["pts"]):
            hw = r["tags"].get("highway")
            c = COLORS.get(hw, "#ffffff")
            ls = ":" if r["tags"].get("access") in ("private", "no", "delivery") else "-"
            ax.plot([p[1] for p in r["pts"]], [p[0] for p in r["pts"]], color=c, lw=1.0, ls=ls, alpha=0.8)
            if r["tags"].get("oneway") in ("yes", "1", "-1") and len(r["pts"]) >= 2:
                (a1, b1), (a2, b2) = r["pts"][0], r["pts"][1]
                if r["tags"]["oneway"] == "-1":
                    (a1, b1), (a2, b2) = (a2, b2), (a1, b1)
                ax.annotate("", xy=(b2, a2), xytext=(b1, a1), arrowprops={"arrowstyle": "->", "color": c})
    for b in ctx["barriers"]:
        if s <= b["lat"] <= n and w <= b["lon"] <= e:
            ax.plot(b["lon"], b["lat"], "x", color="#ff2d55", ms=7, mew=2)
    ax.plot(lon, lat, "*", color="#ffd60a", ms=18, mec="black")
    cells = int(size / STEP)
    for i in range(cells + 1):
        x = w + i * (e - w) / cells
        y = n - i * (n - s) / cells
        ax.axvline(x, color="white", lw=0.3, alpha=0.5)
        ax.axhline(y, color="white", lw=0.3, alpha=0.5)
    for i in range(cells):
        ax.text(w + (i + 0.5) * (e - w) / cells, n - 0.3 * (n - s) / cells, chr(65 + i), color="yellow",
                fontsize=8, ha="center", va="center")
        ax.text(w + 0.3 * (e - w) / cells, n - (i + 0.5) * (n - s) / cells, str(i + 1), color="yellow",
                fontsize=8, ha="center", va="center")
    ax.set_xlim(w, e)
    ax.set_ylim(s, n)
    ax.set_aspect("auto")
    ax.axis("off")
    ax.text(w + 0.02 * (e - w), s + 0.02 * (n - s), f"{site['name']} — {site.get('city', '')} — Orthophoto IGN",
            color="white", fontsize=9, bbox={"facecolor": "black", "alpha": 0.6})
    fig.savefig(path, dpi=100)
    plt.close(fig)
    return path


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ctx", required=True)
    ap.add_argument("--corpus", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--size", type=float, default=260)
    ap.add_argument("--only", default="")
    a = ap.parse_args()
    ctx = pickle.load(open(a.ctx, "rb"))
    for site in csv.DictReader(open(a.corpus), delimiter="\t"):
        if a.only and site["id"] not in a.only.split(","):
            continue
        print(render(site, ctx, a.out, a.size))


if __name__ == "__main__":
    main()
