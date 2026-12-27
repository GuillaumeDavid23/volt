#!/usr/bin/env python3
"""q3i: can explainable OSM features make the confidence of deduced entrances discriminating? (development only)

  q3i_model.py --data q3i_dev.tsv

Compares, with leave-one-department-out cross-validation (each department is predicted by a model that never saw
it), three scores of the same entrances:
  bucket  the q3h-style confidence: observed rate of the distance bucket (< 50, 50-100, >= 100 m), learnt on the
          other departments;
  rule    a deterministic rule: can be entered, unrestricted, no public road or wall crossed to the pin, < 50 m;
          scored by its observed rate on the other departments;
  logit   L2 logistic regression on the explainable features (coefficients printed, fitted on all data).
Reported: Brier score and AUC per entrance; then the selective decision per site (an entrance's arrival is only
used when its score passes a threshold, the pin is kept otherwise): sites changed, precision with Wilson interval,
coverage. One entrance per site is chosen (the best score), so site results are independent observations."""

import argparse
import collections
import csv
import math

import numpy as np

STREETS = ("residential", "service", "unclassified", "tertiary", "secondary", "primary")


def wilson(k, n, z=1.96):
    if n == 0:
        return "–"
    p = k / n
    d = 1 + z * z / n
    c = (p + z * z / (2 * n)) / d
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n)) / d
    return f"{100 * max(0, c - h):.0f}-{100 * min(1, c + h):.0f} %"


def features(r):
    pm = float(r["pin_m"])
    f = {
        "dir_in": int(r["dir_in"]), "dir_out": int(r["dir_out"]), "restricted": int(r["restricted"]),
        "delivery": int(r["delivery"]), "log_pin_m": math.log1p(pm), "near50": int(pm < 50), "rank1": int(r["rank"] == "1"),
        "n_ent": min(int(r["n_ent"]), 6), "pin_in_parking": int(r["pin_in_parking"]),
        "log_area": math.log1p(float(r["park_area"])), "cross_road": int(int(r["cross_roads"]) > 0),
        "cross_dual": int(r["cross_dual"]), "cross_linear": int(int(r["cross_linear"]) > 0),
    }
    for s in STREETS[:4]:
        f["street_" + s] = int(r["street"] == s)
    f["street_major"] = int(r["street"] in ("secondary", "primary"))
    return f


def rule(r):
    return int(r["dir_in"]) and not int(r["restricted"]) and int(r["cross_roads"]) == 0 \
        and int(r["cross_linear"]) == 0 and float(r["pin_m"]) < 50


def bucket(r):
    pm = float(r["pin_m"])
    return "lt50" if pm < 50 else ("50_100" if pm < 100 else "ge100")


def fit_logit(X, y, lam=1.0, it=50):
    X1 = np.hstack([np.ones((len(X), 1)), X])
    w = np.zeros(X1.shape[1])
    R = lam * np.eye(X1.shape[1])
    R[0, 0] = 0
    for _ in range(it):
        p = 1 / (1 + np.exp(-X1 @ w))
        g = X1.T @ (p - y) + R @ w
        H = X1.T @ (X1 * (p * (1 - p))[:, None]) + R
        step = np.linalg.solve(H, g)
        w -= step
        if np.abs(step).max() < 1e-8:
            break
    return w


def predict(w, X):
    return 1 / (1 + np.exp(-(np.hstack([np.ones((len(X), 1)), X]) @ w)))


def auc(s, y):
    pos, neg = s[y == 1], s[y == 0]
    if not len(pos) or not len(neg):
        return float("nan")
    return float(np.mean([(p > neg).mean() + 0.5 * (p == neg).mean() for p in pos]))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True)
    a = ap.parse_args()
    rows = list(csv.DictReader(open(a.data), delimiter="\t"))
    names = list(features(rows[0]).keys())
    X = np.array([[features(r)[k] for k in names] for r in rows], float)
    mu, sd = X.mean(0), X.std(0) + 1e-9
    Xs = (X - mu) / sd
    y = np.array([int(r["ok"]) for r in rows], float)
    dept = np.array([r["dept"] for r in rows])
    print(f"{len(rows)} entrances, {len({r['site'] for r in rows})} sites, {int(y.sum())} correct "
          f"({100 * y.mean():.0f} %), {len(set(dept))} departments")

    scores = {"bucket": np.zeros(len(rows)), "rule": np.zeros(len(rows)), "logit": np.zeros(len(rows))}
    for d in sorted(set(dept)):
        te, tr = dept == d, dept != d
        # bucket and rule: observed rates learnt on the other departments (add-one smoothing)
        for name, key in (("bucket", bucket), ("rule", rule)):
            c = collections.Counter((key(r), int(r["ok"])) for r, t in zip(rows, tr) if t)
            for i in np.where(te)[0]:
                k = key(rows[i])
                scores[name][i] = (c[(k, 1)] + 1) / (c[(k, 1)] + c[(k, 0)] + 2)
        w = fit_logit(Xs[tr], y[tr])
        scores["logit"][te] = predict(w, Xs[te])

    print("\nPer entrance (cross-validated by department):")
    for name, s in scores.items():
        print(f"  {name:6s} Brier {np.mean((s - y) ** 2):.3f}  AUC {auc(s, y):.3f}")
    print(f"  (constant rate: Brier {np.mean((y.mean() - y) ** 2):.3f})")

    print("\nCalibration of logit (cross-validated): bin, entrances, predicted, observed")
    for lo in (0, 0.2, 0.4, 0.6, 0.8):
        m = (scores["logit"] >= lo) & (scores["logit"] < lo + 0.2 + (lo == 0.8))
        if m.sum():
            print(f"  {lo:.1f}-{lo + 0.2:.1f}  {int(m.sum()):3d}  {scores['logit'][m].mean():.2f}  {y[m].mean():.2f}  "
                  f"{wilson(int(y[m].sum()), int(m.sum()))}")

    sites = collections.defaultdict(list)
    for i, r in enumerate(rows):
        sites[r["site"]].append(i)
    print(f"\nSelective decision per site ({len(sites)} sites with deduced entrances): threshold, changed sites, "
          "correct, precision, Wilson 95 %")
    for name, s in scores.items():
        for t in (0.6, 0.7, 0.8, 0.9):
            best = [max(ix, key=lambda i: s[i]) for ix in sites.values()]
            acc = [i for i in best if s[i] >= t]
            k = int(sum(y[i] for i in acc))
            print(f"  {name:6s} {t:.1f}  {len(acc):3d}  {k:3d}  "
                  f"{(100 * k / len(acc)) if acc else 0:5.1f} %  {wilson(k, len(acc))}")

    w = fit_logit(Xs, y)
    print("\nLogit coefficients on all data (standardised features, positive = more often the real entrance):")
    for k, v in sorted(zip(names, w[1:]), key=lambda x: -abs(x[1])):
        print(f"  {k:15s} {v:+.2f}")
    print("\nObserved rate per feature value (all data):")
    for k in ("dir_in", "dir_out", "restricted", "pin_in_parking", "cross_road", "cross_dual", "cross_linear",
              "rank1", "near50"):
        j = names.index(k)
        for v in (0, 1):
            m = X[:, j] == v
            print(f"  {k}={v}: {int(y[m].sum())}/{int(m.sum())} {wilson(int(y[m].sum()), int(m.sum()))}")


if __name__ == "__main__":
    main()
