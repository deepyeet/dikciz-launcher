# Bridges: Termux, Tasker, Muse, roles, shortcuts, share

Bridges are disabled by default. The owner enables each bridge on
the phone (Settings > Automation > Bridges); enabling suspends
pre-existing scoped/script/rule grant holders until the owner
reaffirms them by exact runtime holder id (rules run as
scripts, so a rule holder is `script:<id>`; dormant grants;
suspension
checks the whole delegation lineage, including agent-card
authors). Bridge administration (bridgesGet/
bridgesUpdate), own-shortcut publishing and the share inbox are
owner-only: explicit grants and script buckets are inert.

## Termux

termuxRun is argv-only arbitrary code execution as the Termux
user: explicit command.termuxRun only, no bundle; scripts need
commandTermux. path/workdir must be absolute under allowlisted
roots (default Termux home/prefix); no shell form, no env map.
Needs bridge enabled, com.termux.permission.RUN_COMMAND granted,
and Termux allow-external-apps=true. Results are token-bound and
exactly-once; timeout means outcome unknown. termuxStatus reports
posture; allow-external-apps is unverifiable before a run.

## Tasker

taskerRun runs only allowlisted task names (every actor, owner
included): explicit command.taskerRun; scripts commandTasker.
Outcome is submitted, never delivered (Tasker completion is
unauthenticated). Inbound: HMAC-SHA256 signed broadcasts
(eu.psyb0t.dikciz.launcher.TASKER_EVENT) with timestamp/nonce
replay checks, or Locale plugin actions enrolled only from
Tasker itself with owner confirmation on the phone. Accepted events enqueue custom
automation events as bridge:tasker; they carry no command
authority. The secret is phone-provisioned, shown once on
rotation, never in config/backup.

## Muse

museStatus verifies presence/handlers at runtime; no Muse API
or deep link is assumed/invented. museOpen launch/shareText/
processText falls back to launch, reported. deepLink expands
the owner template (bridgesUpdate muse{deepLinkTemplate})
package-pinned to Muse; dictate hands a recognizer transcript
to Muse; askNotification posts the Ask-Muse notification.
Explicit command.museOpen; scripts commandMuse.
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
exported. Scripts need commandIntentTyped. Widgets
are denied every bridge command.
