---
title: "Changelog"
description: "Read Frecency release changes and migration notes for the launcher, widgets, automation, assistant, access controls and documentation."
permalink: /changelog/
nav_order: 10
---

# Changelog

## [Unreleased]

## [0.121.0] - 2027-01-02

### Added

- **Connect a client by typing its code.** Under
  **Settings > Remote access > Connect a client**, a
  client shows a short code, you type it on the phone,
  and you choose what it may do (Look only, Organise
  home, Operate this phone or Custom) and for how
  long. Pairing never grants full owner access, shell,
  files, whole-configuration replace/reset/undo,
  backups, token or policy management, bridge
  run/send/open commands, control-plane administration
  or the appearance theme file, and every paired token
  expires. A full-owner token can be replaced with a
  limited one this way; the old token keeps working
  until the new client's first login has succeeded.
  `scripts/frecency-control.py pair` is the matching
  client command.
- **Choose where text and links are sent.** Under
  **Settings > Bridges**, pick the assistant app that
  receives text and link sends, or keep the default
  with chooser fallback when it is absent.
- **Moved package beside the old app.** A
  `dikcizMoved` build flavour carries the same product
  as `io.github.deepyeet.frecency` so both apps can
  install side by side; restoring a backup from the
  other package gets a move checklist, with Home last.
- **Backup comparison.** Two real backups can be
  compared by key name only (Move and Week modes)
  without printing values.

### Changed

- **Agent category proposals.** A limited token with
  `launcher.edit.v7` can no longer create, rename,
  delete, assign or unassign categories directly. It
  proposes memberships instead
  (`frecency_category_manage` action `propose`, up to
  200 apps with a short reason each), and the rows wait
  in **Review suggestions** with an **Agent** badge and
  the client's name until you apply them; Undo works as
  before. Proposals expire after 14 days, are withdrawn
  when their token expires, is disabled or is revoked,
  and are excluded from backups. Full-owner tokens and
  explicit `command.categoryManage.action.*` grants
  keep direct writes. This adds one registry cell,
  `categoryManage(action=propose)`.
- **Repository workflows.** The upstream pipeline,
  mirror and signing workflows are removed; the repo
  now carries only Frecency-owned test, docs, detekt
  and tsnet-check workflows, with no signing secrets.
  Signing stays on the owner's machine.

### Known limits

- The extensible-widget platform (widget P1) is
  parked and not in this release; widgets behave as
  in 0.120.0.
- The embedding category student is not merged; it
  failed its sealed gate, so category suggestions use
  the same tables and model as 0.120.0.

## [0.120.0] - 2026-12-31

### Added

- **Known-apps category suggestions.** Category
  suggestions now also use a bundled table of 2,609
  labelled apps the popular-app table lacks, shown
  with a **Known** badge in **Review suggestions**
  and as the `KNOWN_APP` evidence tier (score 75)
  to automation. It sits below the popular-app and
  manifest evidence, so nothing that filed
  automatically before changes, and it never calls
  an encryption-named app Finance. Known apps file
  automatically by default, like the popular table;
  **Settings > Apps > File known apps** turns that
  off and leaves them as suggestions only. The table
  publishes package names and their categories only,
  like the popular-app table. Rolling back does not
  move apps filed this way; each automatic filing is
  one saved change you can undo in the app.

### Fixed

- **Widget scrolling and moving.** A scrollable widget
  scrolled down now scrolls back up on swipe-down
  instead of paging away, and a widget dragged over a
  free hole at an odd offset can land there instead of
  being refused.

## [0.119.1] - 2026-12-31

### Added

- **Timed remote-access window.** Remote access can be
  enabled for a bounded window (1 minute to 7 days from
  the owner controls) and pauses itself when the window
  ends, keeping tokens exactly like a manual pause. The
  first look after expiry writes the pause down, so
  turning the clock back cannot revive the window.
  Pausing by hand or setting a new owner password
  clears any pending deadline.
- **Self-disable kill switch.** A remote credential can
  disable itself with `remoteTokens` action
  `selfDisable`, no grant needed: it switches off only
  its own record (anything derived from it stops too)
  until the owner re-enables it, and owner policy
  cannot block the switch. The owner password pauses
  all remote access the same way. This adds one
  registry cell, `remoteTokens(action=selfDisable)`;
  nobody gains authority over anything but itself.

### Fixed

- **Edge swipe starting on a widget.** At the end of a
  page row, a swipe that starts on an HTML widget now
  starts the page drag and settles back like a swipe
  from empty space, instead of going dead. A mapped
  swipe blocked over a widget behaves the same way and
  still does not fire its mapping.

## [0.119.0] - 2026-12-30

### Added

- **One press out of the app list.** Back, Escape or a
  swipe down at the top of the app list now closes it
  in one press, even with the keyboard open, search
  text typed or scopes expanded. Inside an opened
  category or an active filter, Back still steps up
  one layer at a time, and a gesture-filter scrub is
  always cancelled first. **Settings > Search and
  predictions > App list Back** can restore the old
  step-through-layers behaviour for Back, Escape and
  swipe down. The choice is stored in a new
  `launcher.drawerNavigation` section that 0.115.0 to
  0.118.0 keep verbatim and ignore, so going back
  does not lose it. Automation reads and writes it
  through the existing `appearanceGet` /
  `appearanceSet` drawer scope as `backBehavior`
  (`one_press` or `layered`); this enlarges what
  those existing grant cells reach, with no new tool,
  cell, grant or permission.
- **Ranking page covers all six weights.**
  **Settings > Search and predictions > Ranking** now
  also exposes the notification and burst weights,
  completing the six frecency weights. The
  notification weight counts only while Notification
  access is on and defaults to 0.

### Changed

- **Provider widgets honour their style.** Android
  app widgets now draw the frame, background,
  padding and corner radius their style asks for
  instead of being clipped to a fixed radius, are
  dimmed once when disabled, and the widget picker
  shows the Android 12+ `previewLayout` where the
  provider offers one.
- **HTML widgets draw one frame.** The native frame
  owns the background, border and radius, so a
  translucent widget background shows the wallpaper
  through; palette colours keep their alpha in CSS,
  app icons render through the native icon pipeline
  with the current appearance, and bundled widget
  chips follow the theme instead of hardcoded dark
  colours. The grouped Frequent widget reserves room
  for its cluster label chip and rail gutter, so
  row-one labels are no longer clipped.
- **Filter map tidied.** Holding Filter no longer
  draws a floating label pill over the map bands;
  the status pill at the top names the current
  sector and count, the panel stays below the filter
  pill at large font sizes, and the landscape list
  no longer overlaps the search bar.

### Fixed

- **Smart-features undo is exact.** Undoing
  **Turn on all** now restores the exact prior
  smart-defaults state, including a declined or
  absent stamp, refuses if that state changed since
  confirming, and refreshes agent cards and drawer
  inputs.
- Android Lint is back to zero errors on the Dikciz
  build, including accessibility delegates that
  could crash on Android 8 to 9 and genuinely unused
  resources removed.
- The packaged Tasker bridge guide now documents the
  market-package action, the no-receiver result and
  how `taskerList` reports globals.

## [0.118.0] - 2026-12-29

### Added

- **App rules page in Settings.** **Settings > Search and
  predictions > App rules** exposes the per-app frecency rules
  and named query lists previously reachable only over
  `frecencyUpdate`: per-app pin, temporary pin with expiry and
  optional tray, demote multiplier, boost multiplier, exclude
  from Frequent, don't learn (pruning graph and query memory
  immediately), search aliases, tags, and owner note, plus
  smart groups and saved searches (add, rename, edit query,
  delete). **What Frecency learned** rows now open the same
  per-app rule editor. Hidden and archived apps are never
  listed or counted before opening the existing **Hidden apps**
  reveal. Every edit validates and saves through the same
  codec bounds and undo journal as `frecencyUpdate`, clearing
  all remaining pending D29-14 entries from the Settings/MCP
  parity table.
- **Ranking page in Settings.** **Settings > Search and
  predictions > Ranking** exposes the frecency ranking
  parameters previously reachable only over `frecencyUpdate`:
  preset, launch/foreground/recency/search-selection weights,
  decay half-life, history window, hysteresis margin, daily
  churn budget, ranking freeze (start, end, label), and
  **Reset ranking to defaults**. Every change validates and
  saves through the same codec bounds and undo journal as
  `frecencyUpdate`.
- **Drawer layout over MCP.** `appearanceGet` and
  `appearanceSet` with `scope: drawer` now carry an inner
  `organization` object with six layout keys: `browseMode`,
  `categoryPresentation`, `sectionCollapseMode`,
  `withinCategorySort`, `categoryOrder` and
  `gestureFilterMode`. **This enlarges what the pending
  `appearanceGet(scope=drawer)` and
  `appearanceSet(scope=drawer)` grant cells reach** (no new
  cell, grant, command or input property): a reader sees
  these six values and a writer can change them. Reads carry
  no counts, names, pins or exclusions. A write takes only
  these six, never `taxonomyAxis` or
  `autoCategorizeNewApps`, refuses the whole request on
  anything else, moves no app, and is one undo step.
  `clear: true` still resets the drawer options only and
  cannot be combined with `organization`.

### Changed

- **Graph cold-start prior measured in shadow only.**
  A hand-written domain transition table (not learned
  behaviour) is now scored in the existing shadow
  evaluation from event 0, in slices of earlier
  history, against no-graph and learned-only arms on
  real search/surface candidate lists. It changes no
  live ranking, label, category or backup, and stays
  off unless the owner turns it on after seeing
  real-phone numbers. The totals appear as
  `shadowEval.coldStartPrior` in `frecencyExplain`,
  bounded to the first 600 log events so explain stays
  fast at the 4,000-event log cap.

- **Known-app category table grew; classifier model
  unchanged.** The audited popular-app table now covers
  2,258 packages (was 982), filled to its existing
  64 KB cap with audited encryption, password, 2FA and
  VPN apps first (including OpenKeychain), then other
  eligible F-Droid packages. A retrained keyword model
  was measured once on a locked, developer-disjoint
  491-row test set frozen before training and did not
  beat the shipped model (package+label+permissions
  coverage 65/491 vs 106/491, bucket precision
  47/65 vs 87/106), so it was not shipped; the raw
  result is recorded in the test resources.

- **Phone-only refusals say where to go.** A refused gate,
  bridge, data-surface, remote-access, tsnet, policy or Root
  change now names the Frecency Settings page on the phone.

- **Holding Filter now shows the whole drawer, drawn
  small.** One full-width band per group, in the order the
  slide already used (first group nearest the thumb), with
  the group's name, its apps' icons and `+n` for the rest.
  The current band is highlighted, the others fade, and its
  name also shows above your thumb. The slide itself is
  unchanged. A tap opens the same bands as a scrollable
  list, read by TalkBack as name and count (for example
  "Finance, 12 apps"; it no longer reads app names). Where
  the bands would not fit (landscape, a split screen wider
  than it is tall, many groups on a short screen, very
  large text) holding shows the compact list as before.
  With the keyboard up, holding Filter puts it away and
  draws the map at full height without it coming back, and
  a thumb that has not moved no longer changes the group
  while the keyboard leaves. Hidden, archived and
  don't-learn apps appear in neither the icons nor `+n`.
  Icons are only read from those already loaded; one not
  loaded yet draws as a circle. The zoom-in animation is
  skipped when motion is reduced.
- **One phone-only Root gate.** Root shell commands
  (`shell`, `shellStream`, `shellSessionStart` with
  `root=true` or `backend=root`) and root
  `appAction(forceStop)` now sit behind a dedicated,
  phone-only gate stored in its own private file
  (`filesDir/control/root-gate.json`, outside
  `privileged.json`, backups, configuration and share
  presets). It is **off by default** (*Never on*).
  **Automations using `root=true`, `backend=root`, or
  root force-stop stop working until the owner turns
  the gate on on the phone** in **Settings > Power and
  automation > Root access**. While the
  gate is off, no shell entry point, force-stop call,
  availability probe or app-menu open starts `su`, except
  the owner's own Turn on / Check probe (`su -c id`) and
  a fixed-command group cleanup (`killOwnRootGroup`) for
  root process groups Frecency itself started.
- **Root access and Termux pages, token warnings, and
  honest shell docs.** **Settings > Power and automation >
  Root access** (also linked under Access, searchable via
  "root", "magisk" and "su") shows the four plain-word
  states (*Never on*, *On*, *Off, not checked*, *Damaged*),
  a real-owner-touch switch and **Check** action (running
  the up-to-15 s `su` probe off the main thread with
  progress and disabled controls), suspended-token
  reaffirmation, real-touch **Reset**, clear error
  reporting if saving the off state fails, the after-off
  Magisk removal guidance, and the honest limits below.
  The token editor shows an explicit shell-authority
  warning beside shell grants, plus a Root-on reminder
  that app-level shell requires the root permission too.
  **Settings > Power and automation > Termux** (also
  linked from Access and Bridges, searchable via "termux")
  adds a dedicated three-step checklist (bridge gate,
  Android `RUN_COMMAND` permission, and
  `allow-external-apps`, shown as "Cannot be checked until
  a command runs"), the F-Droid/GitHub build requirement,
  and a separate note that Termux may hold its own Magisk
  grant. Stale documentation and MCP tool descriptions
  claiming `shell`/`shellStream`/`shellSessionStart`
  request root by default are corrected to match reality
  (app sandbox by default; explicit `root=true` or
  `backend=root` behind the phone-only Root gate).
- **Root gate phases, shell routing and App-shell
  containment.** The gate has four phases: *Never on*,
  *On* (millisecond epoch and reaffirmed holder set),
  *Off, not checked* (written atomically **before**
  probing `su -c id`, and written on Turn off or Reset
  because Magisk may still allow Frecency until removed
  in Magisk and confirmed with Check), and *Damaged*
  (fails closed until owner reset). One route classifier
  resolves `(backend, root)` before grant and policy
  evaluation: omitting both `backend` and `root` now
  routes to the app sandbox (`App`), `backend=root` with
  `root` omitted is canonicalised to `root=true` before
  grants and policy rules run, and contradictory
  combinations fail validation. While Root is *On*,
  scoped tokens need root authority for the same command
  even on the App route, pre-epoch holders and their
  descendant tokens are suspended (`root_gate_suspended`)
  until reaffirmed on the phone, and Root commands carry
  the Shizuku destructive-command refusal list
  (`root_command_refused`) and 120 s / 256 KiB caps.
  While Root is *Off, not checked* or *Damaged*, scoped
  App-uid shells are refused (`root_gate_shell_refused` /
  `root_gate_corrupt`). Force-stop resolves one backend
  (Shizuku or Root) and enforces that gate with no
  fall-through.
- **Shell session ownership and output dropping.** Shell
  sessions now record the starter, route and root phase
  at start: Root sessions and App sessions started
  outside *Never on* are visible only to the starter and
  the owner (hidden even from `shellSessionsList` totals
  for other callers), while ordinary *Never on* App
  sessions remain readable across connections. Turning
  Root off stops running Root and scoped App one-shot
  shells, streams, sessions and jobs (killing tracked
  `setsid` process groups and withholding output; any
  background root child left in a one-shot's process
  group is also killed when the one-shot finishes) and
  drops their retained output (`outputDropped: true`),
  including stored result text and `stdoutTail` on
  finished Root command jobs (and scrubbing any leftover
  Root job output on disk at startup or withholding it on
  `jobStatus`), while leaving the owner's own App
  one-shots and sessions running. Turning Root on
  immediately stops running scoped App one-shots (and
  their nested children and pipelines) and streams that
  no longer pass the App-shell check. UI force-stop
  controls (`app_menu:more:force_stop`,
  `app-action:confirm`) require a real owner finger touch
  (while `drawer:app-actions:*` and `app_menu:action:more`
  remain automatable), and `automationDispatch`
  accessibility actions and gestures refuse scoped
  control of Frecency's own window.
- **Smart features are on by default.** New installs and
  Reset Home start with the keyboard opening with the
  drawer, app-graph and query-memory learning, context
  signals, everyday-word search, dynamic Frequent ranking
  and smart in-category sorting on. Existing installs get
  the same change once, after the first Home frame, with
  a "Smart features are on" card listing every change:
  Keep, Undo all, or Review. Nothing new is recorded
  until that card has been shown. A switch you had
  deliberately turned off stays off, your category order
  and browsing mode are only offered, and your grouping
  is never refiled. Turning anything off afterwards
  sticks. Restoring an older backup offers the change
  instead of applying it. Settings > Search and
  predictions > Turn on all smart features does the same
  on request, with a confirmation and Undo. Bluetooth
  context asks for no permission; without it the signal
  is simply absent.

- **The keyboard opens with the app drawer.** New installs
  and Reset Home now write `openKeyboard` on; existing
  installs are switched once by the smart-defaults change
  below, with a notice and Undo. One Settings switch
  (Search and predictions) turns it off, and turning it
  off sticks. Swipe down, the new hide button in the
  search field, or Back each put only the keyboard away;
  a second swipe down closes the drawer. In landscape or
  split screen, and with TalkBack touch exploration on,
  the field is focused without raising the keyboard; a
  hardware keyboard types straight into it. An opening
  from MCP, a job or a script never raises the keyboard
  unless that call asked for search. The Filter handle
  stays visible above the keyboard, and using it puts
  the keyboard away without bringing it back.

- **No search bar at the top of Home.** The bar above
  the pages is retired, with its Settings switch; Home
  content reclaims the space. Swipe up, the Search
  shortcut, typing on a hardware keyboard, or the
  `openSearch` gesture open drawer search, which now
  opens with the keyboard. A configuration written by
  an older build still loads (the old `topSearchBar`
  key is ignored and never written back), and a backup
  containing it restores. MCP `chromeSet` with
  `topSearchBar` now fails validation as an unknown
  property, and `chromeGet` no longer returns it.
- **Frequent widget: no search bar, labels never cut.**
  The bundled Frequent apps widget loses its search row;
  search lives in the drawer, which now opens with the
  keyboard. Filter is the last tile in the grid, the
  same size as an app tile: hold and swipe to filter,
  tap it to clear a held filter. Label space follows
  your font size, with two lines when they fit, so
  names are no longer clipped at large fonts. Placed
  copies you have not edited refresh in place; edited
  copies are left alone.

- **App graph replay no longer invents links.** When
  the graph is first built from your launch history —
  and once, to rebuild graphs made by older builds —
  a start that cannot be learned (hidden, don't-learn,
  or an app with both a personal and a work copy) ends
  the session instead of disappearing, so the apps
  either side of it are not linked. Replay now also
  runs when only the surfaces switch is on. One limit
  remains: don't-learn, frozen and automation starts
  are not in the history, so replay can still link
  across one of those; recording them would break the
  promise not to record them.

### Fixed

- **Privileged gate lookups fail closed.** `gate()`,
  `withGate()` and bridge capability lookups are now
  exhaustive and throw `unknown privileged feature`
  instead of aliasing an unknown name to notifications.
  `privilegedUpdate` refuses `patch.root` without
  mutating privileged or root-gate state.
- **Dormant-holder suspension cannot be sidestepped.**
  A token minted after a gate or bridge was enabled, by a
  token that predates it, is now suspended for that
  feature in every family (lifecycle, accessibility,
  notifications, Shizuku and the bridges) until you
  reaffirm it or its pre-enablement ancestors on the
  phone. The dock Accessibility and Notifications tiles
  previously recorded a counter instead of the time, so
  turning a gate on from the dock suspended nobody; they
  now enable through the same phone-only path as
  Settings, and a stored counter epoch is repaired to
  the present time at process start, suspending
  pre-existing holders until reaffirmed. One remainder
  cannot be recognised: a gate that first had a proper
  epoch and was later toggled from the dock. If that
  might be you, turn the gate off and on once.
- **Category suggestions: permissions no longer choose
  the category.** A PGP app holding NFC, camera and
  biometric permissions was suggested for Finance,
  because the permissions outweighed its name. The
  keyword model now only counts a hit when the app's
  text already points at the same category, and an app
  whose name says encryption (PGP, GPG, OpenKeychain,
  KeePass, authenticator and the like) is suggested
  for Security & Privacy, never Finance, unless the
  bundled known-app table or an explicit Android role
  says otherwise.
- **Review suggestions works and explains itself.**
  Unticking a row in the sheet flipped it straight back
  on, so nothing could be deselected; rows now report
  through the switch only, and the sheet refuses the
  combination that caused it. Ungrouped apps with no
  confident suggestion were simply absent; they are now
  listed under **No confident suggestion**, with a weak
  lean shown as a question where there is one, and each
  opens the category picker for manual filing. The
  **Suggest** pill and the overflow entry show while
  ungrouped apps still need a decision, not only when a suggestion
  does. **Dismiss** still dismisses only unticked
  suggestions.

### Known limits

- **Downgrading below 0.118 is unsupported for root
  safety.** 0.117 has no root gate, so any token with a
  `root=true` grant can run root if Magisk still allows
  Frecency. Remove Frecency in Magisk **before**
  downgrading. Because `filesDir/control/root-gate.json`
  is separate from `privileged.json`, 0.117 leaves it
  untouched and upgrading back preserves its state.
- **Honest boundaries of the Root gate.** A shell grant
  is control over Frecency's own uid and private files
  (including the gate file): these rules hold back a
  limited or misled agent, not a hostile holder of a
  shell grant. Clearing Frecency's app data forgets gate
  state while Magisk's grant remains; pre-0.118 installs
  may already have a Magisk grant from earlier app-menu
  probes; Android's Shell uid (used by Shizuku) can hold
  its own Magisk grant independently of Frecency.

## [0.117.0] - 2026-12-28

### Added

- **Grouped app list, rebuilt**: the top category
  chip bar is gone. Categories show as collapsible
  sections with a four-icon quick look when folded
  (remembered, one-row peek, or fully collapsed),
  or as category items you tap into, with Back
  returning to the cards. The overflow menu switches
  view style, app sort and category order, and
  collapses or expands every section. A **Filter**
  handle in the bottom thumb corner filters by
  category when you hold it and slide up, jumps to
  a section instead if you choose that in Settings,
  and opens a tap-to-choose list on a plain tap.
  The active filter stays as a pill until Back or
  the pill clears it.
- **Choose how apps are grouped**: a new home asks
  **Group your apps** — **Purpose**, **Life
  context**, **Activity mode**, or **No
  categories** — and files the apps it is sure
  about once, in the background. The rest stay
  **Ungrouped**. **Category grouping** under
  Settings, Apps can preview and switch the
  grouping later, with Undo.
  **Group new apps** files a newly installed app
  only when Frecency is sure; it is on for a new
  home and off for a home you already had.
- **Sorting that stays put**: within a category,
  apps sort A–Z, by your order, recently used,
  recently installed, or **Smart** (your launch
  habits and predictions). Categories order by your
  order, most apps, or Smart. The order is frozen
  while the list is open. A home you already had
  keeps A–Z apps and your category order until you
  switch; a new home starts Smart.
- Automation: `frecency_category_suggest` reports
  the on-device classifier v2 evidence tiers;
  hidden, archived and don't-learn apps are left
  out unless the caller may see hidden apps.
  Adding, moving or removing an app yourself — in
  the list or through `frecency_category_manage` —
  pins that choice, so automatic grouping and
  suggestions never undo it.

### Changed

- The app list now opens with **no keyboard and no
  suggested strip** unless you turned them on. Tap
  the search field, or open search directly, for
  the keyboard; the suggested strip, when on,
  scrolls at the top of the list instead of pinning
  above it. Explicit `openKeyboard` and
  `showSuggestions` settings keep working.
- Back now steps out one layer at a time: filter
  overlay, keyboard, search text, search scopes,
  an opened category or active filter, then the
  list itself. Escape does the same. Closing the
  list no longer rebuilds it first, and the next
  opening is prepared in the background, so a warm
  open does no sorting on the main thread.
- **The Categories widget is removed**, not just
  hidden from the picker. A placed widget is
  dropped cleanly on load or restore, its raw
  configuration is archived inside the app for
  recovery, your categories are kept exactly, and
  a home that had the widget on opens the grouped
  app list. Automation can no longer place one;
  `frecency_add_widget` with `categories` fails
  with a pointer to the app list, and backup
  preview, restore, config replace and config seed
  report how many widgets they migrated.
- New grouping settings live in
  `launcher.drawerOrganization`, which 0.115.0 and
  0.116.0 keep verbatim and ignore, so going back
  does not lose them. An update never regroups,
  re-sorts or re-orders a home you already have.

### Known limits

- Automatic grouping only files apps on the
  high-confidence evidence tiers; everything else
  stays Ungrouped or is offered as a suggestion to
  review. Scores are ordinal evidence tiers, not
  probabilities, and classification runs entirely
  on the phone.
- No new permissions, tools or grants in this
  release. The automation surface narrows by the
  removed Categories widget.

## [0.116.0] - 2026-12-28

### Added

- **Grouped app list**: the app list can show one
  icon section per category, in your category
  order, then Work, then Ungrouped. Tap a header
  to collapse it, tap a category chip to jump to
  its section, and hold a header for the category
  options. An app in several categories appears
  in each. Typing still searches the whole list.
  An installation that already had a configuration
  stays A–Z until you tap **Grouped** or choose
  **App list grouping** under Settings, Search
  and predictions; a new configuration starts
  grouped, and sections appear once at least two
  categories hold an installed app. The choice is
  stored in `launcher.categoryOrganization`,
  which 0.115.0 keeps verbatim and ignores, so
  going back to 0.115.0 does not lose it.
- **Review suggestions**: when ungrouped apps
  have a suggested category, the Ungrouped header
  carries a **Suggest** pill. It opens a review
  sheet showing each suggested app and why —
  an exact catalog match, Android's own app
  category, keywords, or similarity to one of
  your categories. Nothing changes until you tap
  **Apply selected**, and Undo takes it back.
  Unchecked rows are remembered as dismissed.
  Adding or moving an app yourself pins that
  membership, so suggestions never propose
  undoing it; **Unpin / Allow suggestions** in
  the app's **Add to category** sheet releases
  it; **Remove from** a category in the same
  sheet takes the app out and records that
  choice, and Settings, Apps can reset
  dismissed suggestions. A shared layout leaves
  pins and dismissals out; a full backup keeps
  them.
- Automation: `frecency_category_suggest` now
  reports an `evidenceTier` per suggestion. Its
  score and confidence are ordinal encodings of
  that tier only, not probabilities.
  `frecency_frecency_explain` gains paired
  shadow comparisons (`pairedCandidates`)
  against the shipped ranker on your own launch
  history. Aggregates only, shadow-only; live
  ranking does not change.

### Changed

- The Categories widget is no longer offered in
  the widget picker; categories live in the app
  list now. A Categories widget already placed
  keeps working, and removing it keeps all
  categories. Automation can still place one.
- Search no longer counts the same transition
  twice when graph search is on, and a stale,
  hidden or don't-learn last app no longer
  anchors search or suggestions. With graph
  search off, ranking is unchanged.

### Fixed

- Frequent and suggestion labels are no longer
  cut off when the search bar is at the top or
  the font is large. Whole rows drop instead of
  slicing a label, and the widget reports how
  many cells really fit.
- `frecency_category_manage` now treats the
  personal and work copies of an app as separate
  memberships instead of mixing them up.

### Known limits

- Category suggestions are suggest-only. There
  is no automatic assignment of new apps
  (`autoNew`), no agent proposal workflow, and
  no trained student classifier in this release;
  all three are deferred until they can be
  measured honestly on a real phone. On a frozen
  held-out split of the catalog, the classifier
  suggested for about 28% of apps and was right
  about 85% of the time it suggested; the rest
  abstained rather than guess.
- Graph search, query prior and graph surfaces
  stay off by default. The paired shadow numbers
  exist to decide that later, on real launches.
- No new permissions, tools or grants in this
  release.

## [0.115.0] - 2026-12-27

### Added

- **Look and feel**: Light, Dark, and Follow phone
  appearance modes, Reduce motion (fade instead of
  moving or growing), and Haptics on/off under
  Settings, Appearance. Configuration keys
  `appearance.mode`, `appearance.reduceMotion` and
  `appearance.haptics` are written only when
  changed; older versions refuse a configuration or
  backup that contains them.
- **Icons and app names**: Small, standard, or
  large icon sizes; system, circle, rounded square,
  or square icon shapes; theme-tinted icons on
  Android 13+; and two-line app names by default
  (with a one-line option). Configuration keys
  `appearance.iconSize`, `appearance.iconShape`,
  `appearance.themedIcons` and
  `appearance.labelLines` are written only when
  changed; older versions refuse a configuration or
  backup that contains them.
- **Own app names**: rename any app from its hold
  menu (up to 40 characters). Search finds both the
  original name and your name, and full backups keep
  them (shared layouts leave them out).
  Configuration key `launcher.appNames` is written
  only when set; older versions refuse a
  configuration or backup that contains it.
- **Rebuilt app list and search**: opens as a
  4-column icon grid by default (or a list), with
  smooth finger-following open and close, an
  alphabet rail, suggested apps at the top, category
  and work filter chips, and optional hidden-app
  search by full name. Configuration keys
  `launcher.drawer.layout`,
  `launcher.drawer.openKeyboard`,
  `launcher.drawer.showSuggestions` and
  `launcher.drawer.searchHidden` are written only
  when changed; older versions refuse a
  configuration or backup that contains them.
- **New hold menu**: holding an app, folder,
  category, shortcut, taskbar icon, or empty space
  opens a compact menu right next to what you held
  (with a second page for extra actions and
  separate entries for personal and work copies).
- **Page overview**: tap the page dots (or choose
  Pages from the Home menu) to see all pages on a
  2D map, reorder or move pages, add a page at any
  free edge, rename, lock, set the home page, or
  delete a page with Undo.
- **New widget picker**: full-screen searchable
  picker with New folder first, Android widgets
  grouped by app (including work apps), and
  Frecency widgets. Tap to place in the next free
  spot, or hold and drag to place directly.
- **Power mode**: one switch under Settings, Power
  and automation. Off means no listening ports, no
  Tailscale node, no bridges and no automation.
  New installs start with it off; installs already
  in use start with it on. Turning it on needs a
  tap on the phone. Commands it blocks answer
  `power_mode_off`. It is not stored in the
  configuration or in backups.
- A new introduction: Welcome, Home app, a search
  to try, and a look to choose, with step dots,
  Back and Skip on every screen. New installs only.
- A card on the home, once, three days after an
  introduction that ended without Frecency as the
  Home app, and whenever that role is lost later.
- **Introduction again** under Settings, About.
- **Notification dots**, off by default, under
  Settings, Home and grid. A dot on apps that have
  a notification, spoken as "has notifications".
  Frecency keeps only which app, in memory. It
  grants nothing to widgets or automation, and
  Frecency's own snapshots and screenshots leave
  the dots out (a full display screenshot still
  shows the screen as it is). Configuration key
  `chrome.notificationDots` is written only when
  on; older versions refuse a configuration or
  backup that has it.
- **Pinning**: other apps' "Add to Home screen"
  shortcuts and widgets arrive as a sheet where you
  choose the page. Cancel leaves nothing behind, a
  locked layout says so, and Home offers Undo.
- **Android's screens as gestures**: Notifications,
  Quick settings, Recent apps, Lock screen and the
  Home menu can be assigned to any Home gesture.
  None is assigned by default. Recent apps and Lock
  screen need Frecency's accessibility service and
  say so without it. Once you use one of these five,
  an older version cannot read that configuration
  or a backup of it.
- **Search** and **Settings** app shortcuts on
  Frecency's own icon.
- **Picture fit** and **Picture dim** under
  Settings, Appearance, for Home's own picture.
  Configuration keys `background.fit` and
  `background.dim`, written only when changed; an
  older version cannot read a configuration or a
  backup that has them.
- An opened app grows out of its icon. Reduce
  motion turns that off.
- Paused apps show a grey icon. A Home tile of an
  app turned off in Android says so and offers
  App info, instead of "App is not installed".

### Changed

- **Dragging, folders, and resizing**: one drag
  gesture across Home, folders, categories, and
  Page overview with live landing outlines, icon
  swaps, hold-over-icon folder creation, and
  edge-drag page turns (including opening a new
  page on drop). Folders open as a clean panel with
  in-place rename and Own order / By use sorting;
  resizing shows a live size badge, fill buttons,
  and Undo.
- **Rebuilt Home, taskbar, and widgets**: finger-
  following page swipes, a clean taskbar and
  shortcut row, rebuilt Frequent and Categories
  widgets (fixing search/name overlap), and bundled
  HTML widgets updated to follow Frecency's colours
  and text size.
- **Rebuilt Settings**: grouped screens with
  persistent search across rows and choices, live
  theme and style previews, plain-English policy
  rules, red-section dangerous actions with verb
  confirmations and Undo, and one Access list for
  device and automation rights.
- TalkBack: each Home item and taskbar app is one
  stop, with every hold and drag as a named
  action. Titles are headings, and focus returns
  to where it was after a menu, dialog, sheet,
  the app list or Settings.
- A keyboard can no longer Tab behind an open
  menu, sheet, dialog, app list or Settings.
- Right-to-left layouts point arrows the right
  way, and Android's bold text also reaches the
  letter rail and drag captions.
- Hold, double-tap time and double-tap distance on
  Home now follow Android's own values (the distance
  was fixed pixels, so it was short on dense
  screens).
- A long press that has its own gesture action no
  longer also opens the Home menu.
- **Wallpaper** in the Home menu shows Android's
  choice of wallpaper apps, as Settings does, and
  says so when none can open.
- Sheets, dialogs, menus, messages and the
  Activity screen stay clear of a camera cut-out
  and side bars in landscape, and a tall sheet
  stops below the status bar.
- An app icon that loads late shows at once
  instead of staying a blank shape until the next
  redraw.
- Automation learns which app is in front from the
  accessibility service only with the accessibility
  second gate on. Before, the service being on was
  enough. With the service on and the second gate
  off, tracked app launches now finish
  `launch_unverified` (`privileged_gate_disabled`)
  right away instead of waiting five seconds and
  reporting `launch_not_observed`.
