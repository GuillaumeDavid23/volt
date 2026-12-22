#!/usr/bin/env python3
"""Replays real trips against the energy engine without a trip ever leaving the machine (README.md).

usage: bench.py --api URL | --dir FOLDER   [--baseline GIT_REF] [--report FILE.json]

--api reads GET URL/v1/corpus with the token in VOLT_CORPUS_READ_TOKEN: the trips testers agreed to lend, as they are
now, so that a withdrawn one is gone from the next run. --dir reads trips whose driver runs the bench on their own.
Trips stay in a temporary folder deleted at the end. What is printed covers a group of trips, never one; from the API,
a group under 5 trips or 3 cars gives no figure. With --baseline the same trips are replayed by both versions and the
command fails when this one is worse.
"""
import argparse
import contextlib
import csv
import json
import os
import pathlib
import shutil
import statistics
import subprocess
import sys
import tempfile
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[3]
MIN_TRIPS, MIN_CARS = 5, 3
# Under this the worst tenth is the worst trip.
MIN_TRIPS_FOR_P90 = 20
MIN_KWH, MIN_LITERS = 0.5, 3.0
READ = ("MEASURED", "MANUAL")
SERIES = ("elapsed_s", "remaining_kwh", "level_pct", "meter_kwh", "new_route")
POWERTRAINS = ("ELECTRIC", "PETROL", "DIESEL", "HYBRID", "PLUG_IN_HYBRID")
# Worse by more than this, on the median, is a regression. Detection is a share, and better when higher.
TOLERANCE = {"initial": 0.1, "in_trip": 0.1, "instability": 0.5, "detection": 0.05,
             "model_error_pct": 0.5, "learned_error_pct": 0.5}


def battery_rows(trip):
    """The series of a trip whose battery level was read, or None: an estimated level would judge the model by itself."""
    if trip.get("soc_source") != "MEASURED" or not trip.get("kwh_per_point"):
        return None
    columns = {name: i for i, name in enumerate(trip.get("columns", []))}
    if any(name not in columns for name in SERIES):
        return None
    rows = [[row[columns[name]] for name in SERIES] for row in trip["rows"]]
    rows = [[*row[:4], int(bool(row[4]))] for row in rows if None not in row[:4]]
    return rows if len(rows) >= 3 and rows[0][1] - rows[-1][1] >= MIN_KWH else None


def fuel_row(trip):
    """Car, whether it may teach, km, litres announced and burnt; None when any is missing: unknown is never 0."""
    announced, used, km = (trip.get(k) for k in ("fuel_pred_l", "fuel_used_l", "distance_km"))
    if trip.get("fuel_source") not in READ or trip.get("refuelled") or not announced or not km:
        return None
    if used is None or used < MIN_LITERS:
        return None
    return [trip["group"], int(trip["powertrain"] != "PLUG_IN_HYBRID"), km, announced, used]


def write(trips, folder):
    """Writes the trips for PrivateBenchTest; gives the powertrain and car of each, by its number in this run."""
    known, index, fuel = {}, [], []
    for n, trip in enumerate(trips):
        if trip.get("powertrain") not in POWERTRAINS:
            continue
        name = str(n)
        rows, liters = battery_rows(trip), fuel_row(trip)
        if rows:
            index.append([name, trip.get("vehicle_profile") or "", trip["kwh_per_point"]])
            save(folder / ("trip-%s.csv" % name), SERIES, rows)
        if liters:
            fuel.append([name, *liters])
        if rows or liters:
            known[name] = (trip["powertrain"], trip["group"])
    save(folder / "index.csv", ("trip", "vehicle", "kwh_per_point"), index)
    # Car, may teach, km, announced, burnt: the order PrivateBenchTest reads.
    save(folder / "fuel.csv", ("trip", "car", "learns", "km", "model_l", "used_l"), fuel)
    return known


def save(path, header, rows):
    with path.open("w", newline="") as f:
        out = csv.writer(f, lineterminator="\n")
        out.writerow(header)
        out.writerows(rows)


def from_api(url):
    if not url.startswith("https://"):
        sys.exit("https only")
    request = urllib.request.Request(url.rstrip("/") + "/v1/corpus",
                                     headers={"Authorization": "Bearer " + os.environ["VOLT_CORPUS_READ_TOKEN"]})
    with urllib.request.urlopen(request, timeout=60) as answer:
        data = json.load(answer)
    if data.get("schema") != 1:
        sys.exit("unknown schema")
    return data["trips"]


