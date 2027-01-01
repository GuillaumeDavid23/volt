#!/usr/bin/env bash
# Route choice before/after (PR 195): same maps, two volt_routing_bench builds, Intelligent profile.
# Usage: choice_before_after.sh <bench before> <bench after> <maps dir with <version>/*.mwm> <out dir>
# Writes before.jsonl, after.jsonl and summary.tsv (routes, ETA and tolls of each, first_s and build_s).
# Straight-line trips over 300 km get no variant (IndexRouter's distance budget).
set -euo pipefail
BEFORE=$1; AFTER=$2; MAPS=$3; OUT=$4
HERE=$(cd "$(dirname "$0")" && pwd)
DATA=$(cd "$HERE/../../../data" && pwd)
mkdir -p "$OUT/res"
for f in "$DATA"/*; do
  case $(basename "$f") in World.mwm|WorldCoasts.mwm) ;; *) ln -sfn "$f" "$OUT/res/$(basename "$f")" ;; esac
done
for side in before after; do
  bin=$BEFORE; [ "$side" = after ] && bin=$AFTER
  extra=(); [ "$side" = after ] && extra=(--stop_check)
  "$bin" --data_path="$MAPS/" --resources_path="$OUT/res/" --scenarios="$HERE/scenarios_choice.tsv" --launches=3 \
    --profile=intelligent --label="$side" "${extra[@]}" > "$OUT/$side.jsonl" 2> "$OUT/$side.log"
done
python3 - "$OUT" <<'PY'
import json, sys
out = sys.argv[1]
rows = ["id\tside\tfirst_s\tbuild_s\troutes (eta min / km / toll km)\tstop_check"]
for side in ("before", "after"):
    for line in open(f"{out}/{side}.jsonl"):
        d = json.loads(line)
        t = d["tolls_allowed"]
        routes = " | ".join(f"{r['eta_s'] / 60:.1f}/{r['distance_m'] / 1000:.1f}/{r['toll_m'] / 1000:.1f}" for r in t["routes"])
        rows.append(f"{d['id']}\t{side}\t{t.get('first_s', t['build_s']):.2f}\t{t['build_s']:.2f}\t{routes}\t{json.dumps(d.get('stop_check', ''))}")
open(f"{out}/summary.tsv", "w").write("\n".join(rows) + "\n")
print("\n".join(rows))
PY
