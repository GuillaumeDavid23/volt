#!/usr/bin/env python3
"""Fuel prices for Volt (docs/volt/places/FUEL_DATA.md): official open sources, one common file per country.

    fuel_prices.py build  --country=FR RAW OUT.tsv.gz [--fetched=EPOCH]
    fuel_prices.py update --country=FR --out=DIR [--keep=48] [--raw=FILE]

`build` converts a downloaded export. `update` is the hourly server job: it downloads the country's source
(conditional request), checks it, writes an immutable `fuel-prices-<CC>-<version>.tsv.gz` and then, last, the small
index `fuel-prices-<CC>.json` that apps poll. A failed or suspicious download changes nothing: the previous file
stays published. Python standard library only, so it runs on the server as is.
"""

from __future__ import annotations

import argparse
import datetime as dt
import gzip
import hashlib
import importlib
import json
import os
import sys
import time
import urllib.request

SCHEMA = 2
COLUMNS = ["id", "lat", "lon", "pos_m", "flags", "prices", "ruptures", "opening_hours", "services", "postcode",
           "city", "brand", "brand_conf", "supermarket"]
# A new download must keep most stations of the previous one; a source whose newest price is older than this
# has stopped updating, and its file must not be presented as current.
MIN_KEPT_SHARE = 0.9
MAX_SOURCE_LAG_S = 48 * 3600
BRANDS_ATTRIBUTION = "INSEE SIRENE (Licence Ouverte 2.0), Overture Maps Foundation (CDLA Permissive 2.0)"


def country(code: str):
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    return importlib.import_module("countries." + code.lower())


def _decimals(v: float) -> int:
    s = repr(float(v))
    return len(s.split(".")[1].rstrip("0")) if "." in s else 0


def precision_m(lat: float, lon: float) -> int:
    """Grid step of the published coordinates: 3 decimals is about 100 m, too coarse to tell motorway sides."""
    return {0: 100000, 1: 10000, 2: 1000, 3: 100, 4: 10}.get(min(_decimals(lat), _decimals(lon)), 1)


def _clean(s: str) -> str:
    return " ".join(str(s).replace("\t", " ").split())


def line(r: dict) -> str:
    flags = ("A" if r["motorway"] else "") + ("24" if r["pay_24_7"] else "")
    prices = ";".join(f"{c}:{p:.3f}:{at}" for c, (p, at) in sorted(r["prices"].items()))
    ruptures = ";".join(f"{c}:{t}:{at or ''}" for c, (t, at) in sorted(r["ruptures"].items()))
    f = [r["id"], f"{r['lat']}", f"{r['lon']}", str(precision_m(r["lat"], r["lon"])), flags, prices, ruptures,
         _clean(r["opening_hours"]), ",".join(r["services"]), _clean(r["postcode"]), _clean(r["city"]),
         _clean(r.get("brand") or ""), r.get("brand_conf") or "",
         "" if r.get("supermarket") is None else ("1" if r["supermarket"] else "0")]
    return "\t".join(f) + "\n"


def build(mod, raw: bytes, fetched: int, brands=None) -> tuple[bytes, dict]:
    rows = sorted(mod.parse(raw), key=lambda r: r["id"])
    if brands:
        for r in rows:
            b = brands.of(r["lat"], r["lon"])
            if b:
                r["brand"], r["brand_conf"], r["supermarket"] = b
    latest = max((at for r in rows for _, at in r["prices"].values()), default=0)
    version = dt.datetime.fromtimestamp(fetched, dt.timezone.utc).strftime("%Y%m%d%H%M")
    info = {"kind": "fuel-prices", "schema": SCHEMA, "country": mod.COUNTRY, "currency": mod.CURRENCY,
            "version": version, "fetched": fetched, "latest_price": latest, "stations": len(rows),
            "license": mod.LICENSE, "brand_src": "position" if brands else "none"}
    head = "# " + "\t".join(f"{k}={v}" for k, v in info.items()) + "\n"
    attribution = mod.ATTRIBUTION + (" ; enseignes : " + BRANDS_ATTRIBUTION if brands else "")
    head += f"# attribution={attribution}\n# source={mod.SOURCE_PAGE}\n# " + "\t".join(COLUMNS) + "\n"
    lines = "".join(line(r) for r in rows)
    body = (head + lines).encode("utf-8")
    # Digest of the station lines only (no download time): any change of price, rupture, hours, services,
    # position or brand publishes a new version, even when the newest date and the count stay the same.
    content = hashlib.sha256(lines.encode("utf-8")).hexdigest()
    return gzip.compress(body, mtime=0), dict(info, content_sha256=content)


def check(info: dict, previous: dict | None, mod) -> str | None:
    """Why this download must not be published, or None."""
    if info["stations"] < mod.MIN_STATIONS:
        return f"{info['stations']} stations, at least {mod.MIN_STATIONS} expected"
    if previous and info["stations"] < MIN_KEPT_SHARE * previous["stations"]:
        return f"{info['stations']} stations against {previous['stations']} in the previous file"
    if info["fetched"] - info["latest_price"] > MAX_SOURCE_LAG_S:
        return "the newest price is more than 48 h old: the source has stopped updating"
    if previous and info["latest_price"] < previous["latest_price"]:
        return "older than the published file"
    return None


