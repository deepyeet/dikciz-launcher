# Frecency hardening notes

Security model and divergences for the Frecency launcher: an
owner-managed home with fast search, frequent apps, HTML data
widgets and a local automation core, driven by the owner and their
own agents over loopback/Tailscale.

## 0.53.0 cleanup

The upstream weirdness is gone: phone companion (Safety/Places/
Trips/Devices/Scan/Health/Wi-Fi, SOS, journeys/geofences), custom-app
runtime, playbooks/state machines, context modes, sensors/presence/
wake, config sync/NAS/update-check/packages-watch, the device/
telephony/SMS/call/health/speech/camera/microphone/Bluetooth/NFC/
USB/Wi-Fi-control tool pile, Android SDK reflection bridge, APK
installation, clipboard tools, visual automation rules, and the
ML Kit / Health Connect dependencies. MCP tools went 345 -> 189,
listed as `frecency_*` with `dikciz_*` call aliases; resources are
`frecency://` with `dikciz://` read aliases; state moved to
`/sdcard/Frecency` with in-place rename from `/sdcard/Dikciz`,
both-exist conflict surfacing, and legacy read fallback. Nothing on
shared storage is destructively deleted by migration.

Migration safety: old backups restore ignoring removed sections
(`appRuntime`, `apps/` paths); unknown capability/action grants drop
with a warning and are inert; subscriptions for removed events drop
with a warning; legacy lifecycle/token/data-surface document
sections are accepted, ignored, and never written back; persisted
policy vocabulary for removed commands still validates but never
dispatches. Companion-era database kinds, if any remain on device,
are orphaned rather than purged: no export-gated purge was verified
safe, so they stay until a deliberate cleanup.

Names intentionally not renamed (tradeoff): package
`eu.psyb0t.dikciz.launcher`, notification channel IDs, keystore
aliases, backup magic `DIKCIZB1`, Kotlin class names and the
`dikciz` flavor (the accessibility service component name is part
of enablement; renaming resets it), accessibility view IDs,
`data-dikciz-*` attributes and theme IDs. Everything user-visible
says Frecency.

## 0.100.0-0.113.0

- 0.100.0: Tasker config writes (`taskerPut`/`taskerDelete`/
  `taskerImport`, 190 -> 193 tools) behind a separate phone-only
  write gate (default off) plus the bridge gate, a phone-configured
  write-allow prefix (default `MCP_`), pre-write snapshots,
  diff/refusal of out-of-target changes, and readback verification
  (`applied_unverified` is never success); vendored asset v2
  re-adds only `/import` and `/config`. Every write reports
  `persisted: false` (Tasker editor save still owed). MCP
  responses gzip at >= 1 KiB (never SSE); `_fields` projection
  applies after grant/result filtering, so it can only remove
  fields.
- 0.101.0: Tasker write silent-failure fix (no synthesized token
  `Variable`; task puts via `/import`, `sr` synced, `verifyDetail`
  distinguishes rejected readbacks from an unreachable proxy).
- 0.102.0: MCP pause/resume. Disabling remote auth pauses instead
  of revoking: tokens stay intact, every remote caller is refused
  while paused (fail closed, never headerless), resume is
  phone-only and restarts listeners/tsnet, remote pause is
  owner-only, and only clearing authentication still requires
  revoking tokens first.
- 0.103.0: cold-reachability self-heal and manifest narrowing.
  A pure tsnet supervisor retries transient start failures with
  bounded backoff (5s-300s), latches non-transient errors until an
  explicit phone enable/resume/heal, heals dead loopback listeners
  from any tsnet state (respecting the crash-loop degraded guard),
  and detects tailnet-up/MCP-dead split-brain; Activity recreation
  cannot kill the new instance's tsnet node or auth callback
  (identity guards). The MCP tile stays on=true with honest
  degraded detail and a Restart/Pause/Cancel confirm when
  unhealthy, so the pause confirmation is never bypassed. MCP
  accept-thread isolation: bounded worker queue, saturated
  requests get a non-blocking `503 {"error":"mcp_server_busy"}`
  with `Retry-After: 1` from a bounded rejector pool; `serverInfo`
  reports the real build version. Remote-pause audit logs the
  owner actor. Manifest strictly narrows 24 -> 22 merged
  permissions: `SCHEDULE_EXACT_ALARM` removed (automation alarms
  are inexact; the exact-alarm requirement reports unavailable)
  and the Fossify `WRITE_GLOBAL_SETTINGS` leak suppressed with
  `tools:node="remove"`; `DikcizAutomationAlarmReceiver` is
  declared as a non-exported `<receiver>` (it was a misdeclared
  `<activity>` that could never receive its broadcast). No new
  tools, grants, or exported components; 193 tools / 348 registry
  cells unchanged. Built and unit-tested off-device (Gradle
  JVM unit tests, debug APK assembly, merged-manifest and
  discovery regeneration); physical-device acceptance is
  still owed before this release is called proven.
- 0.104.0: MCP performance wave 2, tsnet honesty, widget
  retirement, overlay-permission narrowing. New
  `frecency_batch` tool (193 -> 194 tools, 348 -> 349 registry
  cells, +1 explicit grant `command.batch`, no named-bundle
  widening): 1-16 strictly read-only selector-cell calls,
  pre-checked as a whole before any executes, dispatched
  through the same actor pipeline with per-inner execution
  IDs, aggregate rate accounting, and a 2 MiB response cap.
  `tools/list` gains standard cursor pagination
  (`tools1:<offset>`, 40/page; no cursor still returns the
  full list); actor-filtered resources `frecency://tools/compact`,
  `frecency://tools/{name}` and owner-only
  `frecency://grants/named` derive from the caller's filtered
  catalogue and fail closed without access. `fileList`/
  `fileRead` gain opt-in whole-file SHA-256 (`hash=true`,
  32 MiB per file, 64 files / 64 MiB aggregate per list,
  refused inside `frecency_batch`). The Go tsnet node reports
  honest observable startup stages (`state_dir`,
  `control_plane`, `netmap`, `cert_tls`, `proxy_bind`,
  `running`; no unobservable `derp` stage), a pre-redacted
  log ring behind `tsnetStatus` `includeLogs`/`maxLogLines`
  (secrets redacted in Go before storage; `authURL` stays
  phone-UI-only), and a parseable pre-dispatch
  `503 {"error":"mcp_backend_unreachable"}` on the MCP TLS
  port when the loopback backend is unreachable (the
  WebSocket port still closes raw). Stopping the node now
  tears down established proxy connections, not only the
  listeners. Manifest narrows 22 -> 21 merged permissions:
  `SYSTEM_ALERT_WINDOW` is suppressed with
  `tools:node="remove"` and the dead alert-modal code is
  deleted; the overlay device-access requirement stays in
  the schema and reports unavailable. The retired bundled
  widgets `most-used-apps`, `app-launcher` and `brightness`
  (15 -> 12 packages) are no longer seeded; seeded copies in
  shared storage are never deleted and placed copies stay
  grandfathered and untouched. The starter home is
  `quick-apps` + `frecency-apps`. No new Android
  permissions, no new exported components, no grant-bundle
  widening. Built and unit-tested off-device; physical-device
  acceptance is still owed.
