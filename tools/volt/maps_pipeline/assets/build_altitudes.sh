#!/bin/bash
# Builds the altitude tiles the generator reads (SRTM_PATH): <N..E..>.SRTMGL1.hgt.zip, 1" (3601x3601, int16).
# IGN BD ALTI 25 m over metropolitan France (Licence Ouverte 2.0, attribution "IGN"), Copernicus GLO-30
# elsewhere in the tile (licence Copernicus DEM, attribution in the report). Run once; ~3 GB of IGN
# downloads, ~1.5 h on 4 cores, about 1 GB for 165 tiles (lat 41..51, lon -6..10; the pilot had 148).
# Needs gdal (gdalbuildvrt, gdalwarp, gdal_translate), 7z, zip, curl, python3. Easiest:
#   docker run --rm -v $PWD:/w -w /w ghcr.io/osgeo/gdal:ubuntu-small-latest bash -c \
#     "apt-get update && apt-get install -y p7zip-full zip curl && tools/volt/maps_pipeline/assets/build_altitudes.sh /w/alt"
# These are the commands run for the pilot (December 2026), gathered in one script.
set -euo pipefail
OUT=${1:?usage: build_altitudes.sh <work dir>}
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"/{ign/tif,ign/work,cop,srtm,tmp}
cd "$OUT"

# 1. IGN BD ALTI by department: 7z of ASC grids in Lambert 93 -> one GeoTIFF per department.
while read -r R; do
  d=$(basename "$R" | sed 's/.*_\(D[0-9AB]*\)_.*/\1/')
  [ -f ign/tif/$d.tif ] && continue
  url=$(curl -sS "$R" | grep -o 'href="[^"]*\.7z[^"]*"' | head -1 | sed 's/href="//;s/"$//')
  mkdir -p ign/work/$d
  curl -sS --retry 5 -o ign/work/$d/a.7z "$url"
  (cd ign/work/$d && 7z x -y a.7z '*.asc' -r > /dev/null)
  gdalbuildvrt -q -a_srs EPSG:2154 ign/work/$d/m.vrt $(find ign/work/$d -name '*.asc')
  gdal_translate -q -of GTiff -co COMPRESS=DEFLATE -co PREDICTOR=3 -co TILED=YES ign/work/$d/m.vrt ign/tif/$d.tif
  rm -rf ign/work/$d
  echo "IGN $d"
done < "$HERE/ign_bdalti_departements.txt"
gdalbuildvrt -q ign.vrt ign/tif/*.tif

# 2. Copernicus GLO-30 tiles (public AWS bucket, no account) for every 1° tile of the area.
for la in $(seq 41 51); do for lo in $(seq -6 10); do
  if [ "$lo" -lt 0 ]; then e=$(printf "W%03d" $((-lo))); else e=$(printf "E%03d" "$lo"); fi
  n=Copernicus_DSM_COG_10_N${la}_00_${e}_00_DEM
  [ -f cop/$n.tif ] || curl -sSf -o cop/$n.tif "https://copernicus-dem-30m.s3.amazonaws.com/$n/$n.tif" || rm -f cop/$n.tif
done; done
gdalbuildvrt -q cop.vrt cop/*.tif

# 3. One SRTM-like tile per degree: Copernicus first, IGN on top where it exists.
h=0.000138888888889
for f in cop/*.tif; do
  la=$(basename "$f" | sed 's/.*_N\([0-9]*\)_00_.*/\1/'); ew=$(basename "$f" | sed 's/.*_00_\([EW][0-9]*\)_00_.*/\1/')
  lo=$((10#${ew:1})); [ "${ew:0:1}" = W ] && lo=$((-lo))
  name=N${la}${ew}
  [ -f srtm/$name.SRTMGL1.hgt.zip ] && continue
  gdalwarp -q -overwrite -t_srs EPSG:4326 -r bilinear -ts 3601 3601 \
    -te $(python3 -c "print($lo-$h,$la-$h,$lo+1+$h,$la+1+$h)") -ot Int16 -dstnodata -32768 cop.vrt ign.vrt tmp/$name.tif
  gdal_translate -q -of SRTMHGT tmp/$name.tif tmp/$name.hgt
  (cd tmp && zip -q ../srtm/$name.SRTMGL1.hgt.zip $name.hgt && rm -f $name.hgt $name.tif $name.hgt.aux.xml)
done
echo "tiles in $OUT/srtm: copy them to <work>/srtm"
