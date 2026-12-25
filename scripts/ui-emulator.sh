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
# runs the PL-0.5 flows plus the PL-1 dialog/keyboard and
# Back-halfway flows as instrumentation-free adb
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
rm -f "$OUT/.onboarding-dismissed"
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

# The first-start surface gates on shared-storage access;
# without the grant every flow films that dialog. Grant it
# the way the owner would on the phone (special access +
# legacy storage permissions), best effort per command.
grant_storage() {
  adb shell appops set --uid "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
  adb shell cmd appops set "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
  adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
  adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true
  adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
}
grant_storage
adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
sleep 3

size="$(adb shell wm size | tr -d '\r' | awk '{print $3}')"
W="${size%x*}"; H="${size#*x}"
cx=$((W / 2)); cy=$((H / 2))

flow() {
  name="$1"; shift
  # UI_EMULATOR_ONLY=11,12 runs a subset (re-films).
  if [ -n "${UI_EMULATOR_ONLY:-}" ]; then
    case ",$UI_EMULATOR_ONLY," in
      *",${name%%-*},"*) ;;
      *) echo "flow $name skipped"; return 0 ;;
    esac
  fi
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

home() {
  adb shell input keyevent HOME || true
  sleep 1
  dismiss_onboarding_once
}

# First start shows Welcome / Adopt-a-folder dialogs; every
# flow would film those instead of Home. Choose Start fresh,
# then Skip any adoption prompt, once per script run.
dismiss_onboarding_once() {
  if [ -f "$OUT/.onboarding-dismissed" ]; then return 0; fi
  tap_text "Start fresh"
  sleep 2
  tap_text "Skip"
  sleep 1
  tap_text "Skip"
  sleep 1
  touch "$OUT/.onboarding-dismissed"
}