- 0.105.0: process-scoped control-plane runtime, assisted
  Tasker persist, live job tail, Home decomposition, detekt CI.
  Listeners/tsnet move from the Home Activity to
  `DikcizControlPlaneRuntime`: process entry never starts
  sockets/tsnet, Activity recreation detaches the UI delegate
  (identity-guarded) and keeps the planes up only when keepalive
  is enabled, no stop opt-out is latched and Frecency is default
  Home; detached, a strict enumerated headless allowlist runs on
  the application context and every UI command fails fast with
  `launcher_ui_unavailable`. Safe mode and the shared-storage
  gate are owned by the runtime and fail closed.
  `frecency_tasker_persist` (194 -> 195 tools, 349 -> 350
  registry cells, +1 explicit grant `command.taskerPersist`,
  no named-bundle widening) drives a visible, owner-confirmed
  Tasker editor exit: bridge gate + phone-only write gate +
  accessibility second gate connected + unlocked/interactive,
  two-phase confirmation (10 min pending / 120 s approved,
  single-use, actor/command/digest-bound; owner-on-phone calls
  bypass phase 1), unexpected-dialog abort with no clicks, at
  most two Back presses stopping on observed foreground exit,
  success reported as `persisted: "unverified_editor_exit"`.
  It is refused inside jobs, sequences and batches. Job status
  gains a live redacted 8 KiB stdout tail (redaction over a
  10 KiB window before slicing, terminal tail persisted,
  `jobCancel` destroys the registered child process).
  `DikcizHomeActivity` decomposition is mechanical only
  (26,647 -> 15,063 lines; dialogs/handlers extracted verbatim).
  Detekt runs in CI on the frozen baseline; it covers the
  upstream `main` source set only, not the `dikciz` flavor.
  Merged manifest unchanged at 21 permissions / 20 components,
  production provider authorities. No new Android permissions,
  no new exported components, no grant-bundle widening. Built
  and unit-tested off-device; physical-device acceptance is
  still owed for 0.103.0-0.105.0.

- 0.106.0: detekt correctness gate over flavor+tests, NetCheck
  tile, keyboard-aware search ranking. Detekt is an explicit
  allowlist (`buildUponDefaultConfig` off) covering `main` +
  `dikciz` flavor + flavor tests, aimed at correctness,
  performance and AI-edit risk only: no line-length,
  magic-number or complexity-metric rules, and type-resolution
  rules intentionally absent (the plain task has no classpath,
  so they cannot fire; the `System.exit` ban is a grep in the
  discipline script). `scripts/check-detekt-discipline.py`
  enforces a shrink-only upstream-main-only baseline, smallest-
  scope reasoned suppressions for exception rules, and an
  ignored-catch floor ratchet; CI compares the baseline against
  the merge-base and fails closed. Defects fixed under it
  include auth bcrypt resolve-once off the global lock, bounded
  slot-reserved WebSocket accept, `waitFor` polling backoff,
  prepared drawer-search queries, batch frecency aggregates,
  and silent failures made visible; no auth or transport
  weakening. The picker-only `connectivityCheck` (NetCheck)
  tile flips captive-portal endpoints China (google.cn + http
  hicloud fallback) vs rest-of-world (delete-to-stock) through
  the Shizuku shell route only — no `WRITE_SECURE_SETTINGS`,
  read-back-verified, fail-closed, Custom/Unknown tap goes to
  rest-of-world, applies on next network reconnect. Search
  ranking is one keyboard-aware scorer across drawer, native
  categories, search providers and the MCP app catalogue
  (adjacent-key typos, transpositions, segment initialisms;
  package matches exact-subsequence only at a handicap; capped
  frecency prior), so MCP catalogue search admits
  keyboard-typo/initialism matches with no tool schema or
  permission change; the `frecency-apps` JS port's changed
  script hash is grandfathered by activation pins (no
  re-consent tap for placed instances). Merged manifest
  unchanged at 21 permissions / 20 components; 195 tools
  unchanged, no grant-bundle widening. Built and unit-tested
  off-device; physical-device acceptance is still owed for
  0.103.0-0.106.0.

- 0.107.0: config safety net + quarantine (P1 + P1.5) and the
  OD-M11 search-order contract. Bundled library installs move off
  the cold-start load path with per-package quarantine; a
  tree-complete last-good snapshot backs banner fallback and the
  fatal recovery panel; early crash handler and version-aware
  crash-loop guard; backup staged-rename wipe and preview-crash
  P0s fixed fail-closed. One corrupt widget, page or namespace is
  quarantined with raw files preserved byte-for-byte instead of
  bricking the home: discard requires owner plus explicit
  `discardQuarantined:true` and archives first, `layoutApply` and
  backup creation refuse while quarantined, undo pauses, and
  quarantined raw content is redacted on automation surfaces
  (`quarantined` + `quarantineDigest` only). Text search in the
  frecency-apps widget is flat rank order with no dividers
  (grouping is unfiltered/swipe-filter only); the widget-js suite
  is blocking in `make test-tooling` again. Merged manifest
  unchanged at 21 permissions / 20 components; 195 tools
  unchanged, no grant-bundle widening. Built and unit-tested
  off-device; physical-device acceptance is still owed for
  0.93-0.107.0.

- 0.108.0: design tokens / interaction controller / TalkBack
  actions (P2.1). Shared tile metrics with a top-anchored icon
  baseline and invariant rail margin; TalkBack "App actions" /
  "Widget actions" route through the same locked/safe-mode guards
  as touch long-press; accessibility delegates chain instead of
  overwriting. No new Android permissions, components or tools
  (merged manifest unchanged at 21 permissions / 20 components;
  195 tools unchanged, no grant-bundle widening). Built and
  unit-tested off-device; physical-device acceptance is still
  owed for 0.93-0.108.0.

- 0.109.0: unified anchored app popup / shortcuts / work-profile
  targets (P2.2). One popup + Frecency & More sheet on all app
  surfaces incl. HTML `openAppMenu`; work-profile targets keyed
  `pkg/cls#u<serial>` with exact-user launch/shortcut fetch and
  fail-closed serial handling; target-page lock and widget-edit
  lock are separate axes. Bridge schema gains optional
  `userSerial` (x3 shortcut commands) in code and hand-written
  docs; the generated command reference still awaits a fresh
  on-device discovery capture from a 0.109.0 install — owed,
  recorded in backlog/release/runbook, not faked. No new
  Android permissions, components or tools (merged manifest
  unchanged at 21 permissions / 20 components; 195 tools
  unchanged, no grant-bundle widening). Built and unit-tested
  off-device; physical-device acceptance is still owed for
  0.93-0.109.0.
- 0.110.0: contiguous-window typo search channel (P5b Add 5)
  in native search and the HTML frecency-apps scorer
  (parity 100/100, eval JS 104/104 ledger empty), plus C3
  hardening (gap-substitution 1.15/no word-initial, typo
  fallback word length >= 4, fat-finger insertion >= 5
  neighbour-gated, package margin +4). Locked-corpus
  results: desired 400/541, held-out window top-1 0.7264
  vs 0.75 target NOT met (re-locked floor >= 0.7200, E6
  adjudication 2026-12-22), feni permanent KNOWN_FAIL with
  FairEmail installed (69 > Gemini 63), FP_C1 0,
  FP_C1C2 43/22528, C3 0/48, cap violations 0. Starter
  config embedded script re-synced verbatim; activation
  pin recomputed (script 102,674 B, under the 262,144 B
  loader cap). Discovery snapshot (bridge userSerial)
  still owed from a 0.109.0/0.110.0 install, not faked.
  No new Android permissions, components or tools (merged
  manifest unchanged at 21 permissions / 20 components;
  195 tools unchanged, no grant-bundle widening). Built
  and unit-tested off-device; physical-device acceptance
  is still owed for 0.93-0.110.0.
