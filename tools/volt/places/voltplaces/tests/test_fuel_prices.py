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


def test_publish_rupture_even_if_national_latest_is_unchanged(tmp_path):
    # Independent review of 22/12, §6: a change with the same newest date and count was not published.
    raw = flow(10)
    assert run(tmp_path, raw) == 0
    before = index(tmp_path)
    rows = json.loads(raw)
    rows[0].update(gazole_prix=None, gazole_maj=None,
                   gazole_rupture_type="temporaire",
                   gazole_rupture_debut="2026-12-22T11:00:00")
    assert fr.row(rows[0])["ruptures"]["B7"][0] == "T"
    assert run(tmp_path, json.dumps(rows).encode(), NOW + 3600) == 0
    after = index(tmp_path)
    assert after["stations"] == before["stations"]
    assert after["latest_price"] == before["latest_price"]
    assert after["sha256"] != before["sha256"]

    def station0(idx):
        body = gzip.decompress((tmp_path / "out" / idx["file"]).read_bytes()).decode().splitlines()
        return [ln for ln in body if not ln.startswith("#")][0].split("\t")

    s = station0(after)
    assert "B7:" not in s[5] and s[6].startswith("B7:T:")       # the old diesel price is no longer offered
    # Sale resumes, then hours change, still with the same newest date and count: both are published.
    assert run(tmp_path, raw, NOW + 7200) == 0
    resumed = index(tmp_path)
    assert resumed["sha256"] != after["sha256"] and "B7:" in station0(resumed)[5]
    rows = json.loads(raw)
    rows[0]["horaires_automate_24_24"] = "Non"
    rows[0]["horaires"] = json.dumps({"jour": [{"@id": "1", "nom": "Lundi", "@ferme": "",
                                               "horaire": {"@ouverture": "07.00", "@fermeture": "20.00"}}]})
    assert run(tmp_path, json.dumps(rows).encode(), NOW + 3 * 3600) == 0
    assert index(tmp_path)["sha256"] != resumed["sha256"]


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
    assert b.of(50.105, 1.835) == ("TotalEnergies", "LOW", False)
    assert b.of(50.201, 1.835) == ("E.Leclerc", "LOW", True)
    assert b.of(50.3005, 1.8355) is None
    assert b.of(50.4, 1.835) is None
    data, info = fp.build(fr, flow(1, geom={"lat": 50.105, "lon": 1.835}), NOW, b)
    assert info["brand_src"] == "position"
    assert gzip.decompress(data).decode().splitlines()[4].split("\t")[11:] == ["TotalEnergies", "LOW", "0"]


OSM_HEAD = "osm\tlat\tlon\tbrand\tbrand:wikidata\toperator\tname\tref:FR:prix-carburants\tshop\topening_hours\n"


def _osm(tmp_path, rows):
    p = tmp_path / "osm.tsv"
    p.write_text(OSM_HEAD + "".join("\t".join(r) + "\n" for r in rows), encoding="utf-8")
    return str(p)


def _prices(tmp_path, rows):
    p = tmp_path / "prices.tsv.gz"
    p.write_bytes(gzip.compress(("# kind=fuel-prices\n" + "".join(
        f"{i}\t{la}\t{lo}\t{pm}\t\t\t\t\t\t\t\t\t\t\n" for i, la, lo, pm in rows)).encode()))
    return str(p)