def from_dir(folder):
    trips = []
    for line in csv.DictReader((folder / "index.csv").open()):
        with (folder / ("trip-%s.csv" % line["trip"])).open() as f:
            table = list(csv.reader(f))
        rows = [[float(v) if v else None for v in row] for row in table[1:]]
        trips.append({"group": 0, "powertrain": line.get("powertrain") or "ELECTRIC", "soc_source": "MEASURED",
                      "vehicle_profile": line["vehicle"], "kwh_per_point": float(line["kwh_per_point"]),
                      "columns": table[0], "rows": rows})
    return trips


def replay(tree, folder):
    """Runs the engine of a source tree on the folder; its output is kept quiet, a stack trace could carry figures."""
    for name in ("scores.csv", "fuel-scores.csv"):
        (folder / name).unlink(missing_ok=True)
    done = subprocess.run(["./gradlew", ":libs:ev:testDebugUnitTest", "--tests", "*PrivateBenchTest", "--rerun", "-q"],
                          cwd=tree / "android", env={**os.environ, "VOLT_PRIVATE_CORPUS": str(folder)},
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
    if done.returncode or not (folder / "scores.csv").exists():
        sys.exit("the replay failed on %s" % ("this version" if tree == ROOT else "the baseline"))
    scores = []
    for name in ("scores.csv", "fuel-scores.csv"):
        with (folder / name).open() as f:
            scores += list(csv.DictReader(f))
    return scores


def summary(scores, known, own):
    """Median and worst tenth by powertrain, reading and figure; nothing for a group too small to hide a trip."""
    groups = {}
    for line in scores:
        powertrain, car = known[line["trip"]]
        for figure in TOLERANCE.keys() & line.keys():
            key = "/".join((powertrain, line.get("reading", "fuel"), figure))
            groups.setdefault(key, []).append((car, float(line[figure])))
    out = {}
    for key, values in sorted(groups.items()):
        cars = len({car for car, _ in values})
        if not own and (len(values) < MIN_TRIPS or cars < MIN_CARS):
            out[key] = None
            continue
        sizes = sorted(abs(v) for _, v in values)
        out[key] = {"trips": len(values), "cars": cars, "median": round(statistics.median(sizes), 2)}
        if len(values) >= MIN_TRIPS_FOR_P90:
            out[key]["p90"] = round(sizes[int(0.9 * (len(sizes) - 1))], 2)
    return out


def worse(now, before):
    """Figures whose median got worse than the baseline by more than their tolerance."""
    out = []
    for key, value in now.items():
        known = before.get(key)
        if not value or not known:
            continue
        figure = key.rsplit("/", 1)[1]
        change = value["median"] - known["median"]
        if (-change if figure == "detection" else change) > TOLERANCE[figure]:
            out.append("%s: %.2f -> %.2f" % (key, known["median"], value["median"]))
    return out


@contextlib.contextmanager
def worktree(ref):
    folder = pathlib.Path(tempfile.mkdtemp(prefix="volt-baseline-"))
    tree = folder / "volt"
    git = ["git", "-C", str(ROOT)]
    try:
        subprocess.run([*git, "worktree", "add", "--detach", "-q", str(tree), ref], check=True)
        local = ROOT / "android" / "local.properties"
        if local.exists():
            shutil.copy(local, tree / "android" / "local.properties")
        yield tree
    finally:
        subprocess.run([*git, "worktree", "remove", "--force", str(tree)], check=False)
        shutil.rmtree(folder, ignore_errors=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--api")
    source.add_argument("--dir", type=pathlib.Path)
    parser.add_argument("--baseline")
    parser.add_argument("--report", type=pathlib.Path)
    args = parser.parse_args()
    own = args.dir is not None
    with tempfile.TemporaryDirectory(prefix="volt-corpus-") as name:
        folder = pathlib.Path(name)
        known = write(from_dir(args.dir) if own else from_api(args.api), folder)
        if not known:
            sys.exit("no trip to replay")
        report = {"now": summary(replay(ROOT, folder), known, own)}
        if args.baseline:
            with worktree(args.baseline) as tree:
                report["baseline"] = summary(replay(tree, folder), known, own)
            report["worse"] = worse(report["now"], report["baseline"])
    text = json.dumps(report, indent=1)
    print(text)
    if args.report:
        args.report.write_text(text + "\n")
    if report.get("worse"):
        sys.exit("worse than %s" % args.baseline)


if __name__ == "__main__":
    main()
