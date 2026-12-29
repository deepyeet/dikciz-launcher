---
title: "Bridges"
description: "Termux, Tasker, Muse, roles, shortcuts and share routing: phone-only gates, allowlists, dormant grants and honest outcomes."
permalink: /bridges/
nav_order: 14
parent: "Remote control"
---

# Bridges

T6 bridges connect Frecency to Termux, Tasker, the Muse app,
Android roles/shortcuts and the share sheet. Every bridge is
**disabled by default**; the owner enables it on the phone in
Settings > Automation > Bridges. Enablement, allowlists and
destinations are private security-policy state
(`filesDir/control/bridges.json`), never public config, backup or
sync. Corrupt state fails closed (all bridges disabled) and is
reset from the phone.

Each bridge row in the phone dialog (0.56.0) states what
turning it on changed, where the surface appears, a
prerequisite checklist with Done/Missing/Unknown states
(Termux `allow-external-apps` and Tasker Allow External
Access cannot be read by Frecency and stay Unknown until a
test proves them), and a Test button: open Muse, run `echo`
in Termux, run a Tasker task the owner names in the dialog
(completion is never claimed), or check the share inbox
including its empty
state. A blocked test explains the missing prerequisite in
place instead of failing silently. The Tasker run permission
gets an in-app grant button that asks Android to show the
runtime prompt, plus an app-settings deep link; the Termux
`RUN_COMMAND` grant button appears only when the installed
Termux build actually defines that permission (see Termux
below). If Android shows no prompt and does not list the
permission under Frecency, Frecency cannot grant another
app's permission from its own UI and the dialog says so
plainly.

Enabling a bridge bumps its dormant-grant epoch: scoped tokens
created before enablement and script/rule holders are suspended
(`bridge_grant_suspended`) until the owner reaffirms each holder
on the phone. A token minted after enablement by a pre-enablement
parent is suspended by lineage too, until the owner reaffirms
the token itself or every pre-enablement ancestor; unreadable
lineage fails closed. Suspension checks the whole delegation lineage:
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
compare-and-swap; enable/disable, reaffirmation and reset are
phone-only owner-UI acts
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

