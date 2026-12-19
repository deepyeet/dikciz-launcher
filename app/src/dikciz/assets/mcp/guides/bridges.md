# Bridges: Termux, Tasker, Muse, roles, shortcuts, share

Bridges are disabled by default. The owner enables each bridge on
the phone (Settings > Automation > Bridges); enabling suspends
pre-existing scoped grant holders until the owner
reaffirms them by exact runtime holder id (dormant grants;
suspension
checks the whole delegation lineage, including agent-card
authors). Bridge administration (bridgesGet/
bridgesUpdate), own-shortcut publishing and the share inbox are
owner-only: explicit grants are inert.

## Termux

termuxRun is argv-only arbitrary code execution as the Termux
user: explicit command.termuxRun only, no bundle. path/workdir must be absolute under allowlisted
roots (default Termux home/prefix); no shell form, no env map.
Needs bridge enabled, com.termux.permission.RUN_COMMAND granted,
and Termux allow-external-apps=true. Results are token-bound and
exactly-once; timeout means outcome unknown. termuxStatus reports
posture; allow-external-apps is unverifiable before a run.

## Tasker

General bridge (0.98.0): taskerRun runs any named task when
the phone-only gate is on (Bridges settings or Tasker chrome
tile): explicit command.taskerRun, no per-task allowlist.
Variables are bounded lowercase local variables with
string/number/boolean values (%name); parameters map to
%par1..%par8. Outcome is submitted, never delivered or
completed (Tasker completion is unauthenticated). Audit
records task and variable names, never values. taskerStatus
(explicit command.taskerStatus, read-only) reports
installed/package/version, permission, gate,
externalAccess unknown (unreadable, never probed), read-only
proxy state (cached ping 127.0.0.1:1821), inbound removed,
last run. There is no inbound Tasker-to-Frecency path.

Read-only proxy (0.99.0): taskerList/taskerGet/taskerExport
(explicit command.taskerList/Get/Export, no bundle) read the
Tasker config via the vendored modified tasker-mcp project
(MIT, pinned e45e576e; AllowRemote and emulator token write
stripped, mutating routes 405 phone-side). Hardcoded
127.0.0.1:1821, gate checked before any socket, token paired
phone-only in Bridges settings (pairing rotates it; no MCP
tool reveals/rotates/forgets it) and redacted from returned
XML. Honest limits: Tasker's socket binds all interfaces
(dispatcher 403s non-loopback; LAN reaches the port), gate
off does not close the port (disable the TaskerMCP HTTP
profile in Tasker), and each read leaves the full config at
/sdcard/Tasker/configs/user/tasker-mcp-live.xml unless
Frecency's delete-after-read succeeds (sharedBackupFile
reports which). taskerExport returns private path+sha256+
size, never inline XML.

## Muse

museStatus verifies presence/handlers at runtime; no Muse API
or deep link is assumed/invented. museOpen launch/shareText/
processText falls back to launch, reported. deepLink expands
the owner template (bridgesUpdate muse{deepLinkTemplate})
package-pinned to Muse; dictate hands a recognizer transcript
to Muse; askNotification posts the Ask-Muse notification.
Explicit command.museOpen.
Agent-card openMuse actions and the Ask Muse search provider
additionally require museOpen authority to author/execute;
agentCards.post alone gains neither.

## Roles and shortcuts

rolesList reports home/sms/browser/dialer/assistant holders
(unknown where Android restricts reads). Only HOME is
requestable by Frecency (roleRequest); other roles open
default-apps Settings. appShortcuts/shortcutLaunch/shortcutPin
need shortcut-host permission (Frecency as default launcher);
hidden apps are excluded without hidden authority.
shortcutPin placeTile=true also places a pinned-shortcut home
tile (deduped, first free cell).
ownShortcutsPublish publishes closed-kind dynamic shortcuts
(home/drawer/askMuse/askMuseVoice/askMuseType/shareInbox/bridges), owner-only.

## Share routing

shareSend routes text/files to allowlisted destinations or the
chooser; explicit targets are owner-only, so scoped grants
cannot exfiltrate to arbitrary apps. Frecency's own content
authorities are refused (including userinfo/`%40` spellings,
and on the receiving share activity). Files are copied off-main to the
quota-bounded outbox and re-shared under its FileProvider with
ClipData grants, retained 24 h; private paths are refused and
sender grants never forwarded. Received shares land in a
private inbox only while the share bridge is enabled (bounded,
24 h TTL, ask-first;
text-only auto-forward only to an allowlisted destination,
streams never auto-forward). shareInboxList/Manage are
owner-only.

## intentTyped

One explicit-component intent with typed bounded extras:
explicit command.intentTyped only, no bundle; command.intent
holders gain nothing. Closed flag allowlist, URI grants never
forwarded, own-package components refused, target must be
exported. Widgets
are denied every bridge command.
