#!/usr/bin/env python3
"""Build the speed fixture APK: many launcher entries with their own icons.

PL-10 10.3 measures with 512 apps. One code-free package with one
launcher entry per activity-alias gives the launcher that many
apps, names and icons without installing hundreds of packages.
Names are invented. The key is a throwaway made next to the APK.

Usage: scripts/generate-speed-fixture.py OUTPUT_DIR [ENTRIES]
"""

import os
from pathlib import Path
import subprocess
import sys
from xml.sax.saxutils import escape

PACKAGE = "eu.psyb0t.dikciz.speedfixture"
DEFAULT_ENTRIES = 512
ICON_COUNT = 32
HEADS = ["Amber", "Birch", "Cedar", "Delta", "Ember", "Fjord", "Garnet",
         "Harbor", "Indigo", "Juniper", "Kite", "Lumen", "Maple", "Nimbus",
         "Orchid", "Pebble", "Quartz", "River", "Saffron", "Tundra",
         "Umber", "Velvet", "Willow", "Xenon", "Yarrow", "Zephyr"]
TAILS = ["Notes", "Camera", "Weather", "Maps", "Mail", "Clock", "Files",
         "Music", "Chat", "Photos", "Wallet", "Reader", "Sync", "Studio",
         "Player", "Tasks", "News", "Shop", "Scan", "Pass"]


def tool(name):
    home = Path(os.environ.get("ANDROID_HOME", "/opt/android-sdk"))
    versions = sorted((home / "build-tools").iterdir())
    return str(versions[-1] / name)


def platform_jar():
    home = Path(os.environ.get("ANDROID_HOME", "/opt/android-sdk"))
    platforms = sorted((home / "platforms").iterdir())
    return str(platforms[-1] / "android.jar")


def write_icons(res):
    drawable = res / "drawable"
    adaptive = res / "mipmap-anydpi-v26"
    drawable.mkdir(parents=True)
    adaptive.mkdir(parents=True)
    for index in range(ICON_COUNT):
        hue = (index * 0x4F1BBD) % 0xFFFFFF
        inset = 30 + index % 8
        far = 108 - inset
        (drawable / f"fg{index}.xml").write_text(
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"'
            ' android:width="108dp" android:height="108dp"'
            ' android:viewportWidth="108" android:viewportHeight="108">'
            f'<path android:fillColor="#FFFFFF" android:pathData="M{inset},{inset}'
            f'C54,{index % 30},{far},54,{far},{far}L{inset},{far}Z"/></vector>')
        (drawable / f"bg{index}.xml").write_text(
            '<shape xmlns:android="http://schemas.android.com/apk/res/android">'
            f'<solid android:color="#{hue:06X}"/></shape>')
        (adaptive / f"icon{index}.xml").write_text(
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">'
            f'<background android:drawable="@drawable/bg{index}"/>'
            f'<foreground android:drawable="@drawable/fg{index}"/></adaptive-icon>')


def label(index):
    name = f"{HEADS[index % len(HEADS)]} {TAILS[index // len(HEADS) % len(TAILS)]}"
    round_number = index // (len(HEADS) * len(TAILS))
    return f"{name} {round_number + 1}" if round_number else name


def manifest(entries):
    aliases = []
    for index in range(entries):
        aliases.append(
            f'<activity-alias android:name="{PACKAGE}.App{index:03d}"'
            ' android:targetActivity="android.app.Activity" android:exported="true"'
            f' android:label="{escape(label(index))}"'
            f' android:icon="@mipmap/icon{index % ICON_COUNT}">'
            '<intent-filter><action android:name="android.intent.action.MAIN"/>'
            '<category android:name="android.intent.category.LAUNCHER"/>'
            '</intent-filter></activity-alias>')
    return (
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android"'
        f' package="{PACKAGE}" android:versionCode="1">'
        '<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/>'
        '<application android:hasCode="false" android:label="Speed fixture">'
        '<activity android:name="android.app.Activity" android:exported="false"/>'
        + "".join(aliases) + "</application></manifest>")


def run(*command):
    subprocess.run(command, check=True)


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    output = Path(sys.argv[1]).resolve()
    entries = int(sys.argv[2]) if len(sys.argv) > 2 else DEFAULT_ENTRIES
    output.mkdir(parents=True, exist_ok=True)
    if (output / "res").exists():
        raise SystemExit(f"{output} already holds a fixture; choose an empty directory")
    write_icons(output / "res")
    (output / "AndroidManifest.xml").write_text(manifest(entries))
    run(tool("aapt2"), "compile", "--dir", str(output / "res"),
        "-o", str(output / "res.zip"))
    run(tool("aapt2"), "link", "-I", platform_jar(),
        "--manifest", str(output / "AndroidManifest.xml"),
        "-o", str(output / "unaligned.apk"), str(output / "res.zip"))
    run(tool("zipalign"), "-f", "4", str(output / "unaligned.apk"),
        str(output / "speed-fixture.apk"))
    key = output / "throwaway.jks"
    password = "EXAMPLE-DO-NOT-USE"
    run("keytool", "-genkeypair", "-keystore", str(key), "-storepass", password,
        "-keypass", password, "-alias", "fixture", "-keyalg", "RSA",
        "-validity", "30", "-dname", "CN=Speed Fixture")
    run(tool("apksigner"), "sign", "--ks", str(key), "--ks-pass", f"pass:{password}",
        str(output / "speed-fixture.apk"))
    print(f"{output / 'speed-fixture.apk'}: {entries} launcher entries")


if __name__ == "__main__":
    main()
