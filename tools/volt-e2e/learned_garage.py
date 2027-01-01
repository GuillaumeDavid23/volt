#!/usr/bin/env python3
"""A car that has already learned, in the garage file of the version on the phone (volt_garage.json).

  learned_garage.py teach < garage > garage       eight invented drives of 60 km, the car using 10 % more than the model
  learned_garage.py check <before> <after>        the same cars, the same one chosen, and every drive still there
"""

import json
import sys
from pathlib import Path

ENGINE, DRIVES, KM, MORE = "energy-2.1", 8, 60.0, 1.1  # the engine up to 30521417


def teach(garage):
    car = next(v for v in garage["vehicles"] if v["id"] == garage["selectedId"])
    drive = {"r": MORE, "km": KM, "v": 85.0, "t": 8.0, "wet": False, "m": True}
    car["learned"] = {"factor": MORE, "trips": DRIVES, "km": DRIVES * KM, "measured": True, "engine": ENGINE,
                      "samples": [dict(drive, r=round(MORE + 0.01 * (i % 3 - 1), 3)) for i in range(DRIVES)]}
    return garage


def check(before, after):
    """What is wrong, empty when all is well."""
    if [v["id"] for v in before["vehicles"]] != [v["id"] for v in after.get("vehicles", [])]:
        return "the cars of the garage changed"
    if before["selectedId"] != after.get("selectedId"):
        return "another car is chosen"
    for was, now in zip(before["vehicles"], after["vehicles"]):
        kept = now.get("learned", {})
        there = [d["r"] for name in ("earlier", "samples") for d in kept.get(name, [])]
        lost = [d["r"] for d in was.get("learned", {}).get("samples", []) if d["r"] not in there]
        if lost or len(there) < len(was.get("learned", {}).get("samples", [])):
            return f"{was['name']}: {len(there)} drives kept, engine {kept.get('engine')}"
    return ""


if __name__ == "__main__":
    if sys.argv[1] == "teach":
        json.dump(teach(json.load(sys.stdin)), sys.stdout, ensure_ascii=False, separators=(",", ":"))
        sys.exit()
    files = [json.loads(Path(name).read_text()) for name in sys.argv[2:4]]
    wrong = check(*files)
    engine = [v.get("learned", {}).get("engine") for v in files[1].get("vehicles", [])]
    print(f"FAIL garage after the update: {wrong}" if wrong else f"PASS garage after the update: the car and what it learned are there, engine {engine}")
    sys.exit(1 if wrong else 0)
