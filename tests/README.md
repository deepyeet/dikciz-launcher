# Test layout

This directory contains live Android acceptance tests, their data, and external-app fixtures. Local Kotlin tests live separately in the [Dikciz unit test source set](../app/src/testDikciz/README.md). The [contribution guide](../CONTRIBUTING.md) explains how to choose verification.

## File map

| Path | Responsibility |
| --- | --- |
| `search/` | Deterministic corpus generation, preservation of code content and stale-output rejection. Live `test_local_search` scenarios verify real Android SQLite, all bindings and trusted agent access. |
| `conftest.py` | Guard Android Lab device operations, pass their environment, report failures, and collect the log audit last. |
| [Live controls](live_control/README.md) | Pytest scenarios and helpers for real Android UI, persistence, automation, and both control planes. |
| [Fixtures](fixtures/README.md) | Version 4 configuration used as the isolated starting home. |
| [Configurable widget provider](configurable-widget-provider/README.md) | Separate Android app for AppWidget, media-session, notification-action, and accessibility tests. |

## Running tests

`make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_travel_todo` exercises the complete bundled todo reference across transports, task validation, shared custom events, actual emulator GPS with the UI closed, persisted state and location cleanup. It captures the [illustrated tutorial](../docs/todo-app-tutorial.md).

After building, `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_custom_apps` checks complete bundles, transport parity, inherited Android access, read-only enforcement, JS/Lua results, isolated state, archives, event/timer delivery, native app screens/editors and urgent cancellation. Run `DIKCIZ_TEST_SELECTOR=test_custom_app_tasks` for independent task reuse across transports, system Back, rotation, unsaved draft confirmation and import error recovery. Run `DIKCIZ_TEST_SELECTOR=test_sos_warning` separately for SOS regressions. These use the private emulator and fictional SMS recipients. Minified builds can use either selector with `APK` set to the minified artifact.

Run from the repository root through Make. `make dikciz-test` builds the debug APK, resets the shared emulator's Dikciz installation, and runs the live suite. To select a scenario against an already-built APK:

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_native_page_hosts_individual_html_and_provider_widgets
```

SIM number scenarios use `test_sim_numbers_` for direct own-number reads, missing number permission and pagination across transports.

The control-listener scenarios cover Settings validation, legacy records, automatic address and port changes, atomic replacements, unchanged endpoint writes, deletion, malformed addresses, IPv6 bindings, browser Origin rejection and both protocols while Android Settings stays in front:

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_control_ports_
```

The logging scenarios cover native level selection, retention validation and boundaries, Cancel behavior, quiet app launches and target metadata through both protocols:

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_logging_
```

The file scenarios cover all three APIs, binary and private-path transfers, pagination, malformed arguments, write conflicts, bearer/Origin checks, CLI output and Android APK installation with checksum rejection, confirmation and cancellation. Build the [provider fixture](configurable-widget-provider/README.md) before running the APK case.

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_device_files_
```

Shell limit scenarios verify the 30-second default, longer per-command timeouts, client waits across all three APIs, output truncation, larger output budgets and invalid parameters:

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_shell_request_
```

Launcher regression checks cover Android Back events in button and gesture navigation modes, app tasks after Home, state retention in a standard third-party activity, Recent apps resumption and the splash version. Build both APKs, then run against minified Dikciz:

```bash
make gradle GRADLE_TASK=:app:assembleDikcizMinified
make gradle ANDROID_PROJECT=tests/configurable-widget-provider GRADLE_TASK=:app:assembleDebug
make dikciz-test-existing-apk \
  APK=app/build/outputs/apk/dikciz/minified/launcher-16-dikciz-minified.apk \
  DIKCIZ_TEST_SELECTOR=test_launcher_regression_ \
  DIKCIZ_TEST_CONFIGURABLE_PROVIDER_APK=tests/configurable-widget-provider/app/build/outputs/apk/debug/app-debug.apk \
  DIKCIZ_TEST_CONFIGURABLE_PROVIDER_PACKAGE=eu.psyb0t.dikciz.fixture
```

The Back checks verify drawer dismissal through native Back key events in both navigation modes. An edge swipe probe also fails in Android Settings on the private API 36 image, so physical edge gesture recognition needs a separate device check.

Live shell streaming cases cover output before exit, real logcat markers, process-group cancellation and disconnect cleanup, explicit deadlines, nonzero exit status, binary chunks and larger output through WebSocket, MCP SSE and HTTP SSE:

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_shell_streaming_
```

