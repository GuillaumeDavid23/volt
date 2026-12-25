#!/bin/bash
# Builds VoltNav's own World.mwm, WorldCoasts.mwm and packed_polygons.bin for a France-only catalogue,
# with no Organic Maps binary as input (docs/volt/reviews/INDEPENDANCE_CARTO.md).
#   build_world_fr.sh <france.osm.pbf or .o5m> <work dir> <build dir with generator_tool, world_roads_builder_tool>
# Inputs: an OSM extract of France (ODbL), coasts (VOLT_COASTS_DIR with latest_coasts.*.xz + SHA256SUMS, by
# default assets/coasts-france, made by assets/build_coasts.sh), data/borders. The coasts set the sea of World:
# outside their rectangle the map shows no sea, so they cover Western Europe for the France catalogue.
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
COASTS=${VOLT_COASTS_DIR:-$HERE/assets/coasts-france}
for f in latest_coasts.geom latest_coasts.rawgeom; do xz -dc "$COASTS/$f.xz" > "$W/coasts/$f"; done
(cd "$W/coasts" && sha256sum -c "$COASTS/SHA256SUMS")
# 2. packed_polygons.bin: the borders of the regions in the catalogue only (VOLT_REGIONS, default France).
mkdir -p "$W/pp/data/borders"
grep -v '^#' "${VOLT_REGIONS:-$HERE/regions_france.txt}" | while read -r r; do [ -n "$r" ] && cp "$REPO/data/borders/$r.poly" "$W/pp/data/borders/"; done
"$B/generator_tool" --data_path="$W/pp/data/" --user_resource_path="$REPO/data/" --generate_packed_borders
# World's roads (routing_world) go to the regions whose borders are in the resources: give it the catalogue's
# only, or World leads to regions the catalogue does not offer (check_release refuses it).
rm -rf "$W/res" && mkdir -p "$W/res"
for f in "$REPO"/data/*; do case $(basename "$f") in packed_polygons.bin|borders) ;; *) ln -s "$f" "$W/res/" ;; esac; done
cp "$W/pp/data/packed_polygons.bin" "$W/res/" && cp -r "$W/pp/data/borders" "$W/res/borders"
# 3. World and WorldCoasts. The France coasts cannot be rebuilt from an extract (open coastline), so the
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
USER_RESOURCE_PATH: $W/res
[External]
PLANET_URL: file://$W/fr_world.osm.pbf
PLANET_MD5_URL: file://$W/fr_world.osm.pbf.md5
PLANET_COASTS_URL: file://$W/coasts/
NEED_BUILD_WORLD_ROADS: false
[Stages]
NEED_PLANET_UPDATE: 0
INI
(cd "$REPO/tools/python" && VOLT_ALL_BORDERS=1 python3 -m maps_generator --countries="World,WorldCoasts")
OUT=$(ls -d "$W"/out/*/[0-9]*/ | tail -1)
cp "$W/pp/data/packed_polygons.bin" "$OUT"
(cd "$OUT" && sha256sum World.mwm WorldCoasts.mwm packed_polygons.bin)
