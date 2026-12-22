"""fuel/: official prices kept with their own date, nothing invented, nothing broken published (FUEL_DATA.md)."""

import datetime
import gzip
import json
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "fuel"))
import fuel_prices as fp  # noqa: E402
from countries import fr  # noqa: E402

ROW = {
    "id": 89100001, "cp": "89100", "pop": "A", "adresse": "84 ROUTE DE MAILLOT", "ville": "Sens",
    "geom": {"lon": 3.304, "lat": 48.18763},
    "gazole_prix": 1.899, "gazole_maj": "2026-12-22T10:08:17+00:00",
    "e10_prix": 1.889, "e10_maj": "2026-12-21T09:34:31+00:00",
    "sp95_prix": None, "sp95_maj": None, "sp95_rupture_type": "definitive",
    "sp95_rupture_debut": "2022-11-26T09:30:22+00:00",
    "e85_prix": None, "e85_rupture_type": "temporaire", "e85_rupture_debut": None,
    "horaires_automate_24_24": "Oui",
    "services": json.dumps({"service": ["Toilettes publiques", "Location de véhicule", "Bornes électriques"]}),
}
NOW = fr.utc_epoch("2026-12-22T19:00:00")


def flow(n, **change):
    return json.dumps([dict(ROW, id=i, **change) for i in range(1, n + 1)]).encode()


def test_paris_clock_becomes_utc():
    # 10:08 in Paris in December is 09:08 UTC, whatever suffix the flow writes.
    assert fr.utc_epoch("2026-12-22T10:08:17+00:00") == int(
        datetime.datetime(2026, 12, 22, 9, 8, 17, tzinfo=datetime.timezone.utc).timestamp())
    assert fr.utc_epoch("2026-07-01T10:00:00") - fr.utc_epoch("2026-07-01T08:00:00+00:00") == 7200


def test_row_keeps_declared_prices_and_explicit_ruptures():
    r = fr.row(ROW)
    assert r["prices"] == {"B7": (1.899, fr.utc_epoch("2026-12-22T10:08:17")),
                           "E10": (1.889, fr.utc_epoch("2026-12-21T09:34:31"))}
    assert r["ruptures"] == {"E5_95": ("P", fr.utc_epoch("2022-11-26T09:30:22")), "E85": ("T", None)}
    # No price, no rupture: absent, never 0 nor an average. Unknown service labels are dropped.
    assert "E5_98" not in r["prices"] and r["services"] == ["ev_charging", "toilets"]
    assert fr.row(dict(ROW, geom={})) is None
    assert fr.row({k: v for k, v in ROW.items() if not k.startswith(("gazole", "e10", "sp95", "e85"))}) is None


def test_file_line_format():
    data, info = fp.build(fr, flow(1), NOW)
    lines = gzip.decompress(data).decode().splitlines()
    assert lines[0].startswith("# kind=fuel-prices\tschema=2\tcountry=FR\tcurrency=EUR")
    assert info["stations"] == 1 and info["latest_price"] == fr.utc_epoch("2026-12-22T10:08:17")
    f = lines[4].split("\t")
    assert f[:5] == ["fr:1", "48.18763", "3.304", "100", "A24"]
    assert f[5] == f"B7:1.899:{fr.utc_epoch('2026-12-22T10:08:17')};E10:1.889:{fr.utc_epoch('2026-12-21T09:34:31')}"
    assert f[6] == f"E5_95:P:{fr.utc_epoch('2022-11-26T09:30:22')};E85:T:"


class Small:
    """France with a lower floor, for files of a few stations."""
    def __getattr__(self, k):
        return 3 if k == "MIN_STATIONS" else getattr(fr, k)


def run(tmp_path, raw, now=NOW):
    p = tmp_path / "raw.json"
    p.write_bytes(raw)
    return fp.update(Small(), str(tmp_path / "out"), 2, str(p), now)


def index(tmp_path):
    return json.loads((tmp_path / "out" / "fuel-prices-FR.json").read_text())


