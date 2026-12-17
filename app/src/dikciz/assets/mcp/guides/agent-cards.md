# Proactive agent cards, verified actions, layout batches

## Agent cards

Post structured home cards with agentCardPost: kind
briefing/alert/approval/status, priority, plain-text title/body,
mandatory expiry (default 24h, max 7d), optional dedupeKey, at most
4 allowlisted actions: approve, decline, dismiss, snooze, openPage,
launchApp (launchable component only), openUrl (https only). Cards
are data, never HTML or arbitrary intents.

Approval cards require approve and decline. Card actions require a
real owner touch on the home surface: semantic tap, verifiedAction,
accessibility action/gesture and owner-token paths are refused, so a
posting agent cannot approve its own card. The owner touch records
the decision and publishes agentCardAction on the change feed; the
card executes nothing itself. Observe the decision through a named
event consumer (events.read.v2) or agentCardsList with
includeResolved, then act through your own granted commands.

agentCardManage dismisses or snoozes your own cards; you cannot act
on (approve) a card through MCP. Scoped actors see only their own
cards, in agentCardsList and the semantic snapshot. Accessibility
trees and screenshots show all actors' cards together, so every
card is redacted/masked there for non-owners, grant or not.
Posting is rate-limited per actor
(stamps survive card expiry/prune), capped by maximum active cards
with owner-reserved fairness, and subject to owner quiet hours
(default 23:00-07:00 local; non-urgent cards are hidden, urgent only
if policy allows) and the scoped priority cap (default high; urgent
needs owner policy). Dedupe updates cannot change kind, actions, or
an approval card's title/body; bidi controls are rejected.
agentCardsPolicy get reads policy; set is owner-only. A corrupt
card/policy store fails closed.

## Verified actions

verifiedAction runs one allowlisted inner command through the full
pipeline under your actor, then polls a postcondition
(foregroundPackage, launcherPage, semantic/accessibility node,
notificationAbsent, configRevision, deviceState, package
installed/absent). States: verified, unverified (coarse/unavailable
source, never proof), timeout, action_failed.
Needs command.verifiedAction plus the inner command and
postcondition read grants (notificationAbsent needs the
notifications grant specifically). Input injection (tap, longPress,
setText, scroll, accessibilityAction/Gesture/GlobalAction) is
presence-gated on every path: denied while the keyguard is locked
or the phone is in hand with high confidence.

## Atomic layout batches

layoutApply applies 1..64 operations (page/widget/grid/theme/
selectPage) as one save. expectedConfigRevision is mandatory CAS
(read configRevision first; mismatch saves nothing). dryRun:true
returns the redacted diff and writes nothing. Each
operation is re-checked against its own command grant
(launcher.edit.v3 is the superset bundle; scripts need the
dedicated commandLayoutApply bucket, not commandLauncher).
Provider-widget add is excluded because owner bind approval is not
atomic.

Auto-filing: consumer-read packageChanged, classify, read
configRevision, dryRun, apply with same CAS, ack. On historyGap
resync from homeGet/appCatalogue.

## Intent catalogue

intentCatalogue is read-only discovery: exportedActivities,
deepLinks (bounded probes; unmatched host links absent, not
guessed), shortcuts (shortcut-host permission). PackageManager-
filtered; no launch authority.

## Change feed

configChanged, packageChanged, appLaunched, agentCardPosted and
agentCardAction are journal-always metadata events, recorded even
with no script subscription. Payloads carry revisions, counts,
package names and card ids only, never config or card content;
known content fields and location coordinates are stripped
recursively before journaling. Legacy events.read/commandAudit
never receives the new feed types; events.read.v2/commandChangeFeed
alone sees exactly this metadata set through actor-namespaced
named durable cursors; both epochs read the full journal. Ack after
handling and handle historyGap by resyncing.
