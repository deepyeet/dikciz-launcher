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

size="$(adb shell wm size | tr -d '\r' | awk 'NR==1{print $3}')"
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
  still 02a-opened
  expect_drawer "flow 02 swipe up" open
  # PL-4: the first Back hides the keyboard, the second closes.
  adb shell input keyevent BACK
  sleep 1
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 02 second Back" closed
}
flow_type_start() {
  home
  adb shell input swipe "$cx" $((H - 80)) "$cx" $((H / 3)) 500
  sleep 1
  adb shell input text "cl"
  sleep 1
  still 03a-typed
  adb shell input keyevent ENTER
  sleep 2
  still 03b-started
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

# PL-4: still of the screen right now.
still() {
  adb shell screencap -p "/sdcard/$1.png" || true
  adb pull "/sdcard/$1.png" "$OUT/$1.png" >/dev/null 2>&1 || true
}

# PL-4: $1 = step name, $2 = open|closed. The app list is
# open when its search field is on screen.
expect_drawer() {
  if [ -n "$(find_text "Search apps by name or package")" ]; then
    state=open
  else
    state=closed
  fi
  if [ "$state" = "$2" ]; then
    echo "$1: app list $state"
  else
    echo "$1: app list $state, EXPECTED $2" >&2
  fi
}

# PL-4.3: a finger that drags, rests and lifts. A short
# drag returns; past 30% it opens; the same from the top
# of the list closes it.
flow_finger_drag() {
  home
  adb shell input motionevent DOWN "$cx" $((H - 90))
  adb shell input motionevent MOVE "$cx" $((H - 90 - H * 15 / 100))
  sleep 1
  still 13a-drag-short
  adb shell input motionevent UP "$cx" $((H - 90 - H * 15 / 100))
  sleep 2
  expect_drawer "flow 13 short drag" closed
  adb shell input motionevent DOWN "$cx" $((H - 90))
  adb shell input motionevent MOVE "$cx" $((H * 60 / 100))
  adb shell input motionevent MOVE "$cx" $((H * 40 / 100))
  sleep 1
  still 13b-drag-held
  adb shell input motionevent UP "$cx" $((H * 40 / 100))
  sleep 2
  still 13c-drag-opened
  expect_drawer "flow 13 long drag" open
  # Keyboard up: the first Back only hides it.
  adb shell input keyevent BACK
  sleep 1
  still 13d-after-first-back
  expect_drawer "flow 13 first Back" open
  # From the header: each adb call takes long enough for a
  # hold on a row or the search field to become a long press.
  adb shell input motionevent DOWN "$cx" $((H * 12 / 100))
  adb shell input motionevent MOVE "$cx" $((H * 45 / 100))
  adb shell input motionevent MOVE "$cx" $((H * 70 / 100))
  sleep 1
  still 13e-closing-held
  adb shell input motionevent UP "$cx" $((H * 70 / 100))
  sleep 2
  expect_drawer "flow 13 swipe down" closed
  # The same from the top of the list, in one quick swipe.
  adb shell input swipe "$cx" $((H - 90)) "$cx" $((H * 30 / 100)) 400
  sleep 2
  adb shell input swipe "$cx" $((H * 45 / 100)) "$cx" $((H * 85 / 100)) 300
  sleep 2
  expect_drawer "flow 13 list swipe down" closed
}

# PL-4.6 / 4.5: typing on Home opens the list; Escape
# clears then closes; the New chip asks for a name.
flow_keys_chips() {
  home
  adb shell input keyevent KEYCODE_C KEYCODE_L
  sleep 2
  still 14a-type-on-home
  expect_drawer "flow 14 type on Home" open
  # With the soft keyboard up the IME takes the first
  # Escape; the next clears the query, the next closes.
  adb shell input keyevent ESCAPE
  sleep 1
  still 14a2-after-first-escape
  expect_drawer "flow 14 first Escape" open
  adb shell input keyevent ESCAPE
  sleep 1
  still 14b-after-second-escape
  expect_drawer "flow 14 second Escape" open
  adb shell input keyevent ESCAPE
  sleep 1
  expect_drawer "flow 14 third Escape" closed
  tap_text "All Android apps"
  sleep 2
  still 14c-chips
  # The chip row scrolls; New is at its end.
  for _ in 1 2; do
    adb shell input swipe $((W - 30)) $((H * 30 / 100)) 20 $((H * 30 / 100)) 300
  done
  tap_text "New category"
  sleep 2
  still 14d-new-category
  adb shell input keyevent BACK
  adb shell input keyevent BACK
  adb shell input keyevent BACK
  sleep 1
}

# PL-6: widget picker, new folder panel, resize frame, and drag across edge.
flow_pl6_picker_folder_resize() {
  home
  adb shell input keyevent BACK
  sleep 1
  # 1. Open free-space menu (lower empty area) -> Add widget (PL-6.6 full-screen picker)
  adb shell input swipe "$cx" $((H * 65 / 100)) "$cx" $((H * 65 / 100)) 700
  sleep 1
  still 15a-free-space
  tap_text "Add widget"
  sleep 2
  still 15b-widget-picker
  # 2. Tap New folder -> pick first app -> opens kit FolderPanelView with rename selected (PL-6.5a/6.6)
  tap_text "New folder"
  sleep 2
  tap_text "Calendar"
  sleep 2
  still 15c-folder-panel
  adb shell input keyevent BACK
  sleep 1
  adb shell input keyevent BACK
  sleep 1
  # 3. Hold widget on Home (upper area) -> single moving resize frame (PL-6.4)
  adb shell input swipe "$cx" $((H * 30 / 100)) "$cx" $((H * 30 / 100)) 700
  sleep 1
  still 15d-resize-frame
  adb shell input keyevent BACK
  sleep 1
  # 4. Drag from drawer onto Home and hold near right edge for edge turn + offered empty page (PL-6.2/6.3)
  tap_text "All Android apps"
  sleep 1
  coords="$(find_text "Calendar")"
  if [ -n "$coords" ]; then
    # shellcheck disable=SC2086
    read -r ax ay <<<"$coords"
    adb shell input motionevent DOWN "$ax" "$ay"
    sleep 1
    adb shell input motionevent MOVE $((W - 18)) $((H / 2))
    sleep 1
    still 15e-drag-edge
    adb shell input motionevent UP $((W / 2)) $((H * 55 / 100))
    sleep 1
  fi
  still 15f-after-drag
  home
}

# PL-7: settings root, search and tap a result, theme
# preview / Back / Use, a choice sheet, a gesture row, power
# pages, the delete question, Stop all and the style editor.
# The app is restarted for each section: the keyboard stays
# up after leaving the settings search.
open_settings() {
  adb shell am force-stop "$PKG"
  sleep 1
  adb shell input keyevent HOME || true
  sleep 1
  adb shell am start -a android.intent.action.APPLICATION_PREFERENCES \
    -n "$PKG/$ACTIVITY" >/dev/null
  sleep 3
}
back() {
  adb shell input keyevent BACK
  sleep 1
}
# Back closes the keyboard only when one is up; without one it
# would leave the page.
hide_keyboard() {
  if adb shell dumpsys input_method | grep -q 'mInputShown=true'; then
    back
  fi
}
# Tap the $1th text field on screen (from 0). A field's label
# is a separate element, and tapping it focuses nothing.
tap_field() {
  find_text "" >/dev/null
  coords="$(python3 -I - "$OUT/window_dump.xml" "$1" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

fields = [
    node for node in ET.parse(sys.argv[1]).iter()
    if node.get("class") == "android.widget.EditText"
]
index = int(sys.argv[2])
if index < len(fields):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", fields[index].get("bounds")))
    print((x1 + x2) // 2, (y1 + y2) // 2)
PY
)"
  if [ -n "$coords" ]; then
    # shellcheck disable=SC2086
    adb shell input tap $coords
    sleep 2
  else
    echo "tap_field: no text field $1" >&2
  fi
}
# Scroll the open page until $1 is on screen.
reveal() {
  for _ in 1 2 3 4 5 6 7 8; do
    [ -n "$(find_text "$1")" ] && return 0
    adb shell input swipe "$cx" $((H * 75 / 100)) "$cx" $((H * 35 / 100)) 400
    sleep 1
  done
  echo "reveal: no element containing '$1'" >&2
}
step() {
  reveal "$1"
  tap_text "$1"
  sleep 2
}
# Rows that need a real finger refuse "adb shell input"
# (a virtual device). The emulator console drives the
# emulator's own touchscreen instead.
finger_step() {
  reveal "$1"
  coords="$(find_text "$1")"
  if [ -z "$coords" ]; then return 0; fi
  # shellcheck disable=SC2086
  adb emu event mouse $coords 0 1 >/dev/null
  sleep 0.1
  # shellcheck disable=SC2086
  adb emu event mouse $coords 0 0 >/dev/null
  sleep 2
}
# The theme sheet's Use button is below its tiles.
sheet_bottom() {
  for _ in 1 2 3; do
    adb shell input swipe "$cx" $((H * 80 / 100)) "$cx" $((H * 30 / 100)) 300
    sleep 1
  done
}
flow_pl7_settings() {
  adb logcat -b crash -c || true
  # Gboard's one-time stylus tutorial covers typed searches.
  adb shell settings put secure stylus_handwriting_enabled 0 || true
  flow_first_start
  open_settings
  still 16a-settings-root
  step "Search settings"
  adb shell input text "taskbar"
  sleep 3
  still 16b-search
  # No scrolling here: a swipe over the keyboard types.
  tap_text "Taskbar mode"
  sleep 2
  still 16c-search-result
  open_settings
  step "Appearance"
  still 16d-appearance
  step "Themes"
  still 16e-themes
  # The kept theme outlives "pm clear" (shared storage), so
  # preview whichever of two themes is not current.
  other="Apply theme Light"
  [ -n "$(find_text "$other")" ] || other="Apply theme Slate"
  step "$other"
  still 16f-theme-preview
  back
  still 16g-theme-back
  step "Themes"
  step "$other"
  sheet_bottom
  still 16h-theme-use-button
  tap_text "Use"
  sleep 2
  still 16i-theme-used
  step "Light or dark"
  still 16j-choice-sheet
  step "Dark"
  still 16k-choice-applied
  open_settings
  step "Gestures and taskbar"
  still 16l-gestures
  step "Swipe up"
  still 16m-gesture-sheet
  open_settings
  step "Power and automation"
  still 16n-power
  step "Token lifecycle"
  reveal "Prune expired tokens"
  still 16r-lifecycle
  finger_step "Prune expired tokens"
  still 16s-danger-dialog
  tap_text "Cancel"
  sleep 2
  still 16t-danger-cancelled
  open_settings
  step "Power and automation"
  step "Access, Device permissions"
  still 16p-access
  step "Bridges, "
  still 16q-bridges
  open_settings
  step "Power and automation"
  step "Access, Device permissions"
  reveal "Stop all automation"
  still 16u-stop-all
  finger_step "Stop all automation"
  still 16v-stopped
  # With remote access on, Stop all asks first. The password
  # is invented and lives only on this emulator.
  open_settings
  step "Power and automation"
  step "Access, Device permissions"
  step "Configure remote bearer authentication"
  for field in 0 1; do
    tap_field "$field"
    adb shell input text "emulator-only-passphrase"
    sleep 2
    hide_keyboard
  done
  step "Set or replace password"
  back
  step "Stop all automation"
  still 16v2-stop-question
  tap_text "Stop"
  sleep 3
  still 16v3-stop-done
  open_settings
  step "Appearance"
  step "New widget default appearance"
  still 16w-style-editor
  step "Choose Color"
  still 16x-style-palette
  adb shell input keyevent HOME || true
}

# DW-13 drawer flows (17-23). Best-effort input sequences like
# the flows above: stills + expect_drawer are the evidence, a
# missing element is reported, not fatal.
open_drawer() {
  home
  tap_text "All Android apps"
  sleep 2
  expect_drawer "open_drawer" open
}

# 17: fresh install -> Group your apps (Purpose) -> grouped
# drawer with no keyboard and no pinned suggested strip.
flow_drawer_fresh_taxonomy() {
  # A home in shared storage survives pm clear and skips the
  # introduction; park it aside (flow 22 restores it).
  adb shell rm -rf /sdcard/Frecency-dw13-backup
  adb shell mv /sdcard/Frecency /sdcard/Frecency-dw13-backup || true
  adb shell pm clear "$PKG" >/dev/null
  grant_storage
  rm -f "$OUT/.onboarding-dismissed"
  adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
  sleep 3
  still 17a-welcome
  tap_text "Start"
  sleep 2
  tap_text "Later"
  sleep 1
  tap_text "Next"
  sleep 1
  tap_text "Next"
  sleep 1
  still 17b-group-your-apps
  tap_text "Purpose"
  sleep 1
  tap_text "Next"
  sleep 1
  tap_text "Done"
  sleep 1
  tap_text "Skip"
  sleep 2
  touch "$OUT/.onboarding-dismissed"
  # Fresh filing runs in the background; give it a moment.
  sleep 5
  open_drawer
  still 17c-grouped-no-keyboard
  if adb shell dumpsys input_method | grep -q "mInputShown=true"; then
    echo "flow 17: KEYBOARD SHOWN on fresh grouped open" >&2
  else
    echo "flow 17: no keyboard on fresh grouped open"
  fi
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 17 Back" closed
}

# 18: section collapse/expand quick-look + Collapse/Expand all.
flow_drawer_collapse() {
  open_drawer
  still 18a-sections
  tap_text "App list options"
  sleep 1
  still 18b-overflow
  tap_text "View style"
  sleep 1
  tap_text "Sections"
  sleep 1
  tap_text "App list options"
  sleep 1
  tap_text "Collapse all"
  sleep 1
  still 18c-collapsed-quick-look
  tap_text "App list options"
  sleep 1
  tap_text "Expand all"
  sleep 1
  still 18d-expanded
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 18 Back" closed
}

# 19: Category items card grid -> tap card -> Back to cards
# -> Back closes. Restores Sections afterwards.
flow_drawer_category_items() {
  open_drawer
  tap_text "App list options"
  sleep 1
  tap_text "View style"
  sleep 1
  tap_text "Category items"
  sleep 1
  still 19a-items-grid
  adb shell input tap "$cx" $((H * 35 / 100))
  sleep 1
  still 19b-items-detail
  adb shell input keyevent BACK
  sleep 1
  still 19c-back-to-cards
  expect_drawer "flow 19 first Back" open
  tap_text "App list options"
  sleep 1
  tap_text "View style"
  sleep 1
  tap_text "Sections"
  sleep 1
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 19 final Back" closed
}

# 20: bottom-end Filter handle hold-and-slide scrub -> live
# filter pill -> Back clears pill -> Back closes. A plain tap
# opens the picker sheet first (TalkBack path).
flow_drawer_gesture_filter() {
  open_drawer
  # Handle sits bottom-end above the nav bar; locate it by
  # its content description, not fixed pixels.
  coords="$(find_text "Filter apps. Hold and slide up")"
  if [ -n "$coords" ]; then
    hx="${coords% *}"; hy="${coords#* }"
  else
    echo "flow 20: Filter handle not found" >&2
    hx=$((W - 160)); hy=$((H - 160))
  fi
  echo "flow 20: handle at $hx $hy (screen $W x $H)"
  adb shell input tap "$hx" "$hy"
  sleep 1
  still 20a-filter-sheet
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 20 sheet Back" open
  adb shell input motionevent DOWN "$hx" "$hy"
  sleep 1
  adb shell input motionevent MOVE "$hx" $((hy - H * 18 / 100))
  sleep 1
  still 20b-gesture-overlay
  adb shell input motionevent MOVE "$hx" $((hy - H * 30 / 100))
  sleep 1
  adb shell input motionevent UP "$hx" $((hy - H * 30 / 100))
  sleep 1
  still 20c-filter-pill
  expect_drawer "flow 20 after scrub" open
  adb shell input keyevent BACK
  sleep 1
  still 20d-pill-cleared
  expect_drawer "flow 20 pill Back" open
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 20 final Back" closed
}

# 21: search query -> Back clears query (drawer stays open)
# -> Back closes.
flow_drawer_search_back() {
  open_drawer
  tap_text "Search apps by name or package"
  sleep 1
  adb shell input text "cal"
  sleep 1
  still 21a-query
  adb shell input keyevent BACK
  sleep 1
  still 21b-after-first-back
  adb shell input keyevent BACK
  sleep 1
  still 21c-after-second-back
  expect_drawer "flow 21 query Back" open
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 21 final Back" closed
}

# 22: legacy home still loads clean after the Categories
# widget removal (migration itself is unit-tested; here the
# drawer must open grouped with categories preserved).
flow_drawer_legacy_home() {
  # Restore the pre-DW-13 home parked by flow 17; it must
  # load clean (any placed Categories widget migrates).
  adb shell am force-stop "$PKG" || true
  adb shell rm -rf /sdcard/Frecency
  adb shell mv /sdcard/Frecency-dw13-backup /sdcard/Frecency || true
  adb shell pm clear "$PKG" >/dev/null
  grant_storage
  adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
  sleep 3
  open_drawer
  still 22a-legacy-grouped
  if [ -n "$(find_text "Ungrouped")" ]; then
    echo "flow 22: Ungrouped section present"
  else
    echo "flow 22: no Ungrouped section (flat or all filed)"
  fi
  adb shell input keyevent BACK
  sleep 1
  expect_drawer "flow 22 Back" closed
}

# 23: landscape + 2.0x font + RTL stills, then restore.
flow_drawer_landscape_font_rtl() {
  adb shell settings put system font_scale 2.0
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 1
  sleep 2
  open_drawer
  still 23a-landscape-2x
  adb shell input keyevent BACK
  sleep 1
  adb shell settings put system user_rotation 0
  adb shell settings put global development_settings_enabled 1
  adb shell setprop debug.force_rtl 1
  adb shell am force-stop "$PKG" || true
  sleep 1
  adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
  sleep 3
  open_drawer
  still 23b-rtl-2x
  adb shell input keyevent BACK
  sleep 1
  adb shell setprop debug.force_rtl 0
  adb shell settings put system font_scale 1.0
  adb shell settings put system accelerometer_rotation 1
  adb shell am force-stop "$PKG" || true
  sleep 1
  home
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
flow 13-finger-drag flow_finger_drag
flow 14-keys-chips flow_keys_chips
flow 15-pl6-picker-folder-resize flow_pl6_picker_folder_resize
flow 16-pl7-settings flow_pl7_settings
flow 17-drawer-fresh-taxonomy flow_drawer_fresh_taxonomy
flow 18-drawer-collapse flow_drawer_collapse
flow 19-drawer-category-items flow_drawer_category_items
flow 20-drawer-gesture-filter flow_drawer_gesture_filter
flow 21-drawer-search-back flow_drawer_search_back
flow 22-drawer-legacy-home flow_drawer_legacy_home
flow 23-drawer-landscape-font-rtl flow_drawer_landscape_font_rtl

adb logcat -d -b crash >"$OUT/crash.log" || true
echo "crash log lines: $(grep -c . "$OUT/crash.log" || true)"
echo "films, stills and framestats in $OUT"
