#!/bin/sh
# Exports every PNG of the brand kit and the Mac app icon from the SVG sources in this folder.
# Needs librsvg (brew install librsvg).
set -e
cd "$(dirname "$0")"
mkdir -p png
for name in icon icon-dark mark mark-white mark-mono-black mark-mono-white; do
  rsvg-convert -w 1024 "$name.svg" -o "png/$name.png"
done
for name in wordmark wordmark-white lockup lockup-white; do
  rsvg-convert -h 400 "$name.svg" -o "png/$name.png"
done
rsvg-convert -w 2560 banner.svg -o banner.png
rsvg-convert -w 2560 banner-dark.svg -o banner-dark.png
rsvg-convert -w 1280 banner-dark.svg -o png/social-preview.png

# macOS app icon: every size iconutil expects, at 1x and 2x.
set=$(mktemp -d)/AppIcon.iconset
mkdir -p "$set"
for size in 16 32 128 256 512; do
  rsvg-convert -w "$size" icon-macos.svg -o "$set/icon_${size}x${size}.png"
  rsvg-convert -w $((size * 2)) icon-macos.svg -o "$set/icon_${size}x${size}@2x.png"
done
iconutil -c icns "$set" -o ../../Resources/AppIcon.icns
echo "Exported to docs/brand/png, docs/brand/banner*.png and Resources/AppIcon.icns"
