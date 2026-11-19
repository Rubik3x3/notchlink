#!/bin/sh
# Builds NotchLink in release mode and assembles build/NotchLink.app.
# Signs with an "Apple Development" certificate if there is one: with an ad-hoc signature every build is "another app"
# to macOS and the Local Network permission is lost. Without a certificate, signs ad-hoc.
# Usage: ./build-app.sh            → creates build/NotchLink.app
#        ./build-app.sh install    → also copies it to /Applications
set -e
cd "$(dirname "$0")"
swift build -c release --product NotchLink
APP=build/NotchLink.app
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$(swift build -c release --show-bin-path)/NotchLink" "$APP/Contents/MacOS/NotchLink"
cp Resources/Info.plist "$APP/Contents/Info.plist"
cp Resources/AppIcon.icns "$APP/Contents/Resources/AppIcon.icns"
# Localizations (Localizable.strings, InfoPlist.strings per language)
cp -R Resources/*.lproj "$APP/Contents/Resources/"
IDENTITY=$(security find-identity -v -p codesigning | awk -F'"' '/Apple Development/ {print $2; exit}')
codesign --force --sign "${IDENTITY:--}" "$APP"
echo "Done: $APP"
if [ "$1" = "install" ]; then
  rm -rf /Applications/NotchLink.app
  cp -R "$APP" /Applications/
  echo "Installed at /Applications/NotchLink.app"
fi
