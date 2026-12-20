#!/usr/bin/env python3
"""Search latency as the user lives it, from the keystroke, with the app's waiting rules.

Replays the per-prefix engine times of `volt_search_bench --typing` (one engine thread, as on Android) through the
search screen's logic: a pause after each key (debounce), the FB-024 guard (a running search lives at least
`--guard` ms before a newer one replaces it), cancellation of the replaced search, and optionally the viewport
search queued after the list (`--viewport` = a `--typing --viewport_mode` output). Typing speed is fixed
(`--key_ms`, default 180 ms between keys).

Per keystroke: time until the engine shows results for that text or a longer one (`first`). Per query: time from the
last key until the final text's results (`final`), from the first key until an engine list holds the expected
place in its first 5 (`relevant`, needs the rank column), and the same from the key that first lets the engine rank it
there (`relevant from its key`: what the engine and the waiting rules add to the typing). Narrowing the old rows on the device is not counted.

  typing_sim.py typing.out [--viewport vp.out] [--debounce 200] [--short_debounce 400] [--guard 800]
"""

import argparse
import csv
import re
import statistics


def load(path):
    rows = {}
    with open(path, encoding="utf-8") as f:
        for r in csv.DictReader(f, delimiter="\t"):
            if not r.get("prefix") or not (r.get("first_ms") or "").isdigit():
                continue
            rows.setdefault(r["id"], []).append(r)
    return rows


def debounce_for(text, normal, short):
    words = re.sub(r"[^\w]+", " ", text).split()
    return short if len(words) >= 2 and len(words[-1]) == 1 and not text.endswith(" ") else normal


def simulate(prefixes, vp, args):
    """One query typed key by key. Returns per-key first latencies, final latency and the relevant time."""
    keys = [k * args.key_ms for k in range(len(prefixes))]
    shown = []  # (time, prefix index) engine results shown on screen
    running = None  # {"i", "start", "first_at", "end"}
    timer = None
    k = 0  # next key
    t = 0.0

    def text_at(time):
        return max(n for n, kt in enumerate(keys) if kt <= time)

    while True:
        next_key = keys[k] if k < len(keys) else float("inf")
        if timer is None and next_key == float("inf"):
            break
        if timer is not None and timer <= next_key:
            t, timer = timer, None
            if running and running["end"] > t and t < running["start"] + args.guard:
                timer = running["start"] + args.guard  # FB-024 guard: let the running search live
                continue
            if running and running["end"] > t and running["first_at"] > t:
                running["first_at"] = float("inf")  # cancelled before its first results
            if running and running["end"] > t:
                running["end"] = t
            if running and running["first_at"] != float("inf"):
                shown.append((running["first_at"], running["i"]))
            i = text_at(t)
            begin = t + (int(vp[i]["full_ms"]) if vp is not None and i < len(vp) else 0)
            r = prefixes[i]
            running = {"i": i, "start": t, "first_at": begin + int(r["first_ms"]), "end": begin + int(r["full_ms"])}
        else:
            t = next_key
            timer = t + debounce_for(prefixes[k]["prefix"], args.debounce, args.short_debounce)
            k += 1
    if running and running["first_at"] != float("inf"):
        shown.append((running["first_at"], running["i"]))
    shown = sorted(set(shown))
    first = []
    for n, kt in enumerate(keys):
        later = [ts for ts, i in shown if i >= n and ts >= kt]
        first.append(min(later) - kt if later else None)
    last = len(keys) - 1
    final = [ts - keys[last] for ts, i in shown if i == last]
    def ranks_it(i):
        rank = prefixes[i].get("rank", "-")
        return rank.isdigit() and 0 < int(rank) <= 5

    relevant = next((ts for ts, i in shown if ranks_it(i)), None)
    # From the key that first lets the engine rank the place in its first 5: the wait the engine and the waiting
    # rules add, without the typing itself.
    decisive = next((n for n in range(len(prefixes)) if ranks_it(n)), None)
    from_key = relevant - keys[decisive] if relevant is not None and decisive is not None else None
    return first, (min(final) if final else None), relevant, from_key


def pct(v, p):
    v = sorted(x for x in v if x is not None)
    return round(v[min(len(v) - 1, int(p * len(v)))]) if v else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("typing")
    ap.add_argument("--viewport")
    ap.add_argument("--key_ms", type=int, default=180)
    ap.add_argument("--debounce", type=int, default=200)
    ap.add_argument("--short_debounce", type=int, default=400)
    ap.add_argument("--guard", type=int, default=800)
    args = ap.parse_args()
    rows = load(args.typing)
    vps = load(args.viewport) if args.viewport else {}
    first, final, relevant, from_key, missing = [], [], [], [], 0
    for qid, prefixes in rows.items():
        f, fin, rel, fk = simulate(prefixes, vps.get(qid), args)
        first += f
        final.append(fin)
        if rel is None:
            missing += 1
        else:
            relevant.append(rel)
            from_key.append(fk)
    print(f"keys={len(first)} queries={len(rows)} key_ms={args.key_ms} debounce={args.debounce}/{args.short_debounce} "
          f"guard={args.guard} viewport={'yes' if args.viewport else 'no'}")
    for name, v in (("first (per key)", first), ("final (from last key)", final), ("relevant (from 1st key)", relevant),
                    ("relevant (from its key)", from_key)):
        print(f"  {name:24} p50 {pct(v, .5)}  p95 {pct(v, .95)}  p99 {pct(v, .99)}  n={sum(x is not None for x in v)}")
    print(f"  queries never relevant while typing: {missing}")
    if relevant:
        print(f"  mean relevant {statistics.mean(relevant):.0f} ms")


if __name__ == "__main__":
    main()
