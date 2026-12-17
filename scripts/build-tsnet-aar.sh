#!/bin/bash
# Builds the embedded tsnet node AAR (app/libs/tsnetmobile.aar) from tsnet/.
#
# The AAR is a build artifact and is never committed: it is ~8 MB
# compressed (22 MB libgojni.so, arm64 only) and must be reproducible
# from the pinned Go module graph in tsnet/go.mod + tsnet/go.sum
# (tailscale.com and golang.org/x/mobile, including the gomobile/gobind
# tool directives, so the binder always matches the runtime).
#
# Toolchain (pinned; verify checksums when provisioning a new machine):
#   Go 1.27.5        https://go.dev/dl/go1.27.5.linux-amd64.tar.gz
#   JDK 17           (javac for gomobile's Java stubs)
#   Android SDK      platforms;android-36 (gomobile bootclasspath)
#   Android NDK      28.2.13676358 (sdkmanager "ndk;28.2.13676358")
#
# Environment: GO (go binary), JAVA_HOME, ANDROID_HOME, ANDROID_NDK_HOME.
# Without the AAR the app builds identically and the default-off feature
# reports not_compiled_in; with it, app/build.gradle.kts packages it.
set -euo pipefail

cd "$(dirname "$0")/.."
GO="${GO:-go}"
: "${JAVA_HOME:?set JAVA_HOME (JDK 17)}"
: "${ANDROID_HOME:?set ANDROID_HOME (Android SDK with platforms;android-36)}"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME (NDK 28.2.13676358)}"
export PATH="$(dirname "$(command -v "$GO")"):$HOME/go/bin:$JAVA_HOME/bin:$PATH"

"$GO" version
# Pinned toolchain: refuse to build the node with a different Go or NDK
# than the one the spike was measured and reviewed with.
"$GO" version | grep -q 'go1\.27\.5 ' || {
    echo "error: need Go 1.27.5 (see header)" >&2
    exit 1
}
[ "$(basename "$ANDROID_NDK_HOME")" = "28.2.13676358" ] || {
    echo "error: need NDK 28.2.13676358 (see header)" >&2
    exit 1
}
[ -x "$JAVA_HOME/bin/javac" ] || {
    echo "error: JAVA_HOME must be a JDK 17 with javac" >&2
    exit 1
}
cd tsnet
"$GO" vet ./...
"$GO" test ./...
# gomobile init installs gobind into GOPATH/bin from the pinned module.
"$GO" tool gomobile init
mkdir -p ../app/libs
"$GO" tool gomobile bind \
    -target=android/arm64 \
    -androidapi 26 \
    -javapkg eu.psyb0t.dikciz \
    -ldflags="-s -w" \
    -o ../app/libs/tsnetmobile.aar \
    ./tsnetmobile
ls -lh ../app/libs/tsnetmobile.aar
sha256sum ../app/libs/tsnetmobile.aar
