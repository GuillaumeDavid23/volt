#!/bin/bash
# shot.sh <res_dir> <out_dir> <style 3|4> <points "lat,lon,zoom"> [route] [follow]
export VOLT_FULLRES=1; RES=$1; OUT=$2; export VOLT_STYLE=$3; PTS=$4; export VOLT_ROUTE=$5; export VOLT_FOLLOW=$6
W=/home/user/omw-$$; rm -rf $W; mkdir -p $W; cp -r /home/user/omdata/261110 $W/
xvfb-run -a -s "-screen 0 1800x3200x24" timeout ${TMO:-90} /home/user/build-drape/OrganicMaps --resources_path=$RES --data_path=$W ${RECTS:+--rects="$RECTS"} ${PTS:+--points="$PTS"} --dst_path=$OUT --width=1236 --height=2745 --dpi_scale=3 --lang=fr > $OUT.log 2>&1
echo "exit $?"; rm -rf $W