- Notification counts for ranking are recorded
  only while notification access for automation is
  on in Frecency. Android's notification access
  alone was enough before. To keep ranking by
  notifications, turn that switch on. Counts
  already recorded stay.
- Android's notification-access screen lists
  Frecency as "Frecency notifications".
- New installs keep their home in private app
  storage and ask for no file access on first
  start. File access is asked only when you adopt
  an existing `/sdcard/Frecency/` folder. Installs
  already in use stay where they are.
- On first start, Restore a backup opens Android's
  file picker instead of asking for a typed path.
- The first-start home is written when the
  introduction ends, not when you press Start.
- "Adopt a folder" is now "I already have a
  Frecency folder". The usage access button left
  the introduction; it stays in Settings.
- Backup and restore is a set of pages. New backup
  takes the password twice, then Android saves a
  copy named `Frecency <date>.frecency-backup`, or
  you share it. Restore picks the file first, shows
  what is inside and what is missing on this phone,
  and replaces nothing until you tap Restore. The
  typed archive path is gone; its automation name,
  `backups:path`, now names the button that chooses
  the file.
- The kept backups list shows date, size, content
  and version, and settings says how long ago the
  last backup was from 30 days on. No notification.
- Access is one card per right, each with why, on
  or off, and its own button. The skip button and
  the walk from one right to the next are gone from
  the screen. Automation can still use
  `settings:device-access:next` and `:skip`.
- Hide, Archive, Show less often, Don't learn and
  Always show now apply to one copy of an app,
  personal or work. After you use Hide or Archive
  once, an older version refuses that configuration
  or a backup of it. After Show less often or Don't
  learn, or Always show for a work app, it opens but
  sets your pins, boosts and similar choices aside.
  To be able to go back, make a backup with your
  present version before you install this one.
- Turning on MCP, Tailscale, Accessibility,
  Notifications, Shizuku, Termux or Tasker from the
  shortcut row now asks first, and the answer needs
  a finger. Turning them off works as before.

### Fixed

- Home no longer closes itself a moment after
  Android recreates its screen (a theme, wallpaper
  colour or display cut-out change, for example).
- Automation could turn on access shortcuts and
  change the remote password by tapping Frecency's
  own screens. A limited token with explicit tap and
  text rights could make itself owner this way. Both
  are now refused.
- Access tokens can be created and edited on the
  phone again. The form sent an old SMS field, and
  every save failed.

### Known limits

- Turning on remote access, Tailscale or another
  access switch on the phone needs a finger on the
  screen. TalkBack, a keyboard and automation taps
  are refused with a message, and nothing changes.
  Turning one off with its shortcut needs no finger;
  some Settings pages ask for one. One exception: a
  program with your remote password or an owner token
  can still turn on, by command, a Tailscale node
  that is already set up.
- Automation cannot change the remote password or
  the listen address through Frecency's screens or
  commands. On the phone, TalkBack and a keyboard
  can.
- The app is about 1 MB larger than 0.114.0.
- On an emulator, a cold start took 15 ms longer
  than with 0.114.0 (391 against 376 ms). The first
  movement of a page or the app list, opening the
  list and dragging missed their frame goals there.
  Not yet measured on a phone.
- There is no picker for your own Home picture yet,
  and its position cannot be set.
- Notification dots do not appear in HTML widgets,
  app pickers, the hold menu or on an icon while you
  drag it.
- In right-to-left languages the Home grid keeps its
  left-to-right order.
- While dragging, the landing outline can sit up to
  about one cell away from the icon. The item lands
  where the outline is.
- Very large text can break a long app name inside a
  word or shorten it.
- Some automation pages still use technical words.

## [0.114.0] - 2026-12-24

### Added

- App search is slower than in 0.113.0: about
  0.41 ms per search in an internal test with 512
  apps, up from about 0.22 ms. The cause is not
  known yet. 0.112.0 took about 0.70 ms.
- If Reset says something could not be deleted, run
  Reset again until it says "Learned history
  cleared", and only then restore a backup. If it
  keeps failing, restart the phone and run Reset
  again. Otherwise, if the restore fails, what
  Frecency learned about which apps follow each
  other can come back. Running Reset again removes
  it.

- **Compact snapshots, find-and-act, sequences
  (PA3-PA5)**: both snapshots accept `compact:true`
  with a fingerprint/`sinceFingerprint` unchanged
  answer; field text never appears. New
  `frecency_find_act` finds exactly one element in
  another app and acts with a required postcondition,
  or acts on nothing; launcher and
  permission/installer packages are refused.
  Sequences may include `findAct` steps; anything
  but `verified` stops the sequence. Full access
  includes finding and tapping things in other apps.
  The single tap command can also press buttons in
  Android's permission and install dialogs;
  find-and-act cannot. Discovery capture for the new
  tool and fields is still owed after install; the
  expected difference is recorded in
  `EXPECTED-DISCOVERY-DELTA.md`.

- **New, and off until you turn it on**: "Learn which
  apps follow each other", "Remember your picks in
  search", "Use this in the taskbar and Frequent".
  In a simulation, the last one made no measurable
  difference to how often the right app is one tap
  away. With it on, "After …" needs at least three
  real starts, so you will see it less often.

  **Before you go back to an older version**: once
  you have turned on one of these switches, older
  versions refuse the configuration. Make a backup
  before you install.

- **Settings screens (P3a)**: Settings is now eight
  screens — Home and grid, Search and predictions
  (including What Frecency learned), Appearance,
  Gestures and dock, Apps, Backup, Power and automation,
  About — with settings search at the top. Every existing
  setting keeps its place behind the same checks; gesture
  mappings, dock count and labels, usage access, undo of
  the last Home change, learned-history reset, signing
  certificate, privacy, licenses and a shareable crash
  report are now reachable on the phone. The crash report
  shows exactly what would be shared (version, flavor,
  Android version, date, exception type and frames; never
  the message or device name) and is only saved or shared
  through Android dialogs. Settings search is not stored
  or learned from.

- **Surface switches (SURF-CFG)**: Settings gains
  **Show reasons under taskbar icons**
  (`chrome.dockShowReasons`, default on), **Boost new
  installs** (`frecency.newInstallBoostEnabled`,
  default on), **Everyday words for apps
  (experimental)** (the existing
  `catalogAliasesEnabled`), and a per-widget
  **Dynamic ranking (Frequent)** switch on Suggestions
  widgets (`ranking: "dynamic"`; off keeps today's
  ranking). The same fields are settable over MCP
  (`frecency_chrome_set`, `frecency_frecency_update`,
  `frecency_widget_manage`). Defaults are never written
  to the saved configuration, so an untouched config
  stays readable by older builds. A non-default value
  (`dockShowReasons: false`,
  `newInstallBoostEnabled: false`, or a widget
  `ranking: "dynamic"`) is saved, and **older builds
  will not accept that configuration** — they refuse
  it rather than ignoring the key — until the switch
  is put back to its default. The home-return setting
  is now worded **Original page** (the page you left,
  default) versus **Chosen page** (the page marked as
  home); the saved key and behaviour are unchanged.

- **First run, Shape A grid, themes (P4)**: fresh
  installs get a skippable introduction (start fresh,
  restore a backup, or adopt an existing folder; the
  starter is written only on Start fresh or Skip and
  never over an existing home), a native Frequent grid
  widget (`layoutMode: "grid"`, 4 x 3, why-labels shown,
  dynamic ranking still off for new users), a top
  search bar (`chrome.topSearchBar`, on for fresh
  installs, off by default for existing homes),
  everyday-word search off, and no Shizuku/Termux
  tiles. Before any history the grid shows everyday
  installed apps labelled Suggested, display only.
  New opt-in themes: Light, OLED Black, Warm Paper,
  Slate, High Contrast, plus System and Material You
  (Android 12+; System before that), all passing WCAG
  AA contrast checks; the default theme is unchanged
  and colours are proposed pending owner pick.
  Privileged settings gains restricted-settings help
  for sideloaded installs. Saved `layoutMode: "grid"`
  or `topSearchBar: true` configurations are refused
  by older builds until switched back. Existing
  configurations are not changed by this release.

- **Drag and resize everywhere (P2.3)**: home widgets
  can be dragged whole, resized from a frame, combined
  by dropping onto another widget, and moved across
  pages (the drag survives the page turn; an unarmed
  combine hover refuses rather than dropping plain).
  Category tiles, popup shortcuts, Frequent/drawer
  cells and HTML widgets are drag sources to Home;
  Remove / Uninstall / App info stay reachable as top
  targets during a drag, and blocked drops say why
  (locked page offers Unlock). One drag at a time;
  cancelling never commits. TalkBack move actions and
  resize-frame semantics included. Physical-device
  Gate 0 checks (quick-drop onto a cross-page combine
  target, Home/screen-off mid-popup-shortcut-drag)
  are still owed.
- **Backup v3 and staged restore (P3b)**: full backups
  now carry the config tree, search documents (never
  the raw database) and optional usage history, with
  a re-enrolment manifest of fixed IDs and counts
  only — never secrets, tokens or first-run
  timestamps. Share backups are allowlist-only (no
  history, documents, manifest or learning data;
  wallpaper only on explicit opt-in). Restore is
  staged and crash-safe with a history choice and
  widget reconnect; v1/v2 backups still read, newer
  formats are refused with an update message. The
  whole private folder is closed to file tools, and
  every private store has a registered backup fate.
- **Everyday-words catalog cleaned (AN-PR1a)**: the
  app-alias catalog shrinks from 852 to 572 packages,
  every remaining entry confirmed by at least one of
  five provenance sources; 81 wrong package IDs
  corrected, 280 entries removed, and the crowding
  words `security` and `messaging` taken out. Search
  order violations and lost first results are zero in
  the gate harness. The catalog stays off for new
  users.

## [0.113.0] - 2026-12-24

### Added

- **Taskbar + why-labels (B3: TB1/SG0/FB1/RP1/SURF-T)**:
  the `recents` dock mode (the default) is now a taskbar.
  Recently used apps keep their slot while they stay on
  the bar and a returning app takes its old slot back;
  the most recent apps are always present, two slots are
  smart picks, pinned apps anchor the start, and slots
  past the visible width scroll as overflow (extra pins,
  then frequent order). Each icon carries a short reason
  under it (`5m`, `Often`, `Next`, `Pinned`). The reason
  line is shown by default and there is **no switch for
  it yet** — that arrives with SURF-CFG; until then,
  picking another dock mode is the way to remove the
  reasons. The taskbar is live in `recents` mode only;
  `static`, `frecency` and `predictive` are unchanged
  and are the rollback. Without Usage access the taskbar
  runs on launches from Frecency itself. Physical-device
  acceptance of the taskbar (feel, reason-line
  legibility, divider, scrolling overflow, rotation,
  TalkBack) is still owed; nothing here ran on a phone.

### Changed

- **Search latency (LAT1)**: exact prefilters and
  deferred detail in the fuzzy-search core cut the
  latency class from 698us to 228us median-of-medians
  on the gate harness. The change is bit-exact: golden
  hashes of full ranked output generated from the
  unmodified base tree reproduce exactly, locked search
  metrics and JS parity (102/102) are unchanged, and no
  score, order or admission rule moved. Nothing
  user-visible changes except speed.
- No new Android permissions, components or tools
  (195 tools, 21 merged permissions unchanged).
  **Discovery snapshot still owed:** the generated
  command reference does not yet carry the bridge
  `userSerial` field from 0.109.0; it needs a fresh
  discovery capture from a phone running
  0.109.0-0.113.0. The owner waived the capture wait
  **again for this release only** (2026-12-24 11:25
  HKT); capture was not faked, is still owed after
  install, and the reminder stays at the top of the
  backlog. Physical-device acceptance is still owed
  for 0.93-0.113.0.

## [0.112.0] - 2026-12-23

### Added

- **Category tiny-icon preview (CF1)**: category filter
  rows show a start-aligned preview of up to four tiny
  member icons under the category name, replacing the
  single representative icon; hidden/archived apps are
  never previewed or counted.
- **Catalog aliases + new-install boost live in search
  (AN-W1a)**: drawer and categories search now consume
  the Tier 2.5 catalog aliases (852 packages, gated by
  the existing `catalogAliasesEnabled` toggle) and the
  new-install decay. Coverage is limited: search also
  knows some everyday words for common apps, and that is
  all that is claimed. The sealed alias held-out test
  **failed 2/10** against its >=75% bar, so no
  alias-recall claim is made; the AN-PR1a provenance
  cross-check is required before any public release, and
  the catalog ships off for new users in public v1.0.
  MCP search remains label-only for these inputs, and
  the HTML Frequent widget receives no catalog/new-install
  data yet.

### Fixed

- **Home return (Unit A)**: returning home hides the app
  drawer and clears the Frequent widget search; a
  `rememberLastPage` picker chooses the return page
  (default Original). Uninstalling an app refreshes all
  surfaces (drawer, Frequent, categories) instead of
  leaving stale entries. GigSky-class generic
  availability handling is fixed in code; device
  acceptance is still owed, so it is not claimed fixed
  on device.
- **Frequent widget overlap (FQ1)**: reserved tile-stack
  geometry stops app labels overlapping icons and the
  search bar cutting off the widget label.

### Changed

- **Graph/query-prior engine merged but inert (AG1)**:
  app-graph and query-prior stores are in the tree and
  unit-tested; no surface consumes them yet.
- **Tooling (P3a-S0/5A.1/5A.2)**: semantic-settings
  inventory with a no-removal ratchet, native/docker
  gate split, and an Android Lint correctness/a11y/RTL
  baseline (258 entries, shrink-only).
- No new Android permissions, components or tools
  (195 tools, 21 merged permissions unchanged).
  **Discovery snapshot still owed:** the generated
  command reference does not yet carry the bridge
  `userSerial` field from 0.109.0; it needs a fresh
  discovery capture from a phone running 0.109.0-0.112.0.
  The owner waived the capture wait for this release
  only; capture is still owed after install and the
  reminder stays at the top of the backlog.
  Physical-device acceptance is still owed for
  0.93-0.112.0.

## [0.111.0] - 2026-12-22

### Changed

- **5-class search ordering + 2-slope prior compression
  live (P5b Add 6/Add 4 groundwork, AN-F1)**: shipped
  rankers (native search and the HTML `frecency-apps`
  scorer, parity 102/102) now order exact (0) < prefix /
  user-alias (1) < strong literal fuzzy (2: score >= 64 or
  anchored window >= 52) < catalog alias (3) < weak literal
  fuzzy (4), and prior bonuses compress above R=8
  (`8 + (R-8)/3`, capped <= 12). Measured on the locked
  corpus: desired 440/557, pure-212 held-out window top-1
  **0.7500 (159/212)**, FP_C1 0, FP_C1C2 43/22528, C3
  0/48, cap violations 0, Recall@5 0.9306 -> 0.9370,
  MRR 0.8159 -> 0.8146, latency median 694us.
- **Catalog aliases and new-install boost are NOT live in
  shipped surfaces yet**: the Tier 2.5 catalog asset
  (852 packages, curated-seed provenance only) and the
  new-install tracker are merged and unit/eval-tested
  (Cat D 24/24 plus 8 Dev synonym cases, new-install
  replay 4/4 in harness), but HomeActivity/drawer do not
  consume them until P5b Surface Integration wiring
  (**AN-W1**, hard pre-release gate). No "D-heldout 8/8"
  claim: those 8 synonym cases are Dev cases; an
  independent D-heldout-v2 plus F-Droid/Wikidata
  provenance cross-check is **AN-PR1**, also a hard
  pre-release gate. Eval JS parity 103 cases, divergence
  ledger empty, with 1 verified
  `CATALOG_ALIAS_KOTLIN_ONLY` exclusion. No new Android
  permissions, components or tools (195 tools, 21 merged
  permissions unchanged). **Discovery snapshot still
  owed:** the generated command reference does not yet
  carry the bridge `userSerial` field from 0.109.0 — it
  needs a fresh discovery capture from a phone running
  0.109.0-0.111.0, then regeneration; reminder stays at
  the top of the backlog. Physical-device acceptance is
  still owed for 0.93-0.111.0.

## [0.110.0] - 2026-12-22

### Added

- **Contiguous-window typo search channel (P5b Add 5)**: short
  mistyped queries now align to a contiguous window inside a
  label word with QWERTY-geometry substitution costs
  (tight radius 1.25, wide 1.45), competing with the existing
  sequence/initialism channels in both native search and the
  HTML `frecency-apps` widget scorer (Kotlin/JS parity
  100/100, eval JS parity 104/104, divergence ledger empty).
  Measured on the locked 541-case eval corpus: desired PASS
  223 -> 400/541, dev window top-1 0.7679, garbage
  FP_C1 0/12288, FP_C1C2 43/22528, C3 trap violations 0/48
  (camz/plok/Nuse class), cap violations 0, latency median
  592us. C3 hardening rides along: gap-substitution radius
  1.15 with no word-initial landing, typo fallback word
  length >= 4, fat-finger insertion term length >= 5 with
  neighbour gate, package gate margin +4 for 4+ char terms.
  **Honest shortfalls, re-locked by E6 adjudication
  (2026-12-22), desired assertions unchanged:** held-out
  window top-1 measured **0.7264 (154/212) vs the 0.75
  target — NOT met** (short 5 cases; dev/held-out gap
  0.0414); re-locked as snapshot-exact 0.7264 plus a
  regression floor of >= 0.7200 rather than tuning against
  the known held-out set. `feni` is a permanent known fail
  when FairEmail is installed (FairEmail 69 > Gemini 63;
  Gemini is #2 on fen/feni, #1 from fenim/fenimi; without
  FairEmail the fen family is 5/5 Gemini). No new Android
  permissions, components or tools (195 tools, 21 merged
  permissions unchanged). **Discovery snapshot still owed:**
  the generated command reference does not yet carry the
  bridge `userSerial` field from 0.109.0 — it needs a fresh
  discovery capture from a phone running 0.109.0/0.110.0,
  then regeneration; reminder stays at the top of the
  backlog. Physical-device acceptance is still owed for
  0.93-0.110.0.

## [0.109.0] - 2026-12-22

### Added

- **Unified anchored app popup, app shortcuts and work-profile
  targets (P2.2)**: long-pressing an app on every surface (drawer,
  frecent dock, suggestions/frequent, categories, home tiles,
  group members, command sheet and HTML widget cells via
  `window.frecency.openAppMenu`) now opens one anchored popup
  with the app's published shortcuts (max 4) plus Open, Add to
  Home, App info, Uninstall and a Frecency & More sheet (why
  ranked, hide/archive, category/move, force-stop), replacing
  the old dialogs. Work-profile apps are distinct targets
  (`pkg/cls#u<serial>` keys, badged icons, exact-user launch and
  shortcut fetch); personal keys are unchanged. Locked-page,
  widget-lock, safe-mode and quarantine guards apply per axis,
  and TalkBack focus is announced and restored. The bridge
  schema gains an optional `userSerial` on
  `frecency_app_shortcuts` / `shortcut_launch` / `shortcut_pin`.
  No new Android permissions, components or tools (195 tools,
  21 merged permissions unchanged). **Discovery snapshot owed:**
  the generated command reference does not yet carry the
  `userSerial` field — it needs a fresh discovery capture from
  a phone running this build, then regeneration; merged ahead
  of that capture on the owner's instruction (2026-12-22) with
  the reminder recorded in the backlog, release record and
  device gate runbook. Physical-device acceptance is still
  owed for 0.93-0.109.0, including the P2.2 popup anchoring,
  shortcut, TalkBack and work-profile checks in the device
  gate runbook.

## [0.108.0] - 2026-12-22

### Added

- **Design tokens, interaction controller and TalkBack actions
  (P2.1)**: home, dock, category and group tiles now share one set
  of tile metrics with a top-anchored icon baseline, so icons line
  up across labelled, no-label and group tiles instead of drifting
  with label length; the page-rail margin is invariant, so
  single-page Auto/Compact layouts no longer shift content when a
  rail appears or disappears. TalkBack gains "App actions" and
  "Widget actions" custom actions that route through the same
  locked-page and safe-mode guards as touch long-press, and
  accessibility delegates chain onto existing ones instead of
  overwriting state descriptions. Frequent-widget labels bump to
  12sp (10sp for the why line). No new Android permissions,
  components or tools (195 tools, 21 merged permissions
  unchanged). Physical-device acceptance is still owed for
  0.93-0.108.0, including the P2.1 tile-baseline, rail-strip and
  TalkBack checks in the device gate runbook.

## [0.107.0] - 2026-12-21

### Added

- **Safety net (P1)**: bundled HTML widget library installs off the
  cold-start load path with per-package quarantine, so one broken
  bundled package cannot brick config load; a tree-complete
  `last-good` configuration snapshot backs banner fallback and an
  actionable fatal recovery panel (Retry, Restore Last Good, Restore
  Backup, Safe Mode, Copy Diagnostics) instead of a dead end; an
  early crash handler plus version-aware crash-loop guard drops to
  Safe Mode after repeated crashes; errors carry a plain headline
  plus next step with expandable details. The website analytics
  script is stripped, a merged-manifest baseline check pins the
  21-permission set, and the frecency-apps widget JS suite runs in
  blocking CI.
