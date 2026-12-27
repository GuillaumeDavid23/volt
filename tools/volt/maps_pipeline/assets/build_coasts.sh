#!/bin/bash
# Builds latest_coasts.geom/.rawgeom (the generator's coastline, PLANET_COASTS_URL) from the planet's
# natural=coastline ways. Run in the voltmaps image, refresh about once a year.
#   docker compose ... run --rm --entrypoint /opt/voltmaps/pipeline/assets/build_coasts.sh voltmaps /work/coastbuild [rect]
# rect (optional, "minlon,minlat,maxlon,maxlat"): limits the polygons to an area (VOLT_COAST_RECT);
# France: "-6,41,10,52" took 30 min and 11.7 GB on 4 cores. The whole planet needs > 12 GB of RAM and
# did not finish in 2 h on 4 cores: plan it for the 32 GB PC overnight.
# Input: <dir>/coast.o5m = coastline ways + their nodes, e.g. from a planet pbf:
#   osmium tags-filter planet.osm.pbf w/natural=coastline -o coast.osm.pbf && osmconvert coast.osm.pbf -o=coast.o5m
set -euo pipefail
DIR=${1:?usage: build_coasts.sh <dir with coast.o5m> [rect]}
[ $# -ge 2 ] && export VOLT_COAST_RECT="$2"
mkdir -p "$DIR/gen"
/usr/bin/time -v /opt/voltmaps/bin/generator_tool --data_path="$DIR/gen" --intermediate_data_path="$DIR/gen/" \
  --osm_file_type=o5m --osm_file_name="$DIR/coast.o5m" --node_storage=map --user_resource_path=/opt/omim/data \
  --make_coasts --fail_on_coasts --threads_count="${VOLTMAPS_CPUS:-4}"
cp "$DIR/gen/WorldCoasts.geom" "$DIR/latest_coasts.geom"
cp "$DIR/gen/WorldCoasts.rawgeom" "$DIR/latest_coasts.rawgeom"
echo "copy $DIR/latest_coasts.* to <work>/coasts"
