# VoltNav Places

Chaîne de génération des points d'intérêt VoltNav (Python 3.11+, `pip install duckdb osmium pyarrow py7zr`).
Rien de ce dossier n'est embarqué dans l'APK. Documentation : `docs/volt/places/` (ARCHITECTURE, SOURCES,
LICENSES, PACK_FORMAT, API, BENCHMARKS, INTEGRATION, PROJECT_STATUS).

## Chaîne (pilote 80/62)

```bash
ADMIN_EXPRESS_URL=... ./fetch_sources.sh RAW 2026-12-16.0 "1.30 49.50 3.25 51.15" \
    picardie/somme nord_pas_de_calais/pas_de_calais picardie/oise picardie/aisne nord_pas_de_calais/nord
python3 -m voltplaces.prepare --raw RAW --work WORK --deps 80,62,59,60,02,76   # zones + voisins (rapprochement en bordure)
python3 -m voltplaces.build --work WORK --out OUT --zones FR-80,FR-62 --day 2026-12-20 --source-date 2026-12-16 \
    --osm WORK/osm.pkl                      # garde WORK/registry.sqlite : il porte les ids stables
python3 -m voltplaces.validate OUT --previous PUBLISHED --corpus bench/corpus_manual.tsv   # 0 = publiable
python3 bench/run_bench.py OUT bench/corpus_manual.tsv --core-only
python3 bench/pack_stats.py OUT
python3 -m unittest discover -s voltplaces/tests -t .
```

API complémentaire : `server/` (non déployée, voir `docs/volt/places/API.md`).

## Outils de l'étude du 16/12 (schéma 1, conservés pour mémoire)

Outils de bureau (Python 3.11+, `pip install duckdb osmium`). Rien de ce dossier n'est embarqué dans l'APK. Rapport : `docs/volt/reviews/GLOBAL_REVIEW_PLACES.md`.

| Script | Rôle |
|---|---|
| `extract_overture.py RELEASE XMIN YMIN XMAX YMAX OUT` | Lieux Overture d'un rectangle, lus par plages HTTPS sur le bucket public (pas de compte, pas de `s3://`) |
| `extract_osm.py OUT IN.osm.pbf...` | Points d'intérêt OSM nommés (nœuds et centres de chemins). **Mesure seulement** : jamais utilisé pour produire un pack |
| `extract_sirene.py [--closed] ETAB GEOLOC UL OUT DEP...` | Établissements SIRENE actifs (ou fermés), diffusibles, ouverts au public, avec un nom d'enseigne utilisable |
| `places_bench.py DATA OUT` | Banc : volumes, couverture par zone, appariements, précision, fraîcheur, doublons, faux positifs, recouvrement Overture/Foursquare |
| `build_pack.py OUT/bench.duckdb PACKS DEP...` | Packs SQLite FTS5 par département (Overture filtré + SIRENE, sans OSM) |
| `search_pack.py PACK "requête" LAT LON` / `--bench scenarios_places.tsv PACK...` | Recherche de référence (à porter) et banc de 67 requêtes |
| `brand_synonyms.tsv` | Surnoms et fautes courantes d'enseignes (écrit pour VoltNav) |

## Reproduire le banc du 16/12/2026

```bash
D=~/data; mkdir -p $D/{overture,osm,fsq,sirene,ref}
# Overture 2026-11-18 (Somme + Pas-de-Calais)
python3 extract_overture.py 2026-11-18.0 1.35 49.55 3.20 51.10 $D/overture/places_80_62.parquet
# OSM (extraits openstreetmap.fr du 15/12/2026)
curl -o $D/osm/somme.osm.pbf https://download.openstreetmap.fr/extracts/europe/france/picardie/somme-latest.osm.pbf
curl -o $D/osm/pas_de_calais.osm.pbf https://download.openstreetmap.fr/extracts/europe/france/nord_pas_de_calais/pas_de_calais-latest.osm.pbf
python3 extract_osm.py $D/osm/osm_80_62.parquet $D/osm/somme.osm.pbf $D/osm/pas_de_calais.osm.pbf
# SIRENE : StockEtablissement, StockUniteLegale (parquet, 01/12/2026) et géolocalisation (11/2026), data.gouv.fr
python3 extract_sirene.py $D/sirene/etab.parquet $D/sirene/geoloc.parquet $D/sirene/ul.parquet $D/sirene/sirene_80_62.parquet 80 62
python3 extract_sirene.py --closed $D/sirene/etab.parquet $D/sirene/geoloc.parquet $D/sirene/ul.parquet $D/sirene/sirene_closed_80_62.parquet 80 62
# Foursquare : miroir public source.coop (version 2025-02-06), voir le rapport §2.3 ; fichier fsq/fsq_80_62_2025-02.parquet
# Communes (contours, population) : geo.api.gouv.fr/departements/{80,62}/communes?fields=nom,code,population,contour,centre
python3 places_bench.py $D $D/out
python3 build_pack.py $D/out/bench.duckdb $D/packs 80 62
python3 search_pack.py --bench scenarios_places.tsv $D/packs/places-FR-80.sqlite $D/packs/places-FR-62.sqlite
```

Durées mesurées (4 vCPU, 15 Go) : Overture 6 s, OSM 70 s, SIRENE 13 s, banc 4 min (0,8 Go de RAM au plus), packs 4 s.
