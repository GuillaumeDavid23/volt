#!/usr/bin/env python3
"""Single decision report of access corpus 7 (PREREG.txt §6 and §7), written before the measurement exists.

  c7_report.py --decomp decomp-c7.tsv --decomp_v2 decomp-c7-v2.tsv --access lot_access.tsv \
      --calibration access_calibration.json --entrances corpus7_entrances.tsv --run run.txt > RESULTATS.md

--decomp and --decomp_v2 come from decompose.py (--data_kinds access --tau 0.8 --corpus corpus7.tsv), the second
with --aisle_counts_as_parking. Mapping to the pre-registered variants:
  A   decompose A (q3g pin);
  A'  q3h pin: the frozen q3g and q3h positions are identical on the 400 sites (INPUTS.sha256), so A' = A and the
      A'/A comparison is reported as such, not measured twice;
  B   decompose R (q3h accesses + rule R, tau 0.8);
  C   decompose C (surveyed accesses, fastest; diagnostic);
  Dd  oracle on the pin and q3h accesses only (diagnostic, never an application result);
  D   oracle on all candidates including surveyed accesses (diagnostic, never an application result).
`B fastest` (decompose B, q3h accesses without rule) is shown as a diagnostic of the rule.
Calibration (PREREG §6) uses the criterion of the C6 calibration: an access is correct when it lies within 30 m of
a surveyed customer or street access of a valid site. Accesses of one site are not independent: rates are also
given per site (a site counts once per bucket, correct if any of its accesses in that bucket is)."""

import argparse
import collections
import csv
import json
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from campaign2 import dist_local as dist  # noqa: E402

TAU = 0.8
CONTROL = "temoin"


def wilson(k, n, z=1.96):
    if n == 0:
        return "–"
    p = k / n
    d = 1 + z * z / n
    c = (p + z * z / (2 * n)) / d
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / d
    return f"{100 * max(0, c - h):.0f}-{100 * min(1, c + h):.0f} %"


def mcnemar(b, c):
    """Exact two-sided McNemar p-value for b losses and c gains."""
    n = b + c
    if n == 0:
        return 1.0
    k = min(b, c)
    p = 2 * sum(math.comb(n, i) for i in range(k + 1)) / 2 ** n
    return min(1.0, p)


def read(p):
    return list(csv.DictReader(open(p), delimiter="\t"))


