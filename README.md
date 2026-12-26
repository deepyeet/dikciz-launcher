# Frecency

Frecency is a programmable Android launcher for one owner: fast
frecency-ranked app search, HTML data widgets, and a local automation
core (typed actions, event journal, policy) that the owner
and their own agents can drive over MCP, HTTP and WebSocket. It is a
personal tool, not a consumer product: the surface is deliberately
small, owner-controlled, and auditable.

Your layout and widget source are plain files. A new install keeps them
in private app storage and asks for no file access. An install that
already used `/sdcard/Frecency/`, or one that adopts that folder, keeps
them there: edit them with any editor and sync them however you like.
Back up either with the built-in encrypted local backup. Connections,
bridges and automation run only while Power mode is on; it is off on a
new install.

## What it does

- **Search first.** Keyboard-aware fuzzy app search (subsequence,
  adjacent-key typos, transpositions, segment initialisms) with
  frecency ranking, search providers, and a frequent-apps dock.
  Exact and prefix matches rank before frecency.
- **HTML data widgets.** Placed widgets are HTML/CSS/JavaScript with a
  consented data surface: agenda, contacts, notifications, device
  status, clock and weather projections render only after the owner
  consents each widget's exact address and source hash. Widgets talk
  to the launcher through `window.frecency` (`window.dikciz` remains
  as an alias) and `frecency-*` events (dual-dispatched with the old
  `dikciz-*` names).
- **Automation core.** HTML widgets subscribe to events (battery,
  charging, screen, connectivity, calendar, contacts, notifications,
  packages, alarms, custom events) while rendered, and remote clients
  dispatch typed actions and read the durable event journal. Every
  command goes through one actor pipeline: grants, policy rules,
  confirmation, rate limits and audit. There is no background script
  runtime (removed in 0.97.0); background automation belongs in an
  external app or a remote client.
- **Accessibility and notifications.** Semantic UI snapshots, tap /
  swipe / text actions, screenshots, notification reading and control,
  and Do Not Disturb, each behind owner-enabled gates. Accessibility
  demand is tiered: idle when nothing subscribes.
- **Bridges.** Termux, Tasker, share targets, Android roles and app
  shortcuts.
- **Agent cards.** Structured home cards an authorized agent can post,
  bounded by owner quiet-hours, priority, expiry and anti-spam policy.
- **Remote control for the owner.** Streamable HTTP MCP plus HTTP /
  WebSocket command planes on loopback, optionally exposed on a
  private network or through an embedded Tailscale (tsnet) node.
  Scoped bearer tokens with per-command grants; token lifecycle
  (expiry warnings, rotation age, dormant-grant reaffirmation) is
  managed on the phone.
- **Shell and files.** Owner shell sessions and bounded file commands
  for managing the launcher itself.

## What it deliberately does not do

Removed in 0.53.0 and not coming back without a new decision: the
phone companion (Safety/Places/Trips/Devices/Scan/Health/Wi-Fi, SOS,
journeys/geofences), custom-app runtime, playbooks and state machines,
context modes (layout profiles remain), sensors/presence/wake,
config sync / NAS backup / update-check / packages-watch, the
device/telephony/SMS/call/health/speech/camera/microphone/Bluetooth/
NFC/USB/Wi-Fi-control tool pile, the Android SDK reflection bridge,
APK installation, clipboard tools, visual automation rules, and the
ML Kit / Health Connect dependencies. Old backups and configuration
still load: removed sections are ignored, unknown grants are inert,
and subscriptions for removed events are dropped with a warning.

## MCP surface

195 tools, listed as `frecency_*`. Pre-0.53 `dikciz_*` names remain
accepted in calls. Documentation resources are listed as
`frecency://docs/...`; `dikciz://` URIs remain readable. The server
name is `frecency`. The control script reads its bearer token from
`FRECENCY_REMOTE_BEARER_TOKEN` (the old `DIKCIZ_REMOTE_BEARER_TOKEN`
is still accepted).

## Storage migration

Shared-storage installs keep their state under `/sdcard/Frecency/`. A pre-0.53 `/sdcard/Dikciz/`
tree is renamed in place when `Frecency` is absent. When both exist,
`Frecency` wins, the conflict is surfaced in automation status
(`storageDirectoryConflict`), and nothing is deleted. When the rename
fails (for example storage access not yet granted), the legacy tree
keeps being read and the rename retries on the next process start.

## Names that intentionally did not change

Killing the Dikciz name stopped where renaming would break the
installed base or churn the codebase for no user benefit:

- Package `eu.psyb0t.dikciz.launcher` (renaming orphans the installed
  app, its data and its Home role).
- Notification channel IDs, keystore aliases, and the backup magic
  `DIKCIZB1` (renaming breaks existing channels, keys and backups).
- Kotlin class names and the `dikciz` product flavor (pure churn;
  the accessibility service class name is part of its component, and
  renaming it resets the owner's accessibility enablement).
- Accessibility view IDs (`dikciz_dock`, `dikciz_agent_cards`),
  `data-dikciz-*` widget attributes, theme IDs (`dikciz-dark`), and
  persisted policy/grant vocabulary for removed commands (accepted
  and inert so old documents validate).

Everything user-visible says Frecency. See
[HARDENING.md](HARDENING.md) for the security model and
[docs/index.md](docs/index.md) for the full documentation.

## Build and sign

The `dikciz` flavor is the product; `VERSION` at the repo root is the
version source. Build the release APK with the Gradle wrapper
(`assembleDikcizRelease`) and sign with the owner's keystore, which
lives outside this repository. Unit tests run with
`testDikcizDebugUnitTest`; the tool-catalogue test can dump MCP
discovery JSON (`-Dfrecency.docsDiscoveryDir=...`) for regenerating
the command and permission references with
`scripts/generate-frecency-command-reference.py` and
`scripts/generate-frecency-permission-reference.py`.

## License and attribution

Frecency is licensed under the GPL; see [LICENSE](LICENSE).
Attribution for the Fossify Launcher base and the Dikciz fork it
descends from lives in [NOTICE](NOTICE) and
[docs/dependency-licenses.md](docs/dependency-licenses.md), not in the
product documentation.
