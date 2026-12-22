"""fuel/fuel_prices.py: official prices kept with their own date, nothing invented (FUEL_DATA.md)."""

import json
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "fuel"))
import fuel_prices as fp  # noqa: E402

ROW = {
    "id": 89100001, "cp": "89100", "pop": "A", "adresse": "84 ROUTE DE MAILLOT", "ville": "Sens",
    "geom": {"lon": 3.304, "lat": 48.18763},
    "gazole_prix": 1.899, "gazole_maj": "2026-12-18T10:08:17+00:00",
    "e10_prix": 1.889, "e10_maj": "2026-12-17T09:34:31+00:00",
    "sp95_prix": None, "sp95_maj": None, "sp95_rupture_type": "definitive",
    "sp95_rupture_debut": "2022-11-26T09:30:22+00:00",
    "e85_prix": None, "e85_rupture_type": "temporaire", "e85_rupture_debut": "2026-12-20T08:00:00+00:00",
    "horaires_automate_24_24": "Oui",
    "services": json.dumps({"service": ["Toilettes publiques", "Location de véhicule", "Bornes électriques"]}),
}


def test_prices_keep_their_declared_date_and_ruptures_are_explicit():
    s = fp.station(ROW)
    assert s["prices"] == {"diesel": {"eur_l": 1.899, "updated": "2026-12-18T10:08:17"},
                           "e10": {"eur_l": 1.889, "updated": "2026-12-17T09:34:31"}}
    assert s["ruptures"] == {"sp95": {"type": "permanent", "since": "2022-11-26T09:30:22"},
                             "e85": {"type": "temporary", "since": "2026-12-20T08:00:00"}}
    # No price, no rupture: the fuel is simply absent, never "0" nor a national average.
    assert "sp98" not in s["prices"] and "lpg" not in s["prices"]
    assert s["motorway"] and s["pay_at_pump_24_7"]
    # Unknown service labels are dropped, not guessed.
    assert s["services"] == ["ev_charging", "toilets"]


def test_coarse_coordinates_are_declared():
    # The coarser of the two axes counts: 48.18763, 3.304 is a 100 m grid.
    assert fp.station(ROW)["pos_m"] == 100
    fine = dict(ROW, geom={"lat": 50.10541, "lon": 1.83527})
    assert fp.station(fine)["pos_m"] == 1


def test_stations_without_position_or_anything_to_say_are_left_out():
    assert fp.station(dict(ROW, geom={})) is None
    empty = {k: v for k, v in ROW.items() if not k.startswith(("gazole", "e10", "sp95", "e85"))}
    assert fp.station(empty) is None


def test_file_carries_licence_date_and_medians():
    out = fp.build([ROW, dict(ROW, id=2, gazole_prix=1.701)], "2026-12-22T17:55:28Z")
    assert out["kind"] == "fuel-prices" and out["schema"] == 1 and out["license"] == "etalab-2.0"
    assert out["fetched"] == "2026-12-22T17:55:28Z" and "Licence Ouverte" in out["attribution"]
    assert [s["id"] for s in out["stations"]] == [2, 89100001]
    assert out["national_median"]["diesel"] == {"eur_l": 1.8, "stations": 2}