def test_update_publishes_then_refuses_what_would_mislead(tmp_path):
    assert run(tmp_path, flow(10)) == 0
    first = index(tmp_path)
    assert first["stations"] == 10 and (tmp_path / "out" / first["file"]).exists()
    # Too few stations, an export below the floor, a source stuck for 2 days, unreadable bytes: nothing changes.
    assert run(tmp_path, flow(8), NOW + 3600) == 4
    assert run(tmp_path, flow(2), NOW + 3600) == 4
    assert run(tmp_path, flow(10), NOW + 49 * 3600) == 4
    assert run(tmp_path, b"<html>maintenance</html>", NOW + 3600) == 3
    assert index(tmp_path) == first
    # Same prices: no new version.
    assert run(tmp_path, flow(10), NOW + 3600) == 0 and index(tmp_path) == first


def test_update_writes_new_versions_and_keeps_a_few(tmp_path):
    for h in range(1, 5):
        assert run(tmp_path, flow(10, gazole_maj=f"2026-12-22T1{h}:00:00"), NOW + h * 3600) == 0
    idx = index(tmp_path)
    files = sorted(f for f in os.listdir(tmp_path / "out") if f.endswith(".tsv.gz"))
    assert len(files) == 2 and files[-1] == idx["file"]
    data = (tmp_path / "out" / idx["file"]).read_bytes()
    assert idx["size"] == len(data)
    # An older export than the published one is refused.
    assert run(tmp_path, flow(10, gazole_maj="2026-12-22T11:00:00"), NOW + 6 * 3600) == 4


def test_the_server_copy_of_the_hours_parser_is_the_pipelines():
    here = os.path.dirname(__file__)
    a = open(os.path.join(here, "..", "hours.py"), encoding="utf-8").read()
    b = open(os.path.join(here, "..", "..", "fuel", "hours.py"), encoding="utf-8").read()
    assert a == b


import check_fuel  # noqa: E402


def reader(d):
    def read(name):
        with open(os.path.join(d, name), "rb") as f:
            return f.read()
    return read


def test_monitor_levels(tmp_path):
    out = tmp_path / "out"
    assert check_fuel.check(reader(out), "FR", NOW)["level"] == "fail"  # nothing published
    assert run(tmp_path, flow(10, gazole_maj="2026-12-22T18:50:00")) == 0
    assert check_fuel.check(reader(out), "FR", NOW + 600)["level"] == "ok"
    # The job stops: warning after 3 h, failure after 12 h.
    assert check_fuel.check(reader(out), "FR", NOW + 4 * 3600)["level"] == "warn"
    assert check_fuel.check(reader(out), "FR", NOW + 13 * 3600)["level"] == "fail"
    # Failures in a row are counted by the job itself.
    for _ in range(6):
        assert run(tmp_path, flow(2), NOW + 1200) == 4
    r = check_fuel.check(reader(out), "FR", NOW + 1800)
    assert r["level"] == "fail" and r["consecutive_failures"] == 6
    # A file that no longer matches its index.
    idx = json.loads((out / "fuel-prices-FR.json").read_text())
    (out / idx["file"]).write_bytes(b"x")
    assert any("does not match" in p for p in check_fuel.check(reader(out), "FR", NOW + 600)["problems"])


def test_every_day_closed_is_unknown_hours():
    week = {"jour": [{"@id": str(i), "@ferme": "1"} for i in range(1, 8)]}
    assert fr.row(dict(ROW, horaires=json.dumps(week)))["opening_hours"] == ""


def test_probable_brand_from_the_brands_pack(tmp_path):
    import sqlite3
    from brands import Brands
    db = tmp_path / "brands.sqlite"
    con = sqlite3.connect(db)
    con.execute("CREATE TABLE brand_place(brand TEXT, code TEXT, lat INTEGER, lon INTEGER, name TEXT)")
    con.executemany("INSERT INTO brand_place VALUES (?, '', ?, ?, NULL)", [
        ("total", 5010500, 183500),       # 0 m from a station
        ("e leclerc", 5020000, 183500),   # alone near another station, 110 m
        ("e leclerc", 5030000, 183500), ("intermarche", 5030100, 183600),  # two groups: no brand
        ("la poste", 5040000, 183500),
    ])
    con.commit()
    b = Brands(str(db))
    assert b.of(50.105, 1.835) == "TotalEnergies"
    assert b.of(50.201, 1.835) == "E.Leclerc"
    assert b.of(50.3005, 1.8355) is None
    assert b.of(50.4, 1.835) is None
    data, info = fp.build(fr, flow(1, geom={"lat": 50.105, "lon": 1.835}), NOW, b)
    assert info["brand_src"] == "position"
    assert gzip.decompress(data).decode().splitlines()[4].split("\t")[11] == "TotalEnergies"