- 0.111.0: P5b Add 6/Add 4 groundwork merged after AN-F1
  (gate 1060/1060, ranking parity 102/102, pure-212
  held-out window top-1 0.7500, FP_C1 0, FP_C1C2 43,
  C3 0/48). Live on shipped rankers: 5-class ordering
  (exact 0 < prefix/user-alias 1 < strong literal 2 <
  catalog 3 < weak literal 4) and 2-slope prior
  compression (R=9..15 -> 8+(R-8)/3, cap <= 12).
  Catalog-alias (852-package curated-seed asset) and
  new-install inputs are inert in shipped surfaces until
  AN-W1 Surface Integration wiring (hard pre-release
  gate); AN-PR1 (F-Droid/Wikidata provenance cross-check
  + independent D-heldout-v2) is also a hard pre-release
  gate — no D-heldout 8/8 claim, the 8 synonym cases are
  Dev cases. Discovery snapshot (bridge userSerial)
  still owed from a 0.109.0-0.111.0 install, not faked.
  No new Android permissions, components or tools (merged
  manifest unchanged at 21 permissions / 20 components;
  195 tools unchanged, no grant-bundle widening). Built
  and unit-tested off-device; physical-device acceptance
  is still owed for 0.93-0.111.0.
- 0.112.0: merge round 1 (B5 tooling/lint, B4 AG1 graph
  engine, B1 Unit A home-return bundle, B8 FQ1/CF1, B2
  AN-W1a alias/new-install wiring; each bundle
  independent-reviewed APPROVE and gated on juju-wsl
  before merge). Live: home return hides the drawer and
  clears Frequent search, rememberLastPage picker
  (default Original), uninstall refreshes all surfaces,
  GigSky generic availability classes (device acceptance
  owed, not claimed fixed on device), Frequent
  label/search overlap fix, category tiny-icon preview,
  catalog aliases + new-install decay in drawer/categories
  search. Alias coverage is limited ("Search also knows
  some everyday words for common apps. Coverage is
  limited."); the sealed alias held-out FAILED 2/10 and
  no alias-recall claim is made; AN-PR1a provenance
  cross-check is required before any public release, and
  the catalog ships off for new users in public v1.0.
  Graph/query-prior engine is merged but inert (no
  surface consumes it yet). Android Lint baseline (258
  entries) is shrink-only. Discovery snapshot (bridge
  userSerial) still owed from a 0.109.0-0.112.0 install,
  not faked; the owner waived the capture wait for this
  release only. No new Android permissions, components
  or tools (merged manifest unchanged at 21 permissions /
  20 components; 195 tools unchanged, no grant-bundle
  widening). Built and unit-tested off-device;
  physical-device acceptance is still owed for
  0.93-0.112.0.
- 0.113.0: B3 taskbar + why-labels (TB1/SG0/FB1/RP1/
  SURF-T) and LAT1 search latency, each
  independent-reviewed APPROVE and gated on juju-wsl
  before merge. The taskbar is live in the `recents`
  dock mode only (slot-stable recents, two smart picks,
  pinned anchor, scrolling overflow); other dock modes
  are unchanged and are the rollback. The why-label
  reason line is shown by default with no switch until
  SURF-CFG; another dock mode removes it. Without Usage
  access, signals come from the Frecency launch log.
  LAT1 is bit-exact (golden-hash equality vs the
  unmodified base, locked metrics and parity 102
  unchanged; latency class 698 -> 228us
  median-of-medians); no score, order or admission
  change. Discovery snapshot (bridge userSerial) still
  owed from a 0.109.0-0.113.0 install, not faked; the
  owner waived the capture wait again for this release
  only (2026-12-24 11:25 HKT) and the reminder stays at
  the top of the backlog. No new Android permissions,
  components or tools (merged manifest unchanged at 21
  permissions / 20 components; 195 tools unchanged, no
  grant-bundle widening). Built and unit-tested
  off-device; physical-device acceptance is still owed
  for 0.93-0.113.0.

## Auth and listeners
- Remote auth fails closed: no password configured, or auth disabled, means
  no remote owner access. Headerless requests are never owner.
- `remote-auth.json` and `ports.json` live in private app storage
  (`filesDir/control/`), migrated once from shared `/sdcard/Frecency/control/`.
- Non-loopback binds are refused (forced to 127.0.0.1) until owner
  authentication is configured and enabled.

## Permissions and components
- Merged manifest: 21 permissions (22 before 0.104.0, 24 before
  0.103.0; see above).
  Kept: all-files storage, internet, network state, notification
  policy, foreground service (dataSync/specialUse), notifications,
  usage stats, battery-optimization exemption,
  query-all-packages, package deletion requests, calendar/contacts
  reads, legacy storage, and the Termux/Shizuku/Tasker bridge
  permissions. `SCHEDULE_EXACT_ALARM` is not declared.
- Removed: SMS, contacts, calendar, call log, phone, location (incl.
  background), camera, microphone, bluetooth, NFC, health connect, media,
  body sensors, activity recognition, write-settings, install-packages.
  Dependent features report `permission_required` or, for device-access
  requirements, `unavailable`/`not_declared_in_build`.
- Accessibility, notification-listener, device-admin and SMS-receiver
  components are not declared.
- `allowBackup=false`. Cleartext traffic only to localhost/127.0.0.1 via
  network security config; AI providers must use HTTPS.

## Classification, actors, activation (T1a)
- Every command is classified by cell `(commandType, selectorPredicate)`:
  a total disjoint partition over all 242 command types (578 cells with
  the local `customAppMotion`/`customAppLog` cells), each with a bucket
  (data read/write split by resource domain, no umbrella grant), script
  bucket grant, HTML-widget and custom-app verdicts, safe-mode status,
  honest readOnly, result/schema filter class and policy family. The 17
  automation actions have the same treatment. Unknown types and invalid
  selectors deny non-owner actors. The old sensitive-command denylist is
  gone.
- One actor pipeline for every entry point: ownerUi (enumerated phone
  surfaces), ownerToken, scopedToken, script, htmlWidget, customApp,
  rule, gesture, job/playbook (originating actor propagated, inner
  command re-checked at execution), bridge, externalFile, system.
  `access == null` no longer means unrestricted local authority; a tap
  on placed content is not owner authorisation for a script-chosen
  action (`dispatchDirectActions` runs as `htmlWidget:<address>`).
  Custom-app motion/log/native/file shortcuts are classified cells
  bound to the app's own id. Safe mode is a registry property:
  content-bearing reads no longer join via `readOnly=true`; recovery
  commands (configReplace/Seed/Validate, reset, restart, handoff) stay.
- Script grants are bucket grants: `commandShell/Install/Tokens/Config/
  Launcher` (existing) plus `commandUiControl`, `commandDeviceControl`,
  `commandComms`, `commandAudit`, `commandWrapper`, `commandAutomation`,
  `commandBackup`, `commandCustomApps`, `commandIntent`, `commandApps`,
  `commandClipboard`, `commandDataRead.<domain>` and
  `commandDataWrite.<domain>` (contacts, calendar, sms, callLog, media,
  files, health, location, notifications, usage, searchOwner,
  appInventory, deviceTelemetry). Scripts deny outside their grants
  until the owner adds the named bucket grant to the policy; visual
  rules save with `commandDeviceControl`. HTML widgets keep only the
  allowlisted projection cells (app catalogue/icon, device state/info,
  launch, selectPage, own state/DOM patch, docs search, narrow
  activity VIEW intent (http/https data only; settings actions, custom
  schemes and broadcasts denied), speech inventories, torch/vibration
  status, systemSetting
  get); custom apps add own-scope state/schedule/alert/event/motion/log
  and own sensor streams. Everything else denies immediately. The
  appInventory/deviceTelemetry widget/custom cells are the intended
  carve-out (app list/icons, device status); `DATA_READ.usage`
  (foreground time) is not carved out: `appCatalogue sort=foreground`
  denies widget/custom, and actors without usage authority get null
  `foregroundMilliseconds` in label-sorted catalogues too.
- Notification redeem is bound to the redeeming actor: scripts consume
  action tokens only for packages in `notificationActionPackages`, live
  tokens are stripped from metadata-only event delivery and from the
  durable event journal, and `mediaControl` is bound to
  `mediaSessionPackages` (empty allows no package).
- Token attenuation: a token delegates only authority it holds, proven
  by probing `permits()` over the cell corpus (bundles are never
  expanded) plus catalogue-visibility and result/schema filter-facet
  subsetting per cell, so `sms.send` cannot delegate `command.simList`
  phone-number exposure; `owner` is ungrantable by non-owners;
  self-update never
  widens. `smsAddresses` empty means unrestricted, so a restricted
  parent's child must carry a non-empty subset (checked on create and
  every update). Lineage is private (`filesDir/control/token-lineage.json`,
  never in backup/sync): pre-existing tokens are stamped owner-created
  at upgrade, creation is ordered prepared -> record -> committed, and
  missing-lineage holders fail closed for administering others (self
  rotate/revoke still work). Stored enabled is not effective-enabled:
  parent disable/narrowing/revocation effectively disables descendants
  with a reason in token list metadata; an owner update beyond the
  parent adopts (re-parents). Siblings share one aggregate cap: the
  shared set is the whole subtree of the nearest finite ancestor.
  Non-owner rotate is self-only (ancestor rotate would impersonate the
  descendant); revoke/disable of descendants remains.
