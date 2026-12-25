#!/usr/bin/env bash
# PL-0.5: windowless emulator flows for the polish milestone.
# Owner approved 2026-12-25: Android emulator in the juju VM.
#
# Usage: scripts/ui-emulator.sh [avd] [apk]
#   avd  default muse_api35 (API 35 google_apis x86_64)
#   apk  default app/build/outputs/apk/dikciz/debug/*.apk
#
# Starts the emulator headless, installs the debug APK
# (eu.psyb0t.dikciz.launcher.debug, beside the real app),
# runs the eight PL-0.5 flows as instrumentation-free adb
# input sequences, records a film per flow and dumps frame
# stats. Frame times on the emulator only show whether
# something got worse; real numbers come from the phone.
set -euo pipefail

AVD="${1:-muse_api35}"
APK="${2:-}"
OUT="${UI_EMULATOR_OUT:-build/ui-emulator}"
PKG="eu.psyb0t.dikciz.launcher.debug"
ACTIVITY="org.fossify.home.dikciz.DikcizHomeActivity"

mkdir -p "$OUT"
if [ -z "$APK" ]; then
  APK="$(ls app/build/outputs/apk/dikciz/debug/*.apk 2>/dev/null | head -1 || true)"
fi
if [ -z "$APK" ] || [ ! -f "$APK" ]; then
  echo "no debug APK; build :app:assembleDikcizDebug first" >&2
  exit 1
fi

emulator -avd "$AVD" -no-window -no-audio -no-boot-anim \
  -gpu swiftshader_indirect >"$OUT/emulator.log" 2>&1 &
EMU_PID=$!
trap 'adb emu kill >/dev/null 2>&1 || kill $EMU_PID 2>/dev/null || true' EXIT

adb wait-for-device
for _ in $(seq 1 90); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    break
  fi
  sleep 2
done
adb shell getprop sys.boot_completed | grep -q 1

adb install -r "$APK" >"$OUT/install.log"
adb shell cmd role add-role-holder android.app.role.HOME "$PKG" || true
adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
sleep 3

size="$(adb shell wm size | tr -d '\r' | awk '{print $3}')"
W="${size%x*}"; H="${size#*x}"
cx=$((W / 2)); cy=$((H / 2))

flow() {
  name="$1"; shift
  adb shell screenrecord --time-limit 12 "/sdcard/$name.mp4" &
  rec=$!
  sleep 1
  "$@"
  sleep 1
  adb shell pkill -INT screenrecord || true
  wait "$rec" 2>/dev/null || true
  adb pull "/sdcard/$name.mp4" "$OUT/$name.mp4" >/dev/null 2>&1 || true
  adb shell screencap -p "/sdcard/$name.png" || true
  adb pull "/sdcard/$name.png" "$OUT/$name.png" >/dev/null 2>&1 || true
  adb shell dumpsys gfxinfo "$PKG" framestats >"$OUT/$name.framestats.txt" || true
  echo "flow $name done"
}

home() { adb shell input keyevent HOME || true; sleep 1; }

flow_hold_drag() {
  home
  adb shell input swipe "$cx" "$cy" "$cx" "$cy" 700
  sleep 1
  adb shell input swipe "$cx" "$cy" $((cx + 120)) $((cy - 160)) 600
  sleep 1
  home
}
flow_drawer_open_close() {
  home
  adb shell input swipe "$cx" $((H - 80)) "$cx" $((H / 3)) 500
  sleep 1
  adb shell input keyevent BACK
  sleep 1
}
flow_type_start() {
  home
  adb shell input swipe "$cx" $((H - 80)) "$cx" $((H / 3)) 500
  sleep 1
  adb shell input text "aur"
  sleep 1
  adb shell input keyevent BACK
  adb shell input keyevent BACK
  sleep 1
}
flow_swipe_pages() {
  home
  adb shell input swipe $((W - 60)) "$cy" 60 "$cy" 400
  sleep 1
  adb shell input swipe 60 "$cy" $((W - 60)) "$cy" 400
  sleep 1
}
flow_resize() {
  home
  adb shell input swipe "$cx" $((H / 4)) "$cx" $((H / 4)) 700
  sleep 1
  adb shell input keyevent BACK
  sleep 1
}
flow_settings_choice() {
  home
  adb shell input swipe "$cx" $((H - 80)) "$cx" $((H / 3)) 500
  sleep 1
  adb shell input text "settings"
  sleep 1
  adb shell input keyevent BACK
  adb shell input keyevent BACK
  sleep 1
}
flow_first_start() {
  adb shell pm clear "$PKG" >/dev/null
  adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
  sleep 3
  adb shell input tap "$cx" $((H - 240))
  sleep 1
}
flow_back_gesture() {
  home
  adb shell input swipe "$cx" $((H - 80)) "$cx" $((H / 3)) 500
  sleep 1
  adb shell input swipe 0 "$cy" $((W / 3)) "$cy" 600
  sleep 1
  adb shell input keyevent BACK
  sleep 1
}

flow 01-hold-drag flow_hold_drag
flow 02-drawer-open-close flow_drawer_open_close
flow 03-type-start flow_type_start
flow 04-swipe-pages flow_swipe_pages
flow 05-resize flow_resize
flow 06-settings-choice flow_settings_choice
flow 07-first-start flow_first_start
flow 08-back-gesture flow_back_gesture

echo "films, stills and framestats in $OUT"