- **Config quarantine (P1.5)**: one corrupt widget, page or settings namespace
  no longer bricks the home. Broken items are set aside with their raw
  files preserved byte-for-byte, shown as an "Unavailable widget"
  placeholder card and a Home banner with Details/Remove/Reset, and
  reported to automation as `quarantined` plus `quarantineDigest` on
  `configGet`/`homeGet`/`stateSnapshot`. Writes that would discard broken
  data require the owner plus `discardQuarantined:true` and archive the
  raw files first; `layoutApply` and backup creation refuse while
  quarantined; undo pauses. Corrupt frecency `hidden`/`archived` still
  fails closed to last-good. See
  [configuration](configuration.md#quarantined-broken-saved-items).

### Fixed

- **Backup restore could wipe the home to the starter** (P1): a
  staged `Dikciz` to `Frecency` rename during restore deleted the
  restored tree, and a malformed `scripts` key crashed the backup
  preview UI. Both are fixed fail-closed with round-trip regression
  tests; a pre-delete guard refuses to clear a tree it cannot prove
  is the staged copy.

### Changed

- **Frequent apps text search is flat rank order** (OD-M11,
  owner-accepted 2026-12-21): searching the tall frecency-apps
  widget shows results in scorer rank order with no category
  grouping or divider rails, so a better match is never pushed
  behind a cluster divider. Grouping and dividers remain in the
  unfiltered view and under the swipe/gesture semantic filter;
  clearing the search restores the grouped flow. No new Android
  permissions, components or tools (195 tools, 21 merged
  permissions unchanged). Physical-device acceptance is still owed
  for 0.93-0.107.0, including the quarantine placeholder/banner and
  backup checks in the device gate runbook.

## [0.106.1] - 2026-12-21

### Fixed

- **Config load bricked by the frecency-apps widget script**
  (0.106.0 regression): the keyboard-aware scorer port grew the
  bundled `frecency-apps/script.js` to 80,469 bytes, past the
  widget library's 65,536-byte source cap. Bundled refresh copied
  it to the phone and every config load then failed with
  "script.js exceeds the source size limit". The per-file source
  cap is now 262,144 bytes (aligned with the hard HTML document
  cap), inline widget source is floored at the same bound so it
  loads and refreshes under existing configs whose generic text
  limit is 65,536, and regression tests pin every bundled
  package against the loader caps. The script itself is
  unchanged, so activation-pin grandfathering still applies and
  the on-phone copy loads as-is.

## [0.106.0] - 2026-12-21

### Added

- **NetCheck connectivity tile** (`connectivityCheck`, picker-only,
  not seeded into existing layouts or defaults): one tap flips the
  captive-portal connectivity-check endpoints between the China
  profile (google.cn plus the MIUI/Huawei http fallback) and
  rest-of-world (delete-to-stock: every `captive_portal_*` key
  removed). State is read back from `Settings.Global` and shown
  honestly as China / RestOfWorld / Custom / Unknown; a tap from
  Custom or Unknown goes to rest-of-world. Writes go through the
  Shizuku shell route only (read-only until that route is ready;
  no `WRITE_SECURE_SETTINGS` permission), are verified by
  read-back, fail closed on any failed key, and apply on the next
  network reconnect. Long-press shows the full read-back.

### Changed

- **Keyboard-aware search ranking**: one scorer now ranks the app
  drawer, the native categories widget (previously
  substring-only), search-provider app rows and the MCP app
  catalogue. On top of fzf-style subsequence matching it admits
  adjacent-key typos (`Rddt` -> Reddit, `Nuse` -> Muse),
  transpositions, duplications, fat-finger insertions and
  segment initialisms (`AGV`/`sgv` -> AdGuard VPN, `2pass` ->
  1Password), with soft smart case (an auto-capitalized first
  letter is neutral), a per-term score floor that rejects
  garbage matches, package-name matching restricted to exact
  subsequences at a handicap (weak package noise no longer
  surfaces), pinyin/diacritic fallback, and a capped frecency
  prior that cannot bury a better match. MCP catalogue search
  (`frecency_app_catalogue`) therefore admits keyboard-typo and
  initialism matches; no tool schema or permission change (still
  195 tools). The bundled `frecency-apps` widget runs a pure-JS
  port of the same scorer, checked against the Kotlin scorer by
  a parity corpus/runner; its changed script hash is
  grandfathered by activation pins, so placed instances load
  without a re-consent tap.
- **Detekt correctness gate**: detekt now covers the upstream
  `main` source set, the `dikciz` flavor and flavor tests with an
  explicit allowlist config aimed at correctness, performance and
  AI-edit risk only — no line-length, magic-number or
  complexity-metric rules. A discipline script enforces a
  shrink-only upstream-main baseline, reasoned in-code
  suppressions and an ignored-catch floor. The audit behind it
  fixed real defects: owner-password bcrypt verified 3-4x per
  MCP call inside the global auth lock (now resolve-once,
  off-lock), unbounded WebSocket accept pool (now slot-reserved
  and bounded), `waitFor` 50 ms main-thread polling (backoff to
  500 ms), per-keystroke drawer-search regex/normalizer work
  (prepared query), frecency breakdown O(apps x events) (batch
  aggregates), stability-sort quadratic behaviour and held-swap
  overcount, supervisor stale split-brain flag, hidden-apps full
  config parse per call (fingerprint cache), categories full
  rebuild per bind, a dead divergent MCP `waitFor` copy, the
  dock variable-slot guard never being wired, and silent
  failures made visible across settings/policy/Shizuku/config
  paths. Magic-number audit found zero live inconsistencies and
  zero unit confusion; must-agree literals were de-duplicated
  where agreement matters.

No new Android permissions (21 merged, unchanged), no new
exported components (20, unchanged), no new tools (195,
unchanged), no grant-bundle widening. Built and unit-tested
off-device; physical-device acceptance is still owed for
0.103.0-0.106.0, including the NetCheck tile read-back and flips,
the five search examples in drawer, categories and Frequent
apps, and placed `frecency-apps` instances loading without a
consent prompt, before this release is called proven.

## [0.105.0] - 2026-12-20

### Added

- **`frecency_tasker_persist`** (194 -> 195 tools): assisted,
  owner-visible Tasker editor exit so config writes made through
  `taskerPut`/`taskerDelete`/`taskerImport` can be saved instead
  of vanishing on Tasker restart. Remote callers complete a
  two-phase phone confirmation (10-minute pending, 120-second
  approved, single-use, bound to actor and command); `dryRun`
  reports blockers without touching the UI. The sequence launches
  Tasker visibly, aborts on an unexpected dialog without clicking
  anything, and presses Back at most twice, stopping as soon as
  the observed foreground leaves Tasker. Success is reported
  honestly as `persisted: "unverified_editor_exit"` — the editor
  save itself is not machine-verified. Needs the Tasker bridge
  gate, the separate phone-only write gate, the accessibility
  second gate connected, and an unlocked, interactive device.
  Scoped tokens need the explicit `command.taskerPersist` grant;
  no named grant bundle widens, and it cannot run inside a job,
  sequence or batch.
- **Live job stdout tail**: `jobStatus` for a queued/running job
  returns the newest 8 KiB of redacted output
  (`stdoutTail`, `stdoutTailTruncated`, `stdoutTotalBytes`,
  `lastOutputAtMs`), so a long shell/Termux job can be watched
  without waiting for completion. Redaction runs over a wider
  window before the 8 KiB slice, so a secret split across the
  boundary does not leak its tail. The final tail is kept in the
  persisted record at terminal state, and `jobCancel` now
  destroys the registered child process instead of only
  interrupting the worker thread.

### Changed

- **Process-scoped control-plane runtime**: listeners and the
  embedded tsnet node are owned by a process-scoped runtime, not
  the Home Activity. Activity recreation detaches the UI delegate
  and keeps the planes running when keepalive is enabled and
  Frecency is the default Home; detached, only an enumerated
  headless allowlist runs and UI commands fail fast with
  `launcher_ui_unavailable`. Process entry alone (receiver/alarm)
  never starts sockets or tsnet. Notification Stop, default-home
  loss while detached, launcher handoff and foreground-service
  timeout each have a pinned stop rule.
- **Home Activity decomposition**: settings dialogs and UI
  command handlers moved verbatim into
  `DikcizSettingsDialogs.kt` / `DikcizHomeCommandHandlers.kt`
  (Activity 26,647 -> 15,063 lines). No behavior, identifier,
  view-ID or config-key change.
- **Detekt CI gate** on the frozen baseline (no baseline
  regeneration), plus an automation-service audit documenting
  the dual `packageChanged` producers. The gate covers the
  upstream `main` source set; the `dikciz` flavor is not yet
  detekt-gated.
- Stale sensor-trigger claims removed from the data-surface
  docs: sensor triggers were removed in 0.53.0 and the legacy
  `sensorTriggers` patch field is accepted and ignored.

No new Android permissions (21 merged, unchanged), no new
exported components (20, unchanged), no grant-bundle widening.
Built and unit-tested off-device; physical-device acceptance is
still owed for 0.103.0-0.105.0, including
`frecency_tasker_persist` on a real Tasker install and the
runtime's sticky foreground-service restart / Activity
recreation behaviour, before this release is called proven.

## [0.104.0] - 2026-12-20

### Added

- **`frecency_batch`** (193 -> 194 tools): run 1-16 strictly
  read-only calls in parallel in one request. Every inner call is
  grant/policy pre-checked before any executes, so a denied inner
  denies the whole batch with nothing run; inners dispatch through
  the same actor pipeline as direct calls, under one whole-batch
  deadline, with a 2 MiB aggregate response cap. Write commands,
  wrappers, long-polls, screenshots, diagnostics bundles and hashed
  file reads are refused as inners. Scoped tokens need the explicit
  `command.batch` grant plus each inner call's grants; no named
  grant bundle widens.
- **Tool discovery without the full catalogue**: `tools/list`
  cursor pagination (`tools1:<offset>`, 40 per page; omitting the
  cursor still returns the full list), actor-filtered
  `frecency://tools/compact` and `frecency://tools/{name}`
  resources, and owner-only `frecency://grants/named`. All derive
  from the caller's filtered catalogue and fail closed without
  access.
- **Whole-file SHA-256** on `fileList`/`fileRead` with
  `hash=true`: streamed digest of the entire file regardless of
  read offset/limit, capped at 32 MiB per file and 64 files /
  64 MiB aggregate per list, with per-entry skip/error reporting.
- **tsnet startup stages and log ring**: `tsnetStatus` reports
  observable `startupStage`/`failedStage`/`stageElapsedMs`/
  `startAttempts` and, with `includeLogs`, the Go node's
  pre-redacted log ring (`maxLogLines` 1-200). Secrets are redacted
  in Go before storage; the login `authURL` stays phone-UI-only.
  When the loopback MCP backend is unreachable, the tsnet MCP port
  answers a pre-dispatch
  `503 {"error":"mcp_backend_unreachable"}`; stopping the node now
  tears down established proxy connections too.

### Changed

- **Starter home**: `quick-apps` + `frecency-apps` (Frequent
  apps). Fresh installs show the native Allow card on Frequent
  apps before it reads the usage ranking; that is the same
  consented data surface every data widget uses.
- **Bundled widgets 15 -> 12**: `most-used-apps`, `app-launcher`
  and `brightness` are retired and no longer seeded. Already-seeded
  copies in shared storage are never deleted, keep listing in the
  picker, and already-placed copies stay active, grandfathered and
  untouched by refresh.

### Removed

- **`SYSTEM_ALERT_WINDOW`, 22 -> 21 merged permissions**: the
  overlay permission is suppressed and the dead alert-modal code
  deleted. The overlay device-access requirement remains in the
  schema and reports unavailable; APK-update reopening relies on
  the default-Home role. No new Android permissions, no new
  exported components.

Built and unit-tested off-device; physical-device acceptance is
still owed before this release is called proven.

## [0.103.0] - 2026-12-20

### Fixed

- **Cold reachability / tsnet self-heal**: a pure supervisor
  retries transient tsnet start failures with bounded backoff
  (5s, 15s, 45s, 120s, then 300s), latches non-transient errors
  (disabled, auth required, unsupported ABI, not compiled in,
  not enrolled) until an explicit phone enable/resume/heal, and
  heals dead loopback listeners from any tsnet state while
  respecting the crash-loop degraded guard. Tailnet-up with a
  dead MCP/WebSocket listener (split-brain) is detected, logged
  and healed; `tsnetStatus` gains `runtimeState`,
  `consecutiveStartFailures`, `nextRetryAtElapsedMs` and
  `retryBlocked`, and `listenerStatus` gains `tsnetSplitBrain`
  (additive, read-only). Activity recreation can no longer kill
  the recreated instance's tsnet node or remote-auth restart
  callback (identity guards); permanent destroy is a clean
  offline state instead of silent TLS-up/HTTP-dead. The watchdog
  now runs even without shared-storage access and cannot spawn
  duplicate poll chains or restart-loop on an inaccessible
  directory.
- **MCP tile honesty**: when auth is enabled but a listener is
  dead or degraded, the tile stays on with an honest detail and
  tapping offers Restart listeners / Pause MCP / Cancel; the
  pause confirmation is never bypassed. Healthy behaviour is
  unchanged.
- **MCP backpressure**: dedicated accept thread (assigned before
  start, so listening state never races), bounded worker queue,
  and saturated requests receive a non-blocking
  `503 {"error":"mcp_server_busy"}` with `Retry-After: 1` and
  `Connection: close` from a bounded rejector pool instead of
  stalling accepts. `serverInfo.version` now reports the real
  build version instead of `1.0.0`.
- **Remote-pause audit actor**: pausing remotely now logs the
  owner actor instead of generic `remote`; remote pause while
  already paused still fails closed, phone pause stays
  idempotent, and tokens survive pause/resume unchanged.

### Changed

- **Manifest narrowing, 24 -> 22 merged permissions**:
  `SCHEDULE_EXACT_ALARM` removed (automation alarms are inexact;
  the exact-alarm device-access requirement now reports
  unavailable) and the Fossify
  `org.fossify.android.permission.WRITE_GLOBAL_SETTINGS` leak
  suppressed. `DikcizAutomationAlarmReceiver` is declared as a
  non-exported `<receiver>` instead of a misdeclared
  `<activity>` that could never receive its broadcast. No new
  permissions, tools, grants or exported components; 193 tools
  and 348 registry cells unchanged.
- Dead artifacts purged (orphaned Detekt Compose rules, dead
  license asset and settings string, stale live-control tests)
  and documentation corrected: listener record is private
  storage with a phone-only listen address (no shared-storage
  `ports.json` to edit; `controlPortsSet` is ports-only), the
  embedded tsnet node is the primary private-network path,
  `FRECENCY_REMOTE_BEARER_TOKEN` is the primary client env var,
  and stale Lua/SDK-discovery/assistant-library prose removed.

- No MCP registry or directory identity is claimed for this
  fork: the stale upstream `server.json` / `glama.json` identity
  files and the registry-publish CI job were removed rather
  than re-pointed at a new namespace.

Built and unit-tested off-device (Gradle JVM unit tests,
debug APK assembly, merged-manifest and discovery
regeneration); physical-device acceptance is still owed
before this release is called proven (cold reachability
after process death, alarm-receiver delivery, manifest
permission surface on the installed APK).

## [0.102.0] - 2026-12-20

### Fixed

- **MCP tile could not be turned off without revoking every
  access token** (owner hit "Revoke every access token before
  disabling or clearing authentication" trying to reboot a
  dead listener): disabling remote auth is now a temporary
  **pause**, not a revocation. Tokens stay in the record
  untouched, every remote caller is refused while paused
  (fail closed, never headerless), and resuming on the phone
  restores the same tokens. A disabled record carrying
  tokens now parses as the valid paused state instead of
  invalid. Both tile directions (and the Settings auth
  switch) restart the listeners and tsnet node, so an
  off/on cycle is the listener reboot path; pausing tears
  the tailnet node down instead of leaving it proxying to
  refusals. Only clearing authentication on the phone —
  which deletes the record and its tokens — still requires
  revoking tokens first. The phone owner may administer
  tokens while paused; `remoteAuthDisable` description
  corrected (it claimed headerless control). Remote
  pause/resume is owner-only (explicit scoped grants are
  inert): pause is one-way from remote, so a delegated
  token must not be able to lock everyone out. Resume
  before downgrading to 0.101.0 or earlier, which parses
  a paused record as invalid. No tool or permission
  change.

## [0.101.0] - 2026-12-20

### Fixed

- **Tasker config writes silently not applying**
  (`applied_unverified`, config byte-identical afterwards;
  live-reproduced with an `MCP_Ping` task put on the owner's
  phone): `/backup` carries no `Variable` elements (globals
  live outside the Data Backup config), but the write path
  appended a synthesized token `Variable` element (no `sr`
  attribute) into every proposed whole configuration, and
  Tasker silently rejected the `/config` import. The token
  is now restored only where a token variable already exists
  in the document; nothing is synthesized. Task puts now
  apply through `POST /import` (Import Data type Task, in
  place by name, the upstream tasker-mcp path), so Tasker's
  own refusal surfaces as `tasker_import_failed` with its
  message instead of a silent unverified; profile puts,
  deletes and whole-config imports keep the fixed `/config`
  path. Entity `sr` attributes are synced to the assigned
  id (cloned XML carried the source entity's `sr`). Verify
  polling widened to 12 attempts and every write result now
  carries `verifyDetail` distinguishing readbacks that never
  showed the change (rejected/reverted) from a proxy that
  was unreachable through the verify window. No tool, grant
  or permission change; asset v2 unchanged, no re-import or
  re-pair needed. After installing, re-apply the `MCP_`
  tasks/profiles that previously reported
  `applied_unverified` — none of them landed.

## [0.100.0] - 2026-12-20

### Added

- **Tasker config writes** (tranche T-C, warn-only persist):
  `taskerPut`, `taskerDelete` and `taskerImport` (190 -> 193
  tools; explicit `command.taskerPut`/`command.taskerDelete`/
  `command.taskerImport` only, no bundle, not safe-mode) edit
  the Tasker configuration through vendored asset v2
  (`1-frecency-rw1`: only `/import` and `/config` re-added
  phone-side; `/run`, `/stop`, `/vars/get`, `/vars/set`,
  `/profile`, `/command` still 405; AllowRemote bypass and
  emulator token write remain stripped). Writes sit behind a
  separate phone-only write gate (Bridges settings, default
  off; chrome tile shows writes ARMED) plus the bridge gate,
  checked before any socket. Put/delete require the
  phone-configured write-allow prefix (default `MCP_`,
  separator-terminated, empty disables); every write keeps a
  pre-write snapshot (last 10), diffs fresh-vs-proposed and
  refuses changes outside the target, and verifies by
  re-reading (`applied_unverified` is never reported as
  success). Whole-config import requires
  `confirmSnapshotSha256` matching the fresh pre-import
  snapshot (dry-run returns the diff and sha first);
  anonymous/duplicate entities refuse. Every write result
  carries `persisted: false` with the editor-save warning:
  edits live in Tasker's running copy and vanish on Tasker
  restart unless saved in the editor; Frecency does not drive
  the editor. The read-only v1 asset still answers reads;
  writes against it fail 405 with a re-import instruction.
  No new permission. Device acceptance owed: re-import asset
  v2 + Setup + pair, write-gate/prefix refusals, put/delete/
  import dry-run and apply vs Tasker UI, persist-loss on
  Tasker restart, LAN 403.
- **MCP server performance** (P-2/P-3): JSON responses are
  gzip-compressed when the client sends
  `Accept-Encoding: gzip` and the body is at least 1 KiB
  (SSE streams never compressed); `_fields` field projection
  on every tool (dot paths, outcome scalars always kept,
  missing paths reported, applied after grant/result
  filtering so it can only remove fields; takes precedence
  over `_ack`, whose schema description is shortened).
  Session hygiene: never-initialized sessions expire in 60s
  (initialized keep 10 minutes), initialize at the 8-session
  cap evicts the oldest session idle past two minutes instead
  of 429ing when one is eligible, and `controlStatus`
  reports `mcpSessions` counts/ages/evictions.
- Version-code derivation widened for three-digit minors:
  `major * 100000 + minor * 100 + patch` (0.100.0 = 10000,
  monotonic over 0.99.0 = 9900; 1.0.0 = 100000).

## [0.99.0] - 2026-12-20

### Added

- **Tasker read-only proxy** (tranche T-B): `taskerList`,
  `taskerGet` and `taskerExport` (187 -> 190 tools; explicit
  `command.taskerList`/`command.taskerGet`/
  `command.taskerExport` only, no bundle, read-only) read the
  Tasker configuration through a vendored, modified copy of
  the MIT pmaxhogan/tasker-mcp phone project (pinned
  `e45e576e`; `third_party/tasker-mcp/LICENSE` + `NOTICE`,
  in-app license asset, dependency-licenses entry). The
  asset is read-only phone-side: the `%TaskerMCP_AllowRemote`
  bypass and the emulator shared-storage token write are
  stripped and mutating routes answer 405; project version
  `1-frecency-ro1` distinguishes it from a stock import.
  Frecency dials hardcoded `127.0.0.1:1821` (no MCP host/port
  configuration), checks the phone-only gate before any
  socket, caps timeouts/response size, parses XML strictly
  (DOCTYPE refused) and redacts the token from all returned
  or stored XML. Pairing is phone-only in Bridges settings
  (export project file to Downloads, owner imports in
  Tasker, runs Setup, pastes token; pairing rotates it
  immediately and stores only the rotated token privately;
  rotate/forget phone-only, no MCP reveal). `taskerStatus`
  now reports real proxy state (cached authenticated ping);
  the chrome tile shows cached proxy state. Honest limits,
  stated in status/settings/docs: Tasker's socket is
  wildcard-bound with dispatcher-enforced loopback (LAN gets
  403, not connection-refused), gate off does not close the
  port (disable the TaskerMCP HTTP profile in Tasker), and
  every read leaves the full configuration at
  `/sdcard/Tasker/configs/user/tasker-mcp-live.xml` unless
  Frecency's delete-after-read succeeds
  (`sharedBackupFile` reports which). No new permission.
  Device acceptance owed: import/replace check, pairing +
  rotate (old token 401), LAN 403, list/get/export vs Tasker
  UI, gate-off refusal, backup-file deletion and token
  redaction on a real backup.

## [0.98.0] - 2026-12-20

### Changed

- **Tasker general bridge** (tranche T-A): Tasker is now a
  general bridge like Shizuku. The per-task allowlist, HMAC
  secret and rotation, replay nonces, Locale plugin mappings
  and inbound Tasker-to-Frecency events are removed, with
  their three exported manifest components; no new permission
  is added (`PERMISSION_RUN_TASKS` stays). The phone-only
  enable gate — Bridges settings or the new Tasker chrome
  tile (picker-only, not seeded into existing layouts or the
  fresh defaults; live not-installed/gate-off/permission/
  ready state, tap flips the gate and fires the permission
  prompt when missing, long-press opens Tasker) — is the
  control. `frecency_tasker_run` runs any named task with
  typed string/number/boolean variables and an honest
  `submitted` outcome; audit records task and variable
  names, never values. New read-only
  `frecency_tasker_status` (186 -> 187 tools) reports
  installed/package/version, permission, gate,
  `externalAccess: "unknown"`, proxy `not_configured` on
  port 1821, `inbound: "removed"` and the last run.
  `bridgesUpdate` Tasker section shrinks to `{enabled}`;
  removed fields are rejected as unknown. Migration: old
  bridges documents load with facade fields dropped and
  secrets never re-saved; previously allowlisted names
  surface once in Bridges settings/`bridgesGet`. Downgrading
  after migration loses the allowlist/secret, and Tasker
  profiles that sent signed/plugin events to Frecency no
  longer reach it. Other bridges are unchanged.

## [0.97.0] - 2026-12-20

### Removed

- **Scripts runtime**: the built-in Lua/JavaScript background
  automation runtime is gone entirely — the script
  editor/manager, import/export archives, per-script
  enabled/persistent state, the script-logs UI (including the
  Settings > Diagnostics script-logs section), the Script
  dashboard widget and its picker entry, the seeded example
  scripts, runtime event subscriptions/handlers for scripts,
  automation policies/subscriptions, script-returned action
  execution, and the LuaJ/Rhino dependencies. MCP tools
  `frecency_script_manage`, `frecency_script_authority`,
  `frecency_script_logs`, `frecency_automation_trigger` and
  `frecency_automation_simulate` are removed (191 -> 186
  tools); the automation debugger keeps history and
  history-event, which also record commands and HTML-widget
  event dispatch. HTML widgets keep their event
  subscriptions, custom events and typed-action dispatch —
  background automation belongs in an external app or a
  remote client reading the event journal. A read-only device
  check before removal found only the two seeded examples
  (`low-battery`, `charge-ready`), both disabled, and no
  placed Script dashboard widget, so no owner data was lost.
  Migration is non-destructive: legacy `scripts`/`automation`
  config sections are ignored on load and dropped on the
  next save, a placed `scriptDashboard` widget is dropped so
  the layout loads, `manual`/`widgetChanged` subscriptions
  are dropped, legacy `runScript` gesture mappings load
  inert as `none` (new patches reject them), script token
  grants such as `command.scriptManage` and `logs.read`
  become inert, old backups ignore their `scripts/` and
  `automation/` sections on restore, new backups do not
  archive them, and existing `scripts/`/`automation/`
  directories on disk are never read or deleted. The
  script-consumer live tests were deleted with the runtime;
  widget/journal live automation-source coverage is owed.

## [0.96.0] - 2026-12-20

### Removed

- **Skills, agents & rules library**: the inherited Dikciz
  assistant instruction-library surface is gone — the Control
  panel "Skills, agents & rules" link, the Operations library
  section, the native Markdown editor/manager, the bundled
  authoring guides (write-skill/write-agent/write-script/
  write-widget/debug-automation), the `assistant-manager` and
  `assistant-library` MCP guides, and the
  `assistantLibrary`/`assistantLibraryManage`/
  `assistantLibraryValidate` commands (MCP
  `frecency_assistant_library*`; 194 -> 191 tools). The owner
  drives the phone through Muse and the library was unused:
  a read-only device check before removal found only the five
  bundled guides and no `/sdcard/Frecency/assistant` directory
  at all, so no owner data was deleted; any such files on
  other installs are left untouched on disk, and old backups
  carrying an `assistant/` section restore with it ignored
  (new backups no longer archive it). There is no in-app
  assistant chat to keep or remove — it was already removed
  earlier; the Assistant button still launches the Muse app.

### Changed

- **Diagnostics merged under Settings > Diagnostics**: one
  entry with a section picker — Overview (tsnet/MCP status,
  recent logs, shareable bundle), Automation debugger,
  Command activity, Resources, script logs and logging
  configuration. The Automation debugger and Skills links no
  longer sit at the top of the Control panel, the separate
  Activity & resources row and Logging section leave the
  Settings root, and the debugger/activity/resources screens
  are titled Diagnostics with a matching section selector
  (unknown/legacy sections fall back to Command activity).
  MCP diagnostic tools (`frecency_automation_history`,
  `frecency_automation_simulate`, log/diagnostics endpoints)
  are unchanged; only UI organization moved. New semantic
  IDs: `diagnostics:section:overview|debugger|activity|
  resources|script-logs|logging`; `settings:operations`,
  `settings:logging` and `settings:script-logs` rows are
  gone.

## [0.95.0] - 2026-12-19

### Fixed

- **Shizuku shell backend actually runs**: the bridge
  reported ready and `rish` worked, but every
  `shell backend=shizuku` command (even `id`) failed with
  the generic "launcher shell command could not start".
  Root cause: `ShizukuRemoteProcess` does not implement
  the timed `Process.waitFor(long, TimeUnit)` contract —
  calling it throws "process hasn't exited" immediately.
  The backend now uses its own `waitForTimeout`, keeps the
  concrete process type so the broken contract cannot be
  re-entered by widening, and names wait/exit failures by
  stage instead of letting them escape as a generic start
  failure. Force-stop via Shizuku rides the same path.
  Device acceptance still owed: `id` returns uid 2000.

### Added

- **Clock widget alarm tap opens alarms**: the next-alarm
  element in the Clock, weather & alarm widget is now a
  button that opens the system Clock app's alarms page
  (`AlarmClock.ACTION_SHOW_ALARMS`), falling back to
  launching a known clock app when nothing handles that
  intent. Placed widgets may fire exactly this one extra
  intent (activity SHOW_ALARMS, no data; new registry
  cells, security snapshot regenerated); every other
  action and all broadcasts stay denied. Only the alarm
  element is the tap target.
- **Search clear affordance**: the Frequent widget search
  and the categories widget search gain an × button,
  visible only while text is present, clearing the search
  text and restoring the unfiltered grid without dropping
  focus/keyboard state. Enter also clears in both (neither
  has launch-first-result; the drawer keeps Enter-launches
  and already had its ×).

### Changed

- **Bottom chrome defaults drop Search**: a fresh/default
  chrome row is now Apps, Assistant, Control, Shizuku,
  Termux. Page search remains available in the chrome
  editor and over MCP; persisted layouts are untouched.
- **Getting started removed**: the first Settings row and
  its four-step onboarding dialog are gone, with their
  automation IDs (`settings:getting-started`,
  `getting-started:step:*`), strings, docs references and
  screenshot. Android access, the widget picker, Muse
  launch and remote-access settings remain reachable via
  their normal surfaces.

## [0.94.0] - 2026-12-19

### Fixed

- **Filter selection matches its list**: the Frequent
  widget's category rows display as a list down the left
  side (0.90.0), but selection still used the old
  semicircle's angular mapping (left = first, down =
  middle, down-right = last), so the gesture and the
  display disagreed. Selection is now linear: vertical
  thumb displacement from the Filter hold point steps
  through rows top to bottom (20 px dead zone, 30 px per
  row, 7 px hysteresis so a thumb resting on a boundary
  does not jitter), horizontal movement is ignored, ends
  clamp without wrapping, and a tick beside the thumb
  shows scrub position. Re-entering with a filter held
  anchors scrubbing at that row (slide up/down to adjust);
  returning to the centre after an excursion clears;
  plain hold changes nothing; release keeps, cancel
  restores. Every category row, representative icons,
  live narrowing and the denser filtered grid are
  unchanged.

## [0.93.0] - 2026-12-19

### Fixed

- **Uninstall works again, and reports honestly**: the dikciz
  flavor stripped `REQUEST_DELETE_PACKAGES` while the
  uninstall paths fired `ACTION_DELETE`, so Android never
  showed its confirmation dialog and the app stayed, behind a
  toast claiming Android was handling it. The permission is
  restored (merged total 22 -> 23 for this entry; Android
  still asks the owner, silent uninstall stays impossible).
  Dispatch now reports `uninstall_confirmation_requested`,
  which is not a success outcome; removal is reported from
  observation (package gone within 120 s, else a plain
  still-installed message naming cancel-or-no-dialog).

### Added

- **Shizuku bridge revived as pure ADB shell access** (owner
  direction, superseding the 0.52.0 removal; the T7 facade
  and per-target enrolment do not return). `shell` gains
  `backend: app|root|shizuku`; the Shizuku route runs as
  shell uid 2000, capped at 120 s / 256 KiB, with plainly
  destructive package/device commands refused. Force-stop
  prefers Shizuku when ready, else root. Gates: phone-only
  owner gate (default off, dormant-holder suspension on
  enable, legacy state cannot enable it), Shizuku running,
  owner grant, server uid exactly 2000 (root-mode refused).
  New bottom-chrome `shizuku` toggle tile with live state
  (not installed / not running / permission required / ready
  / disabled), tap toggles the gate and fires the grant
  prompt when needed, long-press opens the Shizuku manager;
  the tile is the kill switch and never depends on MCP.
  ADB-started Shizuku dies on reboot and the tile says so.
  `privilegedGet` reports gate, suspended holders and live
  state; `privilegedUpdate` patch gains `shizuku{enabled}`
  (phone-only). Merged permission total 24 with
  `moe.shizuku.manager.permission.API_V23`; pinned
  checksum-verified `dev.rikka.shizuku` 13.1.5 api+provider.
  No new MCP tools (194), so connector allowlists are
  unchanged.
- **Termux bridge switch in the bottom chrome**, alongside
  the Shizuku switch: live state (bridge gate, installed
  variant, RUN_COMMAND API/permission; allow-external-apps
  honestly unverifiable before a run), tap toggles the
  phone-only bridge gate, long-press opens Bridges settings.
  Both switches are in the default chrome row, and a one-time
  migration appends any missing switch to an existing layout
  without reordering or clobbering it (full or deliberately
  empty rows are left alone; removal afterwards sticks).
  `chromeSet` can place either toggle (`shizuku`, `termux`). Device acceptance owed: install Shizuku, start
  it, enable the tile, grant, run `backend=shizuku` shell,
  force-stop, reboot degradation, uninstall a disposable app
  from the action sheet and long-press menu.

## [0.92.0] - 2026-12-19

### Fixed

- **Termux bridge no longer dead-ends on the Google Play
  build**: Play Termux strips the whole RUN_COMMAND API for
  Play review — it defines no
  `com.termux.permission.RUN_COMMAND` and has no
  `RunCommandService` — so the 0.89 grant button could never
  show a dialog, no Settings toggle exists, and `pm grant`
  fails with "Unknown permission". Frecency now probes the
  installed build (permission definition + service presence)
  and classifies it (`google_play` / `run_command` /
  `unknown_no_run_command` / `not_installed`).
  `termux_status` reports `variant`,
  `runCommandApiAvailable`, `runCommandServicePresent` and a
  plain `detail`; `termux_run` checks API availability
  before the permission check and fails
  `bridge_target_unavailable` naming the real fix (install
  the F-Droid/GitHub Termux build) instead of grant advice.
  The Bridges checklist shows the API as Missing with the
  reason, the futile Grant button and permission-route text
  are gone when the API is absent, and the echo test
  explains in place. When the API is present the existing
  grant/permanent-denial flow is unchanged. Switching
  Termux variant means a different signer: back up the
  Termux home first, uninstall the Play build, install
  F-Droid/GitHub, restore, and use matching plugins; the
  Muse SSH route into Termux is unaffected.

## [0.91.0] - 2026-12-19

### Fixed

- **Predictive dock no longer disappears on Back or a
  fresh launch**: root Back fell through and finished the
  Home activity, so the next launch recreated it with an
  empty dock row; a transient empty usage scan could also
  be adopted over the shown row and the order-stability
  categories guard then held the recovery scan while the
  dock was empty. Root Back is now a no-op (drawer and
  category popup still close first), transient empty
  scans are discarded instead of adopted/held, an empty
  dock's first fill always applies, and the last adopted
  row is persisted privately and seeded synchronously on
  recreate so the row is present on the first frame.

## [0.90.0] - 2026-12-19

### Fixed

- **Swipe-filter sectors are a left-side list**: the arc
  put chips under the thumb holding Filter top-right,
  clipped at phone width, and piled twelve chips into
  each other with truncated labels. Sectors now render
  as full-name rows down the left side, clear of the
  thumb; swipe direction from the hold point maps onto
  rows top to bottom (left = first, down = middle,
  down-right = last), live-narrowing as before.
- **Representative icons load**: sector chips prefixed
  cached WebP data URIs as PNG base64 and rendered
  broken images, and icon-job dedupe dropped the chip
  callback when a tile for the same app was already
  queued. Both fixed; rows show the representative app
  icon with a letter fallback on error.

## [0.89.0] - 2026-12-19

### Changed

- **Categories widget top row is unlabelled**: the
  "Top apps" header above the most-used row is gone;
  the row itself stays. The second page is all apps
  categorized, so the label only confused.

### Fixed

- **Termux RUN_COMMAND grant no longer dead-ends**:
  Android silently swallows the permission prompt after
  a permanent denial, so tapping "Grant Termux
  permission" appeared to do nothing and no dialog ever
  showed. The grant button now detects permanent denial,
  says so plainly, and deep-links to Frecency's Android
  app settings; the prompt result (granted / denied /
  permanently denied) is toasted and Bridges settings
  reopen. `termux_status` also reports whether the
  permission was requested before and its protection
  level, so the state is diagnosable over MCP.

## [0.88.0] - 2026-12-19

### Fixed

- **Widget search no longer pops the keyboard on page
  switch**: the categories widget's search field is the
  first focusable view on its page, so Android handed it
  focus (and raised the keyboard) every time the page
  became visible. It now rests non-focusable; only an
  explicit tap arms focus and shows the keyboard, and
  losing focus or leaving the page disarms it again.
  The Frequent widget's search likewise blurs when its
  page hides, so returning does not restore focus.

## [0.87.0] - 2026-12-19

### Fixed

- **Icons no longer jump ~1s after returning Home**: the
  retained surface rendered instantly, then the async
  frecency scan landed and rebound the predictive dock,
  Frequent widget, categories widget and group previews in
  place, moving icons under an already-aiming finger. The
  displayed order now freezes while Home is visible: a
  freshly computed order is held pending and applies at
  the next Home return (synchronously, before the first
  frame), off-screen after leaving Home (the refresh now
  also runs on stop, so the next return's first frame
  already carries the fresh order), or after 45s without a
  touch. First fill and owner-initiated changes (pin, hide,
  dock mode, widget edits) still apply immediately. Score
  publication, dock-row flags and the persisted dock
  stability state now publish at adoption, not at scan
  completion, so a page-switch categories bind or a
  Frequent refetch cannot reorder mid-aim either; the
  Frequent projection serves its frozen pool while Home is
  visible (blocked/uninstalled apps still drop out).
  Categories and Frequent adoption merge through the
  existing hysteresis margin, so near peers do not swap on
  score noise even at an adoption boundary.

## [0.86.0] - 2026-12-19

### Changed

- **Expanded category is an overlay popup**: tapping a
  category bubble opens its members in an inset panel
  over a dimmed scrim, like regular groups, instead of
  replacing the whole widget. Tap outside the popup (or
  anywhere outside the widget), the header chevron, or
  the system Back gesture/button to close it; the bubble
  grid stays rendered behind it.


## [0.85.0] - 2026-12-19

### Changed

- **Categories widget is compact group bubbles again**:
  like the original native appGroup tiles — circular
  preview of the most frecent members, title, count —
  one bubble per category under the top-apps row, tied
  to first-class category config. Tap a bubble to expand
  its members (frecency-ordered) in place; drag a member
  onto another category chip or use the long-press menu
  to edit membership. Search shows flat matching apps.
  No more huge per-category sections.
- **Icon loading**: the Frequent widget fetches visible
  icons in one batch bridge round trip (up to 24, WebP)
  instead of one PNG round trip per tile. Encoded icons
  persist in a disk cache keyed by package update time,
  sizes bucket so surfaces share cache entries, and
  catalogue prewarm warms native + encoded icon caches
  off the main thread.

### Fixed

- **Categories widget scroll bouncing to the next
  screen**: the home gesture detector only knew HTML
  widgets as scrollable, so it claimed the native
  widget's vertical drags for page paging (the
  ScrollView disallow-intercept never reaches the
  activity detector). The categories widget now
  declares its live scroll state to the detector, which
  yields while content can move and pages only at the
  edge.

## [0.84.0] - 2026-12-19

### Fixed

- **Categories page layout**: the full-page categories
  widget rendered as a search bar, a huge empty gap, the
  top row mid-screen and the first section header at the
  bottom. The app tile view claimed the full available
  height under an AT_MOST measure spec, so every row in
  the widget's ScrollView ballooned to the remaining
  viewport height; the widget content also wrapped its
  cell instead of filling it. Tiles now measure to
  icon + gap + label under AT_MOST/UNSPECIFIED (grid
  cells, measured EXACTLY, are unchanged), categories
  and suggestions content fills its cell, and the
  categories widget draws the panel surface instead of
  bare text over the wallpaper.

## [0.83.0] - 2026-12-19

### Changed

- **Frequent widget swipe covers every category**: the
  radial semantic pre-filter capped sectors at the seven
  highest-usage categories, so whole categories (Finance,
  AI, Productivity) had no direction and apps like
  1Password (digit initial, Finance) matched no sector at
  all. Now every category in the pool earns a sector,
  alphabetical, with category-less apps under Ungrouped
  and lowest-usage categories merging into "More" only
  past twelve sectors — every app is reachable by some
  swipe. Chips are compact (representative icon over the
  category name) on staggered rings, so twelve directions
  no longer overlap; representative/count detail moved to
  the line above the arc. The gesture-filtered grid packs
  denser (six columns, smaller icons, larger top-N) since
  the swipe is a pre-filter, not typing.
- **Category suggester placement audit**: password
  managers/authenticators suggest the new canonical
  **Security** category (1Password was in Finance;
  "1password" also tokenized as one opaque word matching
  no keyword), and Chrome/browsers suggest Productivity
  instead of System.
- **Categories widget internal scroll** now wins over
  page paging while content can move in the drag
  direction, falling through to the page swipe at the
  edge.

## [0.82.0] - 2026-12-19

### Changed

- **Frequent widget swipe is a semantic pre-filter**:
  holding **Filter** opens a semicircle of representative
  apps (icon + name) — the most-used app of each of the
  seven categories with the most aggregate usage, ordered
  alphabetically by category so directions stay put.
  Swiping toward a representative pre-filters the whole
  app pool to apps related to it (same category, or same
  starting letter) before the page-sized cut; the result
  stays frecency-sorted and the widget shows its top N,
  categorized, exactly like search. Fewer than seven
  categories: remaining sectors are starting-letter
  neighborhoods anchored by their most-used app.

## [0.81.0] - 2026-12-19

### Changed

- **Frequent widget: one cluster per category, no
  "Other" letter bucket**: the weak-grouping lookahead
  repeated categories down the page (Social, Finance,
  Dev, then Social again). The shown top-N is now
  partitioned by category exactly once — clusters
  ordered by their best-ranked member, frecency order
  inside each, one divider per category. The radial
  letter filter drops its "Other" sector (every initial
  except the top six lumped together, roughly half the
  pool, filtering to nothing meaningful): sectors are
  the seven most common initials, each a real letter
  with its pool count; initials without a sector are
  reached by typing in search. A picked sector still
  shows that letter's top-N by frecency, categorized.

## [0.80.0] - 2026-12-19

### Changed

- **Frequent widget is a strict grid again**: the
  flex-wrap divider flow gave variable tiles per line and
  a several-pages-long scroll. Now the top N apps by
  frecency that fit the cell are shown on one page with
  no scroll, weakly categorized; searching or
  letter-filtering picks its own top N from the filtered
  set and categorizes those. Category dividers are
  overlay edge markers on the first tile of each cluster
  (rail in the column gap + tiny label chip), so they
  never consume a slot or shift a tile — every row holds
  exactly the column count, aligned. Ungrouped apps no
  longer form one giant Other bucket: the frecency
  projection falls back to the local category suggester
  (lexicon now covers AI/Dev/System/Productivity and
  common apps), advisory only — config membership is
  not written.

## [0.79.0] - 2026-12-19

### Changed

- **Frequent category dividers are slim vertical rails**:
  the weak-grouping divider no longer takes a whole tile
  slot. The tall layout is a flex-wrap flow and each
  divider is an 18px hairline rail with a vertical
  category label between clusters
  (|Travel a b c |Work d e), with tile width derived
  from the column count and one rail's width reserved
  per row.

## [0.78.0] - 2026-12-19

### Added

- **App categories are first-class configuration**
  (`launcher.categories`): named membership lists
  independent of placed widgets. Until the first category
  write, categories are implicit — derived from enabled
  app-group widgets (group widget id = category id) — and
  the first write materialises that derivation, so nothing
  changes until categories are edited. An app may belong
  to several categories; membership is per package.
  Older builds preserve the namespace but ignore it.
- **Category MCP tools** (194 tools):
  `frecency_categories_list` (categories plus ungrouped
  apps), `frecency_category_suggest` (local heuristic over
  label/package/existing groups, no network), and
  `frecency_category_manage` (create/rename/delete,
  assign/unassign; CAS, journaled for undo). New grant
  bundles `launcher.read.v6` (list/suggest) and
  `launcher.edit.v7` (plus manage); existing bundle
  holders gain nothing.
- **Native Categories widget**: placeable full-page (the
  second-page catalogue). Top-frecency row first, then
  each category with members frecency-ordered, then
  Ungrouped; search/filter field; unified
  `widgetManage` size/options plus `topCount`/`showSearch`.
  It renders from category config with no manual tiles:
  drag a tile between sections (or long-press for the
  move menu) to edit the underlying membership, which
  persists to config and is reflected by
  `frecency_categories_list`. The Frequent widget's
  category sections now read the same effective
  categories. A placed categories widget does not load
  on builds before 0.78.0.

## [0.77.0] - 2026-12-19

### Changed

- **Frequent apps is frecency-first**: the tall layout no
  longer sections the whole pool by category. A condensed
  **Most used** grid (44px icons) fills most of the cell in
  frecency order; below it, categories are a collapsed
  index — name, remaining count, preview — that expands
  on tap. Apps already in Most used are not repeated in
  their category. Search and letter filtering show flat
  frecency results (render capped, with a "+N more" note).
- **Icons load fast**: collapsed categories render no
  tiles and fetch no icons; visible tiles lazy-load via
  IntersectionObserver at display size; and the host
  `appIcon` path now caches encoded icons (evicted on
  package change) and resolves within the one package
  instead of scanning every launcher activity and
  re-encoding the PNG on every call.

## [0.76.0] - 2026-12-19

### Fixed

- **Frequent apps loads again**: 0.75.0's widget asks for
  the whole app pool (`limit: 512`), but the
  `dataProjection` schema still capped `limit` at 50, so
  every load was rejected by validation before the consent
  check and the widget only showed "Couldn't load just
  now". The schema now accepts up to 512; non-frecency
  projection kinds are clamped to their prior 50 bound
  server-side, so no other projection widens. After
  installing, the widget asks consent once for the
  fields-v2 pool — the **Allow** card appears instead of
  the error.
- **Widget load errors say what broke**: the Frequent
  apps error panel now names the plain reason and the
  machine error code, with a **Try again** button,
  instead of a generic "it'll retry on its own".

## [0.75.0] - 2026-12-19

### Added

- **Unified widget size and options**: every widget now
  patches through one shape — `widgetManage` `size`
  (`{columnSpan?, rowSpan?}`, partial spans allowed,
  validated like `widgetResize`) and `options`
  (`{columns, iconSizeDp, showLabels}`, null = auto).
  HTML widgets store options in `state.options`
  (Frequent apps honours columns/icon size/labels and
  defaults to a smaller 48px icon in its tall sectioned
  layout); suggestions and app groups render them
  natively; app tiles take icon size/labels; provider
  and scriptDashboard widgets reject options with a
  clear error. `widgetGet`/`homeGet` report `size` and
  `options` for every widget, and the edit dialogs gain
  Columns (Auto/2-8), Icon size (Auto/Small/Medium/
  Large) and Show labels controls.

