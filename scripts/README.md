# Repository scripts

These scripts connect the Dikciz checkout to Android Lab, exercise the control planes, build release artifacts, and maintain the Fossify source boundary. Run them through the root [Makefile](../Makefile), which supplies the tooling image, workspace, package, and device environment. Start with [Contributing](../CONTRIBUTING.md) and `make help`.

## File map

| File | Responsibility |
| --- | --- |
| `install-android-lab.sh` | Fetch the installer from the pinned Android Lab tag and build missing local images after explicit SDK license acceptance. |
| `frecency-lab.sh` | Android Lab extension for storage access, control readiness, smoke tests, clean installs, and shared-emulator pytest. Android Lab supplies its device and Compose functions. |
| `lab-graphics/`, `android-lab-renderer.*` | Optional NVIDIA renderer runtime and reviewed patches for the pinned private emulator. See [rendering](../docs/source-development.md#rendering-and-frame-measurements). |
| `frecency-test-real.sh` | Controller for a separately configured physical phone, including focused acceptance, clean installation, and inspection modes. |
| `frecency-control.py` | WebSocket commands and events, MCP discovery and tools, plain HTTP commands, chunked binary uploads/downloads, screenshots and UI dumps. |
| `test-frecency-automation.py`, `test-frecency-mcp.py` | Protocol probes, assertions, optional mutation checks, and helpers reused by live tests. |
| `frecency-release-apk.sh` | Build the release APK, verify its certificate and `VERSION`, then write the APK and checksum to `dist/`. |
| `frecency-upstream.sh` | Compare, stage, validate, back up, and replace Fossify source through checked overlays. |
| `test-upstream-refresh.sh` | Exercise refresh preservation and overlay contracts against a temporary source tree. |
| `generate-frecency-search.py` | Deterministically package Markdown sections and reviewed aliases for offline search. Make exposes generation, stale-corpus checks and generator tests. |
| `check-search-ranking-parity.mjs` | Extract the HTML widget's JS search scorer and check it against the Kotlin parity corpus (score/tier + ranking cases); `--bench` times the 512-app pool. Run via `make dikciz-search-parity`. |
| `speed-measure.py`, `generate-speed-fixture.py` | Measure hold, button, letter, swipe and Back latency, late frames, cold start and memory over adb, two builds side by side; build the fixture APK that gives an emulator 512 apps. |
| `lint.sh`, `format.sh` | Check or format shell scripts and compile-check Python scripts. |

## Boundaries

The shared test runner validates the checked-in fixture path, waits for both forwarded control planes, runs pytest in the forward service, and restores a clean bundled starter home on normal exit, failure, SIGINT, or SIGTERM. The [test overview](../tests/README.md) explains its isolation rules.

Physical-phone operations use a separate controller and an explicitly selected physical acceptance workflow. They do not restore an older launcher configuration after testing.

The control client reads bearer credentials from `FRECENCY_REMOTE_BEARER_TOKEN` by default (`DIKCIZ_REMOTE_BEARER_TOKEN` is a legacy alias). Keep credentials in ignored local environment files rather than command arguments. Pass `--host` and the device port to connect directly over a private network, or use the host forwarding port for ADB. Run the client on the computer permitted by the network policy, which may differ from the build host. See the [automation-control guide](../docs/automation-control.md#connect-without-usb) for connections and authentication.

The shell-sessions guide documents `http`, `upload` and `download` client commands. `mcp-resources` lists one page of packaged documentation; pass its `nextCursor` through `--cursor` for another. `mcp-read <uri>` reads one section, starting with `frecency://docs/index`. The [resource guide](../docs/mcp-resources.md) owns that workflow. Shell response waits automatically cover the command's `timeoutMilliseconds` plus cleanup and transport time. Pass `timeoutMilliseconds` and `maxOutputBytes` in `--arguments` to override the command defaults. Run `python3 scripts/frecency-control.py --help` for command-specific options.

Fossify replacement requires `DIKCIZ_UPSTREAM_REFRESH=1`, a newer release marker, clean overlay application, and a verified backup. See the [Fossify source map](../.fossify/README.md) and root [source-update instructions](../README.md#fossify-source-updates).

## Example app verification

The [Travel todo tutorial](../docs/todo-app-tutorial.md) uses the packaged app directly. Run `make build`, then `make frecency-test-existing-apk DIKCIZ_TEST_SELECTOR=test_travel_todo` to exercise its backend, GPS arrival and screenshots on the private emulator. The source is ordinary bundled app files, without a separate install script.

## Companion fixtures


generate-frecency-split-fixture.py runs through make frecency-split-fixture after building the configurable provider. The pinned Android Lab aapt2, zipalign and apksigner create a base/config-split pair with a dedicated emulator-only test key. The generated APKs and key stay in ignored build state. They are never release artifacts.

## Reboot recovery

`make frecency-test-reboot` builds the debug APK and uses the repository's Android Lab extension to run a real private-emulator reboot drill. `test-frecency-reboot.py` prepares app state, a binary file and a pending timer, then verifies them after reconnection. The outer lab runner survives the forwarding container restart and restores the starter on exit. Run the target rather than calling its internal phases directly.
