#!/bin/bash
# Altitude tiles (SRTM_PATH) from Copernicus DEM GLO-30 only, for countries without a national source yet.
#   build_altitudes_cop.sh <work dir> <lat0> <lat1> <lon0> <lon1>   (whole degrees, inclusive)
# Same tiles as build_altitudes.sh (<N..E..>.SRTMGL1.hgt.zip, 1", 3601x3601, int16); a degree with no
# Copernicus tile (open sea) is skipped. Licence and attribution: Copernicus DEM (MAPS_LICENSE.txt).
# Needs gdal (gdalwarp, gdal_translate), zip, curl, python3.
set -euo pipefail
OUT=${1:?work dir}; LA0=${2:?}; LA1=${3:?}; LO0=${4:?}; LO1=${5:?}
mkdir -p "$OUT"/{cop,srtm,tmp}
cd "$OUT"
tiles() { for la in $(seq "$LA0" "$LA1"); do for lo in $(seq "$LO0" "$LO1"); do
  if [ "$la" -lt 0 ]; then ns=$(printf "S%02d" $((-la))); else ns=$(printf "N%02d" "$la"); fi
  if [ "$lo" -lt 0 ]; then ew=$(printf "W%03d" $((-lo))); else ew=$(printf "E%03d" "$lo"); fi
  echo "$la $lo $ns $ew"; done; done; }
# 1. Download (the neighbours fill the one-pixel border of each tile).
tiles | while read -r la lo ns ew; do
  n=Copernicus_DSM_COG_10_${ns}_00_${ew}_00_DEM
  [ -f cop/$n.tif ] || curl -sSf --retry 3 -o cop/$n.tif "https://copernicus-dem-30m.s3.amazonaws.com/$n/$n.tif" || rm -f cop/$n.tif
done
gdalbuildvrt -q cop.vrt cop/*.tif
# 2. One SRTM-like tile per degree that has data.
h=0.000138888888889
tiles | while read -r la lo ns ew; do
  name=$ns$ew
  [ -f cop/Copernicus_DSM_COG_10_${ns}_00_${ew}_00_DEM.tif ] || continue
  [ -f srtm/$name.SRTMGL1.hgt.zip ] && continue
  gdalwarp -q -overwrite -t_srs EPSG:4326 -r bilinear -ts 3601 3601 \
    -te $(python3 -c "print($lo-$h,$la-$h,$lo+1+$h,$la+1+$h)") -ot Int16 -dstnodata -32768 cop.vrt tmp/$name.tif
  gdal_translate -q -of SRTMHGT tmp/$name.tif tmp/$name.hgt
  (cd tmp && zip -q ../srtm/$name.SRTMGL1.hgt.zip $name.hgt && rm -f $name.hgt $name.tif $name.hgt.aux.xml)
  echo "$name"
done