# Print the centre of the first UI element whose text or
# content description contains $1 (nothing when absent).
find_text() {
  adb shell uiautomator dump /sdcard/window_dump.xml >/dev/null 2>&1 || true
  adb pull /sdcard/window_dump.xml "$OUT/window_dump.xml" >/dev/null 2>&1 || true
  python3 - "$OUT/window_dump.xml" "$1" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

path, needle = sys.argv[1], sys.argv[2].lower()
try:
    root = ET.parse(path).getroot()
except Exception:
    raise SystemExit(0)
nodes = list(root.iter())
# Exact text first: "More actions" the menu row must
# win over "More actions for Calendar" the overflow.
nodes.sort(key=lambda n: (n.get("text") or "").lower() != needle)
for node in nodes:
    text = (node.get("text") or "") + " " + (node.get("content-desc") or "")
    if needle in text.lower():
        match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds") or "")
        if match:
            x1, y1, x2, y2 = map(int, match.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PY
}

# Tap that element. Best effort: a missing element is
# reported, not fatal, because these flows are input
# sequences with films/stills as the evidence.
tap_text() {
  coords="$(find_text "$1")"
  if [ -n "$coords" ]; then
    # shellcheck disable=SC2086
    adb shell input tap $coords
  else
    echo "tap_text: no element containing '$1'" >&2
  fi
}

# Press and hold that element, finger still.
hold_text() {
  coords="$(find_text "$1")"
  if [ -n "$coords" ]; then
    # shellcheck disable=SC2086
    adb shell input swipe $coords $coords 700
  else
    echo "hold_text: no element containing '$1'" >&2
  fi
}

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
  grant_storage
  rm -f "$OUT/.onboarding-dismissed"
  adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
  sleep 3
  dismiss_onboarding_once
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

# PL-1: a dialog (settings host) with the keyboard up. The
# search field must stay visible above the IME; the still
# captured by flow() is taken with the keyboard raised.
flow_dialog_keyboard() {
  home
  adb shell am start -a android.intent.action.APPLICATION_PREFERENCES \
    -n "$PKG/$ACTIVITY" >/dev/null
  sleep 2
  tap_text "Search settings"
  sleep 1
  adb shell input text "appearance"
  sleep 2
}

# PL-1: predictive Back halfway. Drag from the left edge
# part-way and release (the drawer should shrink with the
# finger and return), capture a mid-gesture still, then
# complete Back.
flow_back_halfway() {
  # Close the settings dialog/keyboard left by flow 09,
  # return Home, then open the drawer from its dock button.
  adb shell input keyevent BACK
  sleep 1
  adb shell input keyevent BACK
  sleep 1
  home
  tap_text "Cancel"
  adb shell input keyevent BACK
  sleep 1
  adb shell input tap $((W * 64 / 100)) $((H - 50))
  sleep 1
  adb shell input swipe 0 "$cy" $((W / 4)) "$cy" 1200 &
  swipe_pid=$!
  sleep 1
  adb shell screencap -p /sdcard/10-back-halfway-mid.png || true
  adb pull /sdcard/10-back-halfway-mid.png \
    "$OUT/10-back-halfway-mid.png" >/dev/null 2>&1 || true
  wait "$swipe_pid" 2>/dev/null || true
  sleep 1
  adb shell input keyevent BACK
  sleep 1
}

# PL-2: hold opens the menu while the finger is down and
# it stays after lift; More actions is page two at the
# same place and Back returns to page one.
flow_hold_menu() {
  home
  adb shell input keyevent BACK
  sleep 1
  # Open the app list and hold an app row: holding the
  # suggested-grid widget on Home opened its resize bar
  # instead of an app menu (PL-2 review re-film).
  tap_text "All Android apps"
  sleep 1
  # PL-4: the app list is a grid, so hold a named cell
  # (a fixed point can land between cells).
  hold_text "Calendar"
  sleep 1
  adb shell screencap -p /sdcard/11-hold-menu-open.png || true
  adb pull /sdcard/11-hold-menu-open.png \
    "$OUT/11-hold-menu-open.png" >/dev/null 2>&1 || true
  adb shell uiautomator dump /sdcard/window_dump.xml >/dev/null 2>&1 || true
  adb pull /sdcard/window_dump.xml \
    "$OUT/11-window_dump.xml" >/dev/null 2>&1 || true
  if grep -q 'content-desc="Calendar actions"' \
    "$OUT/11-window_dump.xml" 2>/dev/null; then
    echo "flow 11 hold: menu open"
  else
    echo "flow 11 hold: MENU NOT FOUND" >&2
  fi
  # Small screens cap the menu height and its rows
  # scroll; bring More actions into view first.
  adb shell input swipe "$cx" $((H * 85 / 100)) "$cx" $((H * 62 / 100)) 300
  sleep 1
  tap_text "More actions"
  sleep 1
  tap_text "More actions"
  sleep 1
  # Second page still + text evidence (PL-2 review:
  # the tap previously missed and page two was never
  # emulator-verified).
  adb shell screencap -p /sdcard/11b-hold-menu-page2.png || true
  adb pull /sdcard/11b-hold-menu-page2.png \
    "$OUT/11b-hold-menu-page2.png" >/dev/null 2>&1 || true
  adb shell uiautomator dump /sdcard/window_dump.xml >/dev/null 2>&1 || true
  adb pull /sdcard/window_dump.xml \
    "$OUT/11b-window_dump.xml" >/dev/null 2>&1 || true
  if grep -q 'text="More actions"' "$OUT/11b-window_dump.xml" 2>/dev/null; then
    echo "flow 11 second page: More actions title present"
  else
    echo "flow 11 second page: TITLE NOT FOUND" >&2
  fi
  adb shell input keyevent BACK
  sleep 1
  adb shell input keyevent BACK
  sleep 1
}
# PL-2: free-space hold menu.
flow_free_space_menu() {
  home
  adb shell input keyevent BACK
  sleep 1
  adb shell input swipe "$cx" $((H * 65 / 100)) "$cx" $((H * 65 / 100)) 700
  sleep 1
  adb shell screencap -p /sdcard/12-free-space-open.png || true
  adb pull /sdcard/12-free-space-open.png \
    "$OUT/12-free-space-open.png" >/dev/null 2>&1 || true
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
flow 09-dialog-keyboard flow_dialog_keyboard
flow 10-back-halfway flow_back_halfway
flow 11-hold-menu flow_hold_menu
flow 12-free-space-menu flow_free_space_menu

echo "films, stills and framestats in $OUT"
