#!/usr/bin/env python3
"""P1-T5 merged-manifest permission baseline (no widening).

Parses the merged AndroidManifest.xml produced by
``./gradlew processDikcizDebugManifest`` and asserts the exact
permission set below: any addition (widening) or removal fails.
``SYSTEM_ALERT_WINDOW`` and ``SCHEDULE_EXACT_ALARM`` are called
out explicitly because both were deliberately dropped/suppressed
(0.104.0 / 0.103.0) and must never re-enter via a library merge.

Baseline derivation: union of app/src/main + app/src/dikciz
source manifests minus tools:node="remove" suppressions = 21,
matching the merged totals recorded in the dikciz manifest
comments (24 -> 22 -> 21). The first juju gate run measures the
real merged manifest; if a library contributes a permission not
in the source union, this check fails there and the baseline is
updated in that change with the measurement attached — never
silently.

Usage:
    python3 scripts/check-merged-manifest.py <merged AndroidManifest.xml>
    python3 scripts/check-merged-manifest.py --print <merged AndroidManifest.xml>
"""

import sys
import xml.etree.ElementTree as ET

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"

EXPECTED_PERMISSIONS = {
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_NOTIFICATION_POLICY",
    "android.permission.BIND_APPWIDGET",
    "android.permission.EXPAND_STATUS_BAR",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
    "android.permission.INTERNET",
    "android.permission.MANAGE_EXTERNAL_STORAGE",
    "android.permission.PACKAGE_USAGE_STATS",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.QUERY_ALL_PACKAGES",
    "android.permission.READ_CALENDAR",
    "android.permission.READ_CONTACTS",
    "android.permission.READ_EXTERNAL_STORAGE",
    "android.permission.REQUEST_DELETE_PACKAGES",
    "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
    "android.permission.WRITE_EXTERNAL_STORAGE",
    "com.termux.permission.RUN_COMMAND",
    "moe.shizuku.manager.permission.API_V23",
    "net.dinglisch.android.tasker.PERMISSION_RUN_TASKS",
}

FORBIDDEN_PERMISSIONS = {
    "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.SCHEDULE_EXACT_ALARM",
}


def merged_permissions(path):
    root = ET.parse(path).getroot()
    permissions = set()
    for element in root.iter():
        if element.tag.rsplit("}", 1)[-1] in (
            "uses-permission",
            "uses-permission-sdk-23",
        ):
            name = element.get(ANDROID_NS + "name")
            if name:
                permissions.add(name)
    return permissions


def main(argv):
    args = [a for a in argv[1:] if a != "--print"]
    print_only = "--print" in argv[1:]
    if len(args) != 1:
        print(__doc__, file=sys.stderr)
        return 2
    actual = merged_permissions(args[0])
    if print_only:
        for name in sorted(actual):
            print(name)
        print(f"# {len(actual)} permissions", file=sys.stderr)
        return 0
    forbidden = actual & FORBIDDEN_PERMISSIONS
    added = actual - EXPECTED_PERMISSIONS
    removed = EXPECTED_PERMISSIONS - actual
    if forbidden or added or removed:
        if forbidden:
            print(f"FORBIDDEN permissions present: {sorted(forbidden)}")
        if added:
            print(f"Permission widening (not in baseline): {sorted(added)}")
        if removed:
            print(f"Baseline permissions missing: {sorted(removed)}")
        return 1
    print(
        f"merged-manifest OK: {len(actual)} permissions, "
        "exact baseline match, no forbidden permissions"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
