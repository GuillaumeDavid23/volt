#!/usr/bin/env bash
# Alpha 5, validation finale du planificateur sur cartes complètes (PLANNER_AUDIT.md §14), à lancer sur le PC
# APRÈS la génération des cartes (jamais pendant : 4 cœurs pris ~65 min par moteur au premier passage).
#
# Rejoue le jeu public du démonstrateur (gare d'Amiens → Abbeville, Beauvais, Saint-Valery, Paris, Royan, Annecy…,
# 2 véhicules, 3 niveaux, été/hiver, avec et sans autoroute = 420 combinaisons, dont les 5 anciens ROUTE_FAILED)
# avec deux moteurs : AVANT = 4.5.3 de référence (f13b164d), APRÈS = tête Alpha 5. Chaque moteur tourne avec le
# pilote de SON commit (website/tools/demo-pipeline), aligné sur VoltTripPrep. Rien n'est écrit dans website/.
#
# Usage : rejeu_planificateur.sh <dossier de travail> [commit après=HEAD] [commit avant=f13b164d]
#   <dossier de travail> contient maps/<version>/*.mwm (les 39 cartes du démonstrateur, DEMO_PIPELINE.md §3.1)
#   et ne/ (Natural Earth). Sortie : <travail>/alpha5-rejeu/{avant,apres}/results.json + comparaison.txt.
#
# Ce que ce rejeu NE couvre PAS : D1 par accès réels (StationAccess passe par le JNI de l'app, pas par le pilote) ;
# il se mesure dans l'APK (journal « VoltNav access ») pendant la campagne émulateur.
set -euo pipefail
REPO=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
WORK=$(mkdir -p "$1" && cd "$1" && pwd)
AFTER=$(git -C "$REPO" rev-parse --short=8 "${2:-HEAD}")
BEFORE=$(git -C "$REPO" rev-parse --short=8 "${3:-f13b164d}")
OUT=$WORK/alpha5-rejeu
mkdir -p "$OUT"
JOBS=${JOBS:-4}

engine() {  # <commit> : worktree moteur avec bench.patch, volt_routing_bench construit dans build-demo
  local c=$1 dir=$WORK/engine-$1
  if [ ! -d "$dir" ]; then
    git -C "$REPO" worktree add --detach "$dir" "$c"
    git -C "$dir" submodule update --init --recursive --depth 1 -j 8
  fi
  if [ ! -f "$dir/.bench-patched" ]; then
    # Also repairs a worktree left by an earlier run whose patch failed: the bench is restored, then patched.
    git -C "$dir" checkout -- libs/routing/routes_builder/volt_routing_bench/volt_routing_bench.cpp
    rm -f "$dir/build-demo/volt_routing_bench"
    # The website patch targets one version of the bench; a commit whose bench differs gets its own patch,
    # chosen by the bench's blob (bench-patches/<blob>.patch). A patch that does not apply stops the replay.
    local blob patch
    blob=$(git -C "$dir" rev-parse "HEAD:libs/routing/routes_builder/volt_routing_bench/volt_routing_bench.cpp")
    patch="$REPO/tools/volt/alpha5/bench-patches/${blob:0:8}.patch"
    [ -f "$patch" ] || patch="$dir/website/tools/demo-pipeline/bench.patch"
    git -C "$dir" apply "$patch"
    touch "$dir/.bench-patched"
  fi
  if [ ! -x "$dir/build-demo/volt_routing_bench" ]; then
    cmake --preset release -S "$dir" -B "$dir/build-demo" -DSKIP_QT_GUI=ON -DBUILD_TESTING=OFF
    cmake --build "$dir/build-demo" --target volt_routing_bench -j"$JOBS"
  fi
  echo "$dir"
}

for side in avant apres; do
  c=$BEFORE; [ $side = apres ] && c=$AFTER
  dir=$(engine "$c" | tail -1)
  start=$(date +%s)
  # Chaque moteur a son propre cache d'itinéraires (run-public/routes) : un routeur différent ne réutilise rien.
  mkdir -p "$OUT/$side/work"
  ln -sfn "$WORK/maps" "$OUT/$side/work/maps"; ln -sfn "$WORK/ne" "$OUT/$side/work/ne"
  "$dir/website/tools/demo-pipeline/run.sh" "$dir" "$OUT/$side/work" public "$OUT/$side/site" \
    > "$OUT/$side/run.log" 2>&1
  cp "$OUT/$side/work/run-public/results.json" "$OUT/$side/results.json"
  echo "$side $c $(( $(date +%s) - start )) s" | tee -a "$OUT/durees.txt"
done

# Code de sortie : 0 sans régression non expliquée, 1 régressions ou cas manquants, 2 paramètres différents.
set +e
python3 -I "$REPO/tools/volt/alpha5/compare_rejeu.py" "$OUT/avant/results.json" "$OUT/apres/results.json" \
  --exceptions "$REPO/tools/volt/alpha5/rejeu_exceptions.tsv" > "$OUT/comparaison.txt"
code=$?
cat "$OUT/comparaison.txt"
exit $code
