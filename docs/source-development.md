---
title: Source development
description: Build and test Frecency with Docker, Make and Android Lab, understand source ownership, regenerate references and contribute verified changes.
permalink: /source-development/
nav_order: 9
has_children: true
---

# Source development

The signed APK is the normal installation path. Source development needs Docker, Make, Git and a shell. Clone [the repository](https://github.com/psyb0t/dikciz-launcher), then run Make from its root. [Android Lab](https://github.com/psyb0t/android-lab) supplies the pinned Android toolchain and private emulator.

## Build and run

Read the [Android SDK license](https://developer.android.com/studio/terms) before accepting it. Missing lab images are built by the installer pinned in the [Makefile](https://github.com/psyb0t/dikciz-launcher/blob/main/Makefile), and retained for subsequent builds.

```bash
ANDROID_LAB_ACCEPT_ANDROID_LICENSES=yes make build
make dikciz-run
```

Open `http://127.0.0.1:61326/vnc.html?autoconnect=true&resize=scale` for the private emulator. `make dikciz-run` installs the debug package, grants shared-storage access and selects it as Home. It preserves existing configuration. `make dikciz-reset` clears Frecency and its public files on that emulator. Keep `.android-lab/` for emulator disks, Gradle cache, signing identity and artifacts.

`make help` lists every operation. `make status` inspects the stack. `make stop` stops the private lab and preserves its disk. Tool containers use up to ten CPUs; set `ANDROID_LAB_TOOL_CPU_LIMIT` and `ANDROID_LAB_GRADLE_MAX_WORKERS` for a smaller budget.

## Rendering and frame measurements

The default lab uses software graphics. On a Linux x86_64 host with an NVIDIA GPU and a working NVIDIA Container Toolkit, enable hardware rendering for the private emulator:

```bash
make stop
make lab-gpu
make dikciz-run
```

`lab-gpu` builds a checksum-verified VirtualGL runtime with a reviewed upstream EGL fix. It keeps the pinned Android Lab images, private display, full phone resolution, CPU limit and loopback-only viewer. The helper libraries and renderer selection stay in `.android-lab/graphics/`. It does not install host drivers or mount the host desktop. The first preparation needs internet access for build dependencies. Changing renderers requires stopping the lab first. To select the original software path again, run `make stop`, `make lab-software`, then `make dikciz-run`. Preparation failure does not enable GPU rendering.

Measure a real drag with the current debug APK:

```bash
make dikciz-test-existing-apk \
  DIKCIZ_TEST_SELECTOR=test_app_groups_continuous_drag_persists_the_landing_cell
```

The test checks the saved cell and writes `grid-motion-continuous-rendering.txt` in the shared lab artifacts directory. It contains Android's `dumpsys gfxinfo framestats`, including missed deadlines and frame stages. Compare repeated samples at the same resolution and resource limits. Software rendering, CPU throttling and host contention can delay frame completion even when the app's UI thread is fast. These emulator measurements do not establish physical-phone frame rates. The [graphics helper](https://github.com/psyb0t/dikciz-launcher/tree/main/scripts/lab-graphics) documents its dependency pins and compatibility patch.

## Recovery drills

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_assistant_platform
make dikciz-test-reboot
```

Build the debug APK first when using `dikciz-test-existing-apk`. The first selector covers app backup/restore, library instructions, agent access/cancellation, updates, process interruption, disconnected Wi-Fi and idle/battery restrictions. The reboot target builds the current debug APK and verifies persisted files/state and non-replay of pending app timers across an actual Android guest reboot. Its outer Docker runner reconnects forwarding after boot; running this drill inside the forwarding container would terminate its own test process. Both targets reset the private emulator and restore its starter afterward. They never select a physical device. Logs, screenshots and the two-phase reboot record stay in the lab artifacts directory.

## Source boundaries

The [product source map](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/README.md) describes configuration, rendering, scripts, custom apps, Android data and the shared control executor. Frecency source stays in its additive source sets. The [Fossify integration map](https://github.com/psyb0t/dikciz-launcher/blob/main/.fossify/README.md) describes the replaceable upstream base and checked overlays.

The [script map](https://github.com/psyb0t/dikciz-launcher/blob/main/scripts/README.md) documents build tooling and the Python control client. The [test guide](https://github.com/psyb0t/dikciz-launcher/blob/main/tests/README.md) lists focused live scenarios, fixtures and physical-device boundaries. [Contributing](https://github.com/psyb0t/dikciz-launcher/blob/main/CONTRIBUTING.md) defines change and verification requirements.

## Verify a change

```bash
make lint
make test-tooling
make gradle GRADLE_TASK=:app:assembleDikcizDebug
```

Choose the focused live selector that covers a visible or protocol change. `make dikciz-test` is the broad shared-emulator suite. Physical-device work is separate and requires explicitly selected hardware. Documentation changes use [the website checks](documentation-site.md).

Detekt gates correctness, performance and AI-edit risk only (0.106.0): `detekt.yml` is an explicit allowlist (`buildUponDefaultConfig` off) with no human-readability rules — no line-length, magic-number or complexity-metric gates — covering `main`, the `dikciz` flavor and flavor tests via `./gradlew :app:detekt`, run in CI (`.github/workflows/detekt.yml`) together with `scripts/check-detekt-discipline.py` (shrink-only upstream-main baseline, reasoned in-code suppressions, ignored-catch floor, `System.exit` grep). Type-resolution rules are intentionally absent: the plain task has no classpath, so they could not fire. Do not "fix" the config back into a style linter; the header comment in `detekt.yml` states the philosophy.

## Regenerate references

Capture `tools/list` and remote permission discovery from the intended installed build before generating the command and token tables. `make dikciz-command-docs` and `make dikciz-permission-docs` use those captures. `make dikciz-search-docs` packages current guides and manuals for offline phone search. The generator targets list their inputs in `make help`.

Without a device, the JVM unit test `toolCatalogueHas345ToolsAndDumpsDiscoveryOnRequest` writes synthetic equivalents when the build passes `-Ddikciz.docsDiscoveryDir=.testing`: run `:app:testDikcizDebugUnitTest` with that property, then the two generator targets. That dump is strictly for offline generator unit-testing; it must never replace the post-install phone capture or close the expected discovery delta. The command generator renders schemas with sorted keys, so regeneration is byte-stable regardless of discovery key order. The live procedure is the [discovery capture runbook](discovery-capture-runbook.md).

The [command reference](command-reference.md), [token reference](token-permissions.md) and packaged search corpus are generated. Edit their source or generator, then regenerate; do not patch generated output.

## Reproducible build

The tsnet-free release build is reproducible: two clean clones
of the same commit, built without `app/libs/tsnetmobile.aar`
and without signing configuration, produce byte-identical
unsigned APKs with no `libgojni.so`. Verify it with:

```bash
scripts/check-reproducible-build.sh
```

Add `--isolated-gradle-home` to give each build its own
Gradle user home, and `--keep` to retain the clones and logs
when the hashes differ. `SOURCE_DATE_EPOCH` is taken from the
commit time. This is the property an F-Droid-style rebuild
needs; an actual F-Droid submission builds on F-Droid servers
under its own rules and is a separate step.

## Releases and upgrades

Pushes and pull requests run Frecency's own test and
documentation workflows (`.github/workflows/frecency-test.yml`
and `frecency-docs.yml`): least rights, no secrets, actions
pinned to commits, and neither workflow holds a signing
key. That is not yet true of every workflow: the legacy
`pipeline.yml` release job still uses signing secrets, so
releases are signed off GitHub and uploaded by hand only
once the D0 tranche removes that job. Merge D0 before
relying on a blanket no-signing-key claim; this section
must not land ahead of D0 as if the removal had already
happened. `make release-apk` verifies the signing
certificate and canonical VERSION. Signing material remains outside tracked
files. See the [changelog](changelog.md) for migration notes
and [update recovery](remote-device-control.md#recover-after-an-apk-update)
for Android background-launch limits.
