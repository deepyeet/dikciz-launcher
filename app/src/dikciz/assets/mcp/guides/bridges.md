# Bridges

Bridges off by default; owner enables each on the phone
(Settings > Automation > Bridges). Enabling suspends
pre-existing scoped holders until reaffirmed by exact holder
id (dormant grants; whole lineage checked, incl. agent-card
authors). Bridge admin
(bridgesGet/Update), own-shortcut publishing and the share
inbox are owner-only: explicit grants are inert.

## Termux

termuxRun: argv-only code execution as Termux user; explicit
command.termuxRun, no bundle. path/workdir absolute under
allowlisted roots (default Termux home/prefix); no shell/env
map. Needs bridge on, RUN_COMMAND granted, allow-external-
apps=true. Results token-bound, exactly-once; timeout =
outcome unknown. termuxStatus reports posture;
allow-external-apps unverifiable before a run.

## Tasker

General bridge (0.98.0): taskerRun runs any named task when
the phone-only gate is on (Bridges settings/Tasker chrome
tile): explicit command.taskerRun, no per-task allowlist.
Variables: bounded lowercase locals, string/number/boolean
(%name); parameters %par1..%par8. Outcome submitted, never
delivered/completed (completion unauthenticated). Audit:
task/variable names, never values. taskerStatus (explicit
command.taskerStatus, read-only, gate-off callable) reports
installed/package/version, permission, gate, externalAccess
unknown (unreadable, never probed), proxy state, inbound
removed, last run. No inbound Tasker-to-Frecency path.

Read-only proxy (0.99.0): taskerList/Get/Export (explicit
command.taskerList/Get/Export, no bundle) read the Tasker
config via the vendored modified tasker-mcp project (MIT,
pinned e45e576e; AllowRemote/emulator token write stripped,
mutating routes 405 phone-side). Hardcoded 127.0.0.1:1821,
gate before any socket, token paired phone-only (pairing
rotates it; no MCP reveal/rotate/forget), redacted from XML.
Limits: Tasker's socket binds all interfaces (dispatcher
403s non-loopback), gate off does not close the port (disable
TaskerMCP HTTP profile in Tasker), each read leaves the full
config in shared storage unless delete-after-read succeeds
(sharedBackupFile reports). taskerExport: private
path+sha256+size, never inline XML.

## Muse

museStatus verifies presence/handlers at runtime; no Muse
API/deep link invented. museOpen launch/shareText/processText
falls back to launch, reported. deepLink expands the owner
template (bridgesUpdate muse{deepLinkTemplate}) package-
pinned to Muse; dictate hands a recognizer transcript to
Claude; askNotification posts the Ask-Muse notification.
Explicit command.museOpen. Agent-card openMuse/Ask Muse
search also require museOpen; agentCards.post gains neither.

## Roles and shortcuts

rolesList: home/sms/browser/dialer/assistant holders (unknown
where Android restricts reads). Only HOME requestable
(roleRequest); others open default-apps Settings.
appShortcuts/shortcutLaunch/Pin need shortcut-host permission;
hidden apps excluded without hidden authority. shortcutPin
placeTile=true also places a home tile (deduped, first cell).
ownShortcutsPublish: closed-kind dynamic shortcuts
(home/drawer/askMuse/askMuseVoice/askMuseType/shareInbox/
bridges), owner-only.

## Share routing

shareSend: text/files to allowlisted destinations/chooser;
explicit targets owner-only (scoped grants cannot exfiltrate
to arbitrary apps). Own content authorities refused (incl.
userinfo/`%40`, and on the receiving activity). Files copied
off-main to the quota-bounded outbox, re-shared via
FileProvider/ClipData, retained 24 h; private paths refused,
sender grants never forwarded. Received shares land in a private
inbox only while the share bridge is on (bounded, 24 h TTL,
ask-first; text-only auto-forward only to an allowlisted
destination, streams never). shareInboxList/Manage owner-only.

## intentTyped

One explicit-component intent, typed bounded extras: explicit
command.intentTyped, no bundle; command.intent holders gain
nothing. Closed flag allowlist, URI grants never forwarded,
own-package components refused, target must be exported.
Widgets are denied every bridge command.