- Activation pins are private (`filesDir/control/activation-pins.json`,
  excluded from backup/sync/undo): canonical hashes over whole units
  (script+policy+subscriptions+flags+rule definition, HTML widget
  source+subscriptions, script-dashboard, custom app bundle). Any
  component change deactivates; content is preserved. Saving
  configuration never pins, and a null/unknown actor never activates:
  pinning happens only through explicit owner actions naming units —
  `resourceControl target=activation` with exact unit keys (ownerUi/
  ownerToken only, unknown keys fail the request), owner rule save or
  widget insert or custom-app install/enable/open (that unit only),
  restore with `activateAutomation=true` under an owner actor (denied
  pre-restore for anyone else). Grandfathering is bundled-only (widget
  source still equal to an APK library package with no subscriptions
  beyond packageChanged, inert dashboard). Inactive HTML widgets
  render a placeholder and their JavaScript never runs.
  `automationStatus`/`resourceUsage` list `inactiveUnits` with
  `inactiveUnitDetails` diff summaries (new/changed, changed
  components); Operations > Resources offers per-unit activation.
  Widget/custom event delivery strips content fields and notification
  action tokens (no content consent); a widget's JS context exposes
  other widgets as metadata only, and DOM storage is disabled on the
  shared origin. Downgrading ignores pins
  (residual risk); on re-upgrade unchanged units still match, units
  changed while downgraded are inactive, and tokens created while
  downgraded hit the missing-lineage fail-closed rule. New script
  bucket grants in a saved policy are rejected by older builds' strict
  parser, so remove them before downgrading.
- Grant-expansion and manifest snapshots (`tests/security/snapshot.json`,
  `tests/security/merged-manifest.json`,
  `scripts/generate-security-snapshot.py`) fail CI on widening —
  including new cells, components, enum values, schema
  properties/bounds/defaults/required changes, explicit `command.*`
  grants, result-field allowlists, filter-class changes, event types
  or content rules, BASE_TOOLS, permissions or exported components —
  without a reviewed snapshot regeneration. The merged-manifest
  snapshot is produced from a built APK via aapt2
  (`--write-merged`/`--check-merged`). Dikciz JVM unit tests
  (`testDikcizDebugUnitTest`) run in `make app-test` and CI
  `test-tooling`.
- Device-access reporting is honest about the stripped manifest:
  requirements whose permission or component is not declared in this
  build report `unavailable` with reason `not_declared_in_build` instead
  of `needsSetup`, and no setup prompt is offered for them. Only
  `needsSetup` requirements can be requested.
- Phone-only by design, no MCP/remote command: setting, replacing or
  clearing the owner password, and writing control-port configuration
  (listen address/ports). Remote clients can read auth/port status and
  enable/disable authentication with an owner credential, but the
  password itself and the listener endpoints change only on the phone
  (Settings > Automation). Do not add remote write paths for either.
  Taps, long presses and typed text are refused too: for every
  caller on the password fields, Set password, Clear password and
  its confirmation, and the listen address; on the access-token and
  ports pages for every caller without an owner credential. Those
  pages are security dialogs, so accessibility-service actions and
  gestures inside them are refused. A shortcut tile that would open
  an access switch asks first, and the answer needs a finger.
- Shell `root` defaults to false everywhere.
- HTML widgets: restrictive CSP (`connect-src 'none'`, no remote
  subresources) plus `shouldInterceptRequest` blocking non-local http(s).
  Widgets that fetched remote data (e.g. weather) no longer work.
- Token grant bundles `launcher.read` / `launcher.edit` cover launcher
  discovery and structure edits only. Entering safe mode needs the
  explicit `launcher.safeMode` grant; leaving it (plain restart) needs
  explicit `command.restart`. Neither is implied by `launcher.edit`.
- Safe-mode recovery: `configReplace`/`configSeed` in safe mode are
  save-only, strictly validated and atomically written, but nothing
  from the document is rendered, synced or executed until a normal
  restart.

## Foundations (T1b)
- Capabilities (`capabilities`, explicit `command.capabilities` only —
  never a baseline tool, in no bundle) is built from a per-actor field
  allowlist, not by deleting fields from an owner document. Scoped
  callers see only their own caller block, callable features/tools and
  their own keep-awake leases; transports, bridges, limits beyond own
  rate/expiry, audit/denial counters and other actors are owner-only.