def test_osm_brand_layer_trusts_ref_then_brand_then_operator_then_name(tmp_path):
    import fuel_brands
    osm = _osm(tmp_path, [
        ("n1", "50.0", "2.0", "Total", "", "", "", "80000001", "", ""),         # far, but same official id
        ("n2", "50.1003", "2.0", "Esso", "", "", "", "", "", ""),               # 33 m
        ("n3", "50.2007", "2.0", "Shell", "", "", "", "", "", ""),              # 78 m
        ("n4", "50.3", "2.0", "", "", "Carrefour Market", "", "", "", ""),     # operator only
        ("n5", "50.4", "2.0", "", "", "", "Super U Rue", "", "", ""),           # name only
        ("n6", "50.5", "2.0", "Garage Dupont", "", "", "", "", "", ""),         # unknown brand
        ("n7", "50.6", "2.0", "Avia", "", "", "", "", "", ""),
        ("n8", "50.6004", "2.0", "BP", "", "", "", "", "", ""),                 # two brands near: none
        ("n9", "50.7", "2.0", "Avia", "", "", "", "80999999", "", ""),          # tied to another station
    ])
    prices = _prices(tmp_path, [("fr:80000001", 50.05, 2.0, 1), ("fr:80000002", 50.1, 2.0, 1),
                                ("fr:80000003", 50.2, 2.0, 1), ("fr:80000004", 50.3, 2.0, 1),
                                ("fr:80000005", 50.4, 2.0, 1), ("fr:80000006", 50.5, 2.0, 1),
                                ("fr:80000007", 50.6002, 2.0, 1), ("fr:80000008", 50.7, 2.0, 1)])

    class Neighbours:  # brands.Brands stand-in: Total next to station 1, BP next to station 2
        def of(self, lat, lon):
            return {50.05: ("TotalEnergies", "LOW", False), 50.1: ("BP", "LOW", False)}.get(lat)

    def rows_of(data):
        return {r.split("\t")[0]: r.split("\t") for r in gzip.decompress(data).decode().splitlines()
                if not r.startswith("#")}

    data, info = fuel_brands.build(prices, osm, "FR", "2026-12-19", Neighbours())
    rows = rows_of(data)
    assert info["license"] == "ODbL-1.0"
    # HIGH only when the brand tag and the neighbouring shops agree (§3.6.2).
    assert rows["fr:80000001"][1:6] == ["TotalEnergies", "totalenergies", "HIGH", "osm_brand", "0"]
    assert rows["fr:80000002"][1:4] == ["Esso", "esso", "MEDIUM"]
    assert rows_of(fuel_brands.build(prices, osm, "FR", "2026-12-19")[0])["fr:80000001"][3] == "MEDIUM"
    assert rows["fr:80000003"][3] == "MEDIUM"           # brand tag, but 78 m away without the id
    assert rows["fr:80000004"][1:6] == ["Carrefour", "carrefour", "MEDIUM", "osm_operator", "1"]
    assert rows["fr:80000005"][1:6] == ["Super U", "u", "MEDIUM", "osm_name", "1"]
    assert "fr:80000006" not in rows                    # brand outside the table: 0/5 right nationally
    assert "fr:80000007" not in rows and "fr:80000008" not in rows



def test_admin_alert_once_then_daily_then_recovered():
    import check_fuel as cf
    fail = [{"country": "FR", "level": "fail", "problems": ["published file is 800 min old"]}]
    warn = [{"country": "FR", "level": "warn", "problems": []}]
    t = 1_800_000_000
    assert cf.alert({}, warn, t) == (None, {})                     # a warning never notifies
    msg, st = cf.alert({}, fail, t)
    assert "panne prolongée" in msg and "800 min" in msg and st == {"since": t, "sent": t}
    assert cf.alert(st, fail, t + 3600)[0] is None                 # no repeat within a day
    assert cf.alert(st, fail, t + 23 * 3600)[0] is None
    msg, st2 = cf.alert(st, fail, t + 24 * 3600)
    assert "rappel" in msg and st2["since"] == t
    msg, st3 = cf.alert(st2, warn, t + 30 * 3600)
    assert "rétablie après environ 30 h" in msg and st3 == {}
    assert cf.alert(st3, warn, t + 31 * 3600) == (None, {})


def test_admin_alert_is_retried_when_the_command_fails(tmp_path, monkeypatch):
    import check_fuel as cf
    d = tmp_path / "pub"
    d.mkdir()
    (d / "fuel-prices-FR.json").write_text('{"file": "x", "fetched": 0, "latest_price": 0}')
    state = tmp_path / "alert.json"
    assert cf.main(["--dir", str(d), "--alert-state", str(state), "--notify-cmd", "false"]) == 2
    assert json.loads(state.read_text()).get("sent") is None
    out = tmp_path / "sent.txt"
    assert cf.main(["--dir", str(d), "--alert-state", str(state), "--notify-cmd", f"cat > {out}"]) == 2
    assert "panne prolongée" in out.read_text() and json.loads(state.read_text())["sent"]


def test_area_without_coordinates_is_matched_by_official_id_only(tmp_path):
    # osmium tags-filter -R keeps memory low but drops the nodes of areas: no position, the id still links.
    import fuel_brands
    osm = _osm(tmp_path, [("w1", "", "", "Total", "", "", "", "80000001", "", ""),
                          ("w2", "", "", "Esso", "", "", "", "", "", "")])
    prices = _prices(tmp_path, [("fr:80000001", 50.05, 2.0, 1), ("fr:80000002", 50.1, 2.0, 1)])
    rows = [r.split("\t") for r in gzip.decompress(fuel_brands.build(prices, osm, "FR", "d")[0]).decode().splitlines()
            if not r.startswith("#")]
    assert [r[:2] for r in rows] == [["fr:80000001", "TotalEnergies"]]