### Changed

- **Frequent apps shows every app**: the frecency data
  projection (fields version 2) returns the whole
  launchable pool in frecency order instead of a
  page-sized top-48 cut, so search and letter filtering
  never miss an app for ranking too low. Predictive-dock
  apps are flagged, not dropped: hidden only in the
  unfiltered view, included while filtering. The widget
  re-asks consent once for the new fields.
- **Category sections**: each item carries its app-group
  title (null when ungrouped, shown as Ungrouped). A tall Frequent widget
  sections by category with sticky headers and internal
  scrolling, frecency order preserved inside each section,
  sections ordered by their best-ranked member. Search and
  letter filtering apply across sections.
- **Letter filter without alphabet ranges**: radial
  sectors are now the six most common starting letters in
  your pool as single letters with counts, plus an
  **Other** sector for the rest — swipe at the letter the
  app starts with.

## [0.74.0] - 2026-12-19

### Fixed

- **Frequent apps letter tiles**: every tile stayed on its
  initial-letter placeholder. Icons loaded and cached, but
  the cached-icon path ran synchronously before the tile
  was appended to the grid, and an `isConnected` guard
  silently discarded the swap; re-renders then never
  showed a real icon. The swap now replaces through the
  tile's parent regardless of connection, and icon fetches
  run through a small queue instead of firing a full page
  at the bridge's 32-command cap at once.
- **Frequent apps grid density**: five oversized columns
  become the launcher's four-across lattice with 56px
  icons and full-width labels.

### Changed

- **Radial letter-group filter** replaces the gesture
  letter pad: holding **Aa** opens a semicircle of letter
  groups (A-D, E-H, ... Y-Z) around the hold point. One
  swipe direction live-narrows the grid behind the
  translucent arc to apps starting with those letters;
  sweeping re-narrows, returning to the centre clears,
  and release keeps the group as a standing filter with a
  clear chip in the search row. No letters are committed
  and no query string is built. Placed copies refresh on
  upgrade and keep their data consent.

## [0.73.0] - 2026-12-19

### Fixed

- **Frequent apps widget blank grid**: the 0.72 widget
  script declared its gesture region at init, before the
  host had injected the bridge API, so it threw and aborted
  before ever loading its apps — search bar and **Aa**
  painted, the grid stayed an empty box. Host calls are now
  bridge-ready-safe, the widget paints a visible loading
  state immediately, loads on `frecency-ready` (and on
  becoming visible again), re-renders on resize even before
  items arrive, and keeps the icon grid from collapsing or
  stacking under the empty panel. Icon tiles keep their
  initial-letter fallback until a real icon loads.
