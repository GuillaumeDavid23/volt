#!/usr/bin/env python3
"""Compare the energy the routing model predicts with two map sets (e.g. Organic Maps altitudes vs
our IGN altitudes) against energy measured by OBD2 on real trips.

trips.tsv (one real trip per line, measured with the Vgate on the e-208):
  #id  lat1  lon1  lat2  lon2  measured_kwh  note
measured_kwh = energy drawn from the battery over the trip (OBD2 available energy at start minus at
end, or integrated V x I), never an estimate.

Runs volt_routing_bench on both map sets (same engine, same profile), then prints per trip and in
total the prediction error before (maps A) and after (maps B):

  energy_vs_obd.py --bench build/volt_routing_bench --resources data/ \
      --maps-a /maps/om --maps-b /maps/voltnav trips.tsv

The model's absolute level (consumption, temperature, speed) is calibrated elsewhere; what this compares
is how much of the error the altitude source explains, so read the difference between A and B first.
"""

import argparse
import json
import os
import statistics
import subprocess
import sys
import tempfile


def bench(binary, resources, maps, trips, label):
    with tempfile.NamedTemporaryFile("w", suffix=".tsv", delete=False) as f:
        f.write("#id\tcategory\tvehicle\tlat1\tlon1\tlat2\tlon2\tnote\n")
        for t in trips:
            f.write(f"{t['id']}\tobd\tcar\t{t['lat1']}\t{t['lon1']}\t{t['lat2']}\t{t['lon2']}\t\n")
        scen = f.name
    out = subprocess.run([binary, "--data_path=" + maps.rstrip("/") + "/", "--resources_path=" + resources,
                          "--scenarios=" + scen, "--launches=1", "--label=" + label],
                         capture_output=True, text=True, check=True).stdout
    os.remove(scen)
    res = {}
    for line in out.splitlines():
        r = json.loads(line)
        t = r["tolls_allowed"]
        if t["code"] == "NoError":
            x = t["routes"][0]
            res[r["id"]] = (x["model_kwh"], x["distance_m"] / 1000, x["ascent_m"])
    return res


def load_trips(path):
    trips = []
    with open(path) as f:
        for line in f:
            if not line.strip() or line.startswith("#"):
                continue
            p = line.rstrip("\n").split("\t")
            trips.append(dict(id=p[0], lat1=p[1], lon1=p[2], lat2=p[3], lon2=p[4], kwh=float(p[5])))
    return trips


def errors(pred, trips):
    e = [(pred[t["id"]][0] - t["kwh"]) / t["kwh"] for t in trips if t["id"] in pred and t["kwh"] > 0]
    if not e:
        return None
    return {"n": len(e), "median_pct": round(100 * statistics.median(e), 1),
            "mean_abs_pct": round(100 * statistics.mean(abs(x) for x in e), 1)}


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("trips")
    ap.add_argument("--bench", required=True)
    ap.add_argument("--resources", required=True)
    ap.add_argument("--maps-a", required=True)
    ap.add_argument("--maps-b", required=True)
    a = ap.parse_args(argv)
    trips = load_trips(a.trips)
    pa = bench(a.bench, a.resources, a.maps_a, trips, "A")
    pb = bench(a.bench, a.resources, a.maps_b, trips, "B")
    print("id\tmeasured_kwh\tA_kwh\tB_kwh\tA_err%\tB_err%\tA_D+\tB_D+")
    for t in trips:
        if t["id"] in pa and t["id"] in pb:
            ea, eb = (pa[t["id"]][0] / t["kwh"] - 1) * 100, (pb[t["id"]][0] / t["kwh"] - 1) * 100
            print(f"{t['id']}\t{t['kwh']:.2f}\t{pa[t['id']][0]:.2f}\t{pb[t['id']][0]:.2f}\t{ea:+.1f}\t{eb:+.1f}\t"
                  f"{pa[t['id']][2]}\t{pb[t['id']][2]}")
    print(json.dumps({"A": errors(pa, trips), "B": errors(pb, trips)}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