- State snapshot/diff (`stateSnapshot`/`stateDiff`,
  `DATA_READ.state`/`commandDataRead.state`): sections are filtered
  against the caller's underlying grants at capture and again at read
  (revocation shrinks stored views), snapshots are actor-bound
  (another actor's ID is not-found), capped at 64 snapshots / 256 KiB /
  24 h, and diffs are capped (200 changes, depth 8, 64 KiB encoded).
  Notification sections carry counts only; foreground package needs
  usage authority.
- Config revisions are canonical-JSON SHA-256 (sorted keys by code
  point, number normalisation; canonical form is over the parsed
  document, and `org.json` ingress collapses duplicate keys
  last-wins before hashing, so revisions do not prove the source
  text was duplicate-free): structural
  revision strips script/widget runtime state and selected page, full
  revision includes them. `configDiff` matches pages/widgets/scripts
  by stable ID and redacts source to hashes unless the caller holds
  config authority and asks.
- Audit: separate private DB (`dikciz-audit.db`, operations DB stays
  v2 for downgrade). Argument digests are HMAC-SHA256 over an
  allowlist-inverted projection — free text, passphrases, tokens,
  bodies, shell text and file data are excluded by construction.
  Finalised rows form an HMAC hash chain; pruning is prefix-only with
  a signed checkpoint in the same transaction. `authorizedBy` records
  the deterministic granting rule (explicit > bundle > base, owner).
  Authenticated denials coalesce per actor/type/code/minute into
  chained summaries plus live aggregates; unauthenticated attempts
  only increment per-transport counters and never chain. Keys are
  generated on device, wrapped with an Android Keystore AES-GCM key
  when available (private-file fallback is reported, not hidden);
  `activityConfigure` (owner-only in handler) sets retention
  (default 7 days / 10000) and rotates digest epochs.
- Undo journal: every structural configuration save is journal-first
  two-phase (pre-image fsynced before the tree write), with startup
  crash recovery (committed/aborted/restore-pre-image) and a recovery
  notice. Pre-images are structural documents, gzip-capped at 2 MiB;
  refusal is `undo_unavailable` unless the owner passes
  `allowWithoutUndo`. Eviction is per-actor partitioned (owner 40,
  placed/external/system/each token 10; 100 entries / 32 MiB global,
  non-owner evicted first) so flooding cannot erase owner history.
  `undoApply` requires confirm plus mandatory
  `expectedCurrentRevision` CAS, is itself journaled (redoable), and
  privilege-touching rollbacks (scripts/automation/unknown namespaces)
  need owner or config authority. Undo scope is the configuration
  document only: runtime state resets, provider bindings, assets,
  activations and security policy are reported, never silently
  claimed restored. Existing structural commands accept optional CAS;
  making it mandatory there is a separate breaking-change decision.
- Presence/wake (`presenceGet` `DATA_READ.presence`, `wake`/
  `keepAwake`/`keepAwakeRelease` `DEVICE_CONTROL.wake`/
  `commandWake`): in-hand is an on-demand heuristic with reported
  confidence, never certainty, and no always-on sensor monitoring.
  Wake is rate-limited (6/min); keep-awake leases are bounded
  (1800 s, 4 per actor, 16 global), visibly notified, actor-filtered,
  and never resurrect after process death. No new Android
  permissions; merged total stays 21.
- No new token bundles and no silent bundle expansion: all twelve
  T1b commands are explicit `command.*` grants (config diff/undo ride
  the existing CONFIG bucket, activityConfigure the AUDIT bucket).

## Launcher depth II (T4, 0.44.0)
- One new declared permission: `ACCESS_NOTIFICATION_POLICY` (merged
  total 21 -> 22). Justification: DND read/set is otherwise impossible
  for the owner to enable at all. It is special access, granted and
  revoked by the owner in Android Settings, default ungranted, and
  grants no notification-content access; the notification listener
  remains undeclared, as do contacts, location, accessibility,
  device-admin and SMS surfaces. `dndSet` is explicit-grant only and
  reports `permission_required` with the Settings recovery action
  while ungranted.
- Search custom actions, file roots and the web template, context-mode
  DND pins and runtime state are private `filesDir/control/` state,
  never public config; corrupt stores fail closed. Custom search
  intents are allowlisted (no component/extras, no content/file data).
  Contacts and location/SSID triggers report unavailable rather than
  adding contacts/location permissions.
- T4 grants are new IDs only (`launcher.read.v4`, `launcher.edit.v5`,
  `device.read.v2`, `events.read.v3`, dedicated script buckets);
  search query/execute and DND set are explicit-grant only. Existing
  bundles, feed epochs and script grants gain nothing.
- T4 review hardening (0.44.1, no new commands/permissions, merged
  total stays 22): `launcher.edit.v5` cannot reach DND or search
  execution — mode DND pinning, `toggleDnd` gesture authoring and
  mode DND application require owner/explicit `command.dndSet`/
  `commandDnd`; private search-state writes require update plus
  execute authority. Script buckets split
  (`commandSearchProviders.update`/`.query`/`.execute`,
  `commandDnd` vs `commandDnd.read`; the single search bucket is
  retired). Custom search actions are a closed VIEW/DIAL/SENDTO
  allowlist with per-scheme data shapes and anti-spoof destination
  labels. Manual mode deactivation holds the 240-minute override,
  theme restores, and chained switches preserve the pre-mode
  profile/theme. Dry-run profile/mode cells are safe-mode allowed
  (read-only), aligning registry with docs; the security snapshot
  records these cell changes as the reviewed G1 record.

## Policy core (T5, 0.45.0; review fixes 0.45.1, 0.45.2)
- Owner-authored declarative rules, restrict-only and fail-closed,
  evaluated in the actor pipeline after grant checks on every entry
  point (nested/wrapper inner commands and automation actions
  included). No effect grants or widens; no code/regex/arithmetic;
  closed vocabularies, bounded rules, lazy server-side context,
  unknown context fails closed for deny/require and allow gates.
- Authoring is owner-only and non-delegable: explicit
  `command.policy*` grants and the `commandPolicy` script bucket are
  inert (a scoped holder rewriting policy could unrestrict itself);
  confirmation and emergency disable are phone-UI only. Protected
  recovery commands always remain available to the owner and cannot
  be targeted for owner actors at authoring.
- Policy state is private `filesDir/control/` state, excluded from
  backup/sync/undo and the public config document. Corrupt stored
  rules deny (degraded, surfaced in capabilities and the phone UI);
  an unreadable document with no last-good denies mutating calls
  except owner UI/protected recovery. Confirmations and dry-run
  bindings are HMAC-bound to actor + canonical arguments (+ policy /
  config revision), single-use where applicable, short-lived.
  Denials audit with coalescing. No new Android permissions; merged
  total stays 22. Downgrade note: older builds enforce no policy.
- Review hardening (0.45.1): policy dialog controls are
  real-owner-touch only (semantic/accessibility/coordinate refusal
  for every actor, stale views deregistered); `filesDir/control/`
  and `filesDir/state-snapshots/` are refused by file commands;
  pre-checks create pending confirmations without claiming, the
  single execution check claims rate/approval atomically under the
  policy lock and same-call re-checks recognise the claim; policy
  attaches in Application.onCreate and fails closed unattached;
  rate/binding/caps key on the effective actor and simulate
  dry-run recording cannot pre-satisfy another actor; safe-mode
  runtime state reaches policy context (unknown fails closed);
  applied mode/profile targets are policy-checked (fresh trigger
  target inside the lock, target selectors, action bindings).
- Claim identity (0.45.2): a server-generated execution identity is
  minted at each dispatch entry and threaded through the command
  object and audit frame to every re-check; claim identity is never
  derived from the client `requestId`, so replaying a requestId and
  arguments is a new dispatch that claims a new rate slot / approval
  (inner-operation identities derive from the outer server identity).
  `policySimulate recordDryRun` refuses on a deny: recording requires
  a non-empty unmet set of only `dryRunFirst` (or an allowed call)
  and no deny — an empty unmet set does not vacuously qualify.

## Bridges (T6, 0.46.0; review fixes 0.46.1, 0.46.2, 0.46.3)
- Superseded in part by 0.98.0 (Tasker general bridge): the
  Tasker per-task allowlist, HMAC secret/rotation, replay
  nonces, Locale plugin mappings and inbound events below are
  removed, with their exported components; the phone-only gate
  is the control and `taskerRun` runs any named task for
  explicit-grant callers. Old state loads with facade fields
  dropped and secrets never re-saved. No new permission.
- 0.99.0 (Tasker read-only proxy, tranche T-B): vendored
  modified MIT tasker-mcp project (`third_party/tasker-mcp/`,
  pinned e45e576e; AllowRemote bypass and emulator token-file
  write stripped, mutating routes 405 phone-side, version
  `1-frecency-ro1`). Frecency dials hardcoded 127.0.0.1:1821
  only, gate checked before any socket, explicit
  `command.taskerList/Get/Export` grants in no bundle, token
  paired/rotated/forgotten phone-only and stored privately,
  redacted from all returned/stored XML, strict XML parse
  (DOCTYPE refused, caps). Accepted residuals, stated in
  status/settings/docs: Tasker's socket is wildcard-bound
  with dispatcher-enforced loopback (LAN gets 403), gate off
  does not close the port (disable the TaskerMCP HTTP profile
  in Tasker), the token is a Tasker global, and each read
  leaves the full config in shared storage unless
  delete-after-read succeeds (`sharedBackupFile` reports).
  No new permission.
- 0.100.0 (Tasker config writes, tranche T-C; MCP P-2/P-3):
  asset v2 (`1-frecency-rw1`) re-adds only `/import` and
  `/config` phone-side; other mutating routes still 405.
  Frecency writes require bridge gate + separate phone-only
  write gate (default off) + explicit
  `command.taskerPut/Delete/Import` grants (no bundle, not
  safe-mode), all before any socket. Put/delete are confined
  to the phone-configured name prefix (default `MCP_`, empty
  disables) by fresh-vs-proposed diff; import requires
  snapshot-sha confirmation; anonymous/duplicate entities
  refuse; pre-write snapshots kept (last 10); token restored
  into proposed configs, never redacted placeholder; audit
  names/sha only, never XML. Residual: phone-side there is
  no read/write split, so a leaked token plus loopback reach
  can write config through `/config` regardless of
  Frecency's gates; writes are `persisted: false` until
  saved in the Tasker editor. MCP: gzip only on explicit
  Accept-Encoding, `_fields` projection after grant/result
  filtering (removal only), session eviction never touches
  recently active sessions. No new permission.
- Two new declared permissions (merged total 22 -> 24):
  `com.termux.permission.RUN_COMMAND` and
  `net.dinglisch.android.tasker.PERMISSION_RUN_TASKS`. Both are
  defined by the target app, default ungranted, and inert until
  the owner enables the bridge on the phone and grants them in
  Android Settings. Justification: Termux's RUN_COMMAND intent
  and Tasker's external access cannot function without the
  declarations; no other bridge needs a permission. No contacts,
  location, accessibility, notification-listener or device-admin
  surface is added.
- Bridge state (enablement, allowlists, destinations, Tasker
  secret, plugin mappings, replay nonces) is private
  `filesDir/control/` state, excluded from backup/sync/undo and
  public config; corrupt state fails closed to all-disabled.
  Enabling bumps a dormant-grant epoch: pre-existing scoped and
  script/rule holders are suspended until owner reaffirmation on
  the phone. Bridge admin, own-shortcut publishing and the share
  inbox are owner-only (explicit grants and the
  `commandBridges`/`commandShareInbox` buckets inert);
  enable/disable, secret rotation, plugin revocation,
  reaffirmation and reset are phone-only owner-UI acts.
- Termux runs are argv-only under allowlisted roots (no shell
  form, no env map), explicit-grant only, results token-bound
  exactly-once through a non-exported receiver. Tasker runs are
  allowlist-bound for every actor and report submitted, never
  delivered; inbound is HMAC-SHA256 with timestamp/nonce replay
  checks or owner-enrolled Locale plugin mappings, rate-limited,
  enqueueing custom events with no command authority. Muse
  integration probes exported handlers at runtime and invents no
  API/deep link; card/search authoring requires museOpen
  authority. Share routing is destination-allowlisted for scoped
  callers, copies through a non-exported FileProvider (inbox/
  outbox paths only), never forwards sender grants, and bounds
  received shares (64 KiB text, 8 streams, 32 MiB/item, 128 MiB
  quota, 24 h TTL, ask-first, streams never auto-forward).
  `intentTyped` is its own explicit grant with closed flags and
  no URI-grant forwarding. New bundles are new IDs only
  (`apps.read.v4`, `apps.launch.v2`); existing bundles, epochs
  and script grants gain nothing. Widgets/custom apps are denied
  every bridge cell.
- T6 review fixes (0.46.1): shareSend refuses Frecency's own
  content authorities and the share-inbox index lives outside the
  FileProvider root; Locale enrolment requires Tasker as the
  calling package (shown to the owner) with enabled/corrupt/cap
  rechecked at confirm; exported receivers persist nothing before
  enabled/auth/accepted-rate checks, counters are in-memory, and
  pre-auth/accepted rate budgets are separate per surface; shared
  streams grant via ClipData and forwarded copies are retained
  for the 24 h TTL under outbox quota; dormant suspension checks
  the full delegation lineage with exact script/rule holder
  enumeration and phone reaffirmation; phone-only transitions and
  revision CAS revalidate inside the update, security-dialog
  buttons arm after a visible delay, and security dialogs never
  auto-open from unauthenticated extras (one-time handoff tokens
  for notification/device-access). Share copying is off-main and
  status commands require the bridge gate.
- T6 re-review fixes (0.46.2): own-authority checks use the host
  after the last `@` with percent-decoding first (`0@`/`%40`
  spellings refused in shareSend, at copy time, and on share
  receive); rule holders enumerate/gate as their runtime
  `script:<id>` (legacy `rule:<id>` reaffirmations honoured);
  handoff tokens burn only on a hash match with a synchronous
  commit; exported entry points recheck enabled/corrupt/mapping
  state inside the update and before enqueue/store, and no-op
  updates persist nothing; outbox quota is reserved atomically
  under a lock and partial/unsubmitted copies are deleted.
- shareSend cleanup wrap (0.46.3): one try covers copy, intent
  build, destination verify/route and start, deleting copies on
  any failure; verify/route no longer sit between two cleanup
  blocks where a refused destination leaked retained copies.

## Privileged bridges (T7, 0.47.0; Shizuku facade removed 0.52.0; shell bridge revived 0.93.0)
- Shizuku was removed entirely in 0.52.0 (facade, enrolment,
  permission, provider, dependencies). In 0.93.0 the owner
  directed its revival scoped differently: pure shell-uid
  (ADB) access, no per-target enrolment and no operation
  facade. The `moe.shizuku.manager.permission.API_V23`
  declaration, `<queries>` entry, Shizuku provider and pinned
  checksum-verified `dev.rikka.shizuku:api`+`:provider`
  13.1.5 dependencies return (merged permission total
  22 -> 24 together with the restored
  `REQUEST_DELETE_PACKAGES`, below). The only capability is
  `shell` with `backend=shizuku` plus force-stop preference.
  Gates, all required and re-observed per call: phone-only
  owner gate (default off; stored under a new `shizukuGate`
  key so a legacy T7 enabled flag can never revive it;
  enabling bumps the dormant epoch, suspending pre-existing
  shell/appAction holders until phone reaffirmation), Shizuku
  server running, owner grant in the Shizuku prompt, and
  server uid exactly 2000 — a root-mode server is refused,
  never silently upgraded. An ADB-started server dies on
  reboot; not-running is reported plainly, never cached as
  ready. Runs are capped (120 s, 256 KiB) and plainly
  destructive package/device commands (pm uninstall/clear,
  reboot, factory reset, rm -rf /, mkfs, raw block writes)
  are refused by name — an accident floor, not a sandbox;
  grant/gate/audit is the control. The dock Shizuku tile is
  the local kill switch and re-enable path, independent of
  MCP; long-press opens the Shizuku manager. No fallback to
  app/root shell when the bridge is not ready.
- Uninstall (0.93.0): `REQUEST_DELETE_PACKAGES` is declared
  again. The dikciz flavor previously stripped it while the
  uninstall paths fired `ACTION_DELETE`, so Android never
  showed its confirmation and uninstall silently did nothing
  behind a success toast. The permission only lets Android
  present its own owner confirmation; silent uninstall stays
  impossible. Outcome honesty: dispatch reports
  `uninstall_confirmation_requested` (not a success), and
  removal is reported from observation — package gone within
  120 s, else still-installed (cancelled or dialog never
  shown, indistinguishable and stated as such).
- Re-declared components, each default-off in Android Settings
  plus a second phone-only gate for remote/script actors:
  accessibility service (exported with
  `BIND_ACCESSIBILITY_SERVICE`, demand-tiered window events —
  idle by default, see Performance below — view-id retrieval,
  content/gesture/screenshot, key-event filtering explicitly
  off; interactive-window retrieval dropped in 0.51.0, it had
  no consumer) and notification listener
  (exported with `BIND_NOTIFICATION_LISTENER_SERVICE`).
  Justification: gesture/global-action automation and
  notification triage have no other Android mechanism; the
  second gate means Android enablement alone never exposes them
  remotely, and enabling the gate suspends pre-existing holders
  (dormant grants, lineage-checked). Direct owner-UI touch
  remains the local recovery surface.
- Notification policy: metadata by default for every app and
  the default cannot be widened; full/hidden and reply/action/
  media allowlists are per-app phone-only opt-ins. Events,
  journal and audit are metadata-only (no title/text/tokens)
  even for full-mode apps; tokens mint only in authorised list
  projections, bound to actor/package/key/index/title-hash/
  policy-epoch/purpose, single-use, rechecked on redeem.
  No OTP-redaction claim; retention is active notifications
  only.
- Privileged state is private `filesDir/control/` state,
  excluded from backup/sync/undo/public config; corrupt state
  fails closed to all-gates-off. Every mutation is phone-only
  owner-UI; `privilegedUpdate` refuses owner tokens too.
  Downgrade residual: older builds ignore the state and do not
  declare the components; re-upgrade finds epochs intact.
  Gate+dormant state is rechecked at delivery/read time, not
  only at admission: accessibility window events, image streams
  (actor-bound), state-snapshot notifications/foreground and
  retained event replay all collapse or withhold when the gate
  closes, the holder is dormant, or the package is
  hidden/policy-hidden; hidden notification mode trumps
  media-allowed, and track duration is media content, never
  metadata.

## Data surface (T8, 0.48.0; review fixes 0.48.1)
- Two new declared permissions (merged total 25 -> 27 at T8; 26 after the 0.52.0 Shizuku removal):
  `READ_CALENDAR` and `READ_CONTACTS`, runtime permissions,
  default ungranted. Justification: agenda/contacts projections
  and enrolled content reads have no other Android mechanism.
  No write/SMS/call-log/media/location/activity-recognition
  permission returns; provider writes stay impossible at the
  Android layer. Permission alone enables nothing: each domain
  needs phone-only owner enrolment (read/write separate,
  default off) checked before Android permission in
  contentQuery/write/batch, calendar/contacts observers and
  contacts search.
- Projections are field-allowlisted per kind (agenda title/time/
  location capped; contacts name/starred/hasPhone, never
  numbers/emails; frecency labels only, hidden excluded;
  notifications policy-filtered without action tokens). Placed
  widgets need per-widget consent bound to address + source
  hash + fields version; source edits suspend, copies inherit
  nothing; custom apps denied. Administration is owner-only
  and non-delegable (explicit grants and the
  `commandDataSurfaceAdmin` script bucket are inert);
  enrolment/consent/roots/reset are phone-only, owner token
  refused.
- File index: explicit bounded roots only (whole-storage,
  `/sdcard/Frecency` either spelling, protected/credential paths
  refused at enrolment and walk), metadata only (contents
  never opened), hidden/symlink/protected children pruned with
  counts, canonical containment rechecked per child, depth/
  visited/time/file caps with per-root truncation reporting,
  all-roots-fail keeps the previous index, disable deletes the
  stored index. Removing a root purges its entries/reports in
  the update transaction; any configuration change invalidates
  the stored index revision and search/entry read stay gated
  shut until a rebuild against exactly the current
  configuration; a rebuild rechecks the configuration under
  the state lock before saving, so disable/root-removal/reset
  during the walk discards the stale result. Search
  `collection:"files"` is its own cell under new
  `files.read.v2` only; `search.read`/`files.read`/explicit
  search grants do not gain it (including via
  `searchCollections` existence/count) and it gains no owner
  collections; `searchIndex` refuses it as reserved.
- Sensor triggers: hysteresis enter/exit thresholds, cooldown,
  baseline without event, coarsened value bands only (raw
  readings never dispatched/journaled for trigger-only
  registrations), permission-free light/proximity/motion, step
  definable but never arms (ACTIVITY_RECOGNITION undeclared).
  Sensors register only while a script/rule `sensorTrigger`
  subscriber exists (new `sensorTriggers` capability; existing
  `sensors` policies gain nothing; placed widgets/custom apps
  neither arm nor receive), slow sampling with batching
  latency.
  Remote rule authoring on `sensorTrigger` requires new
  `sensors.read.v2`. The event is treated as legacy
  sensor-family for journal epoch purposes because its payload
  is narrower than the raw sensor events legacy `events.read`
  holders already receive; script delivery is gated by the new
  capability.
- Administration is transactional: read, `expectedRevision`
  CAS, patch application and save (with index purge/clear)
  under one lock; reset is atomic with index destruction.
  Calendar/contacts observers recheck enrolment + permission
  at dispatch, not only at registration.
- State is private `filesDir/control/data-surface.json` (+
  `file-index.json`), excluded from backup/sync/undo/public
  config; corrupt state fails closed to all-off. Downgrade:
  older builds ignore the state and do not declare the
  permissions; re-upgrade finds enrolments intact.

## Playbooks and app state machines (T9, 0.49.0; review fixes 0.49.1/0.49.2)
- No new Android permissions, components or exported surfaces
  (merged total stays 27). Definitions on shared storage are
  untrusted executable config: inert until owner activation
  pins the exact document in private storage; any edit changes
  the revision and deactivates. Activation is owner UI/owner
  token only; explicit grants and the `commandPlaybooksAdmin`
  script bucket are inert. Save/delete are revision-CAS,
  symlink/escape-refusing, and saving never activates.
- Closed action allowlist: accessibility action (no clipboard
  verbs), app launch/app-info, select page, notification
  dismiss/snooze (reply excluded as messaging/token-bound),
  bounded wait. Shell, intents/`intentTyped`, config, token,
  privileged, bridge, layout and semantic tap actions are
  rejected at validation and again after input substitution.
  Inputs are typed/bounded and substitute only into action
  fields.
- Execution: state detected before every step from verifiable
  sources only (coarse foreground, missing accessibility or
  notification listener never verify); unknown state aborts,
  unverifiable required postconditions refuse before acting.
  Inner grants are checked all-or-nothing up front and every
  inner dispatch re-runs classification, grants, token rules,
  read-only, safe mode, policy and presence under a playbook
  actor delegating to the originator (N1). Dry-run executes
  nothing and writes no record; dry-run cells are
  safe-mode/read-only, real execution is neither. Bounded
  steps/time, one execution at a time, idempotency keys with
  request digests, resumable rollback verified against
  from-state detection or reported unverified.
- App state machines derive passive transitions from stripped
  journal payloads only (content match fields rejected,
  duplicate `(from,event)` rejected, package-scoped);
  action-bearing transitions are pending until an authorized
  advance — nothing executes unattended. Status is a pure
  read under the new `playbooks.read` bundle; the journal read
  behind derivation is not separately grantable.
- Review fixes (0.49.1): idempotency is rechecked inside the
  execution lock on run and advance; machine guards evaluate
  live (false skips, unverifiable blocks derivation without
  consuming the event) and required-verification action
  transitions must be verifiable by construction; journal gaps
  after an established cursor reset advance to entry without
  acting; rollback uses stored run data only (pinned package
  and from-state detects, definition never re-read); inactive
  status/dry-run perform no derivation or detection through
  untrusted predicates and activated detection is
  grant-filtered (presence/packageInfo gates); expected state
  resolves before goal on overlap; substituted rollback actions
  validate before dispatch and in pre-check; truncated/filtered
  sources prove presence, never absence or a false not-found
  Present predicate (0.49.2: Present + not-found over such a
  source is unverifiable for accessibility, semantic and
  notification kinds; the post-advance machine marker pins the
  post-advance derivation's journal in both reset and normal
  branches).
- Grants (G1): one new bundle `playbooks.read` (list/read/
  validate/status only). Run/rollback/advance, authoring and
  run history are explicit-grant only; script buckets
  `commandPlaybooks.read/.write/.run` plus inert admin;
  widgets/custom apps denied every cell. Existing bundles,
  `BASE_TOOLS` and schemas gain nothing. Private state
  `filesDir/control/playbooks.json` excluded from backup/sync/
  undo; corrupt fails closed, owner reset recovers; interrupted
  runs are marked, never replayed. Downgrade ignores the
  definition directories and private state.

## Lifecycle (T10, 0.50.0; review fixes 0.50.1, residual fixes 0.50.2)

- No new Android permissions, components or exported surfaces
  (merged total stays 27). Self-update is awareness only: the
  check reads an owner-configured https source and returns
  version/release/digest; it never downloads or installs, and no
  install-packages permission is added.
- All lifecycle configuration is private security-policy state
  (`filesDir/control/lifecycle.json`), never config-resident,
  excluded from backup/sync/undo. Update source, NAS target,
  passphrase opt-in, schedule, heartbeat, dormant reaffirmation
  and reset are phone-only; administration is owner-only and
  explicit grants / the `commandLifecycleAdmin` script bucket are
  inert. A scoped token cannot point backups at its own server,
  set a heartbeat exfiltration URL, or reaffirm itself.
- Secrets (target password, heartbeat token, backup passphrase)
  exist only as Android-Keystore AES-GCM wrapped ciphertext in
  private state; surfaces report configured booleans. Egress URLs
  are owner-configured https only, no userinfo/fragment,
  same-host https redirects only (max 3), credentials never
  forwarded across redirects, conditional manifest writes never
  follow a redirect, bodies capped. Callers never supply
  a URL, so update/backup/heartbeat egress is not an SSRF surface;
  LAN/private hosts are allowed precisely because the owner
  configured them on the phone.
- Folder targets must be under shared storage outside the
  Frecency config tree; symlink components/files are refused.
  Retention deletes only the tranche filename pattern inside the
  target. Backup/sync archives are the unchanged encrypted format
  (auth/ports/private state excluded); sync apply preserves
  destination auth/ports and synced executable config arrives
  inactive unless the owner activates it. Sync publish/apply
  require local+remote revision CAS; diverged state refuses
  without owner force; there is no automatic merge.
- Material configuration bumps the dormant epoch: pre-existing
  scoped/script lifecycle holders suspend until phone
  reaffirmation, and suspension follows token lineage (a
  post-epoch child of a pre-epoch parent suspends and is
  enumerable; minting a child does not launder the grant).
  Keystore wrapping uses cipher-generated GCM IVs
  (randomized encryption refuses caller IVs on device).
  Sync revision covers the archive (structural configuration +
  archived file hashes + app install records, runtime churn
  excluded) and is derived from the bundle snapshot; publish/
  apply recheck the remote head at the last moment, https
  manifest writes are conditional on a strong validator
  (weak/malformed/absent ETags fall back to recheck plus
  post-write verification; a redirect answer to a conditional
  write fails closed), and apply's local CAS runs inside the
  canonical backup → custom-app → configuration lock order (no
  config-then-backup deadlock). AtomicFile-written state is
  read through AtomicFile (.bak recovery); retention orders by
  embedded timestamp, deletes only exact generated names, and
  publish retention re-reads/keeps the current head bundle,
  re-checks it before each delete on folder and https targets
  alike (pruning stops if the head is unreadable), and
  re-verifies the head and, where a listing is available, its
  bundle's presence afterwards — a narrowed race, not an
  excluded one. Lifecycle state round-trips through parse
  before persist/cache, the stored deviceId is canonicalised,
  a publish validates its own manifest (parent revision
  sha256-gated) before writing, remote manifest
  deviceId/revision fields are strictly bounded, and the
  reaffirmation cap is cumulative.
  Listener healing rebinds only to the configured
  address (never widens, auth interlock unchanged) with a
  crash-loop degraded latch instead of silent retry forever.
- Grants (G1): one new bundle `lifecycle.read` (status/watch/
  sync-status reads, no paths/URLs/credentials to holders).
  Egress, NAS backup, sync publish/apply, listener heal and token
  lifecycle are explicit-grant only; script buckets
  `commandLifecycle.read`/`.run`, `commandTokenLifecycle`, inert
  admin; widgets/custom apps denied every cell. Existing bundles,
  `BASE_TOOLS` and schemas gain nothing. Corrupt state fails
  closed; downgrade ignores the private file and target
  bundles/manifest.

## Performance (0.51.0, Scope A)
- Accessibility demand-tiered arming: the service XML requests
  no event types (idle; `flagReportViewIds` only, notification
  timeout 1000 ms, capabilities unchanged), so enabling it in
  Android Settings with no consumer produces no callbacks.
  Runtime demand resolves to idle / transitions (window-state +
  windows-changed, 500 ms) / content (+ window-content-changed,
  500 ms, per-window trailing coalesce at the fastest local
  subscriber's interval floored at 1 s) and is applied with
  `setServiceInfo` only on change, preserving XML capabilities.
  Transitions are armed by a deliverable remote WebSocket
  client, a journal long-poll wait lease, or an activated state
  machine with an `accessibilityWindow` transition; content
  only by an explicit deliverable local subscription (script /
  HTML widget / custom app) or a state-machine match naming
  eventType 2048. Deliverability mirrors delivery (enabled,
  policy capability, activation pin, gate, dormant suspension);
  gate off is always idle, and a configuration load failure
  keeps the previous tier. Events are extracted as primitives
  on the main thread (idle exits immediately) and gated,
  coalesced and serialized on a dedicated executor shared with
  lifecycle ordering. Diagnostics: `automationStatus.
  accessibilityDemand` and the diagnostics bundle.
- Asynchronous logging: one bounded single-writer queue per
  log directory (1024 records; debug/info drop first under
  overflow, warn/error evict them, drops counted), batched
  `fd.sync()` (250 ms or warn/error), ordering preserved across
  components. Serialization/redaction moved to the writer
  thread; logcat carries the event name only. Diagnostics,
  script-log and log-tail reads flush first; crash capture
  flushes with a 2 s bound and never blocks on the writer
  thread itself.
- Drawer/search: single-pass fuzzy scoring with decorated sort
  (ranking identical, corpus-tested); provider results computed
  off the main thread behind a generation guard so stale rows
  never render under a newer query; search-provider private
  state cached by file fingerprint (write refreshes the cache,
  corrupt still fails closed); app catalogue prewarmed off-main
  at service start and after package changes (generation-
  guarded); icon-cache hit/miss/eviction/size stats in the
  diagnostics bundle (counts only).
- Deferred: a runtime configuration cache for automation
  dispatch. Dispatch deliberately reloads configuration so a
  policy change saved while a script runs applies to its next
  request; a fingerprint cache would need to prove it never
  serves a stale policy across external writers and mtime
  granularity, which Scope A does not attempt.

## Bundled defaults
- Starter home: one page, quick-apps search + frecency-apps
  frequent apps (12 bundled widget packages; retired templates
  are grandfathered, never deleted from shared storage).
- Bundled widget packages reduced to search/frequent oriented set; no
  bundled custom apps; goblin scripts/policies removed from seed.

## Supply chain
- `mavenLocal()` removed; jitpack restricted to `com.github.*` groups.
- Deferred: full Gradle dependency verification metadata. The
  four Shizuku 13.1.5 artifacts are SHA-256 pinned and verified on
  every dikciz variant build (`verify<Variant>SdkDependencies` in
  `app/build.gradle.kts`): `dev.rikka.shizuku:api` =
  `4def9bde498ef8626614c2fc5db9af4749c86f16f6c33e3f5658d35e70bab59b`,
  `dev.rikka.shizuku:provider` =
  `b0f18cd9812464ec171c53cac93a819fe411718a3965c311f01eb4de265381b3`,
  `dev.rikka.shizuku:aidl` =
  `33fe7191cdd69fcb66d649264f3b0c47acb2f3d6343afc05b98dbbff6f221963`,
  `dev.rikka.shizuku:shared` =
  `4659642c9339be0a26e9c65bb8648f7ad6d8f4a465f557993ccbc78802381635`.
  A missing or mismatched artifact fails the build.

## Safe first run
1. Install APK, open Frecency, grant all-files access.
2. Set a long owner password before changing any listen address.
3. Grant usage access only if most-used apps should rank by real use.
4. Keep 127.0.0.1; use adb/SSH forwarding or bind the Tailscale IP only
   after the password is set. Never 0.0.0.0.
5. Give agents a scoped token with minimum grants, not the owner password.
6. Choose Frecency as default Home only when ready; previous launcher remains
   the fallback.
