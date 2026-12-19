# Frecency Launcher

## Product direction

Frecency is the owner's programmable launcher: frecency-ranked search,
HTML data widgets with a consented data surface, accessibility and
notification control, bridges, agent cards, and a local automation
core (typed actions, event journal, policy) driven over MCP,
HTTP and WebSocket. It is a personal tool with a deliberately small,
auditable surface.

Removed in 0.53.0 by owner decision and not to be re-added without a
new decision: phone companion (Safety/Places/Trips/Devices/Scan/
Health/Wi-Fi, SOS, journeys/geofences), custom-app runtime, playbooks
and state machines, context modes, sensors/presence/wake, config
sync/NAS backup/update-check/packages-watch, the device/telephony/
SMS/call/health/speech/camera/microphone/Bluetooth/NFC/USB/Wi-Fi-
control tool pile, Android SDK reflection bridge, APK installation,
clipboard tools, visual automation rules, ML Kit and Health Connect
dependencies. The built-in Lua/JavaScript script runtime was removed
in 0.97.0 (owner decision: other apps do event automation better);
background automation belongs in an external app or a remote client.
Automation exists to feed widgets and owner management; anything that
does neither needs explicit justification.

The release APK ships the automation surface; do not put it behind a
debug-only source set, build flag, hidden setting, account, remote
service, or proprietary tool. The `dikciz` flavor is the product
(package `eu.psyb0t.dikciz.launcher`, debug
`eu.psyb0t.dikciz.launcher.debug`). Fossify code in `app/src/main`
is the upstream base and a build check; product code lives in
`app/src/dikciz`. Attribution lives in NOTICE/LICENSE only.

## Names and migration

User-visible naming is Frecency: MCP tools `frecency_*` (190),
resources `frecency://`, `window.frecency`, `frecency-*` events,
`/sdcard/Frecency`, server name `frecency`,
`FRECENCY_REMOTE_BEARER_TOKEN`. Pre-0.53 aliases (`dikciz_*` tool
calls, `dikciz://` reads, `window.dikciz`, `dikciz-*` events, legacy
env var, legacy storage tree) remain accepted. Do not rename the
package, notification channel IDs, keystore aliases, backup magic,
Kotlin class names, the flavor, accessibility view IDs,
`data-dikciz-*` attributes or theme IDs; see README/HARDENING for the
tradeoff. Old backups/configuration must keep loading with removed
sections ignored and unknown grants inert; never destructively
delete shared-storage state during migration.

## Automation control plane

Every released build ships documented, versioned local control
planes: a persistent WebSocket for commands and events, plus
Streamable HTTP MCP for tool calls, sharing one command target and
one actor pipeline (grants, policy, confirmation, rate limits,
audit). Owners may configure a private-network listener or the
embedded tsnet node; the control plane must not bind a LAN or
internet address by default, and remote auth fails closed.

The interface exposes a semantic UI snapshot with stable automation
IDs, scroll containers with offset/extent/range and `scrollTo` by
semantic ID, persistent WebSocket events, configuration
get/replace/seed/reset with undo, app launch, screenshot, UI dump,
diagnostics, shell commands and Android intents, with structured
request IDs, exact errors, bounded request sizes and backpressure.

The real accessibility tree stays useful to TalkBack and UI
Automator. Never turn spoken labels into opaque machine IDs.

Every automation-visible product change updates the protocol
contracts, the command/permission references (regenerate from
discovery), the search corpus, and tests in the same change.
