---
title: "Bridges"
description: "Termux, Tasker, Muse, roles, shortcuts and share routing: enrolment, allowlists, dormant grants and honest outcomes."
permalink: /bridges/
nav_order: 14
parent: "Remote control"
---

# Bridges

T6 bridges connect Frecency to Termux, Tasker, the Muse app,
Android roles/shortcuts and the share sheet. Every bridge is
**disabled by default**; the owner enables it on the phone in
Settings > Automation > Bridges. Enablement, allowlists,
destinations and secrets are private security-policy state
(`filesDir/control/bridges.json`), never public config, backup or
sync. Corrupt state fails closed (all bridges disabled) and is
reset from the phone.

Each bridge row in the phone dialog (0.56.0) states what
turning it on changed, where the surface appears, a
prerequisite checklist with Done/Missing/Unknown states
(Termux `allow-external-apps` and Tasker Allow External
Access cannot be read by Frecency and stay Unknown until a
test proves them), and a Test button: open Muse, run `echo`
in Termux, run an allowlisted Tasker task (completion is
never claimed), or check the share inbox including its empty
state. A blocked test explains the missing prerequisite in
place instead of failing silently. The Tasker run permission
gets an in-app grant button that asks Android to show the
runtime prompt, plus an app-settings deep link; the Termux
`RUN_COMMAND` grant button appears only when the installed
Termux build actually defines that permission (see Termux
below). If Android shows no prompt and does not list the
permission under Frecency, Frecency cannot grant another
app's permission from its own UI and the dialog says so
plainly. The Tasker task allowlist is editable in the dialog.

Enabling a bridge bumps its dormant-grant epoch: scoped tokens
created before enablement and script/rule holders are suspended
(`bridge_grant_suspended`) until the owner reaffirms each holder
on the phone. Suspension checks the whole delegation lineage:
wrapping a suspended holder in a job or owner-tap surface
or pre-posted agent card does not launder it. Script/rule holders
are enumerated by exact runtime id in `bridgesGet` (rules run
as scripts, so a rule holder is `script:<id>`; legacy
`rule:<id>` reaffirmations are still honoured) and reaffirmed
individually or all in the phone Bridges dialog. A direct owner
actor is never suspended. Bridge
administration (`bridgesGet`/`bridgesUpdate`), own-shortcut
publishing and the received-share inbox are owner-only and
non-delegable: explicit `command.*` grants and the
`commandBridges`/`commandShareInbox` script buckets are inert.
Allowlist/destination edits are owner commands under
compare-and-swap; enable/disable, Tasker secret rotation, plugin
revocation, reaffirmation and reset are phone-only owner-UI acts
(owner tokens and jobs are refused). All bridge commands are
denied to HTML widgets.

## Termux

`termuxRun` runs an argv-only command through Termux's
`RUN_COMMAND` intent. There is no shell form at any grant and no
environment map; `path` and `workdir` must be absolute under the
allowlisted roots (default Termux home and prefix, owner-editable)
with no `..` segments. This is arbitrary code execution as the
Termux user, so it is explicit `command.termuxRun` only, in no
bundle; scripts need `commandTermux`. Prerequisites, all owner
acts: a Termux build that includes the RUN_COMMAND API (below),
bridge enabled, `com.termux.permission.RUN_COMMAND` granted to
Frecency, and `allow-external-apps=true` in
`~/.termux/termux.properties`. Results return through a
token-bound, exactly-once `PendingIntent` to a non-exported
receiver; forged, late or duplicate results are dropped and
counted. Timeout reports outcome unknown, never success.
`termuxStatus` (explicit grant only) reports presence, variant,
API availability, permission and the run registry;
`allow-external-apps` is unverifiable before a run and is
reported as such.

**Termux variant matters.** The Google Play build strips the
whole RUN_COMMAND API for Play review: it defines no
`com.termux.permission.RUN_COMMAND` and has no
`com.termux.app.RunCommandService`, so there is nothing to
grant — no dialog ever shows, no Settings toggle exists, and
`pm grant` fails with "Unknown permission". Only the F-Droid
and GitHub builds define it. Frecency probes the installed
build (permission definition + service presence) and
classifies it in `termuxStatus` as `variant` (`google_play` /
`run_command` / `unknown_no_run_command` / `not_installed`)
with `runCommandApiAvailable`, `runCommandServicePresent` and
a plain `detail`. `termuxRun` checks API availability before
the permission check and fails `bridge_target_unavailable`
naming the variant switch; the Bridges checklist shows the
API as Missing with the reason and hides the futile Grant
button. Switching variant means a different signer: back up
the Termux home first, uninstall the Play build, install the
F-Droid/GitHub build, restore, and use matching plugins. The
Muse SSH route into Termux is unaffected by the variant.

