#!/usr/bin/env python3
"""Compares volt_routing_bench outputs. Usage: compare.py baseline.jsonl volt-fast.jsonl volt-intelligent.jsonl ...

Prints Markdown tables: per scenario (main route with tolls allowed, and with tolls avoided for cars),
aggregates per engine, the VoltNav three-route choice and the pedestrian/bicycle non-regression check.
"""
import json
import sys
from collections import OrderedDict


def load(path):
    rows = OrderedDict()
    for line in open(path):
        d = json.loads(line)
        rows[d["id"]] = d
    return rows


def main_route(run):
    return run["routes"][0] if run and run["routes"] else None


def fmt_route(r, build_s):
    if r is None:
        return "échec | | | | | | "
    return (f"{r['eta_s'] / 60:.1f} | {r['distance_m'] / 1000:.1f} | {r['minor_m'] / 1000:.2f} | "
            f"{r['toll_m'] / 1000:.1f} | {r['model_kwh']:.2f} | {r['maneuvers']} | {build_s:.2f}")


def main():
    engines = OrderedDict()
    for p in sys.argv[1:]:
        rows = load(p)
        first = next(iter(rows.values()))
        engines[first["engine"]] = rows
    names = list(engines)
    ids = list(next(iter(engines.values())))

    for mode, title in (("tolls_allowed", "péages autorisés"), ("tolls_avoided", "péages évités")):
        print(f"\n### Itinéraire principal, {title}\n")
        print("| scénario | moteur | durée (min) | distance (km) | petites routes (km) | péage (km) | énergie modèle (kWh) "
              "| manœuvres | calcul (s, médiane de 3) |")
        print("|---|---|---|---|---|---|---|---|---|")
        for sid in ids:
            for e in names:
                d = engines[e].get(sid)
                if d is None or mode not in d:
                    continue
                run = d[mode]
                print(f"| {sid} | {e} | {fmt_route(main_route(run), run['build_s'])} |")

    print("\n### Agrégats par moteur (voiture, péages autorisés puis évités)\n")
    print("| moteur | routes trouvées | durée totale (min) | distance totale (km) | petites routes (km) | énergie (kWh) "
          "| manœuvres | calcul total (s) | mémoire max (Mo) |")
    print("|---|---|---|---|---|---|---|---|---|")
    for e in names:
        ok = n = 0
        eta = dist = minor = kwh = build = 0.0
        man = 0
        rss = 0
        for sid in ids:
            d = engines[e][sid]
            rss = max(rss, d["max_rss_kb"])
            if d["vehicle"] != "car":
                continue
            for mode in ("tolls_allowed", "tolls_avoided"):
                run = d.get(mode)
                n += 1
                build += run["build_s"]
                r = main_route(run)
                if r is None:
                    continue
                ok += 1
                eta += r["eta_s"]
                dist += r["distance_m"]
                minor += r["minor_m"]
                kwh += r["model_kwh"]
                man += r["maneuvers"]
        print(f"| {e} | {ok}/{n} | {eta / 60:.0f} | {dist / 1000:.0f} | {minor / 1000:.1f} | {kwh:.1f} | {man} "
              f"| {build:.1f} | {rss / 1024:.0f} |")

    print("\n### Choix VoltNav des itinéraires (péages évités + autorisés)\n")
    print("| scénario | moteur | itinéraires proposés |")
    print("|---|---|---|")
    for sid in ids:
        for e in names:
            d = engines[e][sid]
            if "choice" not in d:
                continue
            parts = [f"{c['reason']} {c['eta_s'] / 60:.0f} min, {c['distance_m'] / 1000:.0f} km, "
                     f"{c['model_kwh']:.1f} kWh" + (f", péage {c['toll_m'] / 1000:.0f} km" if c['toll_m'] > 0 else "")
                     for c in d["choice"]]
            print(f"| {sid} | {e} | {'<br>'.join(parts)} |")

    print("\n### Alternatives brutes du moteur (péages évités) : nombre et recouvrement\n")
    print("| scénario | " + " | ".join(names) + " |")
    print("|---|" + "---|" * len(names))
    for sid in ids:
        cells = []
        for e in names:
            d = engines[e][sid]
            run = d.get("tolls_avoided") or d["tolls_allowed"]
            ov = run["overlap_main_alt"]
            cells.append(f"{len(run['routes'])}" + (f" ({ov:.2f})" if ov is not None else ""))
        print(f"| {sid} | " + " | ".join(cells) + " |")

    base = names[0]
    print(f"\n### Non-régression piéton et vélo (référence : {base})\n")
    for sid in ids:
        d0 = engines[base][sid]
        if d0["vehicle"] == "car":
            continue
        r0 = main_route(d0["tolls_allowed"])
        same = []
        for e in names[1:]:
            r = main_route(engines[e][sid]["tolls_allowed"])
            same.append(r is not None and r0 is not None and abs(r["eta_s"] - r0["eta_s"]) < 1e-3
                        and abs(r["distance_m"] - r0["distance_m"]) < 1e-3)
        print(f"- {sid} ({d0['vehicle']}) : {'identique' if all(same) else 'DIFFÉRENT'} dans {len(same)} moteurs")


if __name__ == "__main__":
    main()
