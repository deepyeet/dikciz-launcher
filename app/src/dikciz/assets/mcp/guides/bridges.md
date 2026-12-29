# Bridges

Off by default; owner enables each on phone. Enabling suspends scoped
holders until reaffirmed by holder id (dormant; whole lineage). Bridge
admin (bridgesGet/Update), own-shortcut publishing, share inbox:
owner-only, grants inert. Widgets denied all.

## Termux

termuxRun: argv-only as Termux user; explicit command.termuxRun, no
bundle. path/workdir absolute, allowlisted roots; no shell/env. Needs
bridge on, RUN_COMMAND, allow-external-apps=true (unverifiable pre-run).
Token-bound, exactly-once; timeout = unknown. termuxStatus:
posture/variant.

## Tasker

taskerRun runs any named task when phone-only gate on: explicit
command.taskerRun, no per-task allowlist. Variables: bounded lowercase
locals (%name), %par1..%par8. Outcome submitted, never
delivered/completed. Audit names, never values. Broadcast action always
net.dinglisch.android.tasker.ACTION_TASK, also for market package
net.dinglisch.android.taskerm (only target differs). Receivers checked
first: none fails tasker_no_receiver (nothing sent, outcome
no_receiver); submitted carries receivers. taskerStatus (explicit,
gate-off callable) reports installed/version, permission, gate,
externalAccess unknown (unreadable, never probed), proxy/write posture,
last run/write. No inbound path.

Proxy reads: taskerList/Get/Export (explicit, no bundle) via vendored
tasker-mcp (MIT, pinned e45e576e; AllowRemote/emulator token write
stripped). Hardcoded 127.0.0.1:1821, gate before socket, token paired
phone-only (pairing rotates; no MCP reveal/rotate/forget), redacted from
XML. Limits: socket binds all interfaces (403 non-loopback), gate off
does not close port (disable TaskerMCP HTTP profile), reads leave full
config in shared storage unless delete-after-read succeeds
(sharedBackupFile). Export: private path+sha256, no inline XML.
taskerList globals: POST /vars/list, names only (sorted/deduped, no %):
globalsSource=varlist on success (globalsOmitted counts
skipped/overlong/over-cap), else globalsSource=unavailable +
globalsError/globalsDetail (failed/empty reply; empty globals proves
nothing).

Config writes: taskerPut/Delete/Import (explicit, no bundle) behind
separate phone-only write gate (default off) + bridge gate, pre-socket.
Asset v2 (1-frecency-rw1): only /import+/config; other mutating routes
405; v1 writes 405 (re-import + Setup + pair). Put/delete: write prefix
required (default MCP_, empty disables); snapshot first; diff outside
target refuses; dryRun diffs only; task puts via Import Data in place
(tasker_import_failed); re-read verifies (applied_unverified honest,
verifyDetail names shape). Import: whole-config, dryRun first,
confirmSnapshotSha256 = fresh snapshot sha or refuse;
anonymous/duplicate refuse; token preserved. Writes persisted=false:
vanish on Tasker restart unless saved in editor.

## Muse

museStatus verifies presence/handlers at runtime; no Muse API/deep link
invented. museOpen launch/shareText/processText falls back to launch,
reported. deepLink expands owner template (bridgesUpdate
muse{deepLinkTemplate}), package-pinned; dictate hands it a transcript;
askNotification posts Ask-Muse notification. Explicit command.museOpen.

## Roles, shortcuts, share, intents

rolesList: home/sms/browser/dialer/assistant. Only HOME requestable
(roleRequest); others open default-apps. appShortcuts/shortcutLaunch/Pin
need shortcut-host permission; hidden apps excluded without authority.
ownShortcutsPublish: closed kinds, owner-only. shareSend: text/files to
allowlisted destinations/chooser; explicit targets owner-only; own
authorities refused; files to quota-bounded outbox, re-shared via
FileProvider, 24 h; private paths refused, sender grants never
forwarded. Received: private inbox only while share bridge on (24 h TTL,
ask-first; text auto-forward allowlisted only). shareInboxList/Manage
owner-only. intentTyped: one explicit-component intent, typed bounded
extras; explicit command.intentTyped, no bundle; closed flag allowlist,
URI grants never forwarded, own-package refused, target exported.
