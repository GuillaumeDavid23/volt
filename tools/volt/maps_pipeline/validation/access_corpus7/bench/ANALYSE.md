# Analyse de la mesure unique (écrite avant la mesure)

Entrées, toutes gelées avant la mesure :
- `results/cand.jsonl` : sortie de `pc/reach_corpus7.sh` sur les cartes France 261220 validées ;
- contexte OSM des sites : `/mnt/project-files/places/destinations/corpus7-inputs/context/` (ctx.pkl construit par
  osm_context.py depuis c7.osm.pbf, extrait France du 18/12 sur boxes.geojson ; SHA256SUMS.txt 01ca8ec8…) ;
- couche q3h : `/mnt/project-files/places/corpus7-base/acces-q3h/` (SHA256SUMS.txt ffeb1d86…).

Commandes (depuis `tools/volt/maps_pipeline/access`, C = validation/access_corpus7, X = dossier context) :

    for v in "" --aisle_counts_as_parking; do
      python3 decompose.py --cand $C/bench/results/cand.jsonl --pins $C/corpus7.tsv --context $X/ctx.pkl \
        --entrances $C/corpus7_entrances.tsv --verified $C/corpus7_verified.tsv --corpus $C/corpus7.tsv \
        --data_kinds access --tau 0.8 --kind_conf survey=0.9 --label c7$v --out decomp-c7${v:+-v2}.tsv $v
    done
    python3 c7_report.py --decomp decomp-c7.tsv --decomp_v2 decomp-c7-v2.tsv \
      --access $Q/lot_access.tsv --calibration $Q/access_calibration.json \
      --entrances $C/corpus7_entrances.tsv --run $C/bench/results/run.txt > $C/RESULTATS.md

`survey=0.9` ne sert qu'à la variante Rs (diagnostic). Le seuil 0,8, les critères et les variantes sont ceux du
PREREG ; rien n'est réglé après lecture des résultats. Les diagnostics demandés après clôture (Dd = données seules,
D = tous candidats) sont dans le même rapport et ne sont jamais présentés comme un résultat de l'application.
Après publication de RESULTATS.md, le corpus 7 rejoint les corpus de développement (q3i) ; toute nouvelle règle se
juge sur un corpus 8 inédit.
