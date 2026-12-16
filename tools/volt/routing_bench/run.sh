#!/usr/bin/env bash
# Runs the VoltNav routing benchmark. See docs/volt/ROUTING_ENGINE_REVIEW.md, section "Benchmark".
# Usage: run.sh <volt_routing_bench binary> <maps dir containing <version>/*.mwm> <out dir> [label] [profiles...]
# The resources dir must not contain the repository's data/World.mwm and data/WorldCoasts.mwm (test stubs that
# break cross-mwm routing); a copy of data/ without them is made in <out dir>/res.
set -euo pipefail
BIN=$1; MAPS=$2; OUT=$3; LABEL=${4:-}; shift 4 || shift $#
PROFILES=${*:-fast intelligent economic comfort}
HERE=$(cd "$(dirname "$0")" && pwd)
DATA=$(cd "$HERE/../../../data" && pwd)
mkdir -p "$OUT/res"
for f in "$DATA"/*; do
  case $(basename "$f") in World.mwm|WorldCoasts.mwm) ;; *) ln -sfn "$f" "$OUT/res/$(basename "$f")" ;; esac
done
if [ -n "$LABEL" ]; then
  "$BIN" --data_path="$MAPS/" --resources_path="$OUT/res/" --scenarios="$HERE/scenarios.tsv" --launches=3 \
    --label="$LABEL" > "$OUT/$LABEL.jsonl" 2> "$OUT/$LABEL.log"
else
  for p in $PROFILES; do
    "$BIN" --data_path="$MAPS/" --resources_path="$OUT/res/" --scenarios="$HERE/scenarios.tsv" --launches=3 \
      --profile="$p" > "$OUT/volt-$p.jsonl" 2> "$OUT/volt-$p.log"
  done
fi
