# Bridges

Bridges off by default; owner enables each on the phone
(Settings > Automation > Bridges). Enabling suspends
pre-existing scoped holders until reaffirmed by holder id
(dormant grants; whole lineage checked). Bridge admin
(bridgesGet/Update), own-shortcut publishing and the share
inbox are owner-only: explicit grants are inert. Widgets
are denied every bridge command.

## Termux

termuxRun: argv-only code execution as Termux user; explicit
command.termuxRun, no bundle. path/workdir absolute under
allowlisted roots; no shell/env map. Needs bridge on,
RUN_COMMAND granted, allow-external-apps=true (unverifiable
before a run). Results token-bound, exactly-once; timeout =
outcome unknown. termuxStatus reports posture/variant.

## Tasker

General bridge: taskerRun runs any named task when the
phone-only gate is on (Bridges settings/Tasker tile):
explicit command.taskerRun, no per-task allowlist.
Variables: bounded lowercase locals (%name); parameters
%par1..%par8. Outcome submitted, never delivered/completed.
Audit: task/variable names, never values. taskerStatus
(explicit grant, gate-off callable) reports installed/
version, permission, gate, externalAccess unknown
(unreadable, never probed), proxy + write posture, last
run/write. No inbound path.

Proxy reads: taskerList/Get/Export (explicit grants, no
bundle) via the vendored modified tasker-mcp project (MIT,
pinned e45e576e; AllowRemote/emulator token write
stripped). Hardcoded 127.0.0.1:1821, gate before any
socket, token paired phone-only (pairing rotates it; no MCP
reveal/rotate/forget), redacted from XML. Limits: Tasker
socket binds all interfaces (dispatcher 403s non-loopback),
gate off does not close the port (disable TaskerMCP HTTP
profile in Tasker), each read leaves full config in shared
storage unless delete-after-read succeeds
(sharedBackupFile). Export: private path+sha256, no inline
XML.

Config writes (0.100.0): taskerPut/Delete/Import (explicit
grants, no bundle) behind a separate phone-only write gate
(default off) + bridge gate, checked before any socket.
Asset v2 (1-frecency-rw1) exposes only /import+/config;
other mutating routes 405; v1 writes fail 405 (re-import +
Setup + pair). Put/delete: name must carry write prefix
(default MCP_, empty disables); snapshot kept before
writing; diff outside target refuses; dryRun diffs only;
task puts via Import Data in place (refusal = tasker_import_failed); verified by re-read (applied_unverified honest, verifyDetail names the shape). Import:
whole-config, dryRun first, then confirmSnapshotSha256 =
fresh snapshot sha or refuse; anonymous/duplicate entities
refuse; token preserved. Every write: persisted=false —
edits vanish on Tasker restart unless saved in the editor.

## Muse

museStatus verifies presence/handlers at runtime; no Muse
API/deep link invented. museOpen launch/shareText/
processText falls back to launch, reported. deepLink
expands the owner template (bridgesUpdate
muse{deepLinkTemplate}) package-pinned to Muse; dictate
hands a transcript to Muse; askNotification posts the
Ask-Muse notification. Explicit command.museOpen.

## Roles and shortcuts

rolesList: home/sms/browser/dialer/assistant holders. Only
HOME requestable (roleRequest); others open default-apps
Settings. appShortcuts/shortcutLaunch/Pin need shortcut-host
permission; hidden apps excluded without hidden authority.
ownShortcutsPublish: closed kinds, owner-only.

## Share routing

shareSend: text/files to allowlisted destinations/chooser;
explicit targets owner-only. Own content authorities
refused. Files copied to the quota-bounded outbox,
re-shared via FileProvider, retained 24 h; private paths
refused, sender grants never forwarded. Received shares:
private inbox only while share bridge on (24 h TTL,
ask-first; text auto-forward only to allowlisted
destination). shareInboxList/Manage owner-only.

## intentTyped

One explicit-component intent, typed bounded extras:
explicit command.intentTyped, no bundle. Closed flag
allowlist, URI grants never forwarded, own-package
components refused, target must be exported.
