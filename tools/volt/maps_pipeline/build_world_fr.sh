#!/bin/bash
# Builds VoltNav's own World.mwm, WorldCoasts.mwm and packed_polygons.bin for a France-only catalogue,
# with no Organic Maps binary as input (docs/volt/reviews/INDEPENDANCE_CARTO.md).
#   build_world_fr.sh <france.osm.pbf or .o5m> <work dir> <build dir with generator_tool, world_roads_builder_tool>
# Inputs: an OSM extract of France (ODbL), the France coasts of assets/coasts-france, data/borders.
# Measured 22/12 on 4 vCPU: tag filter 5 min, World + WorldCoasts 36 min, peak RAM 3.9 GB, ~3 GB disk.
set -euo pipefail
SRC=${1:?france extract}; W=${2:?work dir}; B=${3:?build dir}
HERE=$(cd "$(dirname "$0")" && pwd); REPO=$(cd "$HERE/../../.." && pwd)
mkdir -p "$W/coasts" "$W/pp/data"
# 1. Only what World keeps: places, admin boundaries, protected areas, water, major roads, ferries, airports.
[ -f "$W/fr_world.osm.pbf" ] || osmium tags-filter -O -o "$W/fr_world.osm.pbf" "$SRC" nwr/place \
  r/boundary=administrative nwr/boundary=protected_area,national_park nwr/leisure=nature_reserve \
  nwr/natural=water,glacier,coastline,bay,strait nwr/water w/waterway=river,canal,riverbank \
  nwr/highway=motorway,trunk,primary,motorway_link,trunk_link w/route=ferry r/route=ferry nwr/aeroway=aerodrome
(cd "$W" && md5sum fr_world.osm.pbf > fr_world.osm.pbf.md5)
for f in latest_coasts.geom latest_coasts.rawgeom; do xz -dc "$HERE/assets/coasts-france/$f.xz" > "$W/coasts/$f"; done
(cd "$W/coasts" && sha256sum -c "$HERE/assets/coasts-france/SHA256SUMS")
# 2. World and WorldCoasts. The France coasts cannot be rebuilt from an extract (open coastline), so the
#    Coastline stage falls back to the prepared geometry; VOLT_ALL_BORDERS gives the features stage every border.
INI="$REPO/tools/python/maps_generator/var/etc/map_generator.ini"
cat > "$INI" <<INI
[Developer]
OMIM_PATH: $REPO
BUILD_PATH: $B
[Main]
DEBUG: 0
MAIN_OUT_PATH: $W/out
[Generator tool]
USER_RESOURCE_PATH: \${Developer:OMIM_PATH}/data
[External]
PLANET_URL: file://$W/fr_world.osm.pbf
PLANET_MD5_URL: file://$W/fr_world.osm.pbf.md5
PLANET_COASTS_URL: file://$W/coasts/
NEED_BUILD_WORLD_ROADS: false
[Stages]
NEED_PLANET_UPDATE: 0
INI
(cd "$REPO/tools/python" && VOLT_ALL_BORDERS=1 python3 -m maps_generator --countries="World,WorldCoasts")
# 3. packed_polygons.bin: the borders of the regions in the catalogue only.
mkdir -p "$W/pp/data/borders"
grep -v '^#' "$HERE/regions_france.txt" | while read -r r; do [ -n "$r" ] && cp "$REPO/data/borders/$r.poly" "$W/pp/data/borders/"; done
"$B/generator_tool" --data_path="$W/pp/data/" --user_resource_path="$REPO/data/" --generate_packed_borders
OUT=$(ls -d "$W"/out/*/[0-9]*/ | tail -1)
cp "$W/pp/data/packed_polygons.bin" "$OUT"
(cd "$OUT" && sha256sum World.mwm WorldCoasts.mwm packed_polygons.bin)
