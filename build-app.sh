#!/bin/sh
# Builds NotchLink in release mode and assembles build/NotchLink.app.
# Signs with an "Apple Development" certificate if there is one: with an ad-hoc signature every build is "another app"
# to macOS and the Local Network permission is lost. Without a certificate, signs ad-hoc.
# Usage: ./build-app.sh            → creates build/NotchLink.app
#        ./build-app.sh install    → also copies it to /Applications
#        ./build-app.sh release    → for Apple silicon and Intel, plus build/NotchLink.zip to share
set -e
cd "$(dirname "$0")"
# Prints the path of the program built for one kind of processor.
build() {
  swift build -c release --product NotchLink --triple "$1-apple-macosx14.0" >&2
  echo "$(swift build -c release --triple "$1-apple-macosx14.0" --show-bin-path)/NotchLink"
}
APP=build/NotchLink.app
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
if [ "$1" = "release" ]; then
  # Both go to the same folder, so the first one has to be set aside.
  INTEL=$(build x86_64)
  cp "$INTEL" build/NotchLink-x86_64
  ARM=$(build arm64)
  lipo -create "$ARM" build/NotchLink-x86_64 -output "$APP/Contents/MacOS/NotchLink"
  rm build/NotchLink-x86_64
else
  PROGRAM=$(build "$(uname -m)")
  cp "$PROGRAM" "$APP/Contents/MacOS/NotchLink"
fi
cp Resources/Info.plist "$APP/Contents/Info.plist"
cp Resources/AppIcon.icns "$APP/Contents/Resources/AppIcon.icns"
# Localizations (Localizable.strings, InfoPlist.strings per language)
cp -R Resources/*.lproj "$APP/Contents/Resources/"
IDENTITY=$(security find-identity -v -p codesigning | awk -F'"' '/Apple Development/ {print $2; exit}')
# That certificate carries the developer's e-mail address, so what is shared doesn't use it.
if [ "$1" = "release" ]; then IDENTITY=; fi
codesign --force --sign "${IDENTITY:--}" "$APP"
echo "Done: $APP"
if [ "$1" = "install" ]; then
  rm -rf /Applications/NotchLink.app
  cp -R "$APP" /Applications/
  echo "Installed at /Applications/NotchLink.app"
fi
if [ "$1" = "release" ]; then
  rm -f build/NotchLink.zip
  ditto -c -k --keepParent "$APP" build/NotchLink.zip
  echo "To share: build/NotchLink.zip ($(lipo -archs "$APP/Contents/MacOS/NotchLink"))"
fi