def pct(k, n):
    return f"{k}/{n} ({100 * k / n:.1f} %)" if n else f"{k}/0"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--decomp", required=True)
    ap.add_argument("--decomp_v2", required=True)
    ap.add_argument("--access", required=True)
    ap.add_argument("--calibration", required=True)
    ap.add_argument("--entrances", required=True)
    ap.add_argument("--run", default="")
    a = ap.parse_args()

    rows = read(a.decomp)
    v2 = {r["id"]: r for r in read(a.decomp_v2)}
    valid = [r for r in rows if r["status"] == "entree"]
    out = []
    w = out.append
    var = [("A", "A"), ("A'", "A"), ("B", "R"), ("B fastest", "B"), ("C", "C"), ("Dd (oracle)", "Dd"),
           ("D (oracle)", "D")]

    w("# Corpus 7, mesure unique de décision\n")
    w(f"{len(rows)} sites mesurés, {len(valid)} valides. Statuts du relevé : "
      + ", ".join(f"{k} {v}" for k, v in collections.Counter(r["status"] for r in rows).most_common()) + ".")
    w("A' = A : positions q3g et q3h identiques sur les 400 sites (gel INPUTS.sha256). Dd et D sont des oracles de "
      "diagnostic, jamais un résultat de l'application.\n")

    w("## 1. Résultats globaux\n")
    w("| Variante | strict valides | IC 95 % | strict global | 4/4 directions | fonctionnel | v2 |")
    w("|---|---|---|---|---|---|---|")
    for name, c in var:
        k = sum(int(r[c]) for r in valid)
        s4 = sum(int(r["s4" + c]) for r in valid) if "s4" + c in valid[0] else None
        fu = sum(int(r["f" + c]) for r in valid) if "f" + c in valid[0] else None
        kv2 = sum(int(v2[r["id"]][c]) for r in valid if r["id"] in v2)
        w(f"| {name} | {pct(k, len(valid))} | {wilson(k, len(valid))} | {k}/{len(rows)} | "
          f"{'–' if s4 is None else s4} | {'–' if fu is None else fu} | {kv2} |")

    w("\n## 2. Comparaisons appariées (strict, sites valides)\n")
    w("| Comparaison | pertes | gains | McNemar exact p |")
    w("|---|---|---|---|")
    for name, x, y in (("A' contre A (données)", "A", "A"), ("B contre A' (sélection)", "A", "R"),
                       ("B contre A (bénéfice global)", "A", "R"), ("C contre A (diagnostic)", "A", "C"),
                       ("Dd contre A (potentiel des données, oracle)", "A", "Dd"),
                       ("D contre A (potentiel total, oracle)", "A", "D")):
        lo = sum(1 for r in valid if r[x] == "1" and r[y] == "0")
        ga = sum(1 for r in valid if r[x] == "0" and r[y] == "1")
        w(f"| {name} | {lo} | {ga} | {mcnemar(lo, ga):.3g} |")

    w("\n## 3. Arrivées critiques (toutes les directions, tous les sites)\n")
    w("| Variante | arrivées critiques | régressions critiques contre A |")
    w("|---|---|---|")
    for name, c in (("A", "A"), ("B", "R"), ("B fastest", "B"), ("C", "C")):
        reg = "–" if c == "A" else sum(int(r["reg" + c]) for r in rows)
        w(f"| {name} | {sum(int(r['crit' + c]) for r in rows)} | {reg} |")

    def table(title, key):
        w(f"\n## {title}\n")
        w("| groupe | valides | A | B | C | Dd | D |")
        w("|---|---|---|---|---|---|---|")
        groups = collections.defaultdict(list)
        for r in valid:
            groups[key(r)].append(r)
        for g in sorted(groups):
            L = groups[g]
            w(f"| {g or '–'} | {len(L)} | " + " | ".join(
                f"{sum(int(r[c]) for r in L)} ({wilson(sum(int(r[c]) for r in L), len(L))})"
                for c in ("A", "R", "C", "Dd", "D")) + " |")

    table("4. Par strate", lambda r: r["stratum"])
    table("5. Par département", lambda r: r["dept"])
    table("6. Par densité", lambda r: r["density"])
    table("7. Par confiance du relevé", lambda r: r["confidence"])
    table("8. Par type d'accès relevé", lambda r: r["access"])

    w("\n## 9. Causes d'échec (sites valides, exclusives)\n")
    w("Statuts hors sites valides : pin faux = position du commerce incorrecte ; non identifié et sans accueil "
      "client sont listés en tête. Les causes s'appliquent aux sites valides ; « incertain » = référence manuelle "
      "de confiance basse ou seulement client?.\n")
    names = {"no_data_candidate": "absence de candidat correct dans les données",
             "selection": "candidat correct disponible mais non retenu",
             "segment": "mauvaise projection sur le graphe", "graph": "voie absente du graphe",
             "restriction": "restriction ou barrière"}
    w("| cause | A | dont incertain | B | dont incertain |")
    w("|---|---|---|---|---|")
    for k, label in names.items():
        ca = [r for r in valid if r["causeA"] == k]
        cb = [r for r in valid if r["causeR"] == k]
        w(f"| {label} | {len(ca)} | {sum(int(r['uncertain']) for r in ca)} | {len(cb)} | "
          f"{sum(int(r['uncertain']) for r in cb)} |")
    sel = collections.Counter(r["sel_reasonR"] for r in valid if r["sel_reasonR"])
    w(f"\nCandidat correct non retenu par la règle B : {dict(sel)} (below_tau = confiance sous 0,8 ; "
      "critical = arrivée critique ; not_fastest = un autre accès plus rapide). Confiance du meilleur bon candidat : "
      + ", ".join(sorted(r["best_good_data_conf"] for r in valid if r["sel_reasonR"])) + ".")
    same = sum(int(r["same_arrival"]) for r in valid if r["A"] == "0")
    w(f"\nÉchecs de A avec la même arrivée depuis les 4 directions : {same}/{sum(r['A'] == '0' for r in valid)}.")
    nc = [f"{r['id']} ({r['dirs']})" for r in rows if r["dirs"] != "4/4"]
    w(f"Directions non calculables : {len(nc)} sites {', '.join(nc) if nc else ''}.")

    w("\n## 10. Calibration des accès q3h (critère C6 : accès à 30 m au plus d'un accès relevé)\n")
    ent = collections.defaultdict(list)
    for r in read(a.entrances):
        if r["lat"] and r["kind"] in ("client", "client?", "urbain"):
            ent[r["id"]].append((float(r["lat"]), float(r["lon"])))
    vid = {r["id"] for r in valid}
    acc = [r for r in read(a.access) if r["use"] == "client_probable"]
    cal = json.load(open(a.calibration)).get("buckets", {})
    by, site = collections.defaultdict(list), collections.defaultdict(dict)
    brier = []
    for r in acc:
        if r["sid"] not in vid:
            continue
        ok = min((dist((float(r["lat"]), float(r["lon"])), p) for p in ent[r["sid"]]), default=1e9) <= 30
        by[r["conf_bucket"]].append(ok)
        site[r["conf_bucket"]][r["sid"]] = site[r["conf_bucket"]].get(r["sid"], False) or ok
        brier.append((float(r["conf"]) - ok) ** 2)
    w("| tranche | conf C6 | accès | justes | IC 95 % | sites | sites justes | IC 95 % |")
    w("|---|---|---|---|---|---|---|---|")
    for b in sorted(by):
        k, n = sum(by[b]), len(by[b])
        ks, ns = sum(site[b].values()), len(site[b])
        p6 = cal.get(b, {}).get("p")
        w(f"| {b} | {'–' if p6 is None else p6} | {n} | {k} | {wilson(k, n)} | {ns} | {ks} | {wilson(ks, ns)} |")
    if brier:
        w(f"\nScore de Brier (accès, sites valides) : {sum(brier) / len(brier):.3f} sur {len(brier)} accès.")
    cov = {r["sid"] for r in acc if float(r["conf"]) >= TAU}
    w(f"Couverture au seuil {TAU} : {len(cov)}/{len(rows)} sites ; abstention {len(rows) - len(cov)}/{len(rows)}.")

    w("\n## 11. Décision (PREREG §7)\n")
    lo = sum(1 for r in valid if r["A"] == "1" and r["R"] == "0")
    ga = sum(1 for r in valid if r["A"] == "0" and r["R"] == "1")
    p = mcnemar(lo, ga)
    ctl = sum(1 for r in valid if r["stratum"] == CONTROL and r["A"] == "1" and r["R"] == "0")
    strata = collections.Counter(r["stratum"] for r in valid if r["A"] == "1" and r["R"] == "0")
    reg = sum(int(r["regR"]) for r in rows)
    checks = [("B bat A, McNemar exact p < 0,05", ga > lo and p < 0.05, f"{lo} pertes, {ga} gains, p = {p:.3g}"),
              ("B perd au plus 2 témoins", ctl <= 2, f"{ctl}"),
              ("aucune strate ne perd plus d'un site", all(v <= 1 for v in strata.values()), dict(strata) or "0"),
              ("aucune régression critique", reg == 0, f"{reg}")]
    for label, ok, val in checks:
        w(f"- {'OUI' if ok else 'NON'} : {label} ({val})")
    w(f"\nVerdict : {'B peut être proposé à Guillaume' if all(c[1] for c in checks) else 'le pin reste la destination'}"
      ". Résultat de ce corpus, avec son intervalle ; ne vaut pas taux national.")

    if a.run and os.path.exists(a.run):
        w("\n## 12. Banc\n")
        w("```\n" + open(a.run).read().strip() + "\n```")
    print("\n".join(out))


if __name__ == "__main__":
    main()