def _write_atomic(path: str, data: bytes) -> None:
    tmp = path + ".tmp"
    with open(tmp, "wb") as f:
        f.write(data)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, path)


def update(mod, out: str, keep: int, raw_path: str | None, now: int, brands=None) -> int:
    """One collection; its outcome goes to fuel-prices-<CC>.status.json for check_fuel.py."""
    os.makedirs(out, exist_ok=True)
    status_path = os.path.join(out, f"fuel-prices-{mod.COUNTRY}.status.json")
    status = json.load(open(status_path, encoding="utf-8")) if os.path.exists(status_path) else {}
    rc, message = _update(mod, out, keep, raw_path, now, brands)
    status["last_attempt"] = now
    status["last_code"] = rc
    status["last_message"] = message
    if rc == 0:
        status["last_success"] = now
        status["consecutive_failures"] = 0
    else:
        status["consecutive_failures"] = status.get("consecutive_failures", 0) + 1
    _write_atomic(status_path, json.dumps(status, ensure_ascii=False, indent=1).encode("utf-8"))
    print(message, file=sys.stdout if rc == 0 else sys.stderr)
    return rc


def _update(mod, out: str, keep: int, raw_path: str | None, now: int, brands=None) -> tuple[int, str]:
    index_path = os.path.join(out, f"fuel-prices-{mod.COUNTRY}.json")
    previous = json.load(open(index_path, encoding="utf-8")) if os.path.exists(index_path) else None
    if raw_path:
        raw = open(raw_path, "rb").read()
    else:
        req = urllib.request.Request(mod.DOWNLOAD_URL, headers={"User-Agent": "volt-fuel-prices/2"})
        if previous and previous.get("source_etag"):
            req.add_header("If-None-Match", previous["source_etag"])
        try:
            with urllib.request.urlopen(req, timeout=120) as resp:
                raw = resp.read()
                etag = resp.headers.get("ETag")
        except urllib.error.HTTPError as e:
            if e.code == 304:
                return 0, "unchanged (304)"
            return 2, f"download failed: HTTP {e.code}; previous file kept"
        except OSError as e:
            return 2, f"download failed: {e}; previous file kept"
        if raw[:2] == b"\x1f\x8b":
            raw = gzip.decompress(raw)
    try:
        data, info = build(mod, raw, now, brands)
    except (ValueError, KeyError) as e:
        return 3, f"unreadable source: {e}; previous file kept"
    why = check(info, previous, mod)
    if why:
        return 4, f"refused: {why}; previous file kept"
    if previous and info["content_sha256"] == previous.get("content_sha256"):
        return 0, "no new price"
    name = f"fuel-prices-{mod.COUNTRY}-{info['version']}.tsv.gz"
    _write_atomic(os.path.join(out, name), data)
    index = dict(info, file=name, size=len(data), sha256=hashlib.sha256(data).hexdigest(),
                 attribution=mod.ATTRIBUTION + (" ; enseignes : " + BRANDS_ATTRIBUTION if brands else ""),
                 source=mod.SOURCE_PAGE)
    if not raw_path and etag:
        index["source_etag"] = etag
    # The index is written last: an app never sees an index naming a file that is not complete.
    _write_atomic(index_path, json.dumps(index, ensure_ascii=False, indent=1).encode("utf-8"))
    files = sorted(f for f in os.listdir(out) if f.startswith(f"fuel-prices-{mod.COUNTRY}-") and f.endswith(".tsv.gz"))
    for old in files[:-keep]:
        os.remove(os.path.join(out, old))
    return 0, json.dumps({k: index[k] for k in ("file", "stations", "size", "latest_price")})


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("build")
    b.add_argument("--country", default="FR")
    b.add_argument("raw")
    b.add_argument("out")
    b.add_argument("--fetched", type=int, help="UTC epoch of the download (default: the raw file's mtime)")
    u = sub.add_parser("update")
    u.add_argument("--country", default="FR")
    u.add_argument("--out", required=True)
    u.add_argument("--keep", type=int, default=48, help="versions kept beside the current one (48 = two days)")
    u.add_argument("--raw", help="use this downloaded export instead of the network (tests)")
    for x in (b, u):
        x.add_argument("--brands", help="places-brands-<CC>.sqlite: probable brand of each station (brands.py)")
    a = ap.parse_args(argv)
    mod = country(a.country)
    brands = None
    if a.brands:
        from brands import Brands
        brands = Brands(a.brands)
    if a.cmd == "build":
        raw = open(a.raw, "rb").read()
        if raw[:2] == b"\x1f\x8b":
            raw = gzip.decompress(raw)
        data, info = build(mod, raw, a.fetched or int(os.path.getmtime(a.raw)), brands)
        _write_atomic(a.out, data)
        print(json.dumps(dict(info, bytes_gz=len(data))))
        return 0
    return update(mod, a.out, a.keep, a.raw, int(time.time()), brands)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