## Tasker

`taskerRun` broadcasts to Tasker's external access for
**allowlisted task names only** — the allowlist binds every
actor, owner included. Explicit `command.taskerRun` only;
scripts need `commandTasker`. Variables are bounded lowercase
local variables. The outcome is `submitted`, never delivered:
Tasker's completion broadcast is unauthenticated and is not
trusted. Requires the bridge enabled, Tasker Misc > Allow
External Access, and `net.dinglisch.android.tasker.PERMISSION_RUN_TASKS`
granted.

Inbound events enter only through declared, checked components
and enqueue `custom` automation events (actor `bridge:tasker`,
no command authority):

- Signed broadcasts to
  `eu.psyb0t.dikciz.launcher.TASKER_EVENT` carrying event name,
  timestamp (±120 s), nonce (persisted replay cache) and an
  HMAC-SHA256 signature over the canonical payload. The secret is
  provisioned on the phone, shown once on rotation (previous
  secret honoured for at most 24 h), and never appears in config,
  backup or sync. Rejections are counted in aggregate for the
  owner; nothing is reflected or forwarded.
- Locale/Tasker plugin actions: enrolment is honoured only when
  Tasker itself started the edit activity for result (the calling
  package is shown to the owner), requires owner confirmation on
  the phone before a mapping and its per-mapping secret are
  generated, and rechecks enabled/corrupt/mapping-cap state at
  confirm time; the fire receiver checks the secret digest in
  constant time and is rate-limited. Mappings are
  revocable in Bridges settings. The plugin secret is a static
  bearer credential held by Tasker; observation of the
  explicit-component broadcast needs a privileged or rooted
  observer, and replay by such an observer is the documented
  residual.

## Muse

No Muse API is assumed and no deep link is invented (reported
`hatch://` links are gated to Meta-signed apps). `museStatus`
verifies at runtime: installed, version, launchable, exported
`SEND`/`PROCESS_TEXT`/`VIEW` handlers in the Muse package
(`com.facebook.aura`), whether an owner deep-link template is
configured, dictation recognizer availability and Ask-Muse
notification state. `museOpen` actions: `launch`;
`shareText`/`processText` to an exported handler when one
exists; `deepLink` (0.57.0) expands the owner-configured
template — `bridgesUpdate` muse{deepLinkTemplate}, an absolute
https or custom-scheme URI with `{chatId}` and/or `{text}`
placeholders, values URL-encoded — and resolves it
package-pinned to Muse only, so a template can never open
another app; no template or no exported handler falls back to
a plain launch with the reason reported, and the expanded URI
is never returned (SHA-256 digest only). `dictate` starts the
system speech recognizer (Frecency declares no microphone
permission and sees only the transcript) and hands the
transcript to Muse; `askNotification` posts Frecency's own
ongoing Ask-Muse notification with type (RemoteInput),
dictate and open actions — reply text goes to Muse through
the bridge and is not stored. Explicit `command.museOpen`
only; scripts need `commandMuse`; the bridge must be enabled.
The pre-existing assistant button behaviour is unchanged by
the bridge toggle.

App archive (0.57.0) is documented with the app tools:
`appArchive` list/archive/unarchive/unused. Archive is
launcher state hiding the app everywhere in Frecency, not an
Android freeze; `requestAndroidArchive` asks Android's
archive API where available and reports requested/failed,
never verified. Unused detection only surfaces candidates.

Agent-card `openMuse` actions (optional bounded text) require
museOpen authority to post, so `agentCards.post` holders gain
nothing; the owner tap is policy-checked as `museOpen` and gated
by the bridge. The Ask Muse search provider is disabled by
default, additionally requires the bridge enabled, and sends the
query to Muse only when the owner executes the row
(`queryLeavesDeviceOnExecute`); scoped query/execute callers need
museOpen authority for the kind. A config containing the `muse`
provider kind is rejected by builds before 0.46.0 (unknown kind);
remove it before downgrading.

## Roles and shortcuts

`rolesList` reports home/sms/browser/dialer/assistant role
holders, whether Frecency holds each, and honest `unknown` where
Android restricts holder reads (`getRoleHolders` is not public
API; the HOME holder is resolved through the HOME intent). Only
HOME is requestable by Frecency: `roleRequest home` shows the
system dialog from the foreground activity and reports
`requested` (verify with `rolesList`). Assistant/sms/browser/
dialer would require declaring component sets Frecency does not
have and must not declare merely to request roles, so those open
the default-apps Settings screen and report `settings_opened`
with `role_not_held_by_design`.

