#!/bin/sh
# Takes the Android screenshots of docs/store/raw from the debug build, with invented data (DemoActivity).
# Meant for an emulator: it reinstalls the app and changes its settings, so don't point it at your own phone.
# Usage: ./screenshots.sh <adb serial>      e.g. ./screenshots.sh emulator-5554
set -e
cd "$(dirname "$0")"
mkdir -p raw
case "$1" in emulator-*) ;; *) echo "Give it the serial of an emulator (adb devices)"; exit 1 ;; esac
APP=ar.talarico.notchlink
phone() { adb -s "$SERIAL" "$@"; }
SERIAL=$1
phone install -r ../../android/app/build/outputs/apk/debug/app-debug.apk
phone shell settings put global device_name "'Pixel 9'"
# A clean status bar: 9:41, full battery and no notifications.
phone shell settings put global sysui_demo_allowed 1
demo() { phone shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }

# Opens the app from scratch with a scene of DemoActivity, in light (no) or dark (yes) mode.
scene() {
  phone shell pm clear $APP >/dev/null
  phone shell pm grant $APP android.permission.POST_NOTIFICATIONS
  phone shell cmd uimode night "$2" >/dev/null
  phone shell am start -W -n $APP/.DemoActivity --es scene "$1" >/dev/null
  sleep 4
  demo enter; demo clock -e hhmm 0941; demo battery -e level 100 -e plugged false
  demo network -e mobile hide; demo network -e wifi show -e level 4 -e fully true; demo notifications -e visible false
}
shot() { sleep 1; phone exec-out screencap -p > "raw/android-$1.png"; echo "$1"; }

scene transfer no; shot transfer
scene home yes; shot home-dark
scene request no; shot request
scene welcome no; shot welcome
