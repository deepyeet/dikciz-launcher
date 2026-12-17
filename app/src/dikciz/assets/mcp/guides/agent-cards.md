# Proactive agent cards, verified actions, layout batches

## Agent cards

Post structured home cards with agentCardPost: kind
briefing/alert/approval/status, priority low/normal/high/urgent,
plain-text title/body, mandatory expiry (default 24h, max 7d),
optional dedupeKey (re-posting updates your card instead of adding
one), and at most 4 allowlisted actions: approve, decline, dismiss,
snooze, openPage (existing pageId), launchApp (currently launchable
component only), openUrl (https only). Cards are data, never HTML
and never arbitrary intents; unknown action fields are rejected.

Approval cards require approve and decline. The owner tap records
the decision and publishes agentCardAction on the change feed; the
card executes nothing itself. Observe the decision through a named
event consumer (events.read.v2) or agentCardsList with
includeResolved, then act through your own granted commands.

agentCardManage dismisses or snoozes your own cards; you cannot act
on (approve) a card through MCP. Scoped actors see only their own
cards. Posting is rate-limited per actor, capped by maximum active
cards, and subject to owner quiet hours (default 23:00-07:00 local;
non-urgent cards are hidden, urgent only if policy allows) and the
scoped priority cap (default high; urgent needs owner policy).
agentCardsPolicy get reads policy; set is owner-only.

## Verified actions

verifiedAction runs one allowlisted inner command through the full
grant pipeline under your actor, then polls a postcondition:
foregroundPackage, launcherPage, semanticNodePresent/Absent,
accessibilityNodePresent, notificationAbsent, configRevision,
deviceState, packageInstalled/Absent. States: verified,
unverified (observed only through a coarse or unavailable source,
for example usage-derived foreground or no accessibility service;
never proof), timeout with last observed state, action_failed.
Needs command.verifiedAction plus the inner command and
postcondition read grants. Input injection (tap, longPress,
setText, scroll, accessibilityAction) is presence-gated: denied
while the keyguard is locked or the phone is in hand with high
confidence.

## Atomic layout batches

layoutApply applies 1..64 operations (pageCreate, pageDelete,
pageRename, pageMove, pageLock, setHomePage, widgetAdd
html/appGroup/scriptDashboard, widgetDelete, widgetPatch,
widgetMove, widgetResize, gridSet, themeApply, selectPage) as one
save. expectedConfigRevision is mandatory CAS: read configRevision
from configGet/homeGet first; a mismatch returns
config_revision_conflict and saves nothing. dryRun:true returns the
redacted diff against that exact base and writes nothing. Each
operation is re-checked against its own command grant
(launcher.edit.v3 is the superset bundle). Provider-widget add is
excluded because owner bind approval is not atomic.

Auto-filing recipe: consumer-read packageChanged from the change
feed, classify the new package, read the current configRevision,
layoutApply with dryRun to preview, apply with the same CAS, then
ack the consumer. On historyGap, resync from homeGet/appCatalogue
instead of trusting the feed.

## Intent catalogue

intentCatalogue is read-only discovery: exportedActivities,
deepLinks (bounded resolution probes; host-specific app links that
do not match the generic probe are absent, not guessed) or
shortcuts (needs default-launcher shortcut-host permission).
Package visibility is PackageManager-filtered. Launching arbitrary
exported activities is not granted by the catalogue.

## Change feed

configChanged, packageChanged, appLaunched, agentCardPosted and
agentCardAction are journal-always metadata events, recorded even
with no script subscription. Payloads carry revisions, counts,
package names and card ids only, never config or card content;
notification/calendar/clipboard content fields and action tokens
never enter the journal. events.read.v2 consumers see exactly this
metadata set through named durable cursors; ack after handling and
handle historyGap by resyncing.