- **Gesture letter pad redesign**: holding **Aa** no longer
  registers the starting cell or every cell crossed. A
  letter becomes pending only when the finger enters the
  centre of its cell and commits after a ~180 ms dwell or
  on leaving the cell; corner crossings and boundary wobble
  add nothing. Committed letters, the pending letter and
  the trail are shown distinctly, **Del**/**Clear** cells
  and a swipe off the left edge delete, release applies
  only committed letters, and a plain hold changes nothing.
  The native gesture-region carve-out is unchanged. Placed
  copies refresh on upgrade and keep their data consent
  (projection fields unchanged).
- **App tile lattice alignment**: an icon tile could land
  in a single eighth-width cell beside its four-across
  neighbours (extracting a group member to the page placed
  a single cell, and insert fallbacks could narrow or
  offset a tile), leaving its icon shrunk and its label
  wrapped/truncated off the row baseline. Icon/group
  inserts now take a full lattice slot or are rejected,
  group-member extraction places a proper app slot, tile
  labels are single-line, and a legacy narrow tile renders
  at slot geometry (full-size icon, full label, centred
  overflow into the grid gap) instead of shrinking.
- **Predictive dock recency slot**: exactly one dock slot
  is reserved for the most-recent app (home -> back),
  first in the row. A second recency slot is reserved
  only on an extremely strong alternation signal (runner-up
  resumed within 30 minutes, within 10 minutes of the
  most-recent app, with repeated or sustained use behind
  it); every other slot stays predictive/frecency — the
  dock is not a recents list. Hidden, excluded and
  dont-learn apps never take the reserved slot.
- **Frequent apps selection**: the frecency projection
  behind the Frequent apps widget now omits packages
  already shown in the predictive dock row (filtered
  before the limit, same label/component/package fields,
  consent unchanged), so expanding Frequent to a full
  front page complements the dock instead of duplicating
  it. Selection is otherwise frecency rank (pins, then
  score) with hidden/excluded apps out. The widget
  requests a full page (48) and its grid rows stretch to
  fill a taller cell with more rows of apps.

## [0.72.0] - 2026-12-19

### Added

- **Predictive dock mode** (`dockMode: "predictive"`): the
  bottom app bar puts next-app suggestions first — the same
  confidence-gated engine as the Suggested next apps widget,
  computed even when no such widget is placed — and fills
  the remaining `dockCount` slots (6–7 works well) from the
  frecency ranking. Hidden, excluded and dont-learn apps
  never appear from either source. There is no stability
  state and no separate variable slot, so the whole row may
  reorder on a refresh; with suggestions disabled it is a
  plain frecency fill. Set it via `chromeSet` or on-phone
  under Settings > Dock (new picker for all four modes; it
  shows the effective mode and, under a profile dock-mode
  override, labels the override and writes through to that
  profile instead of the shadowed base value).
  The chrome shortcuts/toggles row below stays separate
  and configurable. Downgrade note: older builds reject
  the unknown `predictive` dock mode value.
- **Frequent apps widget search**: a search bar inside the
  widget filters the frequent items by fuzzy subsequence
  (for example `gm` matches Google Maps), with a Clear
  button. The **Aa** button is a gesture-search prototype:
  hold it, swipe across the letter pad to build a query
  (shown live, repeated letters deduped), release to apply
  the filter. The widget declares the **Aa** button as a
  native gesture region, so the pad swipe is never stolen by
  page-swipe navigation and holding it does not pop the
  widget edit actions (long-press elsewhere on the widget
  still does). Fit-to-cell sizing accounts for the search
  row. Placed copies refresh on upgrade and keep their
  existing data consent (projection fields unchanged).

## [0.71.0] - 2026-12-19

### Added

- **Remember last page** (default on): returning Home
  after opening an app lands on the page you left, not
  the top-left home page, across app launches and process
  death. Toggle via `chromeSet` `rememberLastPage`; off
  restores Home-intent reselects-home.
- **Group auto-sort** (default on): members inside a
  group order by pins first, then frecency plus the
  current next-app prediction, stabilized with hysteresis
  against the last shown order so near peers do not swap
  on noise. The tile preview matches the opened group.
  Global toggle `chromeSet` `groupAutoSort`; per-group
  override in the group edit dialog ("Auto-sort members
  by use") or `widgetManage` patch `autoSort`
  (true/false/null for global).

### Fixed

- App icons place four-across again: on the 8-column
  grid a new icon spans 2 columns (1 on a 4-column grid)
  instead of being chucked into an eighth-width span-1
  slot. First-fit placement prefers lattice-aligned
  anchors (columns 0/2/4/6) and dragging an icon snaps
  to those positions.

## [0.70.0] - 2026-12-19

### Fixed

- Taps on app and app-group tiles, and on members inside
  an open group, no longer vanish when the finger drifts
  past the touch slop before release. The pending tap was
  cleared on that first drifting move (and the group
  panel's scroller intercepted at the stock slop), so the
  release had no click left to fire. A drifting tap
  released inside the tile now launches/opens as usual;
  page swipes and deliberate group-panel scrolling still
  steal the touch, and a held press still becomes the
  long-press menu/move pickup.

## [0.69.0] - 2026-12-19

### Fixed

- The **Suggested next apps** widget is editable where
  you touch it: long-press its background, gaps or empty
  state for the widget actions (Edit, Appearance, Resize,
  Move, Lock, Delete), and a suggestion cell's app sheet
  now carries **Edit widget** too. Edit sets the title,
  toggles the why-labels, and caps how many suggestions
  show (Auto = span-derived, or 1 to 8). The same fields
  are `showWhyLabels` / `maxCount` in configuration and
  in `widgetManage` patch; older configurations without
  them load with why-labels on and Auto count.

## [0.68.0] - 2026-12-19

### Changed

- Next-app suggestions are now a placeable, resizable
  **Suggested next apps** widget instead of the fixed strip
  above the dock. Span-aware fit-to-cell grid (full width
  shows 4, taller shows up to 8), plain why-labels, empty
  state in place. Add it from the widget picker or
  `addWidget` with `widgetType: "suggestions"`; the drawer
  zero-query row is unchanged. Downgrade note: older builds
  reject the unknown `suggestions` widget type.

## [0.67.0] - 2026-12-18

### Changed

- Clock widget repurposed as compact **Clock, weather & alarm**
  (default 8x2): time/date, next alarm with relative time, current
  weather, rain outlook, hourly strip with precipitation chance and
  daily forecast for a typed city. Weather projection fields v2
  (per-kind fields versions; only weather re-consents): 12 hourly /
  4 daily entries, daily precipitation chance, hourly precipitation
  amount, place time zone. Standalone Weather renders precipitation
  chance too.
- Granting calendar/contacts permission now reloads the asking
  widget immediately (permission result, already-granted turn-on,
  and return from Android settings), instead of leaving the
  grant card up until the widget's own timer fired.

## [0.59.0] - 2026-12-18

### Added

- Speed tranche: server-side slim acks and phone-side sequences.
  Any MCP tool accepts `"_ack": true` (stripped before dispatch)
  and returns a compact acknowledgement (ok, scalar fields, nested
  key names, full-result byte size) instead of full state;
  selectPage full state was measured at 43,680 bytes. Default
  behavior unchanged.
- New `frecency_sequence` tool (191 tools): 1-64 allowlisted steps
  {type, request, delayMs} execute locally on-phone in one round
  trip with per-step delays (total capped at 60s), each step
  grant/policy pre-checked before the first executes and then
  dispatched through the full actor pipeline; one compact result
  with a slim ack per step. Needs explicit command.sequence plus
  each inner command grant; shell/config/token/intent/nested
  wrappers excluded by construction.

## [0.58.0] - 2026-12-18

### Added

- Tranche D (backlog 13-16 feasible subset), all opt-in or
  default-off where a permission or new signal is involved; no
  new permissions, no new MCP tools.
- Charging and Bluetooth-audio context boosts for search
  (`chargingContext`/`bluetoothContext`): charging from the
  sticky battery intent, Bluetooth as a connected-device bucket
  hash only (no name stored, no Bluetooth permission/control).
- Calendar next-event chip (`calendarChip`, existing calendar
  enrolment + READ_CALENDAR) and calendar event search
  (`e:` scope; `calendar` provider added explicitly via
  searchProvidersUpdate, enrolment + permission +
  calendar.read authority for remote callers).
- Unlock page auto-selection (`unlockPageAutoSelect` +
  `unlockPageRules`): USER_PRESENT only, priority-margin
  hysteresis and a 30-minute cooldown; manual selection wins.
- Negative signals (correction launches, search bypass, short
  dwell), cold-start grace with a dock exploration slot,
  travel/project freeze (no learning, no decay while frozen),
  and seasonal reactivation from a private month-count
  aggregate. Adjustment shows in explain why-labels.
- Transliteration/pinyin/typo-tolerant matching (diacritic
  folding, common-character pinyin + initials, edit-distance
  typo fallback below real matches).
- Contacts call/message actions (dialer/composer, number
  resolved at execute), MediaStore file search only under
  explicit file roots, owner tags/notes (searchable, `tag:`
  filter), smart groups and saved searches as Actions rows,
  query-class provider conditional ranking (tier dominates),
  and MCP simulate/propose (`simulate:true` in a frecencyUpdate
  patch returns diff + proposalId + rank movement, saves
  nothing).
- Deferred with reasons: notification search and message/OCR
  search (privacy design), GPS place profiles (permission/
  tracking design), command palette (approval design), global
  search overlay (overlay-permission design).
## [0.55.0] - 2026-12-18

### Added

- Next-app suggestion strip (tranche A): an additive,
  confidence-gated predictive row above the dock and at the
  top of the zero-query drawer. App-pair transitions
  ("Often after Chrome") with frecency fallback, why-labels
  on every cell, and one deterministic daily exploration
  slot ("Explore · rarely opened") against ossification.
  Cold start shows nothing; nothing auto-launches; hidden,
  excluded and dont-learn apps never appear. The
  alphabetical drawer list, page grid and stable dock slots
  do not move. Suggestion order is usage data: opaque slot
  IDs, snapshot/a11y label redaction, screenshot masking and
  long-press gating exactly like the dock. Toggle:
  `suggestionsEnabled` (default on).
- Group ordering: app-group dialog members order by pin,
  then frecency, then label (tile preview keeps configured
  order); `frecencyExplain` reports `groups` in aggregate
  frecency order and the current `suggestions` prediction.
- Dock pinned anchors + one variable slot (frecency mode):
  pins hold fixed leading slots, stable frecency fills the
  middle, exactly the last slot may vary with prediction,
  marked "Suggested". Mis-tap guard: hysteresis margin to
  replace the incumbent, identity changes only on dock
  refresh, and owner taps are ignored for 700 ms after the
  slot changes identity. Toggle: `dockVariableSlotEnabled`
  (default on).
- Share pair ranking: source x content-class x target
  learned only from the owner's share-sheet tap (auto-forward
  and MCP forwards never train). Destination buttons order
  by habit with a why-label ("Usually sent here for links");
  `shareInboxList` adds `suggestedDestinationId`/
  `suggestionWhy`. Ranking never auto-forwards; content is a
  coarse class, never text/recipient; the sender package is
  internal-only and never serialized to MCP.

### Changed

- New frecency config fields are omitted when default, so
  unused configs stay loadable by older builds; setting one
  is the downgrade break. No new permissions, no new MCP
  tools (189).
## [0.56.0] - 2026-12-18

### Changed

- Calendar/contacts permission flow: a blocked agenda/contacts
  widget now offers **Grant calendar/contacts permission** (or
  **Turn on calendar/contacts**) on the widget itself, showing
  the Android runtime prompt in place instead of only opening
  Data surface settings. When Android has permanently denied
  the permission — where a runtime request silently no-ops —
  the card and the Data surface dialog state that plainly and
  deep-link to Frecency's Android app settings. The Data
  surface dialog shows the visible granted/not-granted state
  per domain at all times. (Merge order: after tranche A
  0.55.0; this branch was based on 0.54.0 main.)
- Notification policy UI: the raw JSON dump and package/mode
  typing are replaced by a plain-language summary, a
  searchable app picker with icons (configured apps first,
  including non-launchable/uninstalled configured packages),
  and a per-app editor — Metadata only / Full text / Hidden
  plus Allow reply / Allow actions / Allow media toggles and
  reset-to-default. Important-widget enrolment picks from
  placed widgets instead of typing an address. Policy
  semantics are unchanged (metadata default, per-app opt-ins,
  epoch burns tokens on change).
- Bridge enablement UX: each bridge row in Bridges settings
  now states what turning it on changed, where the surface
  appears, a prerequisite checklist (Done/Missing/Unknown —
  Termux `allow-external-apps` and Tasker Allow External
  Access stay honestly Unknown until proven), and a Test
  button (open Muse, Termux echo, run an allowlisted Tasker
  task, check the share inbox including its empty state).
  Blocked tests explain themselves in place. Termux
  `RUN_COMMAND` and Tasker run permission get in-app grant
  buttons (Android runtime prompt) plus an app-settings deep
  link, with plain text when Frecency cannot grant another
  app's permission from its own UI. The Tasker task allowlist
  is editable in the dialog so the test is reachable.
- No new permissions, no new MCP tools, no config or state
  format change. New private prefs record only whether a
  permission prompt was ever requested (needed to tell
  never-asked from permanently denied).
## [0.57.0] - 2026-12-18

Tranche C (apps). Branches 0.55.0/0.56.0 are pending build
approval; this entry lands after them in merge order. Not yet
built or device-verified at branch time.

### Added

- App archive (freeze) beyond the hide list, with unused-app
  detection surfacing. Archive is launcher state: archived apps
  leave every Frecency surface and frecency ranking, pins are
  dropped, and Settings gains an Archived apps dialog listing
  archived apps plus unused candidates (tap to archive).
  Honest boundary: without root/device-owner Frecency cannot
  stop or disable another app, so an archived app keeps
  running and stays launchable outside Frecency; it is never
  described as frozen by Android. `requestAndroidArchive`
  additionally asks Android's archive API (API 35+,
  installer-of-record only) and reports requested/failed,
  never verified. New MCP tool `frecency_app_archive`
  (`appArchive`: list/archive/unarchive/unused; 190 tools).
  Unused detection is surfacing only (nothing auto-archives):
  non-system launchable apps past a 14-day install grace and
  idle at least `unusedDays` (default 60); without usage
  access it degrades to install age and says so. Frecency,
  Muse and HOME/dialer/SMS/browser role holders refuse
  archive. The archived list is omitted from config JSON when
  empty; once used, 0.43-0.56 builds reject the frecency
  document and archived apps reappear there.
- Muse deep links, dictation, Ask-Muse notification and
  status widget. Deep links use an owner-configured template
  (`bridgesUpdate` muse{deepLinkTemplate} with `{chatId}` /
  `{text}` placeholders, values URL-encoded) resolved
  package-pinned to Muse only; no scheme is invented, and a
  missing template or handler falls back to a plain launch
  with the reason reported. `museOpen` gains
  deepLink/dictate/askNotification actions: dictate uses the
  system speech recognizer (no microphone permission; only
  the transcript is handed to Muse, nothing stored), and
  askNotification posts Frecency's own Ask-Muse notification
  with type/dictate/open actions. Own dynamic shortcuts gain
  askMuseVoice/askMuseType kinds. New consented data
  projection `kind=muse` and bundled `muse-status` widget:
  counts/booleans only (Muse notification count, null when
  unknown; Frecency pending policy confirmations), tap opens
  Muse via appAction.
- Pinned-shortcut home tile: app sheet "Add shortcut tile..."
  lists the app's LauncherApps shortcuts, Android-pins the
  choice and places a tile that launches that shortcut,
  falling back to the app with a toast if it disappears.
  `shortcutPin` gains `placeTile`. Plain app tiles are
  byte-compatible; a shortcut tile is an explicit downgrade
  break for older builds.

### Fixed

- Lutron tile rendered "not installed": explicit-component
  availability used `resolveActivity`, whose CATEGORY_DEFAULT
  semantics reject MAIN/LAUNCHER activities without DEFAULT
  (com.lutron.mmw MyHomeActivity). Availability is now a
  manifest-fact probe (`getActivityInfo`: exists, enabled,
  exported-or-own-package) shared by tile rendering, tile tap
  and the explicit-launch gate.

## [0.54.0] - 2026-12-18

### Added

- Frecency-everywhere top-5 tranche. Shadow evaluation: a private
  on-device launch-event log (package/time/source/query-length
  bucket/rank, never query text; dont-learn and hidden packages
  excluded; 4000 events / 90 days) with walk-forward replay
  reported as aggregates in `frecencyExplain.shadowEval`
  (Hit@4/8/16, MRR, regret, search-fallback, top-8 churn).
- Day-saturation scoring (active days beat raw taps), session
  dedupe and source-weighted training in the event model
  (notification launches near-zero), and a stability engine:
  hysteresis margin plus per-day churn budget over the dock
  order, pins exempt. Presets stable/balanced/reactive/project.
- Two-timescale burst model: long configured half-life plus an
  18h burst term, hard-capped, so project apps rise during a
  burst and decay out after ~3-7 idle days (DEPSTECH
  acceptance test). Temporary pins / project tray with expiry
  rank after permanent pins.
- Search grammar with scoped prefixes (`a:` `g:` `s:` `>` `c:`
  `f:` `?`; `n:` parses and reports notification search
  deferred), `-exclude`, `"exact phrase"`, `in:group` /
  `tag:name`, scope chips in the drawer, owner aliases,
  group-aware search, app shortcuts/deep links as fzf results
  with confirm-before-run, and a settings fuzzy index with
  synonyms.
- Explain + correct everywhere: why-labels in the app action
  sheet and `frecencyExplain`, pin / project-tray / demote /
  don't-learn corrections from the sheet and via
  `frecencyUpdate`, and context-boosted search ranking
  (hour/previous-app, capped 2x, exact-prefix tier always wins).

### Changed

- Frequency score uses day-saturated counts; search selections
  saturate likewise. New frecency config fields are omitted
  when default/empty, so unused configs stay loadable by
  0.43-0.53 builds; setting one is the downgrade break.
- No new permissions, no new MCP tools (189).

## [0.53.0] - 2026-12-18

### Removed

- Phone companion whole (Safety/Places/Trips/Devices/Scan/Health/
  Wi-Fi, SOS, journeys/geofences), custom-app runtime (HTML data
  widgets remain), playbooks and state machines, context modes
  (layout profiles remain), sensors/presence/wake, config sync, NAS
  backup, lifecycle administration, update-check and packages-watch
  (token lifecycle remains), the device/telephony/SMS/call/health/
  speech/camera/microphone/Bluetooth/NFC/USB/Wi-Fi-control tool
  pile, the Android SDK reflection bridge, APK installation,
  clipboard tools, visual automation rules, and the ML Kit and
  Health Connect dependencies. MCP tools: 345 -> 189. Manifest
  permissions: 24 -> 20.

### Changed

- Tools are listed as `frecency_*`; `dikciz_*` names remain accepted
  in calls. Resources are listed as `frecency://`; `dikciz://` URIs
  remain readable. `window.frecency` and `frecency-*` events are the
  current widget API, dual-dispatched with the `dikciz` aliases.
  Server name is `frecency`; the control script reads
  `FRECENCY_REMOTE_BEARER_TOKEN` (legacy env name still accepted).
- State moved to `/sdcard/Frecency`: a legacy `/sdcard/Dikciz` tree
  is renamed in place when `Frecency` is absent, read as fallback
  when the rename fails, and left untouched with the conflict
  surfaced in automation status when both exist. Nothing is
  destructively deleted.
- Settings: companion row, visual-rules editor, playbooks, sensor
  triggers, media-allowed rows and dead grant buttons removed;
  "Privileged" is now "Accessibility & notifications" and
  "Lifecycle" is now "Token lifecycle".
- Old backups and configuration keep loading: removed sections are
  ignored, unknown grants are inert, subscriptions for removed
  events drop with a warning.


## [0.52.0] - 2026-12-18

### Changed

- Bundled widgets now refresh on upgrade. Seeded library copies
  and placed widgets whose source is an unedited shipped bundled
  version are overwritten from the APK assets, preserving
  placement, title, visibility, state and subscriptions;
  owner-edited source is never touched. Data-widget consent
  carries over bundled-to-bundled while the projection fields
  version is unchanged, so an upgrade no longer re-prompts every
  widget; a fields change still re-asks. To customise a bundled
  widget, duplicate it first — the original updates with the app.
- Data widgets redesigned on one card system with no in-card
  titles: agenda (scrollable list; vertical drags scroll it,
  horizontal and edge drags still page), clock, frequent apps
  and most-used apps (fit-to-cell icon grids that never scroll),
  device status, contacts and notifications in plain language.
  Notifications moved onto the consented `dataProjection`
  surface. Blocked widgets show a plain explanation plus a
  native card that opens the exact settings screen; the Data
  surface dialog gained one-tap enrol-plus-permission buttons.
- Dock: no pill/circle background behind icons, grid-consistent
  48dp icons, up to 16 entries with horizontal scrolling, and
  optional labels (`dockShowLabels`, default off).

### Added

- Weather widget: native Open-Meteo provider, manual city only
  (no location permission), cached with stale serving offline,
  attribution shown with the data.

### Removed

- Shizuku is gone entirely: the typed facade, per-target
  enrolment, caps/confirmations, the Shizuku permission and
  dependency, and the `frecency_shizuku_status` /
  `frecency_privileged_*` facade tools. Existing enrolments in
  the private state file are ignored and cleaned on next save.
  Accessibility (second gate) and notification triage remain
  the powerful surfaces.

## [0.50.13] - 2026-12-18

### Added

- The app drawer closes the way it opened: Back closes it (and
  its keyboard) in one press instead of the keyboard eating the
  first press, and swiping down from the header, the search
  field, or the top of the app list pulls it closed with the
  drawer following the finger. A short drag snaps back; list
  scrolling away from the top is unchanged.

## [0.50.12] - 2026-12-18

### Fixed

- Returning Home no longer flashes a navy widget card, then bare
  background, then the populated page when Android recreated the
  home activity in the same process. The last applied
  configuration (and its watched-tree fingerprints) and the app
  icon cache now live at process scope: a recreated instance
  renders synchronously from that seed before the first frame,
  then the existing asynchronous fingerprint reload validates it
  against disk (unchanged skips the load, a change applies
  normally, a fatal error still shows the error screen; safe
  mode never seeds). HTML widget WebViews stay transparent
  until their first page finished and they are laid out at
  their final grid size, and bundled data-widget cards use
  `min-height:100%` instead of `100vh`, so a card cannot paint
  larger than its cell. Visual configuration changes (uiMode,
  density, font scale, locale, layout direction, color mode,
  screen size/layout, keyboard) no longer recreate the activity;
  they re-render in place from the in-memory configuration,
  deferred past an active widget interaction or dialog.
  Diagnostics: `home_return_first_frame` now fires on the
  recreate path too (process-scoped stop record) with
  `recreated`, `seeded_from_process_cache`, and `initial_load_ms`
  fields, plus `configuration_seeded_from_process_cache` and
  `configuration_changed` events.

## [0.50.11] - 2026-12-18

### Fixed

- Data widgets no longer strand the owner with “Unavailable:
  consent this widget for the … projection in Data surface
  settings.” When a placed widget (bundled `frecency-apps`,
  `clock-alarm`, `agenda`, `contacts-quick`, `device-status`,
  or any HTML widget reading a projection) lacks consent, a
  native card on the widget names the data in plain words
  with an **Allow** button; Allow opens an owner confirmation
  with the kind prefilled and the widget address/source hash
  bound automatically, one tap consents through the same
  phone-only owner-UI `dataSurfaceUpdate` path, and the
  widget reloads. This also covers the first load after
  adding the widget. Consent stays hash-bound (editing the
  source, copying or moving still suspends it), the card and
  dialog arm only on a real owner touch, and no MCP consent
  path was added. Bundled widget descriptions use the same
  plain wording. See [Data surface](data-surface.md).

## [0.50.10] - 2026-12-18

### Changed

- Drawer search is fzf-style fuzzy matching with smart case
  (`gmn` finds Gemini, `GEM` does not), ranked by fuzzy score,
  then pins, then frecency; opening the drawer from the
  dock/bottom-edge swipe-up or the drawer button focuses search
  with the keyboard up. Gesture map made coherent: canvas
  swipes page (horizontal = column, vertical = row), and
  swipe-up opens the drawer only from the dock/recents row, the
  bottom-edge zone, or the drawer button — never mid-canvas.
  The recents dock is larger by default (64dp row, 44dp icons)
  and configurable via chrome `dockHeightDp` (48–96, also
  `chromeSet`).

## [0.50.9] - 2026-12-18

### Fixed

- Flashing/empty wallpaper page when returning home after long
  other-app use, with the process and rendered pages intact. The
  home window no longer runs the Material3 enter/exit animation
  over the retained surface; a Home intent reselects the home
  page synchronously without the page-slide animation instead of
  after the asynchronous configuration reload; a render-identical
  dock refresh rebinds callbacks instead of rebuilding the row;
  and service starts (control listeners, widget host, file
  observers, custom-app/journey resume, context-mode evaluation)
  run after the first frame instead of competing with it.
  Memory trims are now handled: critical/background levels drop
  retained neighbor pages and halve the icon cache, never the
  visible page. Diagnostics log `home_return_first_frame`
  (stopped duration, start-to-frame time, trims since stop) and
  `trim_memory` levels so a recurrence is attributable from logs.

## [0.50.8] - 2026-12-18

### Fixed

- Tsnet backend failures are no longer silent: loopback dial and
  copy errors are recorded in tsnet status/diagnostics
  (`backendErrors`, `lastBackendError`, `proxiedConns`) instead of
  surfacing only as an empty reply. Diagnostics also report
  activity create count, process uptime, and recent process exit
  reasons to distinguish process death from activity recreation
  when returning home shows an empty page.

## [0.50.7] - 2026-12-18

### Fixed

- Embedded tsnet HTTPS certificates on Android. Upstream
  Tailscale excludes the `cert/`/`cert-status/` localapi routes
  on `GOOS=android` (tailscale/tailscale#18245), so cert
  prewarm/handshakes failed with `404 page not found` even with
  MagicDNS and HTTPS Certificates enabled. The node now
  re-registers those handlers itself (Android only, same
  permission checks as upstream) and sets `SSL_CERT_DIR` to the
  platform CA stores for ACME verification.

## [0.50.6] - 2026-12-18

### Fixed

- Code-review blockers from the 0.50.5 tranche. Settings Back now
  unwinds more than one level: parent reopen actions are bound
  with Keep instead of bare page references whose default Clear
  wiped every ancestor below the parent (the Settings root gained
  the same Keep variant); script delete pops before dismissing
  the editor, and the import confirmation no longer double-pushes
  the script manager. Tsnet `certReady`/`healthy` no longer lie:
  cert state resets on Start and Stop (stale-generation results
  from a previous run are ignored) and clears on any cert
  failure. Residuals: a null diagnostics-bundle actor denies
  every component, pinned cert log lines are stripped/truncated
  like the main ring, tsnet error strings cap at 512 characters
  in the projection, opaque-token redaction starts at 24
  characters, SNI matching is case-insensitive, diagnostics
  copy/share never emit a stale bundle and mark the clip
  sensitive on API 33+, and log-tail `maxBytes` counts UTF-8
  bytes. No new commands, grants or permissions.

## [0.50.5] - 2026-12-18

### Added

- Settings and diagnostics tranche (352 tools). Typed settings
  commands for logging, limits, appearance, scripts, script
  authority (owner-only split), control ports, and tsnet;
  diagnostics commands for launcher logs, crash logs, tsnet
  status, listener status, and a policy-checked redacted bundle.
  New bundles `launcher.read.v5`, `launcher.edit.v6`, and
  `diagnostics.read`; existing bundles gain nothing. Classified
  patch updates derive field class server-side (unknown keys
  deny, enrolment class phone-only including nested wrappers).
  In-settings Diagnostics page with copy/share of the redacted
  bundle, and a settings back stack (Back returns to the parent
  page, Close exits). Tsnet certificate failures are surfaced
  (`certReady`/`certError`/prewarm state/log ring); healthy
  requires a ready certificate. See
  [Automation control](automation-control.md) and
  [Settings back navigation](settings-back-navigation.md).

## [0.50.3] - 2026-12-18

### Fixed

- T10 final residuals. Sync publish retention on an https target now gets the same protections as a folder target: the head manifest is re-read before each retention delete (pruning stops if the head cannot be read, instead of deleting blind), and the final head verification checks that the head bundle is still present where a listing is available (https PROPFIND when the server supports it; an unavailable listing proves nothing). This narrows the race with a concurrent publish whose clock is behind; it does not close it — the head can still move between a re-check and its delete or after the final check — and the documentation no longer claims otherwise. A publish now validates the manifest it is about to write against the same strict rules readers apply, before writing anything, so it cannot brick the remote head: the stored `deviceId` is canonicalised on load and when handed out (`UUID.fromString` also accepts uppercase/short forms manifest validation refuses), and a recorded base revision that is not a `sha256:<64 hex>` revision becomes an empty `parentRevision` instead of being written into the manifest. No new commands, grants or Android permissions (336 tools, 27 merged permissions unchanged).

## [0.50.2] - 2026-12-18

### Fixed

- T10 residual blockers. Lifecycle state now round-trips through `parse(toDocument(state))` before it is persisted or cached, so a state the reload parser would reject (out-of-range retention/interval, oversized strings, over-cap lists) can no longer be written and then fail closed as corrupt, losing every configured target; bookkeeping records drop such a state instead of caching it. Remote sync manifest fields are strictly bounded and typed — `deviceId` must be a canonical UUID, `revision`/`parentRevision` must be `sha256:<64 hex>` (parent may be empty), and the bundle name must be the exact generated name for that device and bundle hash — because those values are recorded into private state. The dormant-reaffirmation cap is cumulative across patches, not per request. Folder sync publish retention re-reads the head manifest immediately before pruning, keeps the current head bundle (re-checked before each delete, so a concurrent publish with a behind clock cannot be pruned as old), and re-verifies the head after retention before reporting success. A weak (`W/"..."`) or malformed ETag no longer rides `If-Match` (it could never satisfy strong comparison); it falls back to the recheck plus post-write verification, like a server with no validator. A conditional manifest PUT that receives a redirect now fails closed instead of stripping its validators and replaying unconditional. No new commands, grants or Android permissions (336 tools, 27 merged permissions unchanged).

## [0.50.1] - 2026-12-18

### Fixed

- T10 review blockers. Keystore wrapping now lets the cipher generate the GCM IV (AndroidKeyStore refuses caller-supplied IVs under randomized encryption, so wrapped secrets could not be stored on device) and key generation is serialized. A `-1` packages-watch baseline (watched package not installed) now reloads instead of corrupting lifecycle state, and state is validated before it is persisted. Config-sync revision now covers the whole archive — structural configuration plus archived file hashes and custom-app install records, runtime churn excluded — and is derived from the exact snapshot inside the bundle; sync status/publish/apply CAS therefore sees theme/script/automation/assistant/app changes that leave config.json untouched. Note the revision semantics change: a base/manifest revision recorded by 0.50.0 will read as diverged/unknown until one owner-forced publish or apply re-bases it, and mixed 0.50.0/0.50.1 sync refuses rather than guessing. Sync apply no longer deadlocks against a concurrent backup (canonical backup → custom-app → configuration lock order, local CAS rechecked inside it); publish and apply recheck the remote manifest immediately before the manifest write/restore, the https manifest PUT is conditional (`If-Match`/`If-None-Match`) where the server provides a validator, and a lost folder race is reported as a conflict instead of success. Lifecycle state, folder-target files and backup checkpoint/marker/preview metadata are read through AtomicFile so a crash-leftover `.bak` recovers instead of reading as absent. Retention orders bundles by their embedded timestamp across devices and only deletes exact generated names. Dormant suspension follows token lineage: a token minted after the epoch by a pre-epoch parent suspends (and is enumerable for reaffirmation) instead of laundering the grant. No new commands, grants or Android permissions (336 tools, 27 merged permissions unchanged).

## [0.50.0] - 2026-12-18

### Added

- T10 tranche: lifecycle (336 tools; no new Android permissions, merged total stays 27). Eleven new commands, classified in the registry (14 new cells, 758 total) and denied to widgets/custom apps: owner-only administration (`lifecycleGet`/`lifecycleUpdate`; update source, NAS target, passphrase opt-in, schedule, heartbeat, dormant reaffirmation and reset are phone-only, owner token may set watch packages and token policy only, revision CAS), self-healing health (`lifecycleStatus`, capabilities `health`, watchdog last-check/restarts/degraded, network-callback rebind only to the configured address, five-heals-in-ten-minutes crash-loop guard with phone notice, `listenerHeal` explicit retry, optional owner-configured heartbeat POST of health + audit chain head only), self-update awareness (`updateCheck` against the phone-configured GitHub-releases or manifest source, check only — never downloads or installs, returns release URL and published apk sha256; `packagesWatch` baselines for sideloaded packages, Play pending updates honestly unknown), scheduled NAS backup (`nasBackupRun` encrypted archive to a synced folder outside the config tree or https PUT/WebDAV target, sha256 read-back verification, pattern-scoped retention, Keystore-wrapped passphrase opt-in, watchdog scheduler with recorded failures and one catch-up), config sync (`configSyncStatus`/`configSyncPublish`/`configSyncApply`: versioned manifest + encrypted bundle at the same target, mandatory local/remote revision CAS, diverged/ahead/behind conflict refusal with owner-only force, bundle-before-manifest publish, manifest/staged-revision verification, restore rollback + undo journal, destination auth/ports/private state preserved, synced executable config inactive unless owner-activated, no automatic merge), and token lifecycle completion (`tokenLifecycle` status with expiry/rotation-due/lineage/dormant state and expired prune reporting orphaned descendants; rotation times recorded in private state; owner-over-network capabilities hint plus downgrade guide recipe). Material lifecycle configuration bumps the dormant epoch: pre-existing scoped/script holders suspend until phone reaffirmation. State is private `filesDir/control/lifecycle.json` (secrets Keystore-wrapped, never in config, excluded from backup/sync/undo); corrupt state fails closed.
- Grants (G1): one new bundle ID only — `lifecycle.read` (status, packages watch, sync status). Update check (egress), NAS backup, sync publish/apply, listener heal and token lifecycle are explicit-grant only; administration grants and the `commandLifecycleAdmin` script bucket are inert; scripts need `commandLifecycle.read`/`.run` or `commandTokenLifecycle`. Existing bundles, script buckets, `BASE_TOOLS` and schemas gain nothing. Downgrade: older builds ignore the private state and target bundles/manifest; archives remain the unchanged backup format.

## [0.49.2] - 2026-12-18

### Fixed

- T9 residual review blockers. Detection honesty: a `*Present` predicate whose target is not found in a truncated or redaction-filtered accessibility/semantic snapshot, or in capped/hidden/policy-filtered notification detail, is now unverifiable for all three kinds (`accessibilityNodePresent`, `semanticNodePresent`, `notificationPresent`) instead of verified false — an incomplete source proves presence when the target is found, but not-found proves neither absence nor a false Present. Complete sources still verify not-found as false. Advance marker: after a successful `appStateMachineAdvance`, the persisted machine cursor now pins the post-advance re-derivation's journal (`afterMachine.journal`, epoch and head) in both the history-gap reset branch and the normal branch, instead of the stale pre-execution journal. No new commands, grants or Android permissions (325 tools, 27 merged permissions unchanged).

## [0.49.1] - 2026-12-18

### Fixed

- T9 review blockers B1-B8. Idempotency (B1): the same-key check now runs again inside the execution lock on both `playbookRun` and `appStateMachineAdvance`, so a run that completes while a duplicate waits for the lock is replayed, never executed twice. Machine guards (B2): guards are evaluated live at derivation/advance time through grant-filtered detection — a verifiably false guard skips the event, an unverifiable guard stops derivation at that event (`guard_blocked`, cursor never jumps it) — and an action transition with required verification must declare a postcondition or a detectable target state at validate time (`allowUnverified` remains the explicit escape, outcome `completed_unverified`); state-kind guard/postcondition references must be detectable, and passive transitions may not carry verification fields. Journal gaps (B3): retention pruning and payload omission after an established machine cursor are detected and reported (`historyGap`/`lostEvents`/`resetReason` in status and advance); advance resets to entry at the journal head (`history_gap_reset`) and executes nothing derived past lost events, and a journal-epoch change resets the same way. Rollback (B4): rollback reads stored run data only — the run record pins the definition package and each step pins its from-state detect — and never re-reads the shared-storage definition, so an edited or deleted definition cannot redirect rollback or its verification. Inactive oracle (B5): inactive machine status and inactive dry-run report the document and the caller's own grant denials only, with no journal derivation, live detection or gate probing through untrusted predicates; activated detection is grant-filtered throughout (device state needs the presence read, package presence needs `packageInfo`). State resolution (B6): the expected state wins over the goal when predicates overlap, entry wins an entry/goal overlap, and a missing expected state is a mismatch abort, never a goal shortcut. Rollback validation (B7): the substituted rollback action is validated before the forward action dispatches and in dry-run/pre-check for every actor including the owner. Absence honesty (B8): truncated or redaction-filtered accessibility/semantic snapshots and capped or hidden/policy-filtered notification detail prove presence but never absence; `*Absent` predicates over them are unverifiable. No new commands, grants or Android permissions (325 tools, 27 merged permissions unchanged).

## [0.49.0] - 2026-12-18

### Added

- T9 tranche: playbooks + app state machines (325 tools; no new Android permissions, merged total stays 27). Seventeen new commands, classified in the registry (27 new cells, 744 total) and denied to widgets/custom apps: definition list/read/validate/save/delete over shared-storage JSON (`Dikciz/playbooks`, `Dikciz/app-state-machines`; revision = SHA-256, `expectedRevision` CAS, symlink/escape refusal, saving never activates), owner-only activation pinning the exact revision in private storage (any edit deactivates; explicit grants and the `commandPlaybooksAdmin` script bucket are inert; Settings > Automation > Playbooks on the phone), verified execution (`playbookRun`/`playbookRollback`/`appStateMachineAdvance` with dry-run that executes nothing and writes no record, state detection before every step from verifiable sources only, unknown-state abort, unverifiable-postcondition refusal before acting, guards/branching, `retryOnce`/`goto` failure handling, bounded steps/time, one execution at a time, idempotency keys, full step-log run records with scoped visibility, resumable verified rollback including implicit select-page rollback and opt-in rollback-on-failure), and per-app state machines (passive transitions derived deterministically from stripped journal payloads, package-scoped, content match fields rejected; action-bearing transitions pending until an authorized advance, never unattended; failed advance leaves the cursor unmoved). Actions are a closed allowlist — accessibility action without clipboard verbs, app launch/app-info, select page, notification dismiss/snooze (reply excluded), bounded wait — revalidated after typed/bounded input substitution; shell, intents, config, token, privileged, bridge and layout actions are rejected. Every inner dispatch re-runs the full actor pipeline under a playbook actor delegating to the originator (N1), with all-or-nothing inner-grant pre-checks, policy families `playbook`/`appStateMachine` and presence gates. Private state `filesDir/control/playbooks.json` (run records, machine cursors) is excluded from backup/sync/undo; corrupt state fails closed with owner `resetRunState` recovery, interrupted runs are marked and never replayed.
- Grants (G1): one new bundle ID only — `playbooks.read` (playbook/machine list, read, validate and machine status). Execution, authoring and run history are explicit-grant only (boolean selectors do not split explicit grants: `command.playbookRun` covers dry-run and real runs; policy constrains further); scripts need dedicated `commandPlaybooks.read`/`.write`/`.run` buckets. Existing bundles, script buckets, `BASE_TOOLS` and schemas gain nothing. Downgrade: older builds ignore the definition directories and private state; re-upgrade finds pins, history and cursors intact if files are unchanged.

## [0.48.1] - 2026-12-17

### Fixed

- T8 review blockers. Phone UI (B1): the Data surface dialog built patches from `dataSurfaceGet` status shapes verbatim — file-index roots are status objects, not path strings, and sensor triggers carry `sensorPresent`/`armed`/`state` status fields the handler rejects — so adding/removing a root or trigger while any existed failed or corrupted the list; patches are now built by a whitelisting helper tested against the handler, the consent form shows the real H/V address spelling (`1H1V-<widgetId>`, not `page-0/widget-0`) with a picker of placed HTML widgets, and the dialog sends the rendered revision as `expectedRevision` CAS. File index (B2): removing a root now purges its entries/reports from storage in the update transaction, search/entry read are revision-gated shut after any configuration change until a rebuild against exactly the current configuration (restoring the old configuration verbatim does not reopen the gate), a rebuild rechecks the configuration under the state lock before saving so a disable/root-removal/reset during the walk discards the stale result instead of resurrecting purged metadata, and disable destroys the index atomically with the save. Transactions (B3): `dataSurfaceUpdate` read-check-save (corrupt check, `expectedRevision` CAS, patch application, save with index purge/clear) runs under one lock, so concurrent updates serialise without lost changes; reset is atomic with index destruction. Cheap fixes: `searchCollections` no longer leaks the `files` collection's existence/enabled state/entry count to `search.read` or the `searchOwner` script bucket; placed widgets/custom apps subscribing to `sensorTrigger` neither arm trigger sensors nor receive the events (script/rule subscribers with the `sensorTriggers` capability only); calendar/contacts observers recheck enrolment and Android permission at dispatch, so unenrolling stops events immediately; bundled device-status/clock-alarm widgets read the real top-level projection fields (`storageFreeBytes`, `powerSaveMode`, `networkAvailable`/`wifi`/`cellular`, `nextAlarmAtMilliseconds`) instead of `items[0]` aliases. No new commands, grants or Android permissions (308 tools, 27 merged permissions unchanged). See [Data surface](data-surface.md).

## [0.48.0] - 2026-12-17

### Added

- T8 tranche: data surface (308 tools; two new Android permissions, merged total 25 to 27 — see below). Six new commands, classified in the registry and denied to custom apps (widgets only under per-widget consent for projections): owner-only administration (`dataSurfaceGet`/`dataSurfaceUpdate`; enrolment, widget consent, file-index roots/enable and reset are phone-only owner-UI acts, explicit grants and the `commandDataSurfaceAdmin` script bucket are inert, owner token may author only sensor triggers and index caps/extensions, revision CAS), read-only projections (`dataProjection` kinds agenda/contacts/frecency/notifications/device/clock, each its own cell/script bucket/explicit grant, field-allowlisted, honest `unavailable` degradation; placed widgets need consent bound to exact address + source hash + fields version, source edits suspend it, copies inherit nothing), a metadata-only file index (`fileIndexStatus`/`fileIndexRebuild` plus search `collection:"files"`; explicit bounded roots only, whole-storage and the Frecency config tree refused, hidden/symlink/protected pruning with counts, canonical containment, caps/truncation reporting, contents never opened, disable deletes the index), and hysteresis sensor triggers (`sensorTriggerStatus`, `sensorTrigger` events with coarsened value bands only, baseline/cooldown semantics, permission-free light/proximity/motion, step definable but never arms without activity recognition, sensors registered only while a subscriber exists). Five bundled data widgets (agenda, contacts-quick, frecency-apps, device-status, clock-alarm) render only an enrolment hint until consented. State is private `filesDir/control/data-surface.json` (+ `file-index.json`); corrupt state fails closed. See [Data surface](data-surface.md).
- Manifest: re-declares only `READ_CALENDAR` and `READ_CONTACTS` (runtime, default ungranted, revocable). No write, SMS, call-log or media permission returns, so provider writes stay impossible at the Android layer; enrolment (phone-only, per domain, read/write separate, default off) is checked before Android permission for content query/write/batch, calendar/contacts observers and contacts search. Justifications in HARDENING.md; merged-manifest snapshot regenerated.
- Grants (G1): two new bundle IDs only — `files.read.v2` (file-index status + search `collection:"files"`; `search.read`, `files.read` and explicit search grants do not gain the index, and it gains no owner collections) and `sensors.read.v2` (sensors.read plus trigger status and `sensorTrigger` rule authoring). Projections and index rebuild are explicit-grant only; existing bundles, script buckets and `BASE_TOOLS` gain nothing — scripts need dedicated per-kind projection buckets, `commandDataRead.filesIndex`/`commandDataWrite.filesIndex` and `commandDataRead.sensorTriggers`. Downgrade: older builds ignore the private state and do not declare the permissions; re-upgrade finds enrolments intact.

## [0.47.1] - 2026-12-17

### Fixed

- T7 review blockers. Privileged undo no longer bypasses the forward operation's checks: a restore is synthesized as the forward request that would produce the recorded before-state and must pass dimensional enrolment and critical/own-package floors for the restore target, the selector grant and policy rules for that forward operation (a revoke-only holder cannot undo a revoke back into a grant), per-call phone confirmation where the forward call would require it (launcher/IME/telephony disable, permission grant, home role), and the matching daily cap class (disable / permissionGrant) instead of a plain hourly write; tampered or non-allowlisted retained entries fail closed, and privileged undo is refused in safe mode. Gate+dormant rechecks now cover every retained/live surface: accessibility window events are not dispatched or delivered while the accessibility second gate is closed and delivery rechecks gate, dormant suspension and hidden-app filtering per receiver (scripts, widgets, custom apps, remote subscribers); image streams are bound to their starting actor (list/read/stop/forget of another actor's stream read as not-found) and display streams recheck the accessibility gate at start, per frame and on retained-frame read; state-snapshot notifications and accessibility-sourced foreground collapse on read when the gate is closed or the reader is dormant; retained event replay and journal pages recheck gate, dormant suspension, hidden apps and notification policy per entry. Media: script holders of `commandDataRead.media` are enumerated for dormant-holder reaffirmation, hidden notification-policy mode trumps media-allowed everywhere (list, control, events, replay, action tokens) and configured hidden apps are filtered from media list/control, and track duration is content, not metadata (stripped from metadata projections, metadata-only events, placed content and the journal). No new commands, grants or Android permissions (302 tools, 25 merged permissions unchanged).


## [0.47.0] - 2026-12-17

### Added

- T7 tranche: privileged bridges (302 tools; one new Android permission, merged total 24 to 25 — see below). Thirteen new commands, classified in the registry and denied to custom apps (widgets denied except the enrolled-address `notificationsImportant` projection): privileged administration (`privilegedGet`/`privilegedUpdate`, owner-only and non-delegable; every mutation — gate enable/disable, enrolment, caps, notification policy, confirmation approval, dormant-holder reaffirmation, corrupt reset — is a phone-only owner-UI act), the Shizuku allowlisted facade (`shizukuStatus`, `privilegedState`, `privilegedAppState`, `privilegedPermission`, `privilegedAppops`, `privilegedRole`, `privilegedSetting`: dimensional package × class × sub-target enrolment, critical/own-package floors, daily/hourly caps spent before the binder call, per-call phone confirmation for clearData/critical disables/permission grants/home role, privileged undo with live-state CAS; no generic shell or arbitrary binder/settings surface, server-side allowlist revalidation in the user service, root-mode server refused without phone opt-in), accessibility (`accessibilityGesture`, `accessibilityGlobalAction` behind a phone-only second gate beyond Android enablement), and notifications (`notificationsImportant`, `mediaControl`, metadata-default per-app policy with full/hidden opt-ins, bound single-use action/reply tokens, metadata-only events/journal, triage rules on `notificationPosted`/`notificationRemoved` with dismiss/snooze only). All three surfaces are off by default; enabling a gate suspends pre-existing scoped/script holders until owner reaffirmation (dormant grants, lineage-checked). State is private `filesDir/control/privileged.json`; corrupt state fails closed. See [Privileged bridges](accessibility-notifications.md).
- Manifest: declares `moe.shizuku.manager.permission.API_V23` (defined by the Shizuku app, default ungranted, inert until the owner enables the gate and grants Shizuku permission) and re-declares the accessibility service and notification listener, both default-disabled in Android Settings and behind the second phone-only gate, plus the Shizuku provider (`${applicationId}.shizuku`, exported as Shizuku requires, `INTERACT_ACROSS_USERS_FULL`). Justifications in HARDENING.md; merged-manifest snapshot regenerated.
- Grants (G1): one new bundle ID only — `privileged.read` (status/state reads). Privileged writes, gestures, global actions, important notifications and media control are explicit selector grants only; existing bundles (`ui.control`, `notifications.*`, `media.read`) and script buckets (`commandUiControl`, notification/media buckets) gain nothing — scripts need dedicated `commandPrivileged`/`commandAccessibilityGesture`/`commandAccessibilityGlobal`/`commandDataRead.notificationsImportant`/`commandDataWrite.media` buckets, and `commandPrivilegedAdmin` is inert. Rules using notification events/`notificationManage` require notification authority to save. Downgrade: older builds ignore the private state and do not declare the components; re-upgrade finds epochs intact.

## [0.46.5] - 2026-12-17

### Fixed

- Embedded tailnet node review fixes (still default off, no new commands or Android permissions). Enrollment dialog is now a policy dialog like Bridges — accessibility actions and coordinate gestures inside it are refused for every actor, Enable/Disable require a real owner touch, non-owners get it redacted — closing a scoped-actor path that could semantic-tap it open and coordinate-tap Enable/Disable. A disabled feature no longer loads the Go runtime: the bridge presence check does not initialize the gomobile class and stop/status are no-ops until a start was dispatched. Go `Status` no longer blocks behind an in-flight start (it is called from the UI thread; start can take 120 s). The bearer-auth interlock is re-checked at every auto-start, not only enrollment; auto-start requires the marker from a first fully successful start so a failed enrollment cannot retry interactive login on every restart; the Go side drops its auth-key copy after enrollment, validates tags/ports, and the config record parses strictly (malformed = disabled) with atomic fsynced writes. The AAR build script now refuses a non-pinned Go/NDK and runs `go test`.

## [0.46.4] - 2026-12-17

### Added

- Embedded tailnet node spike (default off; no new commands or Android permissions). Frecency can join the tailnet as its own tagged tsnet node (Go via gomobile, `tsnet/` + `scripts/build-tsnet-aar.sh`) and proxy tailnet TLS on 443/8443 to the existing loopback MCP/WebSocket listeners, replacing the ingress reverse-proxy hop once proven on device. Enrollment is phone-only (Settings → Automation → Embedded tailnet node; one-off tagged auth key, never persisted or logged, dialog outside the semantic automation snapshot) and requires remote bearer auth. Builds without the AAR artifact behave identically and report `not_compiled_in`. Measured: AAR 8.0 MB, `libgojni.so` 22.25 MB, release APK +22.26 MB with stored native libs. Design, ACL, battery measurement plan and migration steps: `docs/tsnet-embedded-node.md`.

## [0.46.3] - 2026-12-17

### Fixed

- `shareSend` partial-copy cleanup now wraps the whole submit in one try — copy, intent build, destination verify/route, and start — deleting the copies on any failure. Destination verification and routing previously sat between the copy and start cleanup blocks, so a refused destination (or a routing failure) leaked its retained outbox copies until the 24 h sweep. No new commands or Android permissions; merged total stays 24.

## [0.46.2] - 2026-12-17

### Fixed

- T6 re-review blockers (no new commands or Android permissions; merged total stays 24). Own-authority refusal now takes the host after the last `@` and percent-decodes first, so `content://0@<own>.sharefiles/...` and `%40` spellings are refused by `shareSend`, at copy time, and by the exported share activity/inbox receive path. Rule holders are enumerated and gated by their runtime `script:<id>` holder id (rules compile to scripts), with legacy `rule:<id>` reaffirmations still honoured. Residuals: internal handoff tokens burn only on a hash match and the burn commits synchronously (a wrong-token attempt cannot destroy a legitimate token); exported Tasker/plugin/share entry points recheck enabled/corrupt/mapping state inside the state update and again before enqueue/store, and no-op bridge updates persist nothing; outbox copies reserve quota atomically under a lock (retained + in-flight reserved bytes) and partial or unsubmitted copies are deleted on any failure.

## [0.46.1] - 2026-12-17

### Fixed

- T6 review blockers B1-B6 (no new commands or Android permissions; merged total stays 24). B1: `shareSend` refuses Frecency's own content authorities (release and debug package providers, rechecked against the live package name at copy time), and the share-inbox index moved out of the FileProvider root to `filesDir/control/` (legacy in-root index migrated and deleted). B2: Locale plugin enrolment is honoured only when Tasker itself started the edit activity for result, the calling package is shown to the owner, and enabled/corrupt/mapping-cap state is rechecked at confirm time and inside the state update (a full mapping list rejects instead of evicting; no secret is handed out for an unstored mapping). B3: exported receivers persist nothing before bridge-enabled, authentication and the accepted-traffic rate budget; inbound counters are in-memory only, pre-auth and accepted budgets are separate per surface, and a disabled share bridge stores nothing. B4: shared streams ride `ClipData` so the read grant actually covers them (chooser included), and forwarded copies are retained in the quota-bounded outbox for the 24 h share TTL instead of being deleted on submit. B5: dormant-grant suspension checks the whole delegation lineage (job/playbook/owner-tap wrappers and agent-card authors cannot launder a suspended holder), script/rule holders are enumerated by exact id, and the phone Bridges dialog reaffirms holders individually or all. B6: phone-only bridge transitions and the revision CAS are revalidated inside the state update, security-dialog buttons arm only after a 750 ms visible delay, and security dialogs never auto-open from unauthenticated intent extras (policy/device-access handoffs carry a one-time token; shortcut kinds land on home). Cheap items: share copying runs off the main thread under an outbox quota, and `termuxStatus`/`museStatus` require the bridge gate like run/open.

## [0.46.0] - 2026-12-17

- T6 tranche: bridges (289 tools; two new Android permissions, merged total 22 to 24 — see below). Seventeen new commands, classified in the registry and denied to HTML widgets/custom apps: bridge administration (`bridgesGet`/`bridgesUpdate`, owner-only and non-delegable; enable/disable, Tasker secret rotation, plugin revocation, dormant-holder reaffirmation and corrupt reset are phone-only), Termux (`termuxStatus`/`termuxRun`: argv-only under allowlisted roots, no shell form or env map, token-bound exactly-once results, timeout is outcome-unknown), Tasker (`taskerRun`: allowlisted tasks only for every actor, submitted never delivered; inbound HMAC-SHA256 signed events with timestamp/nonce replay checks and owner-enrolled Locale plugin mappings enqueue custom events), Muse (`museStatus`/`museOpen`: runtime-probed exported SEND/PROCESS_TEXT handlers, launch fallback reported, no invented deep links; agent-card `openMuse` actions and the disabled-by-default Ask Muse search provider require museOpen authority to author/execute), roles/shortcuts (`rolesList`/`roleRequest`: only HOME requestable, other roles open Settings as `role_not_held_by_design`; `appShortcuts`/`shortcutLaunch`/`shortcutPin` via LauncherApps host permission; `ownShortcutsPublish` closed-kind dynamic shortcuts, owner-only), share routing (`shareSend` to allowlisted destinations/chooser, explicit targets owner-only, files copied through a non-exported FileProvider; exported share target with bounded private inbox, ask-first, text-only auto-forward, streams never auto-forward; `shareInboxList`/`shareInboxManage` owner-only), and `intentTyped` (explicit-component typed extras, own explicit grant, closed flags, URI grants never forwarded). Bridges are disabled by default; enabling suspends pre-existing scoped/script holders until owner reaffirmation (dormant grants). State is private `filesDir/control/` storage; corrupt state fails closed.
- Bridge permissions: declares `com.termux.permission.RUN_COMMAND` and `net.dinglisch.android.tasker.PERMISSION_RUN_TASKS`, both defined by the target app, default ungranted, and inert until the owner enables the bridge and grants them. Without the declarations the Termux/Tasker bridges could never function. New exported components (Tasker inbound receiver, Locale plugin edit/fire, share activity, own-shortcut activity) are checked per component; the Termux result receiver and share FileProvider are non-exported.
- Grants (G1): new bundles are new IDs only — `apps.read.v4` (adds `rolesList`/`appShortcuts`) and `apps.launch.v2` (adds `shortcutLaunch` only). Bridge run/send/open commands are explicit-grant only; existing bundles (including `agentCards.post` and `command.intent` holders), epochs and script grants gain nothing. Scripts need dedicated `commandTermux`/`commandTasker`/`commandMuse`/`commandShare`/`commandIntentTyped`/`commandRoles`/`commandShortcuts.read`/`commandShortcuts` buckets; `commandBridges`/`commandShareInbox` are inert. A config containing the `muse` search-provider kind is rejected by older builds (downgrade note).

## [0.45.2] - 2026-12-17

### Fixed

- T5 claim-identity blocker (no new commands or Android permissions; merged total stays 22). Policy claim identity is now a server-generated execution identity minted at each dispatch entry and threaded through the command object and audit frame to pre-checks, the committing check and handler re-checks; it is never derived from the client-supplied `requestId`. A second dispatch replaying the same `requestId` and arguments is a new dispatch: it claims a new rate slot (denied once the budget is spent) and cannot ride the first dispatch's claimed owner approval. Inner operations (layoutApply, native batch, applied profile/mode targets) derive their identities from the outer dispatch's server identity, verified-action and resource-control inner dispatches mint their own, and MCP shell-stream start/stop now run the full pipeline like the websocket path. `policySimulate recordDryRun` is refused on a policy deny (a deny carries no unmet requirements, and that empty set no longer vacuously counts as only-`dryRunFirst`); recording requires a non-empty unmet set of only `dryRunFirst`, or an otherwise allowed call, and no deny.

## [0.45.1] - 2026-12-17

### Fixed

- T5 review blockers (no new commands or Android permissions; merged total stays 22). Policy dialog controls (confirmation approve/deny, emergency toggle) require a real owner touch like agent cards: semantic tap/long-press/set-text/scroll-to, accessibility action and coordinate gestures inside the dialog are refused for every actor, non-owners get its nodes/pixels redacted/masked, and stale dialog semantic views are deregistered on re-render, replacement and dismiss. Private `filesDir/control/` and `filesDir/state-snapshots/` are protected from file commands (read/write/list/mkdir/copy/move/delete/search/stat, ancestor and symlink paths, search-provider file results). One committing policy check per call: pre-validation/job-submission/verified-action pre-checks create the pending owner confirmation without claiming, the execution check claims rate slot and approval atomically under the policy lock, and dispatch/handler re-checks of the same call recognise its claim (last rate slot usable, claimed approval recognised, distinct calls cannot reuse either; concurrent claims spend each once). Policy attaches in `Application.onCreate` for every entry point and fails closed when unattached except protected owner recovery. Rate limits, confirmation/dry-run bindings and per-actor caps key on the effective actor (job wrappers and owner-UI surfaces no longer reset budgets or break bindings; owner-UI and owner-token snapshots do not pre-satisfy each other), `policySimulate recordDryRun` records only for the caller's own effective actor and binds to the real call shape (type/requestId normalised out, action discriminator bound). Safe-mode runtime state flows through the pipeline to policy context (unknown fails closed). Applied-target policy checks: context-mode trigger activation checks the fresh target inside the lock, rules can selector-narrow by applied `modeId`/`profileId` (and page/component/script/filter/widget targets), automation-action bindings carry their applied target, and active-mode reapply/deactivate plus active-profile switch inside update commands are checked as the applied target. Pending confirmations/dry runs recorded by 0.45.0 may not match the effective-actor binding and simply expire.

## [0.45.0] - 2026-12-17

- T5 tranche: policy core (272 tools, no new Android permissions, merged total stays 22). Five owner-only commands — `policyGet`/`policyUpdate`/`policyValidate`/`policySimulate`/`policyConfirm` — for declarative restrict-only rules (`deny` / `require` / allow-with-conditions) evaluated in the actor pipeline after grant checks on every entry point, nested wrappers, scripts, widgets, automation actions, gestures and system context-mode activation included. Rules target exact command types (optionally selector-narrowed), closed family aliases covering command and automation-action cells, or exact actions, scoped by actor kind/id, conditioned on server-side time/day/screen/keyguard/phone-in-hand/foreground/profile/mode/charging/battery/safe-mode/grant/mutating context, and can require a recent relevant state snapshot, single-use HMAC-bound owner confirmation on the phone, a bound dry run first, a persisted rate limit, or the undo journal. Policy can only narrow existing grants — never widen — and fails closed on unknown context or invalid stored rules (degraded state surfaced in capabilities and the phone Policy dialog). Protected recovery commands always remain available to the owner; authoring cannot be delegated (explicit `command.policy*` grants and the `commandPolicy` script bucket are inert), confirmation and emergency disable are phone-only, and the versioned document updates under compare-and-swap. State is private `filesDir/control/` storage excluded from backup/sync/undo; denials audit with coalescing; `policySimulate` explains decisions with labelled hypothetical overrides. Older builds enforce no policy (downgrade note).

## [0.44.1] - 2026-12-17

### Fixed

- T4 review blockers (no new commands or Android permissions; merged total stays 22). B1 authority tightening: `launcher.edit.v5` no longer reaches DND or search execution — pinning a mode DND portion, authoring/changing a `toggleDnd` gesture mapping (base, profile, mode or whole-document replace) and applying a mode DND portion require the owner, explicit `command.dndSet`, or the `commandDnd` script bucket, and `toggleDnd` mappings fire only when pinned by such a save (config-file/backup mappings are inert). Writing private search state (custom actions, file roots, web template) requires update plus execute authority; edit.v5 edits provider enable/order only. Script buckets split: `commandSearchProviders.update`/`.query`/`.execute` (the single bucket is retired and grants nothing), `commandContextModes` carries no DND, `commandDnd.read` reads without setting, and `commandChangeFeedT4` now actually unlocks the journal commands at the T4 epoch.
- B2 custom actions: closed allowlist — `VIEW` with https/http/geo/market data, `DIAL` with tel data, `SENDTO` with mailto/sms/smsto data; data required and shape-checked per scheme (no userinfo/whitespace/backslash/encoded-CRLF), no direct-call/settings/share/arbitrary actions. Rows carry anti-spoof `Custom action · <verb>` labels (scheme class in command results, exact destination in the owner drawer). Web template is https-only; file roots are canonicalized with app-private/system roots rejected and symlink escapes never listed.
- B3 context modes: manual deactivation holds the same override as manual activation (default 240 minutes) so a matching trigger cannot immediately reactivate; deactivation restores the pre-mode theme as well as profile/DND; chained switches preserve the original pre-mode profile/theme. Also: profile selection repair when the selected/home page leaves the active profile, active-mode upsert reapply and disable-deactivates, pin revocation on mode/profile delete, unknown Wi-Fi reported unavailable instead of disconnected, and dry-run profile/mode cells safe-mode allowed in code as documented.

## [0.44.0] - 2026-12-17

- T4 tranche: launcher depth II (267 tools; one new Android permission, merged total 21 to 22 — see below). Fourteen new commands, classified in the registry and denied to HTML widgets/custom apps: gestures (`gesturesGet`/`gesturesUpdate`: swipe/double-tap/long-press/two-finger mappings with paging/dock/card/widget precedence and keyguard/drawer/dialog/safe-mode/editing refusal; default swipe-up drawer preserved; `runScript` only for activation-pinned scripts revalidated at fire time), search providers (`searchProvidersGet`/`searchProvidersUpdate`/`searchProvidersQuery`/`searchProviderExecute`: ordered app/settings/actions/web/contacts/files registry, per-provider privacy classes, tier+frecency ranking, drawer provider rows; custom actions/file roots/web template are private state with allowlisted intents; contacts/files disabled by default and contacts unavailable without a contacts permission; file results informational), layout profiles (`profilesList`/`profileSwitch`/`profilesUpdate`: named views over shared pages, implicit all-pages default with zero migration, CAS/undo, dry-run diff, unassigned pages reported, page create/delete repair), context modes (`contextModesGet`/`contextModesUpdate`/`contextModeActivate`: time/battery/charging/Wi-Fi/SSID/location triggers switching profile/theme/dock/cards-quiet/DND/gestures with battery hysteresis, dwell and cooldown; quiet auto-switching; manual override default 240 minutes; location/SSID triggers report unavailable in the hardened build), and DND (`dndGet`/`dndSet` with honest applied/requested/permission_required outcomes).
- DND permission: declares `ACCESS_NOTIFICATION_POLICY`, special access granted/revoked by the owner in Android Settings, default ungranted, granting no notification-content access (notification listener stays undeclared). Without the declaration the owner could not enable DND setting at all. A context mode's DND portion additionally requires a private pin of the exact mode document from an owner command save; config-file edits unpin it.
- Grants (G1): new bundles are new IDs only — `launcher.read.v4`, `launcher.edit.v5`, `device.read.v2`, `events.read.v3` (profile/context-mode change-feed metadata; legacy/v2 epochs never receive it). Search query/execute and DND set are explicit-grant only. Scripts need dedicated `commandGestures`/`commandSearchProviders`/`commandProfiles`/`commandContextModes`/`commandDnd`/`commandChangeFeedT4` buckets; `switchProfile`/`activateMode` automation actions need their own capabilities and are widget-denied. Visual rules gain state events and profile/mode/page/theme commands with computed policy grants; T4 rule vocabulary requires T4 authority to save. Existing bundles, epochs and script grants gain nothing.

## [0.43.2] - 2026-12-17

### Fixed

- T3 re-review residual blockers (no new commands or Android permissions; merged total stays 21). Whole-dialog hidden protection: the home activity publishes the active dialog's bounds plus a hidden-referencing flag (tagged at the app-actions/destructive/launchable-actions show sites, or rendered text naming a hidden package/label/custom title), and display screenshots/streams mask the whole dialog, launcher screenshots mask on the flag, and semantic tap/long-press/set-text, accessibility action/snapshot and gestures inside the dialog gate/redact for actors without hidden authority — the dialog's generic Uninstall/Confirm buttons and semantic IDs no longer slip per-node matching. Mutation echoes redact: `widgetManage` delete returns a null title for a hidden placed app/provider widget, and `providerManage` add/reconfigure returns a null provider component (and null default title on add) for a hidden provider, without hidden authority. State-snapshot aggregate counts (`launchableCount`, notifications `count`) null out when a stored snapshot is re-filtered under a hide list, because truncated per-package detail cannot subtract a hidden package exactly; fresh capture counts stay numeric. `usageAnalytics` `unusedSinceDays` is capped at 365 in validation and schema, matching the last-used lookback bound instead of silently truncating larger requests.

## [0.43.1] - 2026-12-17

### Fixed

- T3 review blockers (no new commands or Android permissions; merged total stays 21). One hidden-authority predicate everywhere: handlers, remote policy, schema/result filters and snapshot/screenshot surfaces now share `maySeeHidden`, so `apps.read.v3` `includeHidden` works through the handler (it previously passed remote policy and failed the handler probe). The all-operations `command.appCatalogue` exception and the `configGet` full-document decision (frecency section included, so get/replace round-trips cannot silently delete the model) are documented and part of the predicate. Hide leaks closed: `widgetGet` group components are no longer overwritten unfiltered, `homeGet` page map and placed-widget context redact hidden titles (custom titles included, resolved from configuration) and adjust group member counts, `providerCatalogue` and `notificationsList` filter hidden packages, group dialogs/editor omit hidden members, dialog overlays mask in launcher screenshots, accessibility redaction propagates to descendants, accessibility action/gesture on hidden nodes/bounds is denied without hidden authority, state-snapshot counts adjust on re-filter, and a failed hidden-list load fails closed to the last-known list.
- Explain/analytics privacy and correctness: non-owner explain days-since/foreground are whole units and scores round to two decimals, analytics `firstInstallTime` day-coarsens like `lastUsedAt`; unused-since last-used is known over `max(windowDays, unusedSinceDays)`, launch buckets attribute by event time at window boundaries, analytics rows/totals dedupe per package, and totals cover caller-visible packages before the unused filter.
- G1/model surfaces: scripts need the dedicated `commandFrecencyRead` bucket for explain/analytics/catalogue frecency sort — existing `commandDataRead.usage` scripts gain none of them; catalogue frecency sort puts pins first and removes excluded, explain ranks excluded last flagged, the frecency dock has a positive-score floor and renders pins without usage access, and drawer search re-applies the current query when async scores land with pin ranking in the no-usage fallback.

## [0.43.0] - 2026-12-17

- T3 tranche: frecency model, usage analytics and hide list (253 tools, no new Android permissions, merged total stays 21). Four new commands, classified in the registry and denied to HTML widgets/custom apps: `frecencyGet`/`frecencyUpdate` (tune the `launcher.frecency` model: frequency/recency/foreground/search/notification weights, half-life, window, pins, boosts, exclusions, hidden list; validated patch, unknown packages flagged, downgrade warning, undo-journalled), `frecencyExplain` (per-app score breakdown: decayed launches, days since last used, foreground minutes, search selections, notifications, component scores, pin/excluded/hidden flags), and `usageAnalytics` (aggregate launches/foreground/active-days/last-used/first-install per app with trend versus a previous window and unused-since filtering; totals cover only caller-visible apps, scoped callers get day-coarsened last-used, no raw events on any path). Signals: launch counts derived from activity-resumed usage events bucketed by day, foreground/last-used from aggregate usage stats, drawer search selections and notification counts from private per-day counters (package and day only, never query text or notification content; the notification signal is empty where the hardened build declares no listener). Without Usage access the model degrades honestly (`usageAvailable: false`, pin/boost/label order).
- Hide list: hidden apps leave the drawer, drawer search, command sheet, dock (both dynamic modes), chrome mini-shortcut row, group previews, `appCatalogue`, `intentCatalogue` and state-snapshot apps/notifications/foreground sections. Hide is presentation, not access control: explicit component launch and already-placed widgets still work, and freeze/archive is not faked. Owner UI: drawer long-press Hide/Unhide and Settings > Hidden apps. Snapshot privacy matches the dock: semantic IDs/labels naming a hidden app redact to `launcher:hiddenApp:redacted`, accessibility text redacts, launcher/display screenshot pixels mask, and find/tap/long-press on a hidden node is denied, all unless the actor holds hidden authority.
- Search and dock integration: drawer and catalogue query ranking put text-match quality (exact, prefix, substring, package) before frecency; dock `frecency` mode ranks with the configured model (pins first, hidden/excluded removed) instead of the old hardcoded score. `appCatalogue` gains `sort: "frecency"` (returns `frecencyScore`) and `includeHidden`.
- Grants (G1): new bundles are new IDs only — `launcher.read.v3` (adds `frecencyGet`), `launcher.edit.v4` (adds `frecencyGet`/`frecencyUpdate`), `apps.read.v3` (adds `frecencyExplain`/`usageAnalytics`, catalogue frecency sort and `includeHidden`). Existing holders (`apps.read`/`apps.read.v2`, `launcher.read`/`read.v2`, `launcher.edit`/`edit.v2`/`edit.v3`, sort-specific catalogue grants) gain nothing; scoped tool schemas hide the new variants and results strip scores/hidden flags. Scripts need the dedicated `commandFrecency` bucket for the model/hide list and for `includeHidden` variants, plus `commandDataRead.usage` for the breakdown itself. `frecencyGet` works in safe mode; the rest are blocked there.

## [0.42.2] - 2026-12-17

### Fixed

- T2 re-review blockers (no new commands or Android permissions; merged total stays 21). Cross-actor card leak closed: the accessibility tree and every screenshot path (display, launcher window, image stream, verified-action postcondition reads) render all actors' cards together, so they now redact/mask every card for non-owners even when the actor holds agent-cards authority; only the owner reads cards there unredacted, and non-owners read their own cards through the per-card semantic snapshot and `agentCardsList`. Card bounds for screenshot masking and gesture gating now publish from the container's layout-change listener, before the frame they describe draws (like the dock), instead of a `post{}` a render behind, and render no longer nulls bounds while the previous frame's cards are still on screen.

## [0.42.1] - 2026-12-17

### Fixed

- T2 review blockers (no new commands or Android permissions; merged total stays 21). Agent-card actions require a real owner touch: semantic tap, `verifiedAction`, accessibility action/gesture and owner-token paths are refused for card controls, stale card views are deregistered on every render, `ownerAct` rejects snoozed/quiet-hours-hidden/expired/overflow cards, and snapshot/accessibility/screenshot card titles and action IDs require agent-cards authority (scoped actors see only their own). G1 epochs: legacy `events.read`/explicit journal grants/script `commandAudit` never receive the T2 feed types live or in the journal, `events.read.v2`/script `commandChangeFeed` alone sees journal-always metadata, both epochs read the full journal, all non-owner consumers are actor-namespaced, and `layoutApply` moves to the dedicated script bucket `commandLayoutApply` (existing `commandLauncher` scripts gain nothing). Presence gate now covers script/`automationDispatch` accessibility actions, gestures and global actions, including keyguard/in-hand. Card anti-spam stamps live in a separate store so expiry/prune cannot reset a budget and counts are exact beyond 64. Journal stripping is recursive over nested payloads and drops location coordinates; claims now name the stripped key set. Also: `notificationAbsent` requires the notifications grant, layout dry-run writes nothing, card expiry/snooze/quiet-hours timers re-render, global card-cap fairness reserves owner capacity, dedupe updates cannot bait-switch kind/actions/approval text, bidi controls are rejected in card text, and corrupt card/policy/stamp stores fail closed.

## [0.42.0] - 2026-12-17

- T2 tranche plus proactive agent cards (249 tools, no new Android permissions, merged total stays 21). Seven new commands, classified in the registry, denied to HTML widgets/custom apps and in safe mode: `verifiedAction` (allowlisted inner command re-checked through the full pipeline, postcondition polling with verified/unverified/timeout/action_failed honesty, presence/in-hand input gate), `layoutApply` (atomic layout batch, mandatory revision CAS, dry-run diff, one undo entry, per-operation grant re-check), `intentCatalogue` (exported activities, deep links and shortcuts as read-only data), and `agentCardPost`/`agentCardsList`/`agentCardManage`/`agentCardsPolicy` (structured native home cards for briefings/alerts/approvals/status; plain-text data, allowlisted actions only, no arbitrary intent from card content; priority, quiet hours, mandatory expiry, dedupe, per-actor anti-spam limits, scoped priority cap, owner-only policy set; dismiss/snooze/act outcomes on the change feed).
- Change feed completion: `configChanged`, `packageChanged`, `appLaunched`, `agentCardPosted` and `agentCardAction` are journal-always metadata events (revisions, counts, package names, card ids only). Notification/calendar/clipboard/media content fields and live action tokens no longer enter durable journal storage. New grant bundles are new IDs only — `launcher.edit.v3`, `apps.read.v2`, `events.read.v2` (journal-always metadata through named consumers) and `agentCards.post`; existing bundles and holders are unchanged (G1). Script bucket grants: `commandVerifiedAction`, `commandDataRead.intentCatalogue`, `commandAgentCards`, `commandAgentCardsPolicy`; layout operations ride `commandLauncher` with per-operation re-checks.
- Input injection (`tap`, `longPress`, `setText`, `scrollBy`, `scrollTo`, `accessibilityAction`) is denied while the keyguard is locked or the phone is in hand with high confidence; owner-UI taps are exempt and unknown/low-confidence presence still allows automation.

## [0.41.2] - 2026-12-17

### Fixed

- MCP/automation worker crash loop: a client disconnect or timeout
  mid-response (broken pipe on socket write/flush) no longer escapes
  the worker thread and kills the launcher. All MCP, HTTP-command,
  shell-stream and WebSocket write paths close the session/socket
  and keep serving, with a worker-thread exception handler as
  backstop.
- Grant-full-access crash: `canRequestPackageInstalls()` is guarded
  when `REQUEST_INSTALL_PACKAGES` is not declared in this build;
  install-packages access reports unavailable instead of throwing
  `SecurityException`.
- Known-before config saves journal the diverged disk document
  itself as the undo pre-image (suppressed internal saves included)
  instead of destroying it and keeping only its hash.
- Scoped undo authority requires a config write grant
  (configReplace class), not the configGet read grant; capability
  probes no longer misattribute audit `authorizedBy`.
- Presence/wake main-thread wait capped at 2 s, and a timed-out
  caller abandons the work so no keep-awake lease is created after
  the timeout. Crash handler install is fail-safe with a
  private-storage fallback, bounded stack building and redacted
  exception messages.

## [0.41.1] - 2026-12-17

- In-app crash handler writes bounded stack traces (newest 10, 64 KiB each; stack/thread/app version/device/Android only) to `/sdcard/Frecency/logs/crash-*.log` before delegating to the previous handler, so a crash loop is diagnosable from brief uptime. Crash hardening (no new commands or Android permissions; merged total stays 21). Foreground services promote only with manifest-declared types (`specialUse` on Android 14+, `dataSync|specialUse` for automation) instead of undeclared location/camera/microphone/connected-device types the platform refuses; every service handles the foreground-service timeout by stopping cleanly instead of being killed, and post-promotion work, source registration, receivers, observers and destroy paths are individually fail-safe — a failure disables that feature, never the launcher. The keepalive watchdog always reschedules its poll, dock refresh failures hide/keep the row and clear the in-flight flag, usage-stats queries degrade to unavailable on any binder failure, icon rasterisation is size-capped and OOM-safe, and logging itself never throws into its caller.
- T1b review blockers. Crash recovery restores only the newest prepared journal entry, never rolls back over newer committed state, and re-adds `selectedPageId` to the restored document. Presence/wake/keep-awake run off the main thread with handler-thread sensor sampling and synchronized lease state; keep-awake renewal re-acquires the wake lock, an expiry timer prunes leases and updates/cancels the notification, results report `notificationPosted` honestly, and lease authority uses the effective owner. Undo authority covers limits/logging/chrome/home/pages/widgets (hard vs soft privilege tiers); scoped undo is own-entry, non-diverged, non-hard only, and `configDiff` `fromRevision` respects actor visibility. Audit `verifyChain` checks whole-chain sequence continuity against the signed checkpoint (deleted interior rows are detected), orphan intent rows are finalised/pruned on reconcile, and pruning refuses to checkpoint over a gap. The known-before fast path journals external edits before overwriting and consumes the internal-save suppression exactly once, so external edits are not silently destroyed.
- Script buckets: `undoList`/`undoPreview`/`undoApply` now require `commandUndo` and `configDiff` requires `commandConfigDiff`; `commandConfig` alone no longer reaches the journal or pre-image diffs. State snapshots are evicted per-actor (owner partition 32, each other actor 8, global 64) so one actor cannot flood out the owner's snapshots. Duplicate-key documentation corrected: canonical revisions are over the parsed document and `org.json` ingress collapses duplicates last-wins before hashing.

## [0.41.0] - 2026-12-17

- T1b foundations (242 tools, no new Android permissions, merged total stays 21). Twelve new commands, explicit `command.*` grants only — no bundle gained them and none is a baseline tool: `capabilities`, `stateSnapshot`, `stateDiff`, `configDiff`, `undoList`, `undoPreview`, `undoApply`, `activityConfigure`, `presenceGet`, `wake`, `keepAwake`, `keepAwakeRelease`. Scripts need the new bucket grants (`commandCapabilities`, `commandDataRead.state`, `commandDataRead.presence`, `commandWake`; config diff/undo ride `commandConfig`, activityConfigure rides `commandAudit`); HTML widgets and custom apps are denied all twelve.
- Capabilities is built from a per-actor field allowlist, not by deleting fields from an owner document: a scoped caller sees only its own grants/expiry/rate, callable features and tools, and its own keep-awake leases. Transports, bridge readiness, limits, audit/denial counters and other actors are owner-only. Shizuku/Termux/Tasker report `not_implemented`.
- State snapshots are actor-bound and grant-filtered at capture and at read (revocation shrinks stored views), capped at 64 snapshots / 256 KiB / 24 h; diffs are capped with truncation counts. Notification sections carry counts only; foreground package needs usage authority.
- Configuration revisions: canonical-JSON SHA-256 structural (`configRevision`, runtime state and selected page stripped) and full (`configFullRevision`) revisions on `configGet` and save results. `configDiff` matches by stable ID with source redacted to hashes by default. `configReplace`/`configSeed`/`reset` accept optional `expectedCurrentRevision` CAS and owner `allowWithoutUndo`.
- Audit hardening: separate private audit database (operations DB unchanged for downgrade), HMAC argument digests over an allowlist-inverted projection that excludes free text/passphrases/tokens/bodies/shell text by construction, finalised-row hash chain with signed prune checkpoints, deterministic `authorizedBy`, authenticated-denial coalescing into chained summaries plus live aggregates, unauthenticated attempts counted per transport and never chained. `activityRead` gains command/since/until filters, audit fields, chain head/checkpoint and `verifyChain`. `activityConfigure` (owner-only) sets retention (default 7 days / 10000) and rotates digest keys; keys are Keystore-wrapped when available and the storage mode is reported.
- Undo journal: every structural configuration save is journal-first two-phase with startup crash recovery and a recovery notice. Pre-images are capped (2 MiB compressed; refusal is `undo_unavailable` unless the owner passes `allowWithoutUndo`), eviction is per-actor partitioned so flooding cannot erase owner history, and `undoApply` requires confirm plus mandatory CAS, is itself redoable, and gates privilege-touching rollbacks to owner/config authority. Undo scope is the configuration document only; runtime state, provider bindings, assets, activations and security policy are reported, not silently claimed. Backup restore journals the previous configuration document with the same partial scope; journal/audit/snapshots/leases/lineage stay out of backups.
- Presence and wake: `presenceGet` is an on-demand in-hand heuristic with confidence and signals (no always-on sensor monitoring); `wake` is rate-limited and verifies screen-on; `keepAwake` leases are bounded, visibly notified, actor-filtered and never survive process death.
- Startup splash overlay deleted entirely: no rotating lines, no five-second brand, no `startup:dismiss`/`startup:message`/`startup:version` semantic nodes. Cold start goes straight to the home screen.
- Transparent home background: the home surface and window are transparent over the system wallpaper, including the starting window, so returning home no longer goes black over the wallpaper and there is no black flash to match. Theme background colours apply to sheets, dialogs and widgets only; an explicit launcher background override (wallpaper file, or colour with no wallpaper file) still paints home as an owner choice. This supersedes the 0.40 opaque theme-background window.
- Page indicators: `autoHide` is the default mode and now floats both rails over the page canvas taking no layout space, fading after page changes; `overlay` is the same placement without the fade. Both axes use the same solution, and a rail is present only when its axis has at least two pages — a vertical-only home shows only the vertical rail, and adding a horizontal page brings the horizontal rail back. Persisted `compact`/`auto` configurations keep their in-layout rails until changed with `chromeSet`.

## [0.40.3] - 2026-12-17

- Dock long-press gesture gate fixed on press physics, not gesture kind: without usage authority, any accessibility gesture stroke starting in or near the dock row (bounds expanded by the humanize landing radius) whose effective press can dwell at or above 200 ms — a long-duration tap, a slow swipe, either stroke of a two-finger swipe, and the default humanized tap/swipe, whose dwell can exceed the gate — is denied (`capability_denied`) while a Frecency window is foreground, since dwelling there opens the dialog naming the app and package. Short presses and click launching a slot remain allowed. No new commands or Android permissions.

## [0.40.2] - 2026-12-17

- Dock privacy completed: the accessibility snapshot no longer bypasses semantic-snapshot redaction. Without usage authority (being able to run `appCatalogue` with `sort: "foreground"`), dock labels/text redact in both snapshots — including the snapshot handed to a script's accessibility-window event handler — screenshot/display-screenshot and display image-stream frames mask the dock row's pixels while a Frecency window is foreground, and dock long-press is denied (`capability_denied`) as semantic `longPress`, accessibility `longClick`, and a hold gesture over the row, since its dialog names the app and package. Tap/click launching a slot remains allowed. Owner labels and the default `recents` dock mode are unchanged; no new commands or Android permissions.
- Keepalive: `listenerKeepaliveSet`/`listenerKeepaliveGet` report `keepaliveRunning` for the post-change state instead of the stale pre-change service state, and a notification Stop whose opt-out persist fails now latches for the process instead of letting the watchdog restart the service and loop the Stop action; only an explicit re-enable clears it.

## [0.40.1] - 2026-12-17

- UI/perf tranche review blockers. The keepalive foreground service no longer shares notification ID 7303 with the microphone capture service (fixed notification IDs are now a registry with a uniqueness test, and dynamic IDs hash into a reserved range). Empty `chromeShortcuts` no longer kills the drawer swipe-up gesture, and empty shortcuts plus hidden page indicators render one launcher-control pill instead of locking touch out of the drawer and settings. Chrome commands moved to their own `LAUNCHER.chrome` bucket: scripts need `commandLauncherChrome`, and an existing `commandLauncher` grant no longer silently includes `chromeGet`/`chromeSet` (token bundles `launcher.read.v2`/`launcher.edit.v2` and explicit `command.chromeGet`/`command.chromeSet` grants are unchanged).
- Keepalive lifecycle: the notification now says whether the listeners are actually running and carries a Stop action that persists an opt-out; the same switch is in control settings and in the new `listenerKeepaliveGet`/`listenerKeepaliveSet` commands (230 tools, `CONTROL_KEEPALIVE` bucket, no bundle). The service stops on permanent activity destroy, launcher switch and handoff, and a corrupt control record fails closed to keepalive-off. Listeners still live in the home activity; the service only holds process importance.
- Dock snapshot privacy: dock semantic IDs are opaque slot indices (`launcher:dock:<slot>`) and snapshot labels/text are redacted for holders without usage authority, so a bare snapshot grant no longer reads the ordered recents list. The default dock mode remains `recents`.
- Non-blocking fixes: configuration fingerprints are scanned before loading (an edit racing a load is no longer fingerprinted as loaded), dock refreshes coalesce and filter unlaunchable candidates before counting, the usage-event cap shrinks its window instead of dropping the newest recents, accept loops are generation-guarded across stop/start, catalogue/group/icon/wallpaper caches cannot be resurrected by a load racing invalidation, chrome shortcuts rebuild on package change, the overlay page rail only claims touches near its dots, and the cold-start window matches the startup overlay colour.

## [0.40.0] - 2026-12-17

- Listener reliability: the MCP and WebSocket listeners now hold a `specialUse` foreground service (existing permission, no new Android permission) so the launcher process is no longer a cached process killed while other apps are foreground — the sustained MCP 502s. Accept loops back off and keep accepting through transient failures instead of dying with the socket bound, and a watchdog rebinds a dead listener or restarts the keepalive service without reopening Home. An ongoing low-importance notification shows while the listeners run.
- Home-return performance: returning Home no longer re-reads and re-parses the whole configuration tree when its fingerprints are unchanged, app icons and the app catalogue are cached until a package change, group previews reuse cached members and icons, the wallpaper bitmap is decoded once per file version, the configuration poll backs off to five seconds (file observers stay instant), and the window background matches the theme colour so apps-to-home no longer flashes black. HTML widgets keep their retained WebViews on resume; unchanged documents are not reloaded.
- Native dock row: `launcher.chrome` convenience configuration with `dockMode` (`static`, `recents` default, `frecency`), `dockCount`, `pageIndicatorMode` (`auto`, `compact` default, `overlay`, `autoHide`, `hidden`) and an ordered `chromeShortcuts` mini-shortcut row (apps or the built-in app-drawer/page-search/assistant/launcher-control actions; empty hides the row). The dock is native first-party UI fed by usage access — usage data stays denied to HTML widgets and custom apps — and excludes Frecency itself. Existing static dock widgets remain until removed or `dockMode` is set to `static`. New `chromeGet`/`chromeSet` commands (MCP `frecency_chrome_get`/`frecency_chrome_set`, 228 tools) are classified in the registry; `launcher.read`/`launcher.edit` are unchanged, with `launcher.read.v2`/`launcher.edit.v2` supersets and explicit `command.chromeGet`/`command.chromeSet` grants. Builds before 0.40.0 preserve but ignore `launcher.chrome`.
- Page-indicator rails shrink by default (compact), and the bottom chrome glyphs are centred in their pills (ImageButton `CENTER` over exact-size rasters instead of a compound drawable beside empty text).
- HTML widget storage isolation: each widget, custom app and package preview now loads from its own hashed `.invalid` origin, so IndexedDB, Cache Storage and BroadcastChannel no longer cross between placed widgets; cookies are refused app-wide and DOM storage stays off. Documented config state and instance files are unchanged; anything stored in the old shared origin's IndexedDB/Cache is orphaned, not migrated, because it was cross-readable and undocumented.

## [0.39.1] - 2026-12-17

- T1a review blockers: activation is explicit and fail-closed (saving never pins, null/unknown actors never activate, `resourceControl target=activation` pins exact listed units, `inactiveUnitDetails` diffs in `automationStatus`/`resourceUsage` and Operations > Resources); sibling tokens share the nearest finite ancestor aggregate rate cap; attenuation includes result/schema filter facets (`sms.send` cannot delegate SIM numbers); denial matrix bucket-exact with Dikciz unit tests in CI; placed-content intent narrowed to activity VIEW over http/https, widget/custom events strip content and action tokens, widget JS state isolated; security snapshot completed (schemas, explicit grants, result allowlists, events, merged manifest).
- Bundled app-launcher/brightness widgets open Settings via the app catalogue instead of a settings intent; installed old-source copies stay inactive until owner re-activation.

## [0.39.0] - 2026-12-17

- Security classification (T1a): every command and automation action is classified by selector cell with script bucket grants, HTML-widget/custom-app verdicts and safe-mode status, enforced through one actor pipeline at every entry point. HTML widgets and custom apps immediately lose every non-allowlisted command; scripts lose command access outside their policy bucket grants until the owner adds the named grant (`commandDataRead.<domain>`, `commandDataWrite.<domain>`, `commandAudit`, `commandDeviceControl`, and peers). Visual rules save with `commandDeviceControl`; re-save existing rules to restore them.
- Owner scripts, visual rules, HTML widgets and custom apps are preserved but inactive after upgrade until one owner re-activation save (custom apps: owner install/enable/open). Bundled widgets keep working. `automationStatus` lists `inactiveUnits`; inactive widgets show a placeholder and run no JavaScript.
- Token delegation is attenuated: tokens mint only authority they hold, `owner` is ungrantable by non-owners, restricted SMS address lists require non-empty subset children, parent disable/narrowing/revocation effectively disables descendants, and subtrees share the nearest finite ancestor rate cap. Existing `command.remoteTokens.*` holders lose owner-minting immediately.
- Safe mode no longer includes content-bearing reads (content, notifications, files, health, location, audit); recovery commands remain. Notification action tokens are bound to policy package allowlists and stripped from metadata-only events and the journal; `mediaControl` requires a `mediaSessionPackages` entry.
- App-usage denial: HTML widgets and custom apps keep `DATA_READ.appInventory` (app list/icons) and `DATA_READ.deviceTelemetry` (device status), but `DATA_READ.usage` (foreground time) is denied to them — `appCatalogue` `sort:"foreground"` fails for widget/custom actors and label-sorted catalogues return null `foregroundMilliseconds` with `usageAvailable:false` (`usage_not_granted_for_actor`) for any actor without usage authority, including appInventory-only scripts. The bundled Most used widget therefore ranks by label, not foreground time.

## [0.38.4] - 2026-12-08

- Chat compacts older tool results as the active turn approaches its context limit, then continues with the results that fit. The full transcript stays available.
- If the summary model fails, chat continues with the recent history that fits and keeps the last successful summary.

## [0.38.3] - 2026-12-08

- The assistant can hide chat before reading or acting on the screen, then reopen the same conversation to report the result. It checks that Android applied each visibility change.

## [0.38.2] - 2026-12-08

- Chat chooses an automatic output budget from model limits and available context. GLM can use up to 32,768 output tokens, and explicit conversation budgets stay editable.
- Output and context cutoffs mark a turn incomplete and preserve partial text and earlier tool results. Tool calls from the cut-off response are skipped. Send a follow-up in the same chat to continue from the saved results.

## [0.38.1] - 2026-11-28

- The home and scripting guides walk through building apps, grouping shortcuts and tracing events. Each bundled app has setup instructions, including Impact Response.
- Chat guides explain unread counts, what leaves the phone during a screen explanation and how compaction preserves the local transcript.
- The token manual describes how to create a populated app folder. The APK includes the updated chat guide and offline documentation index.

## [0.38.0] - 2026-11-28

- Chat model settings include Supports vision. Explain this screen reads the accessibility tree for text-only models and adds a screenshot for vision models.
- Tap the launcher chat badge to see which conversations have unread replies. Unread chats appear first with individual counts.
- Chat searches only the tools its current access permits. Tune shows tool filters, and stopped turns identify which budget ended tool use. File, shell and command job tools accept typed arguments directly in chat.
- App folders expand from the tapped tile using icons already loaded with the page. Tap outside or press Back to close the folder.
- Create a named native app group with its selected apps in one Home command. The saved group uses the first fitting free cells and leaves existing items in place.

## [0.37.4] - 2026-11-28

- Keep chat connected to its tools when Android recreates Home. Wait for the new connection before continuing an active turn.
- Give chat direct access to the installed app catalogue and include app-group counts in Home reads.
- Give the widget recipe the saved HTML, CSS and JavaScript immediately after a patch, even while chat covers Home. Configuration-read access is required to read source.
- Keep valid help sections available if a bundled guide is damaged. Check guide size during the build.

## [0.37.3] - 2026-11-28

- Open **Chats** to search and resume saved conversations, start a new chat, or rename and delete a specific conversation. Returning from history keeps the draft and panel height. Unread replies clear when their transcript opens.
- Use the full reading column for assistant replies and open **Chat options** for models, providers, tasks and events. Typing uses the available space above the keyboard. Running turns show progress and **Stop** above the composer.

## [0.37.2] - 2026-11-28

- Keep HTML widgets running when you drop a shortcut, move or resize a widget, or return to a cached Home page. Unfinished input and changes made inside the widget survive.
- Start page transitions without waiting for disk writes. Load watched configuration in the background and prepare neighboring pages after the animation.
- Reload only the affected widget when its source changes. Skip repeated delivery of unchanged widget state and clear resize controls when editing ends.

## [0.37.1] - 2026-11-27

- Follow the finger continuously while dragging a Home item. Show grid dots and a landing outline, then animate the item into its final cell.
- Wait for a deliberate hover before grouping app shortcuts. Keep an extracted app icon under the pointer after its group closes.
- Slide cached pages in the direction selected on either page rail, preserving their position when navigation reverses.
- Save drag drops, swaps and grouping off the UI thread. Reject placement conflicts and changed locks, show save errors, and finish queued writes when the activity closes.
- Cache grid geometry and remove synchronous debug-log writes when a drag crosses cells. Keep drag start, completion, cancellation and final placement logs.
- Limit app shortcut labels to two lines with an ellipsis. Accessibility keeps the full app name.
- Add optional NVIDIA rendering for the private emulator with `make lab-gpu`. Use `make lab-software` to select the original renderer. Both commands require a stopped lab.

## [0.37.0] - 2026-11-24

- Send humanized Accessibility gestures by default. Taps scatter around the point and vary their press time, swipes curve and change speed, and double taps keep a varied gap. Timing and shape follow pooled measurements from the Touchalytics touch dataset. Send `humanize: false` for the previous exact gesture.
- Make `durationMilliseconds` optional on gestures. Pass `targetWidth` and `targetHeight` with a tap, hold or double tap so a humanized touch lands inside the element. Each gesture result reports `humanized` and the planned duration.
- Copy the selected text of a focused node or paste the Android clipboard into it with the `copy` and `paste` Accessibility actions. Scoped remote tokens cannot use them.
- See a highlight when you touch an app shortcut, app group member, page dot or launcher control. Pick up an app shortcut after Android's Touch & hold delay instead of a fixed second.
- Check gesture traces with `scripts/score-dikciz-touch.py`. It flags straight, constant-speed or repeated touches recorded by the test fixture.
- Build the documentation site with Docusaurus. Page addresses stay the same except the offline search guide, which moved to `/offline-search/`.

Clients that depend on exact gesture coordinates or timing should send `humanize: false`.

## [0.36.0] - 2026-11-22

- Set the Impact Response countdown from 5 to 120 seconds. The default is 20 seconds. Cancel during the countdown to resume monitoring through the original armed deadline.
- Request GPS only while Impact Response has a live background motion stream and a GPS option enabled. Custom apps can tie their own location subscriptions to a background sensor stream and a state flag.
- Let custom-app timers sleep until their next deadline. Pause hidden WebViews, reduce configuration polling while Home is stopped, and group repeated accessibility content updates before recording them.
- Open custom apps by tapping their full row, including the description. The overflow still opens app management.
- Open the Android app drawer from Home with one tap. Close it by swiping down on its header. Use keyboard arrows or accessibility actions on the page rails.
- Drag apps out of Home app groups in one gesture. Hold an icon for one second to pick it up, then drag it to move it.
- Drag the chat handle up to expand the sheet or down to collapse it. Use Android Home to leave chat or a custom app.
- Keep separate chat drafts and review a new provider before switching. Find model controls and quick tasks under Chat options.
- Recover bundle editor drafts after Android restarts the app. Reject stale saves. Choose an archive in Android Files and review conflicts before replacing an app or saving a copy.
- Skip denied Android permissions and retry individual grants. Reopen Backup and restore to see the result after hiding the dialog.
- Edit HTML widgets and scripts one source file at a time. See JSON state errors and background script syntax errors before saving.

Updating replaces recognized bundled Impact Response source while preserving settings, recordings and edited UI files. The countdown field is added to the original bundled UI.

## [0.35.0] - 2026-11-21

- Give chat typed tools for building widgets, testing automations and authoring custom apps. Bundle a skill for each workflow and load installed skills by name.
- Let addWidget target a page by ID. Reject insertion into a locked page.
- Check custom app revisions before applying chat edits. Reject stale source and preserve saved state and app files during replacement.
- Keep large tool results in the chat transcript and send the model a short receipt. Stop repeated discovery and rejected calls, then report what completed when a tool limit is reached.
- Preserve Anthropic tool result pairing and handle Claude Sonnet 5.5 thinking across tool rounds. Validate new or changed enabled Lua scripts before saving from chat. Bound Lua execution time.
- Add a screenshot gallery for the six bundled apps.

Migration: rename any owner skill or agent named dikciz-write-widget, dikciz-write-script or dikciz-write-app. These names are now reserved. To replace an existing custom app from chat, pass the source revision returned by the app read.

## [0.34.0] - 2026-11-20

- Bundle Impact Response under Dikciz > Apps. It opens disarmed and keeps existing installed copies and settings.
- Add raw sensor sessions across HTTP, MCP, WebSocket, HTML, Lua and JavaScript. Callers can read ordered samples at their own pace, inspect the observed rate and detect dropped samples. Custom apps and WebSocket clients can also receive batches from their own sessions.
- Add standalone guides and install links for all six bundled apps.

## [0.33.0] - 2026-11-20

- Add a native linear acceleration monitor for custom apps. It requests readings every 5 ms, retains up to two seconds of readings and reports the first threshold crossing. Apps can inspect the observed sample rate and detect a stalled feed.
- Keep the strongest linear acceleration reading and its timestamp when pending events are combined. The existing `values` field still carries the latest reading.
- Route custom-app diagnostics and WebView console messages to the shared Dikciz logs with the app identifier, using the configured log level and retention.

## [0.32.1] - 2026-11-16

- Fix a selection outline that remained on newly added widgets until they were moved.

## [0.32.0] - 2026-11-13

- Add an automation debugger with paged SQLite event, handler, command and assistant-turn traces. Inspect retained event payloads and follow parent/trace IDs across executions.
- Simulate current Lua or background JavaScript against sample or retained events. Command callbacks and returned actions are captured without executing phone effects or saving state.
- Add Skills, agents & rules to the Dikciz menu, with complete Markdown editing, draft validation, revision-checked atomic saves, enable/disable and confirmed deletion that preserves supporting files.
- Bundle four on-demand authoring and debugging guides so the assistant can create and verify its own skills, named agents and rules through shared tools. Management remains hidden and blocked in read-only mode.
- Keep history and instruction row identities stable during refresh, preserve editor drafts across rotation, and support foreground dialog scrolling and long-trace pagination.
- Update illustrated tutorials, native menu screenshots, command/token references, packaged MCP resources and offline search.
- Migration: the guide names `dikciz-write-skill`, `dikciz-write-agent`, `dikciz-write-rule` and `dikciz-debug-automation` are now reserved. Rename an owner skill or agent using one of these names before using chat. History starts with this version; metadata retention is seven days or 20,000 completed records, while event payload retention is separate.

## [0.31.5] - 2026-11-13

- Correct the operating skill's custom-app access guidance: scoped tokens can use explicitly granted custom-app operations, subject to the same executor checks and Android access.
- Include the source-set ownership guide for contributors working on Dikciz overlays and the Fossify base.

## [0.31.4] - 2026-11-13

- Include custom-app source, state, recordings/files and private installation/timer/run records in encrypted backups, with coordinated restore rollback. Older archives preserve app and assistant directories.
- Restore pending or claimed app timers for review without replaying effects. Apps remain disabled unless activation is explicit.
- Load owner skills, named agents and rules from shared storage. Add on-demand skill reads and isolated agent delegation with inherited access, cancellation and bounded depth.
- Add recovery scenarios for updates, process interruption, network loss and battery restrictions, plus `make dikciz-test-reboot` for a real emulator reboot.
- Run Lua native-command callbacks on the owning executor thread, preventing custom-app lockups while retaining operation identity and access checks.
- Preserve temporary read-only restrictions in saved child conversations and prevent restricted agents from using documentation discovery to search owner collections.
- Validate UTF-8 path lengths consistently during backup creation and preview. Format-1 archives remain readable; format-2 app/assistant archives require this version or newer to restore.
- Add assistant-library and recovery manuals, updated tutorials, complete command/token references and current backup screenshots.
- Add shared contributor guidance in `AGENTS.md` with relative Claude compatibility links.
- Use the Dikciz Launcher title throughout the documentation site and load the shared visitor tracker on every page.

## [0.31.3] - 2026-11-07

### Documentation

- Publish the tutorials, illustrated guides, recipes and API manuals as a searchable dark documentation site with grouped navigation and stable links.
- Add browser-ready MCP recipes, source development and site maintenance guides, sitemap and machine-readable page index.
- Check rendered links, anchors and metadata through Make and CI while preserving literal JavaScript and Lua examples.

### Added

- Add explicit token grants for every command and finite action/resource/setting choices, while retaining existing named grants.
- Add searchable permission selection and complete generated token/command references, plus JavaScript and Lua developer manuals.
- Include ordinary command names and operation grants in MCP tool metadata.

### Fixed

- Close documentation search safely when focus leaves the page or moves to a non-focusable element.
- Retain caller grants and read-only authority for queued commands, scope job records and idempotency to their caller, and reject unauthorized nested work.
- Make semantic scrolling reach native dialog fields and make semantic taps focus text editors across every command binding.
- Declare finite choices in older command schemas so discovery and permission definitions agree. Exclude read-only provider resources from write discovery.

### Migration for scoped jobs

Existing named feature grants remain valid. Older command-job records without a caller tag belong to the local owner and are hidden from scoped tokens. Named credentials now have separate idempotency namespaces. Inspect older submissions with owner access before retrying them after an upgrade.

## [0.31.2] - 2026-11-07

### Documentation

- Refresh the starter, launcher walkthrough, assistant, provider, template and API screenshots from the current build.
- Add illustrated workflows for app tasks and editing, conversations, model budgets, scoped credentials, backups, visual rules, permission handoffs and companion forms.
- Update the GPS todo tutorial for the app overflow menu and complete-source file selector.
- Add opt-in private-emulator capture scenarios for dialogs and recovery states.

### Fixed

- Keep background permission notifications available during app transitions. Present the pending review only after the launcher resumes.

## [0.31.1] - 2026-11-06

### Changed

- Use shared action styling in widget pickers, widget menus and device setup; compact page movement controls and bound long HTML editor fields.
- Open each custom app in its own Android task with normal Home, Back and Recents behavior, without the manager toolbar. Native and remote launches reuse the same task per app.
- Open apps by their title in a compact list, with bundle editing, execution controls, export and removal in each app's overflow menu.
- Collapse token management actions until requested, lighten secondary controls and use larger left-aligned navigation labels.
- Increase chat control touch targets to 48dp.

### Fixed

- Retain bundle editor drafts through rotation, confirm discarded edits and keep failed imports open for correction.
- Validate alternative JSON schema types so the native automation rule editor can preview and save its condition values.

## [0.31.0] - 2026-11-06

### Changed

- Open bundled and custom apps directly from Dikciz > Apps.
- Breaking: apps inherit all Android access granted to Dikciz. Remove per-app command restrictions and manifest approval dialogs. The optional legacy commands array no longer limits access.
- New apps start enabled. Opening a stopped app resumes it; source edits preserve running/stopped state.
- Update API documentation, agent guides and native menu, app manager and editor screenshots.

### Migration

No manifest rewrite is required. Existing stopped apps remain stopped until opened or started.

## [0.30.13] - 2026-11-05

### Added

- Travel todo, a complete editable reference app with a checklist, opt-in New York geofence, custom-event completion and saved state.
- An illustrated source-linked app tutorial and updated launcher, scripting, MCP and operator documentation.
- Current starter and native walkthrough screenshots, including complete app management and JavaScript editing.

### Fixed

- Allow declared geofence deletion during app cancellation cleanup so disabling Travel todo stops its location watch.

## [0.30.12] - 2026-11-05

### Added

- Complete custom apps with editable HTML/CSS/JavaScript interfaces, Lua or JavaScript backends, app-local state, declared commands, native event subscriptions, persistent one-shot timers and urgent dimmed modals.
- Native app creation, complete-source editing, manifest approval and source-only import/export, shared through HTTP, WebSocket, MCP and local bindings.
- Bundled SOS, Voice notes, Agenda and Device status apps. SOS message/check-in decisions now run from editable public JavaScript with migration of existing plans and review of interrupted runs.
- Background JavaScript scripts alongside Lua, with editable main.js source, shared event subscriptions, state, actions, phone commands and native archive import/export.

### Fixed

- Present SOS warnings in a reusable modal with a dimmed background, blocked background taps and an explicit cancellation action.

## [0.30.11] - 2026-11-04

### Fixed

- Display a visible SOS cancellation countdown with a pinned Cancel SOS button, a foreground dialog fallback and an urgent notification before configured messages are sent.
- Explain pending SOS messages with offline speech, alarm pulses and vibration, then release warning audio and windows after cancellation or completion.
- Keep cancellation reachable over other apps, in landscape and with larger text, including when Home has no attached command endpoint.
- Expose warning state, semantic controls, screenshots and scrolling through the shared control interfaces.

## [0.30.10] - 2026-11-04

### Added

- Opt-in SOS contact plans, missed check-ins, cancellation grace, persisted SMS idempotency and visible stop controls.
- Accuracy-aware geofences, custom crossing/dwell events and persistent paginated journeys with local route previews.
- Retained RFCOMM, GATT, USB and NFC connections, bounded lifetimes and an optional ELM327 vehicle template.
- On-device Latin OCR, barcode reading, manual perspective correction and raster PDF output.
- Health Connect record discovery, targeted grants, history, aggregates and owned writes/deletes.
- Android-approved saved/local Wi-Fi network flows and local-only hotspot lifecycle.
- Split APK installation sets and cancellation of owned pending installation sessions.
- Five reusable assistant routines with enforced read-only turns, including event subscriptions.
- Native companion screens, launcher-control version text and focused MCP guides.
- Persistent command activity with caller identity, outcomes, duration, interruption state and a native activity/resource screen.
- Token expiry, last-use metadata, rotation, per-token rolling request limits and exact SMS address restrictions.
- Durable event replay and named consumer acknowledgements that survive process restart.
- Visual automation rules with payload conditions, cooldowns, bounded actions and Lua simulation without Android effects.
- Camera and display JPEG streams, partial speech recognition streams and recorded-file transcription through saved compatible providers.
- Encrypted home, widget state, scripts, provider settings and chat backups, with optional API keys, validated previews and restart recovery.

### Changed

- Add Getting started links, consistent native form styling, larger chat model controls and explicit resource pause confirmations.
- Expose current resource inventories and token limits through the shared command schemas and focused MCP documentation.
- Bundle Google ML Kit SDKs and models for local image recognition under their separate terms, with SDK performance/utilization metrics disclosed in the dependency guide.

### Fixed

- Preserve ML Kit component registrar constructors required by on-device recognition in minified builds.
- Request Android 14+ Health Connect runtime permissions through the runtime permission API instead of launching an internal Activity Result intent.
- Preserve geofence observations across numeric JSON reloads and sample the newest GPS fix without recording stale provider callbacks.
- Preserve queued automation and chat service starts during rapid subscription changes.
- Recover backup checkpoints before loading home configuration and prevent incomplete rollback copies from replacing current files.
- Include visible native confirmation dialogs in API screenshots.

This history includes the releases made while Dikciz and Android Lab shared one repository.

## [0.30.9] - 2026-11-04

### Added

- Named remote access tokens with per-feature grants, native management, filtered tool discovery and search, and shared execution enforcement across HTTP, WebSocket and MCP.
- Immediate credential revocation checks, identity-bound MCP sessions and restricted WebSocket snapshots/event feeds.
- Offline SQLite full-text search for packaged guides, public manual sections and installed tool schemas, with authored aliases, weighted ranking, prefixes, spelling correction and persistent owner collections.
- Shared search, full-text reads, collection listing and atomic index commands through MCP, HTTP, WebSocket, HTML and Lua.

### Changed

- Embedded chat searches relevant documentation directly and uses ranked tool discovery, preserving trusted read-only visibility and execution checks.
- Tooling and lint reject stale packaged search documentation.

### Fixed

- Native semantic checkbox taps report success after changing the checked state, including access-token grant selection.

## [0.30.8] - 2026-11-03

### Added

- An illustrated tutorial covering installation, home editing, provider and model setup, read-only chat, remote connections, Lua events, Android tools and SDK calls.
- A complete HTML template gallery and captured command results, with emulator hardware limits and provider failures identified.

### Changed

- Refresh launcher screenshots with the current controls, populated weather and calendar data, a saved voice note and device measurements.
- Link the tutorial from the README, documentation index and scripting guide.

## [0.30.7] - 2026-11-02

### Added

- Public Android SDK discovery and typed calls through MCP, HTTP, WebSocket, HTML and Lua, with exact overloads, object handles, callbacks and process-scoped idempotency keys. Android permissions and documented bridge restrictions still apply.
- SIM own-number reads with per-number availability and targeted permission review. Missing number access preserves the existing SIM metadata.
- Packaged MCP guides for SDK calls, SIM access and assistant tool contracts.

### Changed

- Separate chat quick tasks from the transcript with outlined buttons, a divider and a padded message viewport.
- Include the installed tool schema in rejected assistant calls and distinguish saved conversation access from temporary screen-explanation restrictions.

### Fixed

- Read-only agents cannot discover write tools or unaudited SDK members. Forced writes and permission prompts fail before execution, including mutations attempted through the SDK read command.
- A settings patch containing only readOnly:true can restrict an active conversation immediately. Each tool call rechecks access; other settings changes still require stopping the turn.
- Screen explanations preserve the conversation access setting, so a temporary read-only turn does not disable writes for later ordinary messages.

## [0.30.6] - 2026-11-02

### Added

- A quiet persistent Open chat notification for opening the half-screen assistant over another app while idle, without an extra running service.
- Live assistant activity notifications with a Stop action and direct return to the running conversation. Stale notification actions cannot cancel a newer turn.

### Changed

- Redesign the chat sheet with a compact model toolbar, readable header actions, an empty state and a clearer composer. Tool records show their names before expansion.

### Fixed

- Empty streamed tool arguments now become an empty JSON object, allowing no-argument tool calls to complete with OpenAI and Anthropic providers.
- Existing conversations with empty or malformed saved tool arguments can continue after update or restart. Provider replay preserves rejected text and recorded outcomes without repeating completed operations.
- Tool wrappers reject malformed JSON, non-object inputs, unsupported fields and wrong parameter types before native execution. Rejected requests remain recoverable within the conversation.
- Notification discovery clears removed action tokens immediately when an updated notification has no actions.

## [0.30.5] - 2026-11-02

### Fixed

- Pin Android Lab 0.16.0 so fresh builds use the signed Ubuntu archive and security repositories over HTTPS instead of the unavailable snapshot service. Package downloads retry transient failures and incomplete index updates fail before installation.

## [0.30.4] - 2026-11-02

### Added

- Native Make me a widget and Explain this screen actions, shared through the chat command on every ordinary entrypoint.
- Persistent page targets for generated widgets and screen capture before provider requests, with read-only execution for screen explanations and automatic chat reopening.

### Fixed

- Restore MCP documentation resource discovery by keeping the packaged chat guide within its section-size limit.

## [0.30.3] - 2026-10-29

### Added

- Automatic context limits for known OpenAI and Anthropic models, provider metadata with an offline model catalog, persisted model discovery and editable per-conversation token budgets.
- Known model ceilings in native chat settings and shared settings responses, with output reserves and input ceilings respected during compaction.

## [0.30.2] - 2026-10-27

### Fixed

- Update Android Lab to 0.15.0, using Ubuntu tool images with a fixed package snapshot so clean CI builds no longer depend on obsolete Alpine package pins.

## [0.30.1] - 2026-10-27

### Added

- OpenAI, Anthropic and Custom templates in the chat provider form, with standard URLs and protocols filled automatically and editable connection fields for custom hosts.

## [0.30.0] - 2026-10-25

### Added

- Per-conversation read-only phone access with filtered tool discovery and a trusted executor flag blocking mutations, direct write-tool calls and permission prompts.
- Shared provider connections with an API-backed model dropdown and independent model, token, reasoning, compaction and timeout settings for every conversation.
- Chat settings/configure commands shared by native, HTTP, WebSocket, MCP and scripting bindings, with an in-place database upgrade preserving existing providers, encrypted keys and history.

### Fixed

- Retain failed, cancelled and interrupted chat requests and completed tool results in later context, with explicit unknown outcomes for interrupted calls.
- Return rejected documentation requests as recoverable chat tool errors and explain the distinction between tool discovery, execution and resource discovery.
- Exclude queued future messages from the active chat turn's context.

### Migration

Existing profiles keep their model and token defaults. The chat database upgrades in place and retains encrypted keys, messages and event rules. Model and token edits now belong to each conversation. Read-only mode defaults to off; once enabled, changing models or providers retains it.

## [0.29.1] - 2026-10-24

### Fixed

- Keep Goblin controls at full width below the animated badge instead of squeezing their labels into narrow columns.

### Documentation

- Refresh the starter screenshots from the current Android build, add the Goblin page to the README gallery and capture walkthrough, and correct the user guide's bundled page list.

### Migration

Existing Goblin widgets keep their saved source. Reset the starter home or add `clear: both` to the widget's `.buttons` CSS rule to apply the layout fix.

## [0.29.0] - 2026-10-24

### Added

- A Goblin starter page and reusable complete WebView with manual speech, local alien sounds, timed torch pulses and outdoor weather checks.
- Three disabled Lua examples for London arrival, outdoor heat above 35 Celsius and GPS speed above 80 km/h, with persistent rearm thresholds and cooldowns.
- A complete catalog of bundled HTML templates and Lua scripts, with activation and data-source details.

### Migration

Existing edited homes remain intact. Reset the home to load the fourth page and bundled scripts, or add Goblin control from the widget picker. GPS scripts require precise Android location access; the outdoor heat script receives fresh weather from the visible Goblin widget. All new scripts and weather watch start disabled.

## [0.28.0] - 2026-10-24

### Added

- Native cheese-button assistant with half/full-screen streaming Markdown, persistent SQLite conversations, encrypted provider credentials, custom OpenAI/Anthropic hosts, model discovery and reasoning/output settings.
- Complete-exchange trimming or summary compaction with reserved output budgets, shared MCP phone tools, configurable event-driven turns, hidden-reply badges and notifications, cancellation and interrupted-work recovery.
- Shared chatControl/frecency_chat commands, focused MCP chat guides and fake-provider Android acceptance tests.

### Fixed

- Expose current HTML event subscriptions through widgetGet and allow validated subscription-array replacement through the shared JSON patchWidget action, including the HTML bridge.

- Remove uninstalled apps from Most used immediately through packageChanged events, protect against stale in-flight icon work, and refresh when the widget becomes visible again.
- Require a stationary one-second hold before moving native app shortcuts or groups. Quick swipes cannot accidentally move or group them; hold and release retains edit actions.

### Migration

Existing home files and conversations are preserved. Configure a model provider from the new cheese chat control before sending messages. Chat and configured event rules send requested phone data to that provider and may incur usage charges. Chat history stays in private app storage and survives home resets; uninstalling or clearing app data removes it. Customized Most used widgets keep their document; add the updated template or add its packageChanged subscription to receive immediate uninstall updates.

## [0.27.0] - 2026-10-23

### Added

- Three redesigned starter pages with clock/weather, real app icons and usage-based ranking, a native bottom dock, agenda, voice notes, and a visual battery/CPU dashboard. Reusable documents include reduced-motion and hidden-page behavior.
- Bounded per-core CPU inventory, readable clock/load samples and normalized process CPU metadata across the shared command target. Protected system counters remain explicitly unknown.
- Optional seven-day foreground-use metadata in appCatalogue and native timed torch off requests, shared across entrypoints. Home quick actions demonstrate owner-started torch pulses and speech.

### Fixed

- Honor explicit padding on unframed native app shortcuts, including the bottom dock.
- Preserve voice-note stop requests that arrive during a microphone status poll.
- List complete HTML templates directly in the Dikciz widget picker with searchable descriptions. Empty HTML widget inserts a blank document without another menu; saved templates and package previews remain available.

### Documentation

- Replace the starter screenshots with configured Home, Tools and Device pages showing live weather, sample agenda entries and a saved recording.

### Migration

Customized homes and existing library packages are preserved. Reset Dikciz home to try the new layout. The dock uses installed apps; it omits missing handlers. Usage ranking needs Android Usage access, and torch/speech demonstrations start only after a tap.

## [0.26.0] - 2026-10-23

### Added

- Four independent half-page starter WebViews: time/weather and agenda on Home, voice notes and device status on Tools. Each is a complete reusable HTML/CSS/JavaScript library template with separate state.
- Shared read-only calendar occurrence queries for the current seven-day window, with Android recurrence expansion and pagination, plus the next alarm timestamp in device state.
- Tap-operated voice recording with stop/save, widget-owned audio, recent playback and save recovery. Existing homes remain unchanged on APK update.

### Documentation

- Correct typed action names and policy mappings, HTML whole-document editing, credential-file restrictions, event replay and process-versus-activity lifecycle guidance.
- Add the complete typed-action and Android access references, including NFC payment-card protocol and session limits. Package feature access and all typed-action fields as four additional short MCP resources.

### Migration

Fresh installations and Reset Dikciz home now use Home and Tools with four independent HTML widgets. Existing saved homes remain unchanged on update. Add the new templates individually or reset the home to use the demo layout. Saved voice recordings belong to their widget and are deleted with it; copy recordings elsewhere before removing that widget. Calendar and microphone actions require Android access.

## [0.25.0] - 2026-10-23

### Fixed

- Grid dimension changes resize widgets to fit, relocate collisions and evict overflow items instead of refusing smaller grids. Full-width HTML follows the column count; all control bindings share the procedure and report evictions.
- Shared state patches accept JSON null consistently with saved widget and script state, including nullable API results.

### Added

- Live microphone PCM streaming with a dedicated Android foreground service, owner Stop action, bounded reconnectable replay, shared microphone ownership and explicit lifecycle/cleanup results.
- Native one-shot USSD requests with voice-SIM selection, shared phone-access recovery, configurable response/observation budgets and explicit uncancellable network outcomes.
- Bounded foreground camera MP4 recording with optional microphone AAC, discovered sizes/FPS ranges, shared hardware ownership, finalized-media inspection and cancellation cleanup.
- Replayable process-owned automation events with epoch-bound cursors, filters, long polling, adjustable retention, explicit loss and current Android source-access checks.
- Bounded torch-state callback observation, finite vibration waveforms and predefined effects with native-support discovery and strict action-specific validation.
- Configurable JPEG quality, orientation, sensor crop zoom, exposure compensation and autofocus, with actual Android completion metadata and device-range validation.
- Process-owned shell sessions with incremental cursor reads across every ordinary binding, bounded replay history, explicit gaps, cancellation, retention and release controls.
- Recognition language inventory and model-download requests with provider progress, scheduled/available distinctions, bounded observation and status.
- Requested Wi-Fi scans with explicit throttling/failure, bounded completion, cleanup and per-result elapsed-time freshness.
- Managed microphone recording with explicit start/status/stop/cancel, shared hardware ownership, input preference, encoding options and automatic duration/file limits.
- Local audio playback sessions with asynchronous status, pause/resume/seek/stop, volume, audio focus, output preference and expiry.
- NFC tag reading, NDEF writing and raw technology transactions with optional tag selection; Bluetooth BLE/classic discovery, pairing requests, bounded RFCOMM and GATT discovery, attributes and observations.
- Shared notification dismissal, snooze and inline reply, file lifecycle/search operations with protected credential paths, durable asynchronous command jobs, USB owner access and control/bulk transfers, saved speech audio, geocoding and GNSS status.
- Standard modern stateless MCP discovery and legacy protocol negotiation, with mirrored-header validation and focused interoperability tests.
- Speech voice discovery, voice/language/rate/pitch selection and output cancellation.
- Shared microphone speech recognition with on-device/system modes, provider discovery, language selection, deadlines, alternatives/confidence and cancellation.
- Torch and vibration controls, allowlisted system-setting read/write/read-back, camera capability discovery and Bluetooth, USB, NFC, Wi-Fi and audio inventories.
- Claude Code and Codex plugin manifests, Glama maintainer metadata and focused agent connection documentation for owner-supplied phone endpoints.
- A documentation index, capability coverage table, complete discovered command reference and focused speech/hardware MCP guides.

### Migration

Updates preserve existing home files. Changing grid dimensions now reflows widgets and removes overflow items in saved order; back up crowded pages before shrinking them. Apps remain installed when their shortcuts are removed. New device operations require the corresponding Android access and actual hardware. Microphone streaming starts while Dikciz is foreground and uses process-owned replay, which is lost on app process death or APK replacement. Cellular call audio remains platform-restricted.

## [0.24.0] - 2026-10-22

### Added

- Shared hardware sensor samples, camera discovery and JPEG capture, microphone recording, device speech and explicit cellular call-audio capability reporting through HTTP, WebSocket, MCP, HTML and Lua.
- A bundled Sensors page and reusable complete Live sensors WebView template with live readings and per-sensor unavailable states.

### Fixed

- Home reset restores bundled validation limits so older text limits cannot reject bundled widget documents.
- HTML exposes native page and window visibility so preloaded pages can defer permission requests and pause live work while hidden.
- Weather uses permitted phone location when no city is saved, with bounded fresh-fix lookup and manual search fallback. Saved manual cities keep precedence.

### Changed

- Tag pipelines wait for the same commit's successful main push pipeline before publishing the signed APK and launcher skill. Build, lint and tooling tests run on main and ready pull requests without repeating on tags. Release badges update after APK publication.

### Migration

Updates preserve edited homes. Use Reset Dikciz home to load the three-page starter, or add the Live sensors template to an existing page. Camera and microphone capture require Android grants and foreground eligibility. Cellular call recording and audio injection remain unavailable without privileged system integration.

## [0.23.0] - 2026-10-22

### Fixed

- New app shortcuts finish insertion without a stuck selection outline. Move and explicit resize controls remain available.
- Widget drops use the finger position at release, so delayed move events cannot leave a shortcut in the preceding cell.
- Page content no longer adds a second grid outer inset beside the right and bottom pager rails. Widget style margins remain configurable.

### Changed

- New and reset homes use an 8-column, 6-row grid with full-width Home and Insights widgets. Complete dashboard templates also span eight columns. Existing explicit grid dimensions remain unchanged on update.

### Migration

Updates preserve edited homes and their saved grid sizes. Choose 8 columns and 6 rows in grid settings to change an existing layout, or use Reset Dikciz home to replace its pages and grid with the bundled starter.

## [0.22.1] - 2026-10-22

### Fixed

- The pipeline accepts manual runs on a selected branch or tag. Selecting a release tag runs its build checks and release jobs.

## [0.22.0] - 2026-10-22

### Fixed

- Intent dispatch accepts requests without the optional data URI, including broadcasts, through every entrypoint.

### Changed

- HTML widgets are complete programmable documents. Content and background long presses open the same whole-widget controls, and Edit exposes HTML, CSS, JavaScript and JSON state. Removed native card menus, card preset objects and fragment insertion. Existing documents and saved state remain intact.
- The HTML library adds complete System dashboard and BTC and economic news templates. The system template labels Android-restricted CPU data and sensor inventory; the market template keeps dated results and refreshes external data explicitly.
- The shared device-state command reports RAM, storage, CPU samples, battery temperature and voltage, and bounded sensor inventory through all entrypoints.
- HTML app lists display Android icons through the shared `appIcon` command and MCP tool. The hint now distinguishes app launching from native drawer shortcuts.

### Migration

Automation using `html-item:*` or `add-block` UI controls must edit the containing document through its widget editor or saved source. Native Delete removes the whole WebView. Existing custom files and optional item-state APIs remain available. Old fragment-library directories are left on disk and are no longer loaded.

## [0.21.1] - 2026-10-22

### Fixed

- Long pressing an HTML document background or empty container padding opens its widget controls instead of a missing-item message. Saved cards retain their scoped controls; runtime-only targets remain protected.

### Changed

- HTML widgets hide native and nested HTML scrollbars while preserving scrolling.

## [0.21.0] - 2026-10-22

### Fixed

- Browser search passes its URL through the shared native intent command. The optional data URI is validated and available through every entrypoint.
- Saved single-card HTML documents using `main.card` support item editing while document containers and empty padding remain protected.
- Concurrent native edits and automation state patches preserve unrelated state and cannot restore a deleted wrapper from an older configuration.

### Changed

- HTML state belongs to page/widget directories. Wrapper state uses `state.json`; card instances use `items/<instance-id>/state.json` and can keep custom files beside it. Legacy embedded state migrates, file edits refresh the owning view, and deleting an instance or wrapper removes its owned files.
- The starter Home is one full-page WebView with three editable cards. Existing homes retain their layout.
- Clock, installed-app search and notes are working card presets and standalone HTML widget packages. The complete dashboard is also a package.
- Saved cards offer Save as preset. Presets retain HTML, CSS and JavaScript and can be inserted without reloading the document. Repeated built-in notes keep separate saved state. Saving refuses duplicate IDs and excludes personal widget state.

### Migration

HTML widget state now lives in page/widget directories instead of the widget JSON record. Existing embedded state migrates automatically. File-based integrations must write the new state files. Reset the home or add the Home dashboard preset to use the combined starter on an existing installation.

## [0.20.0] - 2026-10-22

### Added

- A two-page starter home with clock and web search, installed-app search, saved quick notes, local phone status and optional city-based weather and air quality. Three utility Lua examples start disabled.
- Direct Android commands shared by WebSocket, MCP, HTTP, HTML and Lua. Discover provider resources, read bounded pages, edit contacts and calendars atomically, inspect SIMs, calls, clipboard, last-known location, notifications, media sessions and device state.
- Tracked SMS submission with durable duplicate protection, SIM selection and separate sent/delivery receipts. Packaged MCP guides document native data and the contact/SMS workflow.

### Fixed

- SMS documentation describes Android provider persistence for messages sent by non-default apps and distinguishes submission from sending or delivery.

### Changed

- Fresh homes use Home and Insights instead of the previous demonstration pages. Edited homes keep their saved content on update. Reset Dikciz home installs the new pages and restores the three disabled utility scripts; other saved scripts and policies remain. Disable or delete unwanted older examples in Settings, Scripts.
- Lua owner-command requests accept object tables as well as JSON strings, with bounded encoding for nested values.

## [0.19.0] - 2026-10-21

### Added

- MCP documentation resources provide 26 short guides and recipes, an index, paginated discovery and one-section reads. Each section is limited to 4096 UTF-8 bytes. The client adds `mcp-resources` and `mcp-read` commands.

### Fixed

- Full-device permission setup uses a dedicated Android task that remains in Recents after Settings or another app takes the foreground. Returning refreshes actual grants and the next setup action, including after activity or process recreation. The same setup controls and screenshots are available through WebSocket, MCP and HTTP.

### Migration

- UI clients must accept `snapshot.screen: "deviceAccess"` while full-device setup is open. Existing setup control IDs remain available.

## [0.18.0] - 2026-10-21

### Added

- Enabled Lua scripts can call ordinary launcher commands through `context.request` and `context.requestJson`, receiving canonical results and permission recovery. Enabling a script grants owner command access; Android permissions and root approval remain required.

### Fixed

- Long presses inside HTML content select the pressed card or block for a native item editor and scoped deletion. Removing an HTML item preserves its containing widget, page and siblings. Whole-widget controls remain on the top move handle.
- The bundled command deck tolerates missing card elements so remaining controls can initialize after a card is removed.
- APK update recovery starts the automation foreground service before reopening Home, restoring configured background event sources and schedules when Android prevents background activity launch.
- Ordinary MCP operations use the shared command validator and executor. MCP screenshot results retain their PNG payload alongside image content, and the HTTP client supports PNG export and explicit overwrite.
- Remote text editing accepts empty strings, allowing clients to clear an input like the native editor.
- HTML errors retain permission recovery metadata. HTML and Lua lifecycle requests deliver their response before recreating the launcher.

### Migration

- Review enabled Lua scripts before upgrading. Their new owner command functions can access files and shell commands independently of the policy's returned-action list. Disable scripts you do not trust. Event delivery and returned typed actions still require their configured policy grants.
- Use the top move handle for whole-widget HTML controls. Long presses inside HTML now edit or delete the nearest saved item.
- Exact MCP screenshot schemas must accept `pngBase64` in structured results alongside the image content block. HTML requests now allow one MiB of UTF-8 JSON. Live shell streaming remains available through WebSocket, MCP and HTTP only.

## [0.17.0] - 2026-10-20

### Added

- Opt-in permission recovery through `autoRequestPermissions` and explicit `requestDeviceAccess` commands on WebSocket, MCP, HTTP and the HTML bridge. Phone notifications and consent dialogs identify the requested access. Replies distinguish missing access, queued owner review, notification delivery and already-granted or unavailable access.

### Fixed

- External activity launches share task isolation and foreground verification across native controls, Lua, HTML, WebSocket, MCP and HTTP. Replies distinguish accepted requests, observed launches, missing access, locked screens and targets that never appear.
- Debug builds display `Dikciz (debug)` in Android Home selection, app info and the app drawer, distinguishing them from the release app named `Dikciz`.

### Migration

- Launch clients must accept the new `activityLaunches` result array and terminal outcomes `launch_unverified`, `launch_not_observed` and `device_locked`. `outcome: "launched"` and `launchApp.launched: true` require observed foreground evidence. Missing Accessibility no longer reports a verified launch. `app_action_completed` records request acceptance; `activity_launch_observed` records verification.
- Exact command and discovery schemas must accept `autoRequestPermissions`, `requestDeviceAccess`, its MCP tool and `permissionRequest` recovery details. Device-access inventories include `homeApp` and `installPackages`. APK installation no longer opens unknown-source settings automatically; opt in to owner review or request the access explicitly.

## [0.16.2] - 2026-10-20

### Added

- Live shell and logcat output through WebSocket, MCP and HTTP, with explicit cancellation, configurable deadlines and binary-safe chunks. Streaming defaults to no deadline; ordinary shell commands retain their 30-second default.
- The Python client consumes live output as JSON Lines or raw bytes with `--stream-raw`.
- The startup screen shows the running version and build type.

### Fixed

- Apps opened from Dikciz use independent Android tasks, so Home and Recent apps preserve their running state.
- Android Back handling uses the system callback on Android 13 and newer while keeping the legacy path for older devices.
- Android lint now runs in the required CI code job. Permission declarations, exact-alarm checks and move-handle accessibility pass its checks.

### Migration

- Exact control schemas must accept `shellStream`, `shellStreamStop`, their MCP tools and the new streaming limits. WebSocket clients must accept `shellStreamEvent` frames. Clients must consume SSE for HTTP and MCP streaming calls. MCP callers must opt in to request-scoped log notifications; the supplied client does this automatically.
- Continuous commands stop when their originating connection closes, authorization changes or the listener stops. Full device logcat requires privileged access.

## [0.16.1] - 2026-10-20

### Fixed

- APK updates now reopen Dikciz and its remote listeners when it is the default Home app or has overlay access. Saved configuration and authentication are preserved.
- When background reopening is unavailable, an update notification opens the new launcher directly and clears on startup. If notifications are disabled, open Dikciz manually.

## [0.16.0] - 2026-10-20

### Removed

- Removed the default SMS role from permission setup, its request and result handling, and the public device-access inventory. The wizard no longer gets stuck retrying that role. Ordinary SMS read, receive and send permissions remain available.

### Migration

- Clients that validate the exact `automationStatus.deviceAccess` inventory must remove the `smsRole` requirement and unused `role` kind. Progress totals cover the remaining supported controls. No saved configuration change is required.

## [0.15.5] - 2026-10-20

### Added

- WebSocket, MCP and HTTP expose `deviceInfo`, `packageInfo` and an acknowledged `restart` that recreates the launcher and listeners while preserving saved configuration and the process.
- `displayScreenshot` captures the visible Android display through enabled Accessibility on Android 11 or newer. Existing `screenshot` retains launcher-window capture.
- Diagnostics identify the serving package, installed version, process and activity instance.
- `launcherHandoff` switches listener ownership between installed debug and release builds without killing the serving process. Target file access and listener support are checked before shutdown.

### Fixed

- Listener bind failures continue retrying every 30 seconds after their initial fast attempts, so a released port conflict no longer requires manually restarting the app.
- Failed binds close their sockets before retrying.
- The Python MCP client deletes sessions after successful and rejected calls. Cleanup tolerates restart-invalidated sessions, preventing repeated CLI calls from exhausting the session limit.

### Changed

- Scheduled issue synchronization uses repository-specific hours to spread workflow load throughout the day.

### Migration

- Exact control schemas must accept the five new commands, matching MCP tools and the diagnostics `application` object. A restart closes old connections and MCP sessions; reconnect and verify a changed instance ID.

## [0.15.4] - 2026-10-19

### Added

- WebSocket, MCP and HTTP commands browse arbitrary app-accessible paths, read and write bounded binary chunks and create directories. The Python client adds HTTP commands and chunked `upload` and `download` helpers.
- Standalone APK installation stages uploads asynchronously, optionally verifies SHA-256 and exposes Android permission, confirmation, success, cancellation and failure states by session ID.
- Plain HTTP POST `/v1/automation` shares the MCP listener, authentication, browser-Origin checks and validated command target, including shell output and exit status.
- **Settings**, **Configure logging** selects DEBUG, INFO, WARN or ERROR and retention from 1 to 90 days. Saving applies immediately; Cancel leaves the saved configuration unchanged. Defaults remain INFO and seven days.
- The native log viewer, WebSocket `scriptLogs` and MCP `frecency_script_logs` include the target app as nullable `componentPackage`. App actions expose their `actionType`, and direct shortcut launches record their target package too.

### Changed

- Shell commands now default to a 30-second timeout, increased from five seconds, and accept per-request `timeoutMilliseconds` and `maxOutputBytes` through WebSocket, MCP and HTTP. The output default remains 64 KiB. Discovery reports defaults and supported ranges, and the supplied client waits for the requested command budget.
- Successful app launches no longer show a popup. App-action logs retain the action, target and outcome; failures still show feedback.
- The guides document daily UTC log files at `/sdcard/Frecency/logs/YYYY-MM-DD.log`, level filtering and retention controls.

### Migration

- Exact discovery schemas must accept `transports.http`, the six file/APK commands and their matching MCP tools, and the shell timeout/output fields in commands, tool schemas and limits. HTTP uses the configured MCP port; existing endpoint settings need no change.
- Clients that validate exact log-record keys must accept `componentPackage`, which is null for records without an app target.

## [0.15.3] - 2026-10-19

### Added

- WebSocket and MCP listeners accept a configurable numeric IPv4 or IPv6 `listenAddress` in `control/ports.json` and the native control-port settings. Set `0.0.0.0` for direct IPv4 connections over a private network or VPN without USB forwarding. Existing records retain the `127.0.0.1` default.
- `controlStatus.transports` reports each listener's `listenAddress` alongside its port and path.

### Changed

- Editing, atomically replacing or deleting `control/ports.json` automatically rebinds both listeners when their effective address or ports change, including while another Android app is in front. Rewriting unchanged endpoints keeps current connections open.
- The README, connection walkthrough, configuration reference, user guide and agent setup describe direct network access, bearer authentication, directional network policies and connection troubleshooting.

### Migration

- Existing installations keep their loopback binding and ADB forwards. For direct access, enable bearer authentication, choose a network listen address, and connect to the phone's reachable hostname or IP using its device ports. Allow traffic from the controlling computer to those ports in the network policy.
- Invalid listener configuration falls back to `127.0.0.1:19001` and `127.0.0.1:19002`. A changed endpoint closes current connections; reconnect using the new settings.

## [0.15.2] - 2026-10-19

### Fixed

- Lua automation no longer crashes minified builds with `NoClassDefFoundError` while initializing LuaJ's bit library. Dikciz preserves the library function classes and their constructors during release shrinking.

### Added

- `make dikciz-test-minified-lua` runs the Lua context and failure diagnostics tests with release shrinking enabled. Its debug-signed APK uses the debug package and can install alongside the signed release.

## [0.15.1] - 2026-10-19

### Changed

- The startup screen lasts five seconds instead of ten. Each second it shows a different line picked at random from a hundred hacker and programmer jokes, and no line repeats within one launch. The current line is the `startup:message` semantic node.
- The lab pins Android Lab 0.14.1, whose emulator container has a 12g memory cap instead of 8g. At 8g, long test runs could get the emulator killed. `ANDROID_LAB_EMULATOR_MEMORY_LIMIT` passes through Make to override the cap. Run `make restart` once to recreate the emulator with the new cap.

### Fixed

- The app icon opens the Dikciz home. Before, it opened Fossify's own launcher, which could show Fossify's "fake version" warning and send you to the Play Store. The Dikciz build no longer contains any Fossify screen. Fossify's launcher icons, home, settings and hidden-icons activities and the Fossify library's about, customization, FAQ, license, contributors, donation, app-lock and blocked-numbers activities are removed from the manifest, along with the library's exported receiver for Fossify's shared theme.
- Without shared storage access, the prompt fills the page and its **Grant file access** button can be tapped. Before, the prompt was squeezed into the top-left grid cell, its text was cut off and the button was out of reach. The configuration error screen had the same fault and fills the page too.
- The debug log no longer records app component names from the app drawer. Drawer taps log `drawer:app` or `drawer:app-actions` instead of the full semantic ID.
- The cold-start brand stays dismissable through the control planes while the storage prompt is showing.
- The live tests tap the storage prompt's button at its on-screen position and cover the app icon, the removed Fossify screens and the startup lines. The log audit no longer expects an event the launcher stopped writing, and the Lua access test waits for the widget patch that follows the state patch.

## [0.15.0] - 2026-10-19

### Added

- The WebSocket and MCP device ports are configurable in `/sdcard/Frecency/control/ports.json` and under **Settings**, **Automation**, **Configure control ports**. Saving in Settings restarts both listeners. Direct file edits apply when the listeners next start. Ports must be 1024 to 65535 and differ; an invalid file falls back to 19001 and 19002. No control-plane command can change them, and `controlStatus` reports the ports in use.
- The page menu's Cancel button has the semantic ID `page:menu:<page-id>:close`, so control clients can close the menu.

### Security

- The WebSocket control plane refuses browser origins other than device loopback with `403 Forbidden`, the rule MCP already applied. Before, any web page open in the phone's browser could connect to `ws://127.0.0.1:19001` and run launcher commands while the bearer password was off. Native clients, ADB forwards and apps without an `Origin` header connect as before.
- An automation script receives an event only when its policy is enabled and grants that event's capability. A metadata capability without its content counterpart hides the content fields: clipboard `text` and `textTruncated`, calendar `title`, `description` and `location`, SMS `messages`, notification `title` and `text`, and media-session `title`, `artist` and `album`. Before, every subscribed script received full event content whatever its policy granted. A refused delivery logs `automation_delivery_rejected` with reason `capability_denied`.
- `automationTrigger` refuses a script whose policy is disabled or does not grant `manualTrigger`.

### Fixed

- A reset to the bundled home outside safe mode keeps every bundled page. Before, the running launcher kept only the home page until the next reload, so selecting another page failed with `page ID was not found`.
- Granting Do Not Disturb access delivers the current interruption filter to subscribed scripts and widgets. Before, Dikciz did not notice the grant until the automation service restarted.
- A Lua script that hits the instruction, time or memory limit fails with its `instruction_budget_exceeded`, `execution_deadline_exceeded` or `memory_budget_exceeded` reason, logs the failure and sends the failed-script notification. Before, LuaJ reported the stopped run as a success, so the script showed `completed` with no event handler.
- The cold-start brand stays in the semantic snapshot as `startup:dismiss` until it is gone, so a control client can dismiss it. Before, the first home render removed the node while the brand still covered the screen and took the next touch.
- A delivery dropped by `minimumIntervalMilliseconds` logs `automation_delivery_rejected` with reason `rate_limited` at debug level.
- HTML widgets draw their native card frame. The theme and the Appearance editor set their background, border, margin and padding, as the configuration guide describes. Before, Dikciz saved these settings for an HTML widget and drew none of them.
- Dikciz no longer crashes with `ForegroundServiceDidNotStartInTimeException` when automation is switched off right after it starts, or when a cold start keeps the launcher busy. The visible launcher starts the automation service as a normal service, and a stop request reaches the service, which leaves the foreground before it ends.
- The live test suite runs again. Its conftest pointed at the combined repository root and Android Lab's old in-repository device script, so every test failed at collection since the split. Tests that still expected removed widgets, older layouts or a fixed event order now follow the current launcher.

### Migration

- Check each automation policy against its script's subscriptions. A script needs the capability of every event it subscribes to, the content capability to keep reading content fields, and `manualTrigger` for `automationTrigger`. The bundled policies already declare theirs.

### Documentation

- "Who can connect" in the automation control guide and a README note explain that other installed apps can reach the control planes unless the bearer password is on.
- Source, script, test and Fossify directories have their own README files, and the root README, configuration, automation and user guides match the current code. The automation guide documents MCP sessions and corrects the `patchDom` argument shape to a `values` object. A Fossify source refresh keeps [`.fossify/README.md`](https://github.com/psyb0t/dikciz-launcher/blob/main/.fossify/README.md).

## [0.14.1] - 2026-10-18

### Fixed

- The app is named Dikciz in every language. Before, phones set to a language with a Fossify translation, such as English (UK) or German, showed it as "Launcher". The automation service notification uses the same name.

## [0.14.0] - 2026-10-18

### Added

- Tag pushes build a signed `dikcizRelease` APK and attach `dikciz-launcher-vX.Y.Z.apk` and its `.sha256` to the GitHub Release, so Obtainium can install and update Dikciz. The README publishes the signing certificate fingerprint.
- `make release-apk` builds the signed release APK into `dist/` and fails unless it is signed with the published certificate and reports the version in [`VERSION`](https://github.com/psyb0t/dikciz-launcher/blob/main/VERSION).

### Changed

- The `dikciz` flavour reports `VERSION` as its `versionName` and derives `versionCode` as `major * 10000 + minor * 100 + patch`, instead of Fossify's `1.10.0` and `16`. Builds fail when `VERSION` is not `X.Y.Z` with minor and patch below 100.
- The Makefile pins Android Lab 0.14.0. A missing pinned image is built with that release's installer once `ANDROID_LAB_ACCEPT_ANDROID_LICENSES=yes` is set. CI runs the same `make build`, and the CI-only `make ci-build` bootstrap is gone.
- The Makefile derives the Dikciz APK paths from Fossify's `VERSION_CODE` instead of hardcoding them.

### Fixed

- A Fossify source refresh keeps `VERSION`, `.gitattributes`, `.gitleaks.toml`, `.dockerignore` and the [`app/src/testDikciz`](https://github.com/psyb0t/dikciz-launcher/tree/main/app/src/testDikciz) unit tests, and the build overlay patch now carries the `testDikciz` source set and test dependency. The refresh test fails when the live build file has Dikciz lines the overlay does not carry.

### Migration

- Existing `dikcizDebug` installs report version code 16. Debug builds now report 1400 for 0.14.0, so they install over them as an update.
- Release APKs use the package `eu.psyb0t.dikciz.launcher` and install next to the debug build.

## [0.13.0] - 2026-10-07

### Added

- The README displays the Dikciz logo and links to the APK installation and launcher operation skill.
- A separate lab integration skill links to Android Lab's canonical instructions when its skills are not installed.
- ClawHub tag publishing selects only the launcher usage skill and excludes lab integration skills and plugins.

- Codeberg and GitLab mirrors, scheduled mirror issue sync, and public archive jobs.

### Changed

- Generic Android Lab and delegation skills no longer ship as copies in the launcher repository. Android Lab owns its reusable skills.

- Dikciz is a standalone source checkout. Its Makefile consumes versioned Android Lab images built locally, without pulling or silently rebuilding them.
- Product controls, tests and Fossify refresh scripts belong to this repository. Android Lab supplies the generic toolchain and emulator.
- Fossify refresh preserves the checkout's Git metadata and shared state directory while verifying a source backup before replacement.

### Fixed

- Shell lint and formatting explicitly use four-space indentation, so CI and local checkouts agree without an EditorConfig file.
- Tooling creates the local state directory as the host user before Docker mounts it, so fresh checkouts can write Gradle state.
- Normal emulator launch grants Dikciz the file access needed to load its configuration, matching reset behavior without clearing saved data.

### Migration

- Build the required Android Lab images from its separate repository before running launcher Make targets. Existing combined-repository workflows must use the launcher and lab checkouts separately.

## [0.12.0] - 2026-10-06

### Changed

- Widgets use one non-stacking page-grid order. Moving a widget changes only its cell. `zIndex` no longer controls display order or belongs in widget configuration.
- The Apps and commands sheet constrains installed application icons to a fixed 32dp box, so package artwork cannot expand a command row.
- The development image pins the current Alpine `python3` package.

### Migration

- Remove `zIndex` from every widget document under `/sdcard/Frecency/pages/*/widgets/` before upgrading. Dikciz rejects the removed key and keeps the current home instead of applying that configuration.

## [0.11.1] - 2026-09-23

### Added

- A Dikciz scripting tutorial explains every native event, custom events, Lua policies, HTML bridge calls, self and cross-widget state, typed actions, logs, and the Android access outcomes that can stop an automation.
- The user guide now starts with APK installation and Android Home setup, then shows the resulting page search, saved HTML, appended blocks, script notification, script log, and notification digest screens.

### Changed

- The module README and user guide direct people to the scripting tutorial for events and widget automation, while the automation-control guide remains the WebSocket and MCP protocol reference.
- The bundled Workbench action list now includes `patchDom`, `appAction`, and `sendSms` with the actions it already supports.

### Fixed

- The automation and configuration references no longer omit `patchDom` from the typed action vocabulary.

## [0.11.0] - 2026-09-22

### Added

- `make dikciz-control-ready` waits for both local Dikciz control planes to
  answer through the shared forward. `make dikciz-run` now calls it after the
  launcher starts, so it does not report success before the WebSocket and MCP
  clients can connect.
- The Dikciz user guide is organized as complete tasks, with fresh emulator
  evidence for named page search, saved HTML, appended HTML blocks, script
  notifications, script logs, and notification-driven dashboard updates.

### Fixed

- `make dikciz-run` now starts the shared emulator before it installs and
  launches Dikciz. It no longer waits forever for ADB when the emulator was
  previously stopped.
- First-run control readiness now proves the live WebSocket and MCP listeners
  without requiring storage access. The full smoke tests still require the
  configured Home screen.
- The shared forward now joins the lab's edge network as well as its private
  device network. Docker now publishes the requested WebSocket and MCP ports
  on host loopback, while they remain unavailable from the LAN.

## [0.10.0] - 2026-09-21

### Added

- `make dikciz-guide-capture` regenerates every screenshot in the user guide.
  It resets the shared emulator to the bundled home, performs each documented
  step on the real device, photographs the result, and writes the images into
  [`docs/images/user-guide/`](https://github.com/psyb0t/dikciz-launcher/tree/main/docs/images/user-guide/). A documented step that stops working now fails the
  capture instead of leaving a stale picture in the guide.
- Page search in the home chrome. The magnifier beside the Dikciz mark opens a
  jump list of every page, each row labelled `Name (address)`. Typing filters
  on either half, so `Notes` and `2H1V` both reach the same page, and tapping a
  row goes there. Automation drives it through `launcher:page-search`,
  `launcher:page-search:query`, and `launcher:page-search:page:<pageId>`.
- Native app shortcuts can merge into an app group by dropping one tile onto
  another. Groups open as an icon grid and collapse back to a shortcut when one
  member remains.

### Changed

- The user guide is a twenty-nine step walkthrough, from first launch through
  app groups, the grid, HTML widget authoring, pages, provider widgets,
  scripts, and the system sheets, to the two control planes. Every screenshot
  in it comes from the capture command. The thirteen hand-made images it used
  before are gone.
- The launcher controls button in the bottom chrome is the Dikciz mark alone.
  The `Controls` text is gone, and the button keeps its
  `Open Dikciz launcher controls` content description for the screen reader and
  for automation.
- The page menu and the launcher control sheet print the page address beside
  the page name, for example `Page: Home (1H1V)`. That address is how Lua,
  HTML, WebSocket, and MCP already name the page.
- An app tile draws its icon as the largest square its grid cell allows,
  measured against the narrower side, with the icon and its label centred in
  the cell as a pair. The icon used to be a fixed 48dp pinned to the top of the
  cell, which left a large tile mostly empty.
- App groups are made by dropping one app tile onto another, the way a launcher
  makes a folder. The picker's `App group` entry and its checkbox form are
  gone. Dropping a third tile adds it. A group opens as a grid of its member
  icons: tap one to launch it, long press one to remove it. Removing down to a
  single app collapses the group back into a plain app shortcut in the same
  cell, keeping the widget ID so a script addressing it keeps working. The
  `appGroup` type stays in the public schema and in `addWidget`.
- Dropping a widget on an occupied cell now merges or trades instead of always
  being refused. Two app tiles merge into a group. Two widgets of the same size
  trade places, and both tiles show the trade while the finger is still down.
  A drop between different sizes is still refused. The tile under the pointer
  decides, not the corner of the dragged widget.
- An app tile is dragged from anywhere on it, and a tap anywhere on it still
  launches the app. A widget that owns its content, an HTML document, an
  Android provider view, or the script dashboard, keeps its top `24Dp` drag
  strip, because its body needs the touches for itself.

### Fixed

- The launcher's own automation-service notification is no longer an
  automation event. Android requires `startForeground` on every start command
  the service receives and each call re-posts that notification, so a script
  subscribed to notifications was handed an event the launcher caused by
  configuring itself. A script that wrote anything in response closed a loop:
  the write reloaded the configuration, the reload restarted the service, and
  the service posted the notification again. One bundled script reached two
  hundred and eighty-six status writes in six minutes this way. Notifications
  the launcher posts on a script's behalf are ordinary content and are still
  reported.
- A read that only decides whether a write can be skipped no longer ends the
  launcher. `writeAtomicFileIfChanged` compared the stored file against the
  content about to replace it without guarding the read, so a public file
  left half written by an interrupted process returned an I/O error and took
  the process down from a background thread. A failed comparison now answers
  that the content differs and the write goes ahead.
- A change written to `/sdcard/Frecency/` from outside the launcher now reloads.
  The launcher watched the tree with Android's `FileObserver`, which reports
  the FUSE view of shared storage and never saw a file that adb, a computer
  over MTP, or the launcher's own process wrote. An edit made the documented
  way could sit on disk until something unrelated happened to trigger a
  reload. A cheap stat poll of the watched directories now backs the observers
  up while the home screen is running.
- `make dikciz-test` no longer reports failures its own suite caused. Two
  tests named a fixture their module never imported and could not be collected
  at all. Two app drawer tests launched an app and returned home without
  closing the drawer, so later tests drew their pages underneath it. The
  accessibility waits polled `accessibilitySnapshot` ten times a second, which
  exhausts the documented budget of thirty-two live descriptors in about three
  seconds and refuses the next request. A screen-off check read wakefulness
  once and caught the `Dozing` step on the way to `Asleep`. The log audit
  asserted the day's log covers every control surface the suite exercises
  while its file name sorted it ahead of most of them, so it is collected last
  now.
- The lab accepts every emulator console credential the emulator can generate.
  The credential is base64, and the check rejected the `+`, `/`, and `=` that
  alphabet contains, so a randomly drawn token broke GPS injection, sensor
  injection, incoming SMS, and every other console operation until the
  emulator was recreated.
- Deleting a widget or a page removes its public document. The store only ever
  wrote files, so every removed widget and every removed page left a document
  behind that nothing loaded. Making a group removes two widgets at once, which
  made the stale files pile up quickly. Only documents Dikciz writes are
  removed, so a foreign file keeps its directory.
- Android no longer kills the launcher process over the automation service.
  `onStartCommand` could return without ever reaching `startForeground`, once
  by skipping the call when nothing about the configuration had changed, once
  by skipping it while the service believed it was already in the foreground,
  and once by ignoring a refusal. Any of the three let the platform kill the
  whole process five seconds after `startForegroundService`, taking the home
  screen and both control planes down with it, and the belief was the worst of
  them because Android ends the foreground state on its own and the service
  had no way to hear about it. Every start command now reaches
  `startForeground`. A refusal is caught instead of escaping, and whether it
  is survivable is answered from the platform's record of the posted
  foreground notification rather than from a field the service maintains.
- Dismissing a widget's action sheet forgets every control it registered. The
  two dismissal paths kept their own lists, which had already drifted, so
  `move` survived both and `addBlock` survived one. A remote client kept seeing
  buttons for a sheet that was no longer on screen, and a tap on one was
  accepted.
- A widget hovered as a merge target no longer wears the refusal styling. The
  drop lands on an occupied cell, which the grid otherwise refuses, so the
  target looked rejected right up until the drop made a group instead.
- The page draws its grid while a widget is being moved or resized. Placement
  snaps to whole cells, so the gesture was guesswork without them.

## [0.9.0] - 2026-09-19

### Added

- Automation scripts can send an SMS. The `sendSms` action takes a dialable
  `recipient` and a `body`, divides a long body into message parts, and needs
  the `SEND_SMS` Android permission that `automationStatus` reports as
  `smsSend`. With the existing `smsReceived` event a script can now read an
  incoming message, decide a reply, and send it. Dikciz is not the default SMS
  app, so a sent message does not reach the Android SMS provider or the owner's
  messaging history, and Android limits a non-default app to about thirty
  messages in thirty minutes before it asks the owner to confirm each send.

### Changed

- A policy's `actions` list is now enforced when a script action runs. An
  action the policy does not declare is refused as `capability_denied` and
  nothing happens. A script whose policy is missing gets no actions at all.
  Actions a Dikciz HTML widget dispatches directly are unchanged, because the
  owner invokes those on the device.
- A refused action now records a machine-readable `reason` beside its outcome,
  so a log reader can select refusals without parsing outcomes.

### Fixed

- Android's Home action now saves the page it selects. The launcher returned to
  the home page on screen but kept the previously selected page in
  `config.json`, so the next process start reopened on that page.
- Only the horizontal page rail starts the app-drawer gesture. An upward drag
  that began in the page itself opened the drawer instead of scrolling page
  content, because the page viewport was an activation area and the activation
  band reached above its own rail.
- The bundled pages fill the whole page grid. Their widgets stopped one row
  short of the six-row grid, which left an empty strip under the last card and
  clipped its content.

### Migration

- Review each automation policy before upgrading. A script that returns an
  action its policy does not list stops working and records
  `capability_denied`. Add the action to the policy's `actions` list to restore
  it. The bundled scripts already declare every action they use.

## [0.8.0] - 2026-09-19

### Added

- A Dikciz HTML widget can append a named block from its own menu. The block
  saves its marked source into the already-live document, scrolls that widget
  to the new block, and does not reload the WebView. Bundled blocks cover a
  heading, a status row, an action button, and a divider.
- Settings can edit the native page grid. Columns, rows, gap, and outer padding
  apply to every page. The change is all or nothing, and it is refused with the
  offending page and widget when an existing item would collide or leave the
  new grid.
- The page menu can move the current page left, right, up, or down. A move
  swaps with the page at the immediately adjacent coordinate and leaves every
  other page in place. A direction with no adjacent page is disabled.
- A long press on the blank page rail before the first dot or after the last
  dot creates and selects a saved page at that edge of the rail.
- WebSocket and MCP expose a `gridSet` command that applies the same page-grid
  change with the same all-or-nothing result.

### Changed

- A native page is one fixed viewport. It no longer grows downward, and adding
  an item never pushes content below the visible page.
- Every top-level item owns explicit grid cells. The old `position` with `xDp`
  and `yDp` is replaced by `cell` with `column`, `row`, `columnSpan`, and
  `rowSpan`. The `minimized` flag is gone.
- Adding an item first-fits row-major on the current page. When no rectangle
  fits, the action writes nothing and reports `page_full`.
- Move and resize snap to whole cells. A move or resize that would overlap
  another item or leave the page is rejected before anything is saved.
- Page creation saves and selects the new page in one step. The provisional
  page and its confirm and cancel controls are removed.

### Migration

- The grid schema is the only layout schema Dikciz reads. A `/sdcard/Frecency/`
  tree written by 0.7.0 or earlier carries `position`, old `size` records, or
  `minimized`, and the strict parser rejects all three. Copy the old tree first
  if you want to keep it, then either push a grid-shaped document through
  WebSocket or MCP `configReplace`, or run `make dikciz-reset` to return to the
  bundled starter home.

## [0.7.0] - 2026-09-17

### Added

- A screen-by-screen Dikciz guide now covers the bundled home, launcher
  controls, app drawer, widget library, page manager, settings, automation
  access, script dashboard, public files, ADB, WebSocket, and MCP with shared
  emulator screenshots.

### Changed

- Native page content can grow downward. Adding a widget or app shortcut now
  uses the normal gutter below the lowest current widget and scrolls to reveal
  the new item.
- WebSocket and MCP page-scroll state now reports the real native offset and
  range. Clients can use `scrollBy` and `scrollTo` to inspect and navigate
  extended page content.
- Fossify refresh comparison ignores generated Gradle output, preserves the
  fork contribution guide, and accepts only an upstream release marker newer
  than the imported marker.

### Fixed

- A full-height HTML widget no longer causes a newly added widget or shortcut
  to render on top of it.

## [0.6.0] - 2026-09-14

### Added

- Dikciz now has an always-visible native Controls route and app drawer. The
  drawer searches launchable apps by label or package name, launches a selected
  app, and exposes shortcut, app-info, uninstall, and root-backed force-stop
  actions.
- WebSocket and MCP now expose the shared app catalogue and typed app-action
  commands. The semantic UI and focused emulator checks cover the controls,
  drawer entry, search, launch, and shortcut placement.

### Changed

- New activity shortcuts are visible native tiles at the current page's usable
  top-left position. They are no longer obscured by full-page HTML content, and
  their top edge is the explicit move zone.
- Dikciz documentation now separates its release notes from retained Fossify
  upstream history and documents the native controls, app drawer, saved
  shortcuts, remote actions, and current focused verification routes.

### Fixed

- Re-entering Android Home no longer replays the ten-second Dikciz startup
  screen. An upward gesture from the horizontal page rail opens the app drawer
  instead of being lost to page navigation.

## [0.5.0] - 2026-09-13

### Added

- Dikciz now has native two-axis pages that combine HTML widgets, app
  shortcuts, app groups, third-party Android AppWidgets, and the native script
  dashboard. HTML widgets support local HTML, CSS, JavaScript, persistent
  state, automatic content height, native edit actions, and a bundled widget
  library.
- The HTML and Lua APIs now share page and widget addresses, typed Android and
  custom events, cross-widget state updates, diagnostics, and the automation
  action runtime. HTML updates patch the current document without reloading the
  widget.
- Local control now includes configured bearer authentication, device-access
  inventory, accessibility snapshots and actions, custom automation dispatch,
  script and widget diagnostics, and bounded renderer recovery.
- The bundled starter home demonstrates device status, clock, lock, app launch,
  brightness, notification, and script controls. Dikciz has its own launcher
  icon and startup screen.

### Changed

- The shared emulator is the one persistent manual and automated test phone.
  Clean resets remove only Dikciz and `/sdcard/Frecency`, then restore the bundled
  starter home after a passed, failed, or interrupted test.
- Automation setup now presents the current Android permission, role, special
  access, accessibility, and root-shell state in one device-access inventory.
  The device remains the authority for every grant.

### Fixed

- HTML widget resize controls draw above widget content and stay within the
  native widget bounds. Page gutters and HTML card borders no longer disappear
  at viewport edges.
- HTML renderer limits reject excess widgets and documents, recover from a
  failed renderer, and keep minimized widgets out of renderer capacity.

### Migration

- Replace `text`, `toggle`, and Lua widget entries with `html`, `app`,
  `appGroup`, `provider`, or `scriptDashboard` entries before upgrading. Lua
  remains available as scripts under the public scripts tree, not as a widget
  type.

## [0.4.0] - 2026-09-10

### Added

- Dikciz now runs validated local Lua scripts from public files. Policies can
  subscribe scripts to typed Android and launcher events, then grant only the
  declared bounded actions.
- Local control planes now expose automation status, manual triggers,
  persistent command and UI events, script logs, diagnostics, screenshots,
  semantic UI dumps, and a supplied dependency-free shell client.
- Script failures are retained in bounded public logs, visible in Settings and
  the control planes, and can post a rate-limited Android notification when
  the user grants notification permission.
- Provider widgets can expose their current attached actions through stable
  semantic IDs. The lab includes a configurable fixture for provider actions,
  media controls, weather recovery, and notification actions.
- The lab can stage, compare, dry-run, and explicitly refresh the maintained
  Fossify source base from a selected local source tree.

### Changed

- Dikciz automation policies now cover typed sensors, location, Calendar,
  contacts, phone state, Health Connect daily steps, incoming SMS, clipboard,
  notification and media sessions, device administration, and selected Android
  system state. Android remains the authority for every permission and special
  access grant.
- The live-control test suite is split by behavior. Release checks use focused
  device selectors instead of source-text assertions.
- Gradle output from the provider fixture is ignored so generated files cannot
  enter a release.

### Fixed

- Page, widget, picker, resize, lock, and appearance controls keep their
  semantic state consistent through native UI and both local control planes.

## [0.3.0] - 2026-09-06

### Added

- The Dikciz home surface reflows across portrait and landscape orientation.

### Changed

- Widgets move from an invisible zone along their top edge. The visible drag
  grip is gone, and card content no longer reserves side space for it.
- The bundled `dikciz-dark` and `terminal` themes use 8 dp widget padding.
- Page indicator rails keep an equal 16 dp chrome inset on both sides, and the
  vertical rail ends level with the horizontal rail.
- Fill-page resize keeps a theme's outer widget margin inside the page
  allocation.
- Dikciz's storage-access prompt uses the bundled Dikciz Dark theme, so the
  first screen after installation matches the bundled home.
- `make dikciz-test` builds the upstream-compatible Fossify core flavour
  alongside the Dikciz flavour, so the Home-role tests install a core build
  from the current source instead of whichever APK was already on disk.
- The physical-device check installs through Android's package manager for the
  primary user and forwards the MCP endpoint alongside the WebSocket.

### Fixed

- Android's provider bind request carries the provider's user profile, so
  binding works on devices that expose more than one profile.
- The physical-device runner waits for Android to publish Dikciz's Home
  activity and recreate its debug app sandbox after a clean installation.
- Android Home starts now require the requested package to hold the verified
  Home role before the system resolver is used.
- The physical-device check stops and uninstalls only Dikciz's debug package,
  removes only its public configuration tree, then installs the current build.
  It never reboots the configured phone.
- The physical-device check re-enables only the current Dikciz package after
  replacement, so a retained disabled-package state cannot hide its Home
  activity.

### Migration

- The physical-device check no longer backs up or restores Dikciz files, the
  Android Home role, or package data. It replace-installs the current build
  before it clears the app's standard private data and public tree, resets to
  the bundled home, and leaves Dikciz holding the Home role. Copy
  `/sdcard/Frecency` yourself first when you need the previous configuration.

## [0.2.0] - 2026-09-06

### Added

- Public Dikciz configuration tree rooted at `/sdcard/Frecency/config.json`,
  with separate page, widget, and reusable theme files.
- Native page and widget controls for app shortcuts, provider widgets, editing,
  styling, locking, resizing, page creation, and two-axis navigation.
- Control-plane seed, reset, and bounded semantic wait commands through both
  WebSocket and MCP.
- An opt-in, single-device physical-phone check that fresh-installs the debug
  build, preserves the user's Dikciz files and Home role, and grants storage
  access through Android Settings.

### Changed

- Widgets remain inside the page viewport. Fill-page resize actions keep the
  active resize selection visible until the user finishes it.
- Page rails cycle one page at a time when their empty track is tapped, and
  their dot spacing no longer wastes page space.
- The lab clears only stale Android AVD lock files after an unexpected emulator
  exit.

### Fixed

- Dikciz's storage-access and configuration-error prompts now lay out their
  title, message, and action separately.

### Migration

- On first start after upgrading, Dikciz converts
  `/sdcard/Frecency/dikciz.config.json` into the public tree and archives the
  old file as `dikciz.config.migrated-v2.json`.

## [0.1.0] - 2026-09-04

### Added

- Docker-only Android build, emulator, browser inspection, and device-control
  workflow.
- Dikciz, a programmable launcher flavour with a JSON-defined two-axis home,
  native and Android provider widgets, local WebSocket and MCP controls, and
  semantic UI automation.
- Launcher themes, wallpaper backgrounds, per-widget appearance, bundled and
  local fonts, page and widget locks, default Home-page selection, and
  persistent widget references.

### Changed

- Browser VNC now presents the full Android viewport with visible navigation
  controls and keyboard forwarding.
- Dikciz remains additive to the tracked Fossify Launcher source base so future
  Android and launcher updates come from the upstream source fork.
