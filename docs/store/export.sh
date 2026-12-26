#!/bin/sh
# Makes the store pictures (docs/store/*.png) and the README mockups (docs/media) from frames.html and raw/.
# Needs Google Chrome, ImageMagick and librsvg (brew install imagemagick librsvg) and internet for the Inter font.
# To redo raw/: ./screenshots.sh for Android and ../media/recorder/record.sh stills for the Mac.
set -e
cd "$(dirname "$0")"
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
PROFILE=$(mktemp -d)
# Google Play rejects pictures with transparency, hence png24.
frame() {
  "$CHROME" --headless --user-data-dir="$PROFILE" --hide-scrollbars --allow-file-access-from-files --virtual-time-budget=8000 \
    --window-size="$2,$3" --screenshot="$PROFILE/shot.png" "file://$PWD/frames.html#$1" 2>/dev/null
  magick "$PROFILE/shot.png" -crop "$2x$3+0+0" +repage -alpha off "png24:$4"
}
for n in 1 2 3 4 5; do frame $n 1080 1920 "phone-$n.png"; done
frame feature 1024 500 feature-graphic.png
frame mockup 1600 900 ../media/mockup.png
frame mockup-dark 1600 900 ../media/mockup-dark.png
frame no-notch 1600 460 ../media/no-notch.png
rsvg-convert ../brand/icon-play.svg | magick - png32:icon-512.png
magick identify -format '%f %wx%h %[channels]\n' ./*.png ../media/*.png