The automation public-file reload scenario also edits scripts while another Android app is in front. Direct private-network reachability still needs a connection check from the intended controlling computer; an emulator forward cannot prove a tailnet policy permits that computer to reach a physical phone.

`make dikciz-test-minified-lua` runs the existing Lua context and failure diagnostics scenarios against `dikcizMinified`, which inherits release optimization and uses the debug signing key and package. Override `DIKCIZ_TEST_SELECTOR` to run another focused scenario against that build. Debug-only platform event fixtures are not included.

For explicit documentation capture, run `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_documentation_screens DIKCIZ_GUIDE_CAPTURE=true` after building the current APK. It captures native management dialogs, provider templates, permission handoffs and cancelled recovery/confirmation scenes under the lab artifact directory's `screen-guide/`. The provider endpoint is a local fixture. Run this only in the private emulator. Inspect the images before copying them into `docs/images/screens/`; never publish a token-copy dialog or an API key. The [screen walkthrough](../docs/screens.md) maps each scene to its user-facing instructions.

The selector must match `test_` followed by letters, digits, or underscores. The runner passes it to pytest's `-k` filter, so a shared name prefix can select several tests. Use `make help` for focused targets that also build required fixture APKs.

`scripts/dikciz-lab.sh` runs pytest in Android Lab's forward service and saves the complete `dikciz-test.log` and JUnit `dikciz-test.xml` alongside screenshots and UI captures in the lab artifact directory. The root [verification overview](../README.md#verification) describes artifact access.

MCP documentation checks walk every discovery page, read every bounded section, validate errors and access gates, exercise CLI reads and run the packaged two-event Lua/HTML recipe on the shared emulator:

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_mcp_resources_
```

The full-access setup scenarios cover the separate Android task, actual permission grant and denial, return from Android Settings, app switching, Recents, rotation, process restoration and shared semantic controls through all three APIs:

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_device_access_screen_
```

Native data checks cover contacts and calendar CRUD, atomic rollback, multi-page queries, validation, shared permission recovery, system reads and Lua/HTML binding. SMS checks exercise no-SIM rejection on the lab image; real carrier callbacks need a separately authorized phone run. JVM tests cover receipt-state aggregation.

```bash
make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_native_data
```

## Isolation

The normal live suite requires the shared emulator and forward-service environment. Direct host pytest does not supply the device operations. `conftest.py` accepts the separate physical controller only when it sets `TEST_REAL=1`; physical acceptance requires an explicitly authorized workflow.

Each test installs the checked-in configuration through `configReplace` and restores the bundled starter home afterward. The outer shell runner also resets the debug installation and public configuration on exit or interruption. Tests must restore Android state they change and remove fixture packages they install.

## Remote permission handoff

`make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_permission_request_` covers explicit permission requests, default suppression, opt-in recovery on all three network transports, strict Boolean and requirement validation, untrusted Origin rejection, notification denial, deduplication and the owner button opening Android permission UI. Tests use only the private emulator.

## Command reference

`make dikciz-command-docs-test` validates full-schema rendering and malformed discovery inputs without a device. The CI `make test-tooling` target includes it. Capture discovery from the intended APK, then use `make dikciz-command-docs` to regenerate the reference.


## Native capability sessions

Focused selectors cover configured JPEG capture and bounded MP4 video (`test_camera_video`), actual frame metadata and validation (`test_camera_controls`), torch callbacks and real Android vibration-service playback/cancellation (`test_feedback_controls`), microphone/playback lifecycle (`test_native_audio_`), provider speech models (`test_speech_models`), requested Wi-Fi scans (`test_wifi_control`) and reconnectable shell sessions (`test_shell_sessions`).

`test_event_replay` exercises real custom/native bus events, filtered cursor pagination, reconnects, long polling, count/byte eviction, oversized-event markers, one-minute expiry, process restart, current notification access and HTML/Lua bindings. Build the provider fixture and pass its APK/package for the notification-revocation case. Replay tests adjust only the private lab's process-owned journal and restore its limits.

Peripheral selectors validate NFC tag selection and unavailable hardware, Bluetooth discovery/GATT deadlines and resource cleanup. Lab results do not prove successful writes to a physical tag, USB device or Bluetooth peer. Those require an explicitly selected device and authorized transaction.

