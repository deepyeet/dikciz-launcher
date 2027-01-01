#!/bin/bash
# Reproducible tsnet-free build check (public-prep G5).
#
# Clones a commit into two different folders, builds the
# unsigned release APK in each without app/libs/tsnetmobile.aar
# and without any signing configuration, and requires the two
# APKs to be byte-identical and free of libgojni.so. One
# universal APK; no ABI splits are configured.
#
# This is necessary for F-Droid-style verification but not
# sufficient for an F-Droid submission, which builds on its
# own servers under its own rules.
#
# Usage: scripts/check-reproducible-build.sh [REF] [--isolated-gradle-home] [--keep]
#   REF defaults to HEAD. The working tree must be committed;
#   uncommitted changes are not cloned.
#   --isolated-gradle-home gives each build its own Gradle
#   user home (downloads every dependency twice); the default
#   shares the machine cache, as a clean-clone check would.
# Environment: ANDROID_HOME (or /opt/android-sdk), JAVA_HOME
# (a JDK 17 or newer; both builds use the same one).
set -euo pipefail

cd "$(dirname "$0")/.."
repo="$(pwd)"
ref="HEAD"
isolated=0
keep=0
for arg in "$@"; do
    case "$arg" in
        --isolated-gradle-home) isolated=1 ;;
        --keep) keep=1 ;;
        -*) echo "unknown option: $arg" >&2; exit 2 ;;
        *) ref="$arg" ;;
    esac
done

commit="$(git rev-parse "$ref^{commit}")"
export SOURCE_DATE_EPOCH="$(git log -1 --format=%ct "$commit")"
export TZ=UTC LC_ALL=C
umask 022
if [ -z "${ANDROID_HOME:-}" ] && [ -d /opt/android-sdk ]; then
    export ANDROID_HOME=/opt/android-sdk
fi
: "${ANDROID_HOME:?set ANDROID_HOME (Android SDK with platforms;android-36)}"
# Signing inputs must not leak into either build: the APKs
# compared here are unsigned by construction.
unset SIGNING_KEY_ALIAS SIGNING_KEY_PASSWORD SIGNING_STORE_FILE SIGNING_STORE_PASSWORD

work="$(mktemp -d "${TMPDIR:-/tmp}/frecency-repro.XXXXXX")"
if [ "$keep" -eq 0 ]; then
    trap 'rm -rf "$work"' EXIT
fi
echo "commit: $commit"
echo "SOURCE_DATE_EPOCH: $SOURCE_DATE_EPOCH"
echo "work dir: $work"

build_one() {
    local name="$1" dir="$2"
    git clone --quiet --no-hardlinks "$repo" "$dir"
    git -C "$dir" checkout --quiet "$commit"
    if [ -e "$dir/app/libs/tsnetmobile.aar" ]; then
        echo "FAIL: $name clone contains app/libs/tsnetmobile.aar" >&2
        exit 1
    fi
    if [ -e "$dir/keystore.properties" ]; then
        echo "FAIL: $name clone contains keystore.properties" >&2
        exit 1
    fi
    local gradle_home_args=()
    if [ "$isolated" -eq 1 ]; then
        gradle_home_args=(-g "$work/gradle-home-$name")
    fi
    echo "building $name in $dir" >&2
    (
        cd "$dir"
        ./gradlew "${gradle_home_args[@]}" :app:assembleDikcizRelease \
            -Dkotlin.incremental=false \
            -Dkotlin.daemon.jvmargs=-Xmx4g \
            --max-workers=2 --no-daemon
    ) >"$work/build-$name.log" 2>&1 || {
        echo "FAIL: $name build failed; last log lines:" >&2
        tail -n 30 "$work/build-$name.log" >&2
        exit 1
    }
    # Exactly one universal APK: picking the first of several
    # (splits, stale outputs) would compare the wrong artifact.
    local apks apk_count apk
    apks="$(find "$dir/app/build/outputs/apk/dikciz/release" -name '*.apk' | sort)"
    apk_count="$(printf "%s" "$apks" | grep -c . || true)"
    if [ "$apk_count" -ne 1 ]; then
        echo "FAIL: $name build produced $apk_count release APKs, expected exactly one" >&2
        printf "%s\n" "$apks" >&2
        exit 1
    fi
    apk="$apks"
    if [ ! -s "$apk" ]; then
        echo "FAIL: $name build produced an empty release APK" >&2
        exit 1
    fi
    if unzip -l "$apk" | grep -q 'libgojni\.so'; then
        echo "FAIL: $name APK contains libgojni.so (tsnet leaked in)" >&2
        exit 1
    fi
    if unzip -l "$apk" | grep -Eq 'META-INF/[^ ]*\.(RSA|DSA|EC|SF)$'; then
        echo "FAIL: $name APK is signed; the comparison needs unsigned APKs" >&2
        exit 1
    fi
    sha256sum "$apk" | awk '{print $1}'
}

# Deliberately different path lengths: build paths must not
# leak into the artifact.
hash_a="$(build_one a "$work/a")"
hash_b="$(build_one b "$work/second-clone-with-a-longer-path")"
echo "apk sha256 a: $hash_a"
echo "apk sha256 b: $hash_b"
if [ "$hash_a" != "$hash_b" ]; then
    echo "FAIL: unsigned tsnet-free APKs differ between clean clones" >&2
    echo "rerun with --keep and diff the APK entries (unzip -l, zipdetails)" >&2
    exit 1
fi
echo "PASS: reproducible unsigned tsnet-free release APK, no libgojni.so"
