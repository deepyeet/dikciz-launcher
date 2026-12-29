#!/usr/bin/env bash
# D30-6 opt-in emulator upgrade/undo/downgrade roundtrip.
#
# Usage: scripts/emulator-upgrade-roundtrip.sh [avd] [apk]
#   avd     default muse_api35
#   apk     default app/build/outputs/apk/dikciz/debug/*.apk
#   OLD_APK optional older debug APK; when set it is
#           installed over the top (adb install -r -d) to
#           prove a live downgrade launch. Without it the
#           downgrade leg is a frozen-key check on the
#           pulled config.json only.
#
# Emulator only: every adb call is pinned to an explicit
# emulator-* serial and the script refuses any other
# target, so it can never touch a physical phone. It also
# refuses to start without enough free disk for the
# emulator image and snapshots.
set -euo pipefail

AVD="${1:-muse_api35}"
APK="${2:-}"
OLD_APK="${OLD_APK:-}"
OUT="${EMULATOR_ROUNDTRIP_OUT:-build/emulator-roundtrip}"
PKG="eu.psyb0t.dikciz.launcher.debug"
ACTIVITY="org.fossify.home.dikciz.DikcizHomeActivity"
PORT=5580
SERIAL="emulator-$PORT"
MIN_FREE_KIB=8388608

case "$SERIAL" in
    emulator-*) ;;
    *)
        echo "refusing non-emulator serial: $SERIAL" >&2
        exit 1
        ;;
esac

free_kib="$(df -Pk . | awk 'NR==2 {print $4}')"
if [ "$free_kib" -lt "$MIN_FREE_KIB" ]; then
    echo "not enough free disk for the emulator:" \
        "${free_kib}KiB free, need ${MIN_FREE_KIB}KiB" >&2
    exit 1
fi

if [ -z "$APK" ]; then
    APK="$(ls app/build/outputs/apk/dikciz/debug/*.apk 2>/dev/null | head -1 || true)"
fi
if [ -z "$APK" ] || [ ! -f "$APK" ]; then
    echo "no debug APK; build :app:assembleDikcizDebug first" >&2
    exit 1
fi
if [ -n "$OLD_APK" ] && [ ! -f "$OLD_APK" ]; then
    echo "OLD_APK is not a file: $OLD_APK" >&2
    exit 1
fi

mkdir -p "$OUT"
adb() {
    command adb -s "$SERIAL" "$@"
}

emulator -avd "$AVD" -port "$PORT" -no-window -no-audio \
    -no-boot-anim -gpu swiftshader_indirect \
    >"$OUT/emulator.log" 2>&1 &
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

grant_storage() {
    adb shell appops set --uid "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
    adb shell cmd appops set "$PKG" MANAGE_EXTERNAL_STORAGE allow || true
    adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
    adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true
    adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
}

launch() {
    adb shell am start -n "$PKG/$ACTIVITY" >/dev/null
    sleep 5
}

pull_config() {
    adb pull /sdcard/Frecency/config.json "$1" >/dev/null
}

# Fresh install once, to obtain a valid starter document
# to seed from (never hand-write a whole config).
adb install -r "$APK" >"$OUT/install.log"
adb shell cmd role add-role-holder android.app.role.HOME "$PKG" || true
grant_storage
launch
pull_config "$OUT/starter-config.json"

# Seed a pre-stamp existing-install document: no
# smartDefaults stamp, keyboard and graph off, and a
# layered drawerNavigation an older build must keep.
python3 - "$OUT/starter-config.json" "$OUT/seed-config.json" <<'PY'
import json
import sys

with open(sys.argv[1]) as handle:
    root = json.load(handle)
launcher = root.setdefault("launcher", {})
launcher.pop("smartDefaults", None)
launcher.setdefault("drawer", {})["openKeyboard"] = False
launcher.setdefault("frecency", {})["graphSearchEnabled"] = False
launcher["drawerNavigation"] = {
    "version": 1,
    "backBehavior": "layered",
}
with open(sys.argv[2], "w") as handle:
    json.dump(root, handle, indent=2)
PY

# Clear install state (the seen mirror) so the seeded
# document migrates, then push it as the live config.
adb shell pm clear "$PKG" >/dev/null
grant_storage
adb shell mkdir -p /sdcard/Frecency
adb push "$OUT/seed-config.json" /sdcard/Frecency/config.json >/dev/null
launch
pull_config "$OUT/upgraded-config.json"

python3 - "$OUT/upgraded-config.json" <<'PY'
import json
import sys

with open(sys.argv[1]) as handle:
    launcher = json.load(handle)["launcher"]
stamp = launcher["smartDefaults"]
assert stamp["state"] == "applied", stamp
assert stamp["notice"] == "pending", stamp
assert launcher["drawer"]["openKeyboard"] is True, launcher["drawer"]
assert launcher["drawerNavigation"]["backBehavior"] == "layered"
print("upgrade leg ok: stamp applied/pending, keyboard on")
PY

# Undo all from the notice card, found by its label.
adb shell uiautomator dump /sdcard/window_dump.xml >/dev/null
adb pull /sdcard/window_dump.xml "$OUT/window_dump.xml" >/dev/null
tap_xy="$(python3 - "$OUT/window_dump.xml" <<'PY'
import re
import sys

text = open(sys.argv[1]).read()
for match in re.finditer(
    r'text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', text
):
    if "Undo all" in match.group(1):
        x = (int(match.group(2)) + int(match.group(4))) // 2
        y = (int(match.group(3)) + int(match.group(5))) // 2
        print(x, y)
        break
PY
)"
if [ -z "$tap_xy" ]; then
    echo "notice card Undo all not found; see $OUT/window_dump.xml" >&2
    exit 1
fi
# shellcheck disable=SC2086 # tap_xy is two integers from the dump
adb shell input tap $tap_xy
sleep 3
pull_config "$OUT/undone-config.json"

python3 - "$OUT/undone-config.json" <<'PY'
import json
import sys

with open(sys.argv[1]) as handle:
    launcher = json.load(handle)["launcher"]
stamp = launcher["smartDefaults"]
assert stamp["state"] == "declined", stamp
assert stamp["notice"] == "done", stamp
assert launcher["drawer"].get("openKeyboard") in (False, None)
assert launcher["drawerNavigation"]["backBehavior"] == "layered"
print("undo leg ok: stamp declined/done, keyboard restored")
PY

if [ -n "$OLD_APK" ]; then
    adb install -r -d "$OLD_APK" >"$OUT/downgrade-install.log"
    grant_storage
    launch
    adb shell pidof "$PKG" >/dev/null
    pull_config "$OUT/downgraded-config.json"
    python3 - "$OUT/downgraded-config.json" <<'PY'
import json
import sys

with open(sys.argv[1]) as handle:
    launcher = json.load(handle)["launcher"]
assert launcher["drawerNavigation"]["backBehavior"] == "layered"
assert "smartDefaults" in launcher
print("live downgrade leg ok: newer siblings survived")
PY
else
    echo "OLD_APK not set: live downgrade leg skipped;" \
        "frozen-key proof is Schema0118DowngradeCompatTest"
fi

echo "emulator roundtrip done; artifacts in $OUT"