`test_microphone_stream_` covers actual PCM byte/frame accounting, cross-transport replay, hardware ownership, explicit replay loss, pagination/capacity, duration expiry, permission/startup cleanup, background capture and the owner notification Stop action. Use the minified APK override to check release-mode behavior. Physical audio quality and carrier call audio are separate from these emulator checks.

`make dikciz-android-sdk-test` checks generated public SDK contracts, policy validity and deterministic assets. The focused live selector `test_android_sdk` covers typed reads, writes, SDK objects/callbacks, idempotency, pagination and both trusted read-only enforcement layers using mock provider endpoints. See [SDK bridge](../docs/android-sdk.md).

Named-token coverage runs with `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_remote_tokens` after building the debug APK. It covers scope-filtered schemas/search, forced-call denial across three transports, live revocation, session identity, native management and credential storage.

## Operations and UX verification

Live suites test_operations, test_operations_recovery, test_operations_backups, test_operations_media and test_operations_ux exercise persistence, token scopes, quotas, restore validation, capture cleanup and rendered controls across shared bindings. Partial speech uses the configurable external RecognitionService fixture. See [the guide](../docs/operations.md).

## Companion verification

Build the debug APK with the ordinary Gradle Make target. Generate image fixtures only when changing them with make dikciz-vision-fixtures. For split-install tests, build tests/configurable-widget-provider first, then run make dikciz-split-fixture. Generated test keys/APKs remain outside the source distribution.

Run make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_companion for shared discovery, strict validation, pagination, real OCR/QR/PDF processing, safety/journey location effects, native screens, Health Connect/Wi-Fi approval, routine access enforcement and APK installation sets. Provider responses and the vehicle adapter boundary are deterministic mocks; the Android executor, WebViews, package installer and recognition models are real. Real Bluetooth/GATT, USB endpoints and NFC tags need physical hardware verification. Test SMS targets only the isolated emulator fixture address. No physical phone is needed or contacted.

The tests keep operation outcomes distinct from acceptance and clean up their own saved fences/routes, conversations, fixture package and copied files.

Run `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_sos_warning` for real modal backdrops, blocked background taps and Back, countdown visibility and cancellation across HTTP, WebSocket and MCP, foreground-dialog fallback, missed-check-in warnings over another app, large-font rotation and terminal resource cleanup. Fixtures use only the private emulator and a fictional recipient. Speech state verifies Android TTS callbacks; physical audibility remains a device acceptance check.

Run `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_background_javascript` after a current debug build for both language records, cross-language events through HTTP/WebSocket/MCP, strict metadata, bounded JS failures, source reload, screen-off alarms and native JavaScript editing/archive transfer. Tests use only the isolated emulator.

## Complete grant and manual contracts

`make dikciz-permission-docs-test` checks command/grant rendering and malformed discovery. `make dikciz-search-docs-test` requires the JavaScript, Lua, command and token manuals in the packaged corpus. After a debug build, `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_granular_tokens` checks complete discovery, exact action/resource scopes, additive batches, every operation's validation, deferred caller authority, retained-job ownership, larger grant records, generated-manual equality and the rendered searchable picker. `test_remote_tokens` and `test_command_jobs` remain separate regression selectors.

## Assistant library and app recovery

Build the current debug APK, then run `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_assistant_platform`. These scenarios cover SD-card skill/rule discovery and provider-visible instructions, named-agent access and cancellation, app source/state/data/runtime backup, archive validation, old-format preservation, coordinated restore checkpoints and update/process/offline-idle recovery. Mock model endpoints keep ordinary tests independent of paid credentials. Backup confirmation captures portrait, landscape and enlarged-text evidence.

`make dikciz-test-reboot` builds the debug APK and runs a separate two-phase drill across an actual private-emulator reboot. The outer lab runner survives the forwarding container's restart and checks boot identity, JSON state, binary data and pending-timer review without repeating effects. It restores the starter even on failure. The test does not operate a physical phone.


Run `make dikciz-test-existing-apk DIKCIZ_TEST_SELECTOR=test_automation_workbench` for revision-checked library editing, invalid-file repair, scoped/read-only enforcement, intercepted Lua/JavaScript, causal SQLite history, recorded event simulation, paging and native manager/editor layouts. Deterministic provider endpoints test assistant self-authoring without paid API calls. `test_mcp_resources` walks every bounded documentation section.