`appShortcuts` is the `LauncherApps` shortcut catalogue;
`shortcutLaunch` and `shortcutPin` launch/pin through the same
API. All three require shortcut-host permission (Frecency as
default launcher); without it the blocker is reported and no
partial data returns. Hidden apps are excluded without hidden
authority, re-checked at launch/pin time. Labels are app-supplied
text, bounded, never markup. `ownShortcutsPublish` (owner-only)
publishes Frecency's dynamic shortcuts from a closed kind set
(home, drawer, askMuse, askMuseVoice, askMuseType, shareInbox, bridges); shortcut intents
carry only the kind, never caller text or components. Pinned
shortcuts are Android state reported by the catalogue. The
pinned-shortcut home tile (0.57.0) is an app tile carrying a
`shortcutId`: placed from the app sheet ("Add shortcut
tile...") or `shortcutPin` with `placeTile=true`, it
Android-pins the shortcut and launches it on tap, falling
back to the app with a toast if the shortcut disappears.

Grants: `apps.read.v4` (superset of `apps.read.v3`, adds
`rolesList`/`appShortcuts`) and `apps.launch.v2` (superset of
`apps.launch`, adds `shortcutLaunch` only) are new bundle IDs;
existing holders gain nothing. `roleRequest` and `shortcutPin`
are explicit-grant only.

## Share routing

`shareSend` sends text and/or files via `ACTION_SEND`/
`SEND_MULTIPLE` to an allowlisted destination (`destinationId`),
the system chooser, or — owner only — an explicit
package/component. Scoped callers cannot name arbitrary targets,
so a scoped grant cannot exfiltrate to an arbitrary app.
Destinations (muse/app/chooser/note) are private allowlist state;
app destinations must resolve to an exported SEND handler at
authoring and route time. URIs must be `content://` or a
`/sdcard` path; Frecency's own content authorities are refused,
so the private inbox/outbox cannot be read back out through
`shareSend`. Files are copied off the main thread (bounded,
MIME-allowlisted, outbox-quota-checked) to Frecency's private
outbox and re-shared under its FileProvider with a `ClipData`
read grant covering every stream; forwarded copies are retained
for the 24 h share TTL. Private `filesDir` paths are refused and
sender URI grants are never forwarded. Audit records digests,
not content.

Receiving: Frecency is a share target (`SEND`/`SEND_MULTIPLE`/
`PROCESS_TEXT`, allowlisted MIME types). A disabled or corrupt
share bridge stores nothing, and receives are rate-limited.
Bounds are enforced before storage: text ≤ 64 KiB, ≤ 8 streams,
≤ 32 MiB per item, 128 MiB total quota, 24 h TTL, private
`filesDir/share-inbox/` storage with the index in
`filesDir/control/` (outside the FileProvider root), orphan
sweep at startup. The sender's grant is used
once, never persisted (`takePersistableUriPermission` is never
called) and never forwarded; forwarding re-shares Frecency's own
copy. Default is ask-first on the phone. Text-only shares may
auto-forward to one owner-configured allowlisted destination;
streams never auto-forward. `shareInboxList`/`shareInboxManage`
(forward/discard/save-as-note) are owner-only.

## intentTyped

`intentTyped` sends one explicit-component intent with typed,
bounded extras (string/number/boolean/string-array). It is
owner-equivalent power with its own explicit grant
(`command.intentTyped`), in no bundle; existing `command.intent`
holders gain nothing and placed content is denied. Flags are a
closed allowlist (`newTask`, `clearTop`, `singleTop`), URI
permission grants are never forwarded, `dataUri` schemes are
allowlisted (no content/file), components in Frecency's own
package are refused, and the target component must be exported.
Scripts need `commandIntentTyped`, not `commandIntent`.

## Permissions

Two new declared permissions, both defined by the target app,
default ungranted, and useless until the owner enables the
bridge and grants them: `com.termux.permission.RUN_COMMAND` and
`net.dinglisch.android.tasker.PERMISSION_RUN_TASKS`. Without the
declarations the bridges could never function. The
`RUN_COMMAND` declaration is kept even though the Google Play
Termux build does not define it: it is required for the
F-Droid/GitHub builds and harmless otherwise. Merged permission
total goes from 22 to 24. New exported components are the Tasker
inbound receiver, Locale plugin edit/fire pair, share activity
and own-shortcut activity, each checked as described above; the
Termux result receiver and the share FileProvider are
non-exported.
