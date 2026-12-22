#!/bin/bash
set -e -u

# Prevent python from generating compiled *.pyc files
export PYTHONDONTWRITEBYTECODE=1

OMIM_PATH="${OMIM_PATH:-$(dirname "$0")/../..}"
DATA_PATH="${DATA_PATH:-$OMIM_PATH/data}"
KOTHIC="$OMIM_PATH/tools/kothic/src"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

function BuildStyle() {
  styleType=$1
  styleName=$2
  outBase=$3
  echo "Building drawing rules for style $styleType/$styleName"
  # Each invocation also (re)writes the side files (classificator.txt, types.txt, visibility.txt,
  # colors.txt, patterns.txt) into DATA_PATH; the single-variant drules go to a temp dir and are
  # packed into family files below.
  python3 "$KOTHIC/libkomwm.py" \
    -s "$DATA_PATH/styles/$styleType/$styleName/style.mapcss" \
    -o "$outBase" \
    -p "$DATA_PATH/styles/$styleType/include/" \
    -d "$DATA_PATH"
}

# Cleanup the side files produced by libkomwm.
cleanup=(classificator.txt types.txt visibility.txt colors.txt patterns.txt)
for item in ${cleanup[*]}
do
  rm -f "$DATA_PATH/$item"
done

# Volt: the themes only differ by their colours, so a family file has the light and dark palettes of all of them. The
# palettes of the default theme, the first one, are in data/styles. Same order as MapTheme in indexer/map_style.hpp.
THEMES=(clarte graphite nature)
FAMILIES=(default outdoors vehicle)

# Build single-variant drules into the temp dir.
for theme in ${THEMES[*]:1}
do
  # A build only adds to colors.txt, and the other side files are the same for all the themes.
  mkdir "$TMP_DIR/$theme"
  cp -r "$DATA_PATH/styles" "$TMP_DIR/$theme/styles"
  cp "$DATA_PATH/mapcss-mapping.csv" "$DATA_PATH/mapcss-dynamic.txt" "$TMP_DIR/$theme/"
  python3 "$OMIM_PATH/tools/volt/map_style/palettes.py" "$theme" "$TMP_DIR/$theme/styles"
  for family in ${FAMILIES[*]}
  do
    DATA_PATH="$TMP_DIR/$theme" BuildStyle $family light "$TMP_DIR/${family}_light_$theme"
    DATA_PATH="$TMP_DIR/$theme" BuildStyle $family dark  "$TMP_DIR/${family}_dark_$theme"
  done
done
# Keep vehicle style last to produce the same visibility.txt & classificator.txt.
for family in ${FAMILIES[*]}
do
  BuildStyle $family light "$TMP_DIR/${family}_light"
  BuildStyle $family dark  "$TMP_DIR/${family}_dark"
done

# Pack each family's variants into a single file with a per-variant color palette.
echo "Packing the variants into family files..."
for family in ${FAMILIES[*]}
do
  variants=(light "$TMP_DIR/${family}_light.bin" dark "$TMP_DIR/${family}_dark.bin")
  for theme in ${THEMES[*]:1}
  do
    variants+=("${theme}_light" "$TMP_DIR/${family}_light_$theme.bin" "${theme}_dark" "$TMP_DIR/${family}_dark_$theme.bin")
  done
  python3 "$KOTHIC/merge_variants.py" "$DATA_PATH/drules_$family" "${variants[@]}"
done

# The designer builds styles at runtime into a single-variant file; ship the default light one.
cp "$TMP_DIR/default_light.bin" "$DATA_PATH/drules_design.bin"

echo "Exporting transit colors..."
python3 "$OMIM_PATH/tools/python/transit/transit_colors_export.py" \
  "$DATA_PATH/colors.txt" > /dev/null

# A tools-only file (e.g. for the mwm viewer) that takes the zoom-range union of the light styles.
# Not bundled into the apps.
echo "Merging styles..."
python3 "$KOTHIC/merge_styles.py" \
  "$TMP_DIR/default_light.bin" \
  "$TMP_DIR/vehicle_light.bin" \
  "$TMP_DIR/outdoors_light.bin" \
  "$DATA_PATH/drules_merged.bin" \
  "$DATA_PATH/drules_merged.txt" \
   > /dev/null