The dedicated **Settings > Power and automation > Termux** page
presents the three-step setup checklist (1. Termux bridge in
Frecency, 2. Android `RUN_COMMAND` permission, 3.
`allow-external-apps` in Termux, which shows "Cannot be checked
until a command runs"), states the F-Droid or GitHub build
requirement, and carries a separate note that Termux may hold its
own Magisk root grant independently of Frecency's Root access
setting.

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

Tasker is a **general bridge** (0.98.0), like the Shizuku pure
bridge: the phone-only enable gate is the whole control. There
is no per-task allowlist, no HMAC secret, no plugin mappings
and no inbound Tasker-to-Frecency path; the pre-0.98 facade
(allowlist, secret rotation, replay nonces, Locale plugin
enrolment, signed inbound events) is removed, and its three
exported components are gone from the manifest. The gate flips
in Bridges settings or from the Tasker chrome tile (add it
from the dock editor or `chromeSet`; it is not seeded into
existing layouts or the fresh defaults). The tile shows live
state — not installed / gate off / permission required / ready
— tap toggles the gate (enabling with the permission missing
fires the runtime prompt), long-press opens Tasker, or Bridges
settings when Tasker is not installed. Turning the gate on from
the tile first asks "Turn on Tasker?", and its button needs a
finger on the screen; TalkBack, a keyboard and automation are
refused with a message. The Termux tile works the same way.
Disabling needs no confirm: it is the kill switch, independent
of MCP.

`taskerRun` broadcasts to Tasker's external access for **any
named task**. Explicit `command.taskerRun` only, in no bundle;
the gate must be on. Variables are bounded lowercase local
variables with string/number/boolean values, sent as Tasker
`%name` values; `parameters` map to `%par1`..`%par8`. The
outcome is `submitted`, never delivered or completed:
Tasker's completion broadcast is unauthenticated and is not
trusted. Requires Tasker Misc > Allow External Access and
`net.dinglisch.android.tasker.PERMISSION_RUN_TASKS` granted;
gate-off, not-installed and permission-missing refusals are
plain errors, and the last outcome (task and variable names
only) is kept for status/settings. Audit records the task
name and variable names, never values.

The broadcast action is always
`net.dinglisch.android.tasker.ACTION_TASK`, also when the
installed package is the market variant
`net.dinglisch.android.taskerm`; only the target package
differs. An action built from the market package name has no
receiver and Android drops it without an error, which is why
earlier releases reported `submitted` for runs that went
nowhere on that variant. Frecency now checks for a receiver
before sending. With none, the call fails
`tasker_no_receiver`, naming the action and package, nothing
is sent and the last outcome is `no_receiver`. A `submitted`
result carries `receivers`, the number found.

If a run does not fire, check in this order:

1. `tasker_no_receiver`: the installed Tasker offers no
   receiver for the action. Allow External Access is not the
   first suspect.
2. `submitted` but nothing happens: check that a task with
   that exact name exists, then that Tasker Misc > Allow
   External Access is on.

`taskerStatus` (explicit `command.taskerStatus` only,
read-only) reports installed/package/version, run-tasks
permission, gate state, `externalAccess: "unknown"` (Tasker's
Allow External Access setting cannot be read and is never
probed with a real task), proxy state
(`not_configured`/`down`/`up`/`unauthorized`, cached
authenticated ping to 127.0.0.1:1821, project version vs the
vendored asset), `inbound: "removed"` and the last run. It is
callable with the gate off so the gate state itself is
reportable.

### Config proxy reads (0.99.0, tranche T-B)

`taskerList` / `taskerGet` / `taskerExport` (explicit
`command.taskerList` / `command.taskerGet` /
`command.taskerExport` only, no bundle, read-only) read the
Tasker configuration through a vendored, modified copy of the
MIT-licensed pmaxhogan/tasker-mcp phone project (pinned commit
`e45e576e2392841e6f1e2101c201fb9208aa6774`; see
`third_party/tasker-mcp/NOTICE` for attribution, the
modification list and the update procedure). Frecency dials a
hardcoded `127.0.0.1:1821` — no host/port configuration exists
in the MCP surface — with short timeouts, a response size cap
and no redirects. The gate is checked before any socket:
gate-off reads refuse without connecting.

`taskerList` global variable names come from the proxy's
`POST /vars/list` route, not from the configuration backup:
Tasker keeps globals outside it. Only names are returned,
without the leading `%`, sorted and de-duplicated, never
values. `globalsSource` is `varlist` on success, and
`globalsOmitted` counts entries left out because they were not
plain variable names, were over 128 characters or were past
2000 names. If that read fails (for example an older asset
answering 405, or a proxy error), the rest of the list is
still returned with `globalsSource: "unavailable"`,
`globalsError` and `globalsDetail`. The empty `globals` array
then says nothing about which globals exist. An empty reply
from the proxy also counts as `unavailable`: its own token is
a global, so a working listing is never empty.

The vendored asset is route-stripped phone-side, not just in
Frecency's tool surface: the upstream `%TaskerMCP_AllowRemote`
bypass and the emulator shared-storage token write are
stripped. Asset v1 (0.99.0) answered 405 for every mutating
route; asset v2 (0.100.0, tranche T-C) re-adds only
`/import` and `/config`, the two routes the gated write tools
use, while `/run`, `/stop`, `/vars/get`, `/vars/set`,
`/profile` and `/command` still answer 405. Kept routes:
`/ping`, `/backup`, `/list`, `/vars/list`, `/token/rotate`.
Setup sets the project version to `1-frecency-rw1` (v1:
`1-frecency-ro1`) so status can tell this asset from a stock
upstream import (which is full Tasker control with a
remote-access switch; do not use it) and from the read-only
v1, against which writes fail 405 with a re-import
instruction. The version global is set by Setup, so after
re-importing v2, re-run Setup and pair again before status
reports `rw1`.

Setup is owner action in Tasker, never auto-import: Bridges
settings exports `TaskerMCP.prj.xml` to Downloads; the owner
imports it in Tasker (replacing any existing TaskerMCP
project or other 1821 listener — Tasker honours one HTTP
event per port+path, so duplicates silently shadow), enables
the `TaskerMCP HTTP` profile, runs `TaskerMCP.Setup`, and
pastes the shown token into Bridges settings. Pairing
immediately rotates it: the shown/clipboard token dies and
only the rotated token is stored, in Frecency private
storage. Rotate/forget are phone-only; no MCP tool can pair,
rotate, reveal or forget the token, and it is redacted from
every XML document before storage or return (a restored
redacted config gets `[redacted]` as that global; re-run
Setup after a restore). Keep Tasker's Debug To System Log
preference off: it logs the token during Setup.

Honest limits. Tasker's HTTP server binds **all interfaces**
with no bind-address setting; loopback-only is enforced by
the vendored dispatcher (non-loopback callers get 403 before
the token check), so the LAN can reach the socket, learn the
project is installed, and flood dispatcher tasks — this is
app-layer filtering on a wildcard socket, not a loopback
bind, and the device check is "LAN caller gets 403 and no
data", not connection-refused. Turning the Frecency gate off
stops Frecency calling the proxy; it does **not** close the
port. Closing it means disabling the `TaskerMCP HTTP`
profile in Tasker. The token lives in a Tasker global
(visible in the VARS tab, readable by any Tasker task); with
asset v2 a leaked token plus loopback reach can read **and
write** the full configuration through `/config` — there is
no read/write split phone-side, so Frecency's write gate
below governs Frecency's own calls only, not the port. Every proxy read
makes Tasker write the full configuration in plaintext to
`/sdcard/Tasker/configs/user/tasker-mcp-live.xml` in shared
storage; Frecency attempts to delete it after each read and
reports `sharedBackupFile: deleted|absent|
present_undeletable` — deletion needs all-files access, and
when it fails the file (every task action, embedded secrets
included) remains until deleted by hand. XML is parsed
strictly (DOCTYPE/entities refused, size/depth/node caps);
`taskerExport` writes the redacted snapshot to private
storage (last 10 kept) and returns path + sha256 + size,
never inline XML. Audit records tool, entity kind/name and
byte counts, never XML bodies or variable values.

### Config writes (0.100.0, tranche T-C, warn-only persist)

`taskerPut` / `taskerDelete` / `taskerImport` (explicit
`command.taskerPut` / `command.taskerDelete` /
`command.taskerImport` only, no bundle, not safe-mode) edit
the Tasker configuration through asset v2. Three gates, all
checked before any socket: the Tasker bridge gate, a
**separate phone-only write gate** (Bridges settings, default
off; the chrome tile detail shows "writes ARMED" while it is
on), and the explicit grant. `bridgesUpdate`
tasker{writeEnabled,writePrefix} is phone-only enrolment like
enablement; owner tokens and jobs cannot flip it.

Put/delete may only touch tasks/profiles whose name carries
the phone-configured **write-allow prefix** (default `MCP_`;
must end with a separator so `MCP` cannot match `MCPX...`;
empty prefix disables put/delete). The prefix governs config
writes only, never which tasks may run. Every write fetches a
fresh backup, keeps a snapshot in private storage (last 10,
shared with exports), merges/deletes into a proposed
document, and diffs fresh-vs-proposed: any change outside the
target entity (plus project membership) refuses. Deleting a
task a profile references as entry/exit refuses rather than
leaving a dangling reference. `dryRun: true` returns the
added/changed/removed diff without applying.
Whole-config `taskerImport` is destructive beyond the prefix
by design, so it additionally requires
`confirmSnapshotSha256` to equal the fresh pre-import
snapshot's sha256 — run it with `dryRun: true` first, review
the diff, then confirm with the sha it returns; a config
that changed in between refuses. Anonymous
tasks/profiles/scenes and duplicate names/ids refuse in any
imported or proposed document. The proxy token global is
preserved across writes (globals live outside the Data
Backup config — live-verified, `/backup` carries no
`Variable` elements — so the token global survives imports
untouched; where a backup does carry it, the real token is
restored into the proposed document before sending, never
the `[redacted]` placeholder, and no `Variable` element is
ever synthesized: an invented one made Tasker silently
reject whole-config imports in 0.100.0). Task puts apply
through Import Data in place by name, so Tasker's refusal
surfaces as `tasker_import_failed`; profile puts, deletes
and whole-config imports replace the configuration.
Applied writes are verified by re-reading the
configuration; `applied_unverified` is reported honestly
with `verifyDetail` (readbacks never showed the change vs
proxy unreachable), never as success.

**Persist caveat:** every write result carries
`persisted: false`. Edits land in Tasker's running copy and
are lost on Tasker restart unless the Tasker editor is backed
out of to save. Since 0.105.0 `frecency_tasker_persist` does
that exit visibly and with owner confirmation (below); silent
background editor driving will not be built. `taskerStatus`
reports the write gate, prefix and last write (names only,
`persisted: false`). Audit records tool, entity kind/name,
dry-run and the import confirm sha, never XML or values.

### Assisted persist (0.105.0)

`taskerPersist` / `frecency_tasker_persist` (explicit
`command.taskerPersist` only, no bundle, not safe-mode) saves
config writes by driving the Tasker editor exit in the open.
Preconditions, probed fresh on every call: Tasker bridge gate
on, the separate phone-only write gate on, the accessibility
second gate enabled and connected, and the device unlocked and
interactive. `dryRun: true` reports `ready` or the named
blockers and touches nothing.

Remote callers use two phases: a call without `confirmId`
creates a phone confirmation (10-minute pending TTL) and
launches nothing; after the owner approves on the phone, a
second call with that `confirmId` runs the sequence within the
120-second approved window. Confirmations are single-use and
bound to the requesting actor and the command; a replayed,
expired or wrong-actor `confirmId` is refused. A direct
owner-on-phone call skips phase 1 — the owner is already
holding the device.

The sequence launches Tasker visibly, waits for it to reach
the foreground, and aborts (`blocked_by_dialog`) if an
unexpected modal or permission dialog is showing — it never
clicks unknown buttons. It then presses Back, re-checks the
observed foreground package (and the lock state) before any
second Back, and stops as soon as Tasker is no longer in the
foreground, at most two Back presses. Success returns
`outcome: "persist_completed"` with
`persisted: "unverified_editor_exit"` and
`verifiedBackExit: true`: the exit was observed, the editor
save itself is not machine-verified, so re-read the
configuration if the save matters. It cannot run inside a
job, sequence or batch.

Migration: a pre-0.98 bridges document loads with the facade
fields dropped; the next save writes the new shape, so secrets
in an old document cannot resurrect. Previously allowlisted
task names (and whether inbound was on) surface once in
Bridges settings and `bridgesGet` as a migration notice,
because the bridge now runs any named task. Downgrading after
migration loses the allowlist/secret. Tasker profiles that
sent signed events or plugin actions to Frecency no longer
reach it; Tasker can still reach Muse or Termux by its own
means.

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
total goes from 22 to 24. Exported bridge components are the
share activity and own-shortcut activity, each checked as
described above; the Termux result receiver and the share
FileProvider are non-exported. The Tasker inbound receiver and
Locale plugin edit/fire pair were removed in 0.98.0; no new
permission was added.
