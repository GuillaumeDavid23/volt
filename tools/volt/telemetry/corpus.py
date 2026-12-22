"""Private replay corpus: what a tester lets the team keep for a year to check each new energy model.

A separate agreement (`corpus`, with `energy`). One extract per trip: no place, no date, no speed, no altitude, no
identifier of the person. It stays linked to its device inside the database, only so that it can be erased, and it is
never published (docs/volt/TESTERS.md).
"""

import json
import secrets

import energy_corpus

CORPUS_DAYS = 365
SETTLED_MS = 3600000  # a phone may still be sending the end of the trip
SERIES = energy_corpus.HEADER.split(",")
KM_M = 1000.0


def allowed(levels):
    return "corpus" in levels and "energy" in levels


def agreed_since(consents):
    """When the agreement in force was given: a trip made before it is never kept."""
    since = None
    for c in reversed(consents):
        if not allowed(c["levels"]):
            break
        since = c["received_ms"]
    return since


def extract(trip, events):
    """The extract of one trip, or None when it cannot judge a model."""
    try:
        series = [[None if v is None else round(v, 3) for v in r] for r in energy_corpus.rows(events, trip["trip"])]
    except ValueError:
        series = []
    ends = {trip["fuel_start_source"], trip["fuel_end_source"]}
    litres = None if trip["fuel_used_l"] is None else "MEASURED" if ends == {"MEASURED"} else "MANUAL"
    if not series and (litres is None or not ends <= {"MEASURED", "MANUAL"}):
        return None  # estimated levels judge nothing
    whole = lambda v, unit=1.0, step=1: None if v is None else round(v / unit / step) * step  # noqa: E731
    first = lambda kind, key: next((e["f"][key] for e in events if e["type"] == kind and e["f"].get(key) is not None), None)  # noqa: E731
    found = {
        "vehicle_profile": trip["vehicle_profile"], "powertrain": trip["powertrain"], "fuel": trip["fuel"],
        "usable_kwh": trip["usable_kwh"], "engine_version": trip["engine_version"],
        "kwh_per_point": first("energy_prediction", "kwh_per_point"), "heater": first("trip_start", "heater"),
        "battery_temp_c": whole(first("energy_sample", "battery_temp_c"), step=5),
        "temp_c": whole(trip["temp_c"]), "distance_km": whole(trip["distance_m"], KM_M),
        "soc_source": "MEASURED" if series else None, "fuel_pred_l": trip["fuel_pred_l"],
        "fuel_used_l": trip["fuel_used_l"], "fuel_source": litres,
    }
    # Absent means unknown, never zero.
    return {**{k: v for k, v in found.items() if v is not None}, "columns": SERIES, "rows": series}


def collect(store, now):
    """Adds the settled trips of the devices that agreed. Returns how many."""
    db, added = store.db(), 0
    todo = db.execute("""SELECT * FROM trips WHERE corpus_seen IS NULL AND end_ms IS NOT NULL AND data_class='real'
                         AND (SELECT max(received_ms) FROM events WHERE events.sid=trips.sid) < ?""", (now - SETTLED_MS,)).fetchall()
    for row in todo:
        trip, device = dict(row), row["device"]
        since = agreed_since(store.consents(device))
        found = extract(trip, store.trip_events(trip)) if since is not None and trip["start_ms"] >= since else None
        with store.writing() as w:
            # Read again under the lock: the agreement may have been taken back meanwhile.
            if found and allowed(store.levels(device) or []):
                w.execute("INSERT INTO corpus(id,device,sid,made_ms,body) VALUES(?,?,?,?,?)",
                          (secrets.token_hex(8), device, trip["sid"], now, json.dumps(found)))
                added += 1
            w.execute("UPDATE trips SET corpus_seen=1 WHERE trip=?", (trip["trip"],))
    return added


def read(store):
    """For the private test bench: in the order of random ids, so that nothing says who or when. `group` tells the phones
    apart within one answer only: the bench publishes a figure only when it covers enough of them."""
    rows, groups = store.db().execute("SELECT id, device, body FROM corpus ORDER BY id").fetchall(), {}
    return {"schema": 1, "trips": [{"id": r["id"], "group": groups.setdefault(r["device"], len(groups)), **json.loads(r["body"])}
                                   for r in rows]}
