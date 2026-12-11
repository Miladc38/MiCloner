#!/bin/bash
# v1.3.0: re-render the fast splash previews into dist/preview.
cd "$(dirname "$0")"  # micloner/tools/splash
D=../../../dist/preview
for spec in "light 1 splash-preview-light.mp4" "dark 1 splash-preview-dark.mp4" "light 4 splash-preview-light-slowmo-4x.mp4"; do
  set -- $spec
  rm -rf /tmp/fr_$1_$2 && python3 render_preview.py $1 /tmp/fr_$1_$2 $2 &&
  ffmpeg -y -loglevel error -framerate 60 -i /tmp/fr_$1_$2/f_%04d.png -c:v libx264 -pix_fmt yuv420p -crf 18 -movflags +faststart $D/$3 && echo "done $3"
done
echo ALLDONE
