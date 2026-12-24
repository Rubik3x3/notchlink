#!/bin/sh
# Records the README clips (docs/media/*.webp) from the current source of the Mac app.
# A window with a drawn desktop opens for about a minute. Nothing else on the screen is captured, and the app runs with an
# empty home folder: no real files, phones or notifications.
# Usage: ./record.sh                  → every clip
#        ./record.sh send             → only that one (send, receive, reply)
#        ./record.sh stills           → the pictures of the Mac for the store images, in docs/store/raw
# Needs a Retina display and `brew install webp`.
set -e
cd "$(dirname "$0")"
MEDIA=$(cd .. && pwd)
ROOT=$(cd ../../.. && pwd)
[ $# -gt 0 ] || set -- send receive reply
WORK=${WORK:-$(mktemp -d)}
mkdir -p "$WORK/Sources" "$WORK/home"
rm -rf "$WORK/out"

# The recorder is compiled with a copy of the app where the state can be set from outside and the entry point is ours.
rsync -a --delete "$ROOT/Sources/LocalSendKit" "$ROOT/Sources/NotchLink" "$WORK/Sources/"
cp Recorder.swift "$WORK/Sources/NotchLink/"
sed -i '' 's/private(set) var/var/' "$WORK/Sources/NotchLink/AppModel.swift"
sed -i '' '/^@main$/d' "$WORK/Sources/NotchLink/NotchLinkApp.swift"
sed '/testTarget/d' "$ROOT/Package.swift" > "$WORK/Package.swift"
swift build --package-path "$WORK" --product NotchLink

# Its own name keeps its preferences apart from the app's; they are deleted at the end.
cp "$WORK/.build/debug/NotchLink" "$WORK/NotchLinkRecorder"
trap 'defaults delete NotchLinkRecorder 2>/dev/null || true; rm -f ~/Library/Preferences/NotchLinkRecorder.plist' EXIT
CFFIXED_USER_HOME="$WORK/home" "$WORK/NotchLinkRecorder" "$WORK/out" "$@" \
  -AppleLanguages '(en)' -AppleLocale en_US -AppleAccentColor 4

# Lossless: with any lossy quality, buttons and shadows that are gone leave a faint ghost behind.
encode() (
  if [ "$1" = stills ]; then
    mkdir -p "$ROOT/docs/store/raw"
    for still in devices notification call drawn-idle drawn-transfer drawn-devices; do
      cp "$WORK/out/$still/0000.png" "$ROOT/docs/store/raw/mac-$still.png"
    done
    return
  fi
  cd "$WORK/out/$1"
  awk '{ printf "-d %s -lossless -q 75 -m 4 %s ", $2, $1 }' frames.txt | xargs img2webp -loop 0 -min_size -o "$MEDIA/$1.webp"
)
PIDS=
for clip in "$@"; do encode "$clip" & PIDS="$PIDS $!"; done
for pid in $PIDS; do wait "$pid"; done
for clip in "$@"; do [ "$clip" = stills ] || ls -lh "$MEDIA/$clip.webp"; done
