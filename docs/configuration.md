---
title: "Frecency configuration"
description: "Edit the public configuration tree, page grids, widget state, themes, logging and listener ports, with validation and reload behavior."
permalink: /configuration/
nav_order: 6
parent: "Tutorial"
---

# Frecency configuration

Frecency keeps its home in one folder, the source of truth for the launcher. Where that folder is depends on the install:

- A new install keeps it in private app storage. Frecency needs no permission for it, and other apps, adb on a release build and the raw file commands cannot open it. Change it on the phone or with the configuration commands.
- An install that was already in use, or a new install that adopted a folder, keeps it in `/sdcard/Frecency/`. The paths below describe this case.

Which of the two applies is recorded in private preferences. It is never part of the configuration or a backup. Valid changes reload automatically, within a couple of seconds of the write, whether the edit came from the launcher, adb, or a file manager. An invalid file leaves the last accepted home visible and records the failure in the local log.

## Public file tree

```text
/sdcard/Frecency/
├── config.json
├── pages/<page-id>/page.json
├── pages/<page-id>/widgets/<widget-id>.json
├── pages/<page-id>/widgets/<widget-id>/state.json
├── pages/<page-id>/widgets/<widget-id>/items/<instance-id>/state.json
├── pages/<page-id>/widgets/<widget-id>/items/<instance-id>/<custom-file>
├── widget-library/<package-id>/widget.json
├── widget-library/<package-id>/index.html
├── widget-library/<package-id>/style.css
├── widget-library/<package-id>/script.js
├── themes/<theme-id>.json
├── fonts/
├── wallpapers/
└── logs/YYYY-MM-DD.log
```

Listener and remote-auth records are not in this tree: `ports.json` and `remote-auth.json` live in private app storage (`filesDir/control/`). A legacy public copy under `control/` is migrated into private storage once and deleted; do not edit or recreate it.

On first run, Android must grant Frecency access to this directory. The storage screen links to Android's own access panel. Until Android grants it, the control planes still expose the storage screen for inspection but cannot load or change configuration.

Each file has one job. `config.json` owns global settings and the home manifest. Pages own their metadata and widget references. Widgets, themes, and library packages remain separate so a normal edit does not turn the root into one large document.

## Edit and inspect configuration

Use Android file tools, an ADB tunnel, or the control planes. In the lab, move only an artifact through the provided targets:

```bash
DEVICE_FILE=/sdcard/Frecency/config.json ARTIFACT_FILE=config.json make adb-pull
# Edit .android-lab/shared/artifacts/config.json.
DEVICE_FILE=/sdcard/Frecency/config.json ARTIFACT_FILE=config.json make adb-push
```

The control planes expose a complete assembled document. They validate a full replacement atomically, write the matching public tree, and reload the home:

| Interface | Read | Replace | Restore bundled home |
| --- | --- | --- | --- |
| WebSocket | `configGet` | `configReplace` or `configSeed` | `reset` |
| MCP | `frecency_config_get` | `frecency_config_replace` or `frecency_config_seed` | `frecency_config_reset` |

`configReplace` is a complete replacement, never a partial patch. Start by reading `configGet`, edit the returned document, then replace it. The command result contains the normalized saved configuration and a fresh semantic UI snapshot.

`configGet` and save results carry `configRevision` (structural) and `configFullRevision`. Both are SHA-256 over canonical JSON — object keys sorted by code point, numbers normalised (`1`, `1.0` and `1e2`/`100` hash alike), no Unicode normalisation. The canonical form is over the already-parsed document: config/command ingress parses through `org.json`, which collapses duplicate keys last-wins before revision calculation, so a revision does not prove the original text had no duplicate keys (the strict parser used for canonicalisation rejects duplicates where it is applied). The structural revision strips HTML-widget runtime state and the selected page, so runtime churn and page selection do not change it; the full revision includes them. Pass `expectedCurrentRevision` to `configReplace`, `configSeed` or `reset` as a compare-and-swap guard against concurrent edits; a mismatch fails with `revision_conflict` and writes nothing. `configDiff` diffs two documents (or a retained undo pre-image by `fromRevision`) by stable page/widget ID, with source fields redacted to hashes unless the caller holds config authority and passes `includeSource:true`.

Every structural save first writes an undo pre-image to the private journal, then writes the configuration tree; a crash mid-save is recovered at startup by comparing revisions (committed, aborted, or pre-image restored with a recovery notice). Pre-images are capped at 2 MiB compressed; a larger pre-image refuses the mutation with `undo_unavailable` unless the owner passes `allowWithoutUndo:true`. Selected-page-only and runtime-state-only saves create no journal entry. See [operations](operations.md#capabilities-state-and-undo) for undo scope and eviction.

## Root document

`config.json` has a version and Frecency-owned namespaces:

```json
{
  "version": 4,
  "limits": {
    "maxConfigBytes": 1048576,
    "maxComponentCharacters": 512,
    "maxHtmlWidgetDocumentBytes": 196608,
    "maxHtmlWidgetsPerPage": 8,
    "maxIdentifierCharacters": 80,
    "maxPages": 24,
    "maxTextCharacters": 65536,
    "maxTitleCharacters": 120,
    "maxWidgetsPerPage": 128
  },
  "logging": { "level": "info", "retentionDays": 7, "maxTotalBytes": 16777216 },
  "launcher": {
    "home": {
      "homePageId": "home",
      "selectedPageId": "home",
      "selectedThemeId": "dikciz-dark",
      "styleDefaults": { "widget": {} },
      "pages": ["home"]
    }
  }
}
```

Legacy top-level `scripts` and `automation` sections (script runtime removed in 0.97.0) are ignored on load and dropped on the next save; on-disk `scripts/` and `automation/` directories are left untouched. Frecency preserves root namespaces and sibling objects under `launcher` that it does not own when it performs a native edit. Version 4 is required; older documents are rejected rather than migrated.

`limits` bounds document size, identifiers, titles, page count, widgets per page, component strings, and HTML renderer resources. The bundled limits are a one MiB configuration, 24 pages, 128 widgets per page, 65,536 text characters, 120-character titles, and 80-character identifiers. `maxHtmlWidgetsPerPage` defaults to eight enabled HTML widgets. Native shortcuts, app groups and provider widgets do not consume that budget. `maxHtmlWidgetDocumentBytes` defaults to 196,608 UTF-8 bytes for the fully generated HTML document, including the widget context Frecency injects at load time. The parser also applies non-configurable upper limits before reading a file.

`logging` controls level, retained days and disk budget. Legacy script-error notification keys are accepted and ignored. See [Logs](#logs).

## Pages and widget files

A page has a stable ID, title, two-axis position, lock state, and widget IDs:

```json
{
  "id": "home",
  "title": "Home",
  "position": { "column": 0, "row": 0 },
  "locked": false,
  "widgets": ["command-deck"]
}
```

Page positions are zero-based in files. Human-facing addresses are one-based: `1H1V` is column one, row one. A widget's complete address combines that page address and widget ID, for example `1H1V-command-deck`. The address changes when a widget moves to another page. Its ID does not.

Long press the empty part of a page rail, past its dots, to create a page. The new page lands at the far end of that rail, never beside the page you are on. Holding the horizontal rail before the dots inserts a new first column and shifts every existing column right; holding it after the dots appends a new last column. The vertical rail does the same at the top and the bottom of the current column. The page is saved and selected immediately, so there is nothing to confirm and nothing to lose by navigating away.

Reorder pages from the page menu under **Move this page**: **Move left**, **Move right**, **Move up**, and **Move down**. Each one exchanges this page's coordinate with the single page already sitting at the neighbouring coordinate. A direction with no page there is shown disabled and changes nothing. A move rewrites only `position`, so page IDs, titles, locks, widgets, `homePageId`, and `selectedPageId` all survive it. A locked page can neither create a page nor be moved.

Every widget has `id`, `type`, `enabled`, `cell`, `locked`, and optional `style`. Visible cards also have `title`. IDs are global and case-insensitively unique across all pages. Native creation makes readable lowercase slugs with a numeric suffix. Widgets never stack. `zIndex` is not a supported widget key, and Frecency rejects a configuration that contains it.

Supported widget types are:

| Type | Purpose |
| --- | --- |
| `html` | A resizable WebView with local HTML, CSS, JavaScript, and state. |
| `app` | One explicit Android activity shortcut. |
| `appGroup` | A native group of up to 32 Android activity components, made by dropping one app tile onto another. |
| `provider` | A native third-party Android AppWidget provider card. |
| `suggestions` | Next-app suggestions, span-aware fit-to-cell grid. Optional `showWhyLabels` (default `true`) and `maxCount` (1 to 8, or absent/`null` for span-derived Auto) cap and label the cells; optional `ranking: "dynamic"` opts this one widget into dynamic Frequent ranking (absent/`null` keeps today's suggestions ranking and is never written; a saved `"dynamic"` is refused by older builds, which do not know the key); optional `layoutMode: "grid"` is the Shape A grid (up to 4 x 3 = 12 cells, `maxCount` 1 to 12, 48dp icons, one-line 12sp labels; absent/`null` is the shipped layout, never written, and a saved `"grid"` is refused by older builds). Before any history, an empty grid widget shows everyday installed apps labelled Suggested, computed for display only and never saved. Long-press the widget background or a cell's **Edit widget** entry to change them. |

Icon-grid widgets share unified density options (0.75.0): `columns` (2 to 8, absent/`null` for auto), `iconSizeDp` (24 to 96, absent/`null` for auto) and `showLabels` (default `true`). Suggestions and app groups persist them as flat widget keys omitted at their defaults, so older configurations load unchanged; app tiles persist `iconSizeDp`/`showLabels` only. HTML widgets keep the same options inside `state.options`, where the widget script reads them as `selfWidget.state.options`. Provider widgets have no icon grid and reject options. Patch them uniformly with `widgetManage` `options` (and resize any widget with `size:{columnSpan?,rowSpan?}`), or use the Columns/Icon size/Show labels controls in each widget's edit dialog; `widgetGet`/`homeGet` report `size` and `options` for every widget.

`text`, `toggle`, `lua` and `scriptDashboard` are not widget types. Create visible controls as HTML widgets. A placed legacy `scriptDashboard` widget is dropped on load so the rest of the layout loads.

### The native page grid

A native page is one fixed viewport. It never gains canvas height, and adding a widget never scrolls the page below an existing widget.

`launcher.home.nativeGrid` describes the grid every page is laid out on:

```json
{ "nativeGrid": { "columns": 8, "rows": 6, "gapDp": 8, "outerPaddingDp": 12 } }
```

`columns` and `rows` accept 1 to 12. `gapDp` and `outerPaddingDp` accept 0 to
64. The bundled default is 8 columns by 6 rows. The record is optional; a
document without it uses that default.

The right and bottom pager rails provide the trailing outer spacing. The page renderer applies `outerPaddingDp` at the left and top without adding it again beside those rails. Widget style margins remain additional spacing. Explicit saved grid dimensions remain unchanged on update.

Every top-level widget owns whole grid cells through one `cell` record:

```json
{ "cell": { "column": 0, "row": 0, "columnSpan": 2, "rowSpan": 1 } }
```

`column` and `row` are zero-based cell indexes. Both spans are cell counts and are at least 1. The rectangle must fit inside the configured grid, and two widgets on one page may never claim the same cell. Rendered pixels are derived from the current viewport at draw time, so the same logical rectangle survives page selection, process recreation, and rotation.

`cell` is the only placement a widget carries. Any other placement key is an unknown key and the strict parser rejects the document.

### Placement failures

Dropping a widget on a cell another widget already holds is not always a failure. The tile under the pointer decides what the drop means:

- two app tiles merge into one `appGroup`, and an app tile dropped on a group joins it;
- two widgets that cover the same number of cells trade places;
- anything else is refused.

Both outcomes are shown while the finger is still down. A merge target swells, and a trade moves both tiles at once, so leaving the cell puts the other widget back before the drop.

Placement reports one of three finite failures. A rejected operation writes nothing to the public tree and emits one bounded diagnostic.

| Code | Meaning |
| --- | --- |
| `page_full` | The page has no free cell for any further item. |
| `grid_collision` | The requested cells are already used. |
| `grid_bounds` | The rectangle leaves the configured grid. |

### Editing the page grid

The grid is editable in **Settings**, under **Page grid**, and through the `gridSet` command and the `frecency_grid_set` tool. One grid applies to every page.

Changing dimensions reflows every page, including locked and unselected pages. Shrinking scales widget edges to the smaller grid, with at least one cell per axis. Full-width and full-height widgets follow the corresponding grid dimension when it grows too. Items are processed in saved order; a collision uses the first free rectangle of the adjusted size. An item with no fitting space is removed from the page. Removing an app shortcut leaves its app installed; removing a widget also removes its scoped state. The new grid and adjusted pages are saved together. Spacing-only changes preserve placements.

While a widget is being moved or resized, the page draws every cell of the grid behind the content. Placement snaps to whole cells, so the guides show where the widget can land. They appear when a move is armed or a resize starts, and they go away when the gesture ends.

Direct configuration replacement remains strict: each widget must carry a valid `cell` record. Use Settings or `gridSet` to reflow an existing layout. Omitting `nativeGrid` uses the bundled grid; it does not make legacy pixel placement valid.

## Native app shortcuts and app drawer

Tap **All Android apps** beside the horizontal page rail, or swipe up on Home. A swipe up from the dock/recents row or the bottom 140 dp opens the drawer unless you mapped swipe-up to something else or to `none`; elsewhere scrollable content scrolls first, a swipe-up mapped to another action runs it, a page below is shown next, and otherwise the drawer opens (see the [gesture map](#gestures-search-providers-and-profiles)). The drawer follows the finger and opens at 30% of the screen or with an upward flick. The keyboard rises when the list opens (`openKeyboard`, on for new installs and switched on once for existing installs with a notice and Undo; turn it off in Settings > Search and predictions and it stays off). By default (**Back and swipe in app list: One press at top**) Back or swipe down at the top of the list closes the drawer in one press even with the keyboard, search text or expanded scopes up; inside an opened category or an active filter, Back and swipe step up through the layers first, and Back mid-scrub cancels the scrub. The **Step through layers** choice restores the layered behaviour everywhere: swipe down or Back puts only the keyboard away first, then clears search text, scopes, category and filter one step at a time. In a short window (landscape, split screen) or with TalkBack touch exploration on, the field is focused without raising it, and a hardware keyboard types straight into it. An opening from MCP, a job or a script never raises it unless that call asked for search. Scrolling the list hides it. Escape follows the same Back behaviour; the predictive-Back peek leans out only when Back will close the drawer. Search is keyboard-aware fuzzy matching over the label: subsequence matches (`gmn` finds Gemini), adjacent-key typos (`Rddt` finds Reddit), transpositions and segment initialisms (`AGV` finds AdGuard VPN) all match, whitespace-separated terms must all match, and soft smart case applies — an auto-capitalized first letter is neutral rather than case-sensitive. Package-name matches are exact-subsequence only and handicapped, and weak matches below the score floor are dropped instead of surfacing as noise. Results rank by match tier and score (exact and prefix names first; consecutive, word-boundary, camelCase and start-of-name matches score highest) with a capped frecency prior, then pins. The same scorer ranks grouped drawer browsing, search-provider app rows and the MCP app catalogue. The bundled Frequent apps widget has no text search (its changed script hash is grandfathered by activation pins, so placed instances need no re-consent tap); Filter is its last grid tile, hold-and-swipe filters, a tap clears, and label space follows the font scale with two lines when they fit. An empty query keeps the alphabetical drawer. Tap a result to launch it. Open its overflow or long press the row to add a shortcut, see Android app info, uninstall or force stop.

Android owns the confirmation for app info and uninstall. Force stop resolves one backend (Shizuku when ready, otherwise Root behind its phone-only Root access gate) with no fall-through, returning `privileged_feature_disabled`/`privileged_grant_suspended` or `root_gate_disabled`/`root_gate_suspended`/`root_unavailable` rather than falling back to the ordinary Frecency app shell.

Adding an app places an `app` tile in the first free grid cell, row-major from the top left. A page with no free cell rejects the request with `page_full` and adds nothing. New shortcuts and widgets finish insertion without an editing outline. Long press an item to choose Move or Resize; the selection outline appears during that explicit edit. A tap anywhere on the tile launches the activity. Hold the tile still until it lifts, then drag it to another free rectangle. The hold follows Android's touch and hold delay. A widget that owns its own content, an HTML document, an Android provider view is dragged from its top `24Dp` instead, because its body needs the touches for itself.

An app tile draws its icon as the largest square the cell allows, measured against the narrower side, with the icon and its label centred in the cell as a pair. Resizing the tile resizes the icon with it.

Home drag drops, swaps and grouping save on a background worker. The item remains at its release position until the atomic write completes. The save reloads the latest configuration and rejects a source or target whose placement changed or became locked during the drag. Group merges also reject changed app contents. A failed save returns the item to its stored position and shows the error. Other configuration fields remain intact. The worker finishes queued writes when its activity is destroyed.

Moving or resizing a widget updates its existing native frame. Compatible HTML documents keep their live DOM, input, scroll position and JavaScript state. A configuration edit replaces only widgets whose content or presentation changed. Changing the grid, theme or shared widget style rebuilds the affected surfaces. Pages remain cached within the existing bounded cache; eviction and activity destruction still release their WebViews. File-watcher reloads read and compare configuration on a worker, and discard a result superseded by a newer Home interaction.

Page selection displays the destination before saving its selection on the worker. Rapid selections coalesce to the latest page. A save failure is logged, shown on Home and followed by a reload of the stored selection. Queued selection writes finish when the activity closes.

Dropping one app tile onto another makes an `appGroup` holding both, in drop order, at the target's cell. The group opens from its Home tile and shows member icons in saved order. Tap a member to launch it or tap outside to close the panel. Android package changes refresh the affected tiles. Hold and drag a member to an empty home cell, or hold and release it for **Move to page** or **Remove**. Moving it out saves the new shortcut and the updated group together. The source stays intact when a drop is cancelled, blocked, or the group is locked. Reducing a group to a single member replaces the group with a plain `app` widget for the survivor under its app label, keeping the cell and the widget ID, so anything addressing that widget keeps working. The configuration format accepts one to 32 unique component strings. Automation can create a populated group in one call with [`addWidget`](automation-control.md#placement-commands). The group's public widget JSON stores its grid cell and ordered member components.

An `app` widget stores one flattened Android `component` and one `displayStyle`:

| `displayStyle` | Appearance |
| --- | --- |
| `iconLabel` | App icon and label. This is the default. |
| `button` | Text button. |
| `buttonIconLabel` | Button with icon and label. |

The native drawer and the `appCatalogue` and `appAction` commands share the same installed-app catalogue and action runtime. Command calls use a flattened component. `addShortcut` needs a selected native page.

## Screen readers, keyboard and mirrored layouts

With TalkBack each Home item is one stop. Tapping it opens the app or folder; everything a finger does by holding or dragging is in the stop's actions menu: App actions, Move widget…, Resize widget…, Move into folder, Move onto page, Folder options, Widget options, and Home menu on the page itself. Buttons, category headers and cards and search rows that can be held offer More options or Category options. After a menu, dialog, sheet, the app list or Settings closes, the focus is back where it was.

A keyboard reaches every control on Home, in the app list and in Settings with Tab, and activates it with Enter. In app search the arrow keys move the mark, Enter opens it, and Escape walks the same layers as Back: keyboard, text, scopes, filter, then close.

In a right-to-left language the app list, menus, folders, Settings and the taskbar mirror, and arrows point the other way. The Home grid keeps your saved columns.

## Native chrome: dock, page indicators and mini-shortcuts

`launcher.chrome` is a convenience configuration namespace beside the strict `launcher.home` object. It is optional; absent fields take the defaults below, unknown keys and values reject the document, and builds before 0.40.0 preserve the object verbatim while rendering their fixed chrome.

```json
"chrome": {
  "dockMode": "recents",
  "dockCount": 8,
  "dockHeightDp": 64,
  "dockShowLabels": false,
  "pageIndicatorMode": "autoHide",
  "chromeShortcuts": [
    { "kind": "action", "action": "appDrawer" },
    { "kind": "action", "action": "assistant" },
    { "kind": "action", "action": "launcherControl" },
    { "kind": "toggle", "toggle": "shizuku" },
    { "kind": "toggle", "toggle": "termux" }
  ]
}
```

`dockMode` controls the native dock row above the bottom chrome. `static` hides it, leaving any dock as ordinary page widgets. `recents` (default) is the taskbar: recently used apps keep their slot while they stay on the bar (a returning app takes its old slot back), the most recent apps are always present, two slots are smart picks, pinned apps anchor the start, and each icon carries a short reason under it (`5m`, `Often`, `Next`, `Pinned`); `dockShowReasons` (default `true`, omitted when default, Settings > Gestures and taskbar) hides that line and its spoken reason when `false` without changing slot order or the changed-slot tap guard, and a saved `false` is refused by older builds, which do not know the key; slots past the visible width scroll as overflow (extra pins, then frequent order). Without Usage access the taskbar runs on launches from Frecency itself. An empty taskbar says so: without Usage access it offers to open Android's usage access screen, with it it reads `Apps you use will appear here`. The other modes are unchanged and are the rollback: `frecency` ranks by the configurable frecency model below (pins first, then decayed launch/search/notification counts, recency and foreground minutes over the configured window), and `predictive` (0.72.0) reserves exactly one slot for the most-recent app (home -> back; a second recency slot only on an extremely strong alternation signal — runner-up resumed within 30 minutes, within 10 minutes of the most-recent app, with repeated or sustained use behind it), then puts next-app suggestions next — the same confidence-gated suggestion engine as the Suggested next apps widget, computed even when no such widget is placed — and fills the remaining `dockCount` slots from the frecency ranking. It is not a recents list: recency beyond the reserved slot(s) earns nothing. Predictive mode has no stability state and no separate variable slot, so the row apart from the reserved slot may reorder on a refresh; with `suggestionsEnabled` off the non-reserved slots are a plain frecency fill. The frecency data projection behind the Frequent apps widget (fields version 2, 0.75.0) returns the whole launchable pool in frecency order with each app's first effective category title as `category` (0.78.0 first-class categories, implicit from enabled app groups until materialised; null when ungrouped) and a `dock` flag for packages in the predictive dock row; the widget hides dock apps only in its unfiltered view, so the swipe filter can still find them, and a tall widget weakly groups by category in one frecency-first flow, with slim vertical divider rails between clusters instead of category sections. That grouping applies to the unfiltered view and to the swipe/gesture semantic filter; there is no text search in the widget, and clearing the filter restores the grouped flow. Hidden and excluded apps never reach the dock in any dynamic mode, and dont-learn apps never reach the predictive row from either source. The dynamic modes need Android Usage access for their ranking, exclude Frecency itself, and are native first-party UI: usage data is never exposed to HTML widgets or custom apps. The mode is also selectable on-phone under Settings > Gestures and taskbar; the picker shows the effective mode and, when the active profile overrides `dockMode`, labels the override and writes the choice through to that profile; the `chromeShortcuts` mini-shortcut/toggle row below the dock stays separate and configurable in every mode. The default is `recents` by owner choice, so recent apps are visible to anyone who can see the Home screen. Automation surfaces do not repeat that exposure: dock entries use opaque slot IDs (`launcher:dock:<slot>`), semantic and accessibility snapshot labels are redacted, screenshot dock pixels are masked, and dock long-press — including any long-dwell gesture over the row, whatever its kind — is denied unless the actor also holds usage authority (see [automation control](automation-control.md)). Tap a dock entry to resume the app; long-press opens its app actions; swipe up from the row opens the drawer (with search focused) instead of paging. `dockCount` is 1 to 16 (default 8); the row scrolls horizontally past the screen width instead of shrinking targets. `dockHeightDp` is the row height, 48 to 96, default 64; icons match the frequent-apps grid (48dp at the default height) with no pill background. `dockShowLabels` (default false, persisted only when true) shows text labels in the chrome shortcut row below the dock; it does not control the taskbar reason line — `dockShowReasons` does. `notificationDots` (default false, persisted only when true, Settings > Home and grid > Notification dots) puts a dot on apps that have a notification; it needs Android notification access and gives automation nothing (see [notification dots](accessibility-notifications.md#notification-dots)), and a saved `true` is refused by older builds. Existing static dock widgets are not removed automatically; delete them or set `dockMode` to `static` to avoid two dock rows.

`pageIndicatorMode` controls both page rails identically; a rail is present only when its axis has at least two pages, so a vertical-only home shows only the vertical rail and adding a horizontal page brings the horizontal rail back. `auto` is the full 48dp in-layout rail, `compact` is a 24dp in-layout rail with smaller dots, `overlay` floats the compact rails over the page canvas taking no layout space, `autoHide` (default) floats them the same way and fades them out shortly after each page change, and `hidden` removes them. Page creation stays reachable from the launcher control sheet in every mode.

`chromeShortcuts` replaces the bottom mini-shortcut row with 0 to 8 ordered entries. Each entry is `{ "kind": "app", "component": "package/.Activity", "label": "optional" }` or `{ "kind": "action", "action": "appDrawer|pageSearch|assistant|launcherControl", "label": "optional" }`. Toggle entries are `{ "kind": "toggle", "toggle": "mcp|tsnet|accessibilityGate|notificationGate|doNotDisturb|flashlight|safeMode|shizuku|termux|tasker|connectivityCheck", "label": "optional" }`; the `tasker` tile (0.98.0) is picker-only and is not seeded into existing layouts or the defaults above. The `connectivityCheck` tile is likewise picker-only: it flips the captive-portal connectivity-check endpoints between the China (google.cn) profile and rest-of-world (delete-to-stock) through the Shizuku shell route (read-only until that route is ready; long-press shows the full Settings.Global read-back), and a flip applies on the next network reconnect. An empty list hides the row; restore it through `chromeSet` or by editing this file. The row is hidden in safe mode regardless. One exception: empty `chromeShortcuts` together with `pageIndicatorMode: "hidden"` would leave no touch path to the drawer, page creation or settings, so that combination renders a single launcher-control pill anyway. The file is not rewritten; add a shortcut or unhide the indicators to render exactly as configured. The drawer swipe-up gesture works regardless of chrome visibility.

`rememberLastPage` is the home-return page mode, also in Settings > Gestures and taskbar > Home return: `true` (default, **Original page**) returns Home to the page you left; `false` (**Chosen page**) reselects the page marked as home (change which page that is from the page menu, Set as home). The default is omitted from the saved file, so downgrade is unaffected unless you opt into Chosen page. Every Home return also hides and resets the app drawer and clears the Frequent widget filter. Installing, updating or uninstalling an app refreshes the drawer, dock, Frequent, suggestions and categories lists immediately; an uninstalled app leaves every list at once instead of waiting for the next idle reorder.

Edit it here or through the `chromeGet`/`chromeSet` commands (MCP `frecency_chrome_get`/`frecency_chrome_set`); see [automation control](automation-control.md). `chromeGet` returns configuration plus `usageAccessAvailable`, never the dock app list.

## Frecency model and hide list

`launcher.frecency` is an optional namespace beside `launcher.chrome`, with the same strictness: absent fields take defaults, unknown keys and out-of-range values reject the document, and builds before 0.43.0 preserve the object verbatim while ignoring it (hidden apps reappear in their drawer on downgrade).

```json
"frecency": {
  "version": 1,
  "weights": { "frequency": 1.0, "recency": 1.0, "foreground": 0.5, "search": 0.5, "notification": 0.0 },
  "halfLifeDays": 7.0,
  "windowDays": 28,
  "pins": ["com.example.pinned/.MainActivity"],
  "boosts": { "com.example.boosted": 2.0 },
  "exclusions": ["com.example.neverindock"],
  "hidden": ["com.example.secret"]
}
```

Weights are 0 to 10, `halfLifeDays` 0.25 to 90, `windowDays` 1 to 90, boosts 0 to 10 per package, pins at most 64 (flattened components or bare packages, always first in list order), exclusions and hidden at most 512 packages each; duplicates reject. Preset (`balanced`, `stable`, `reactive`, `project`), launch/foreground/recency/search-selection weights, `halfLifeDays`, `windowDays`, `hysteresisMargin` (0 to 2, or preset default), `churnBudgetPerDay` (0 to 32, or preset default), the ranking freeze window (`freezeStartedAtEpochMilliseconds`, `freezeUntilEpochMilliseconds`, `freezeLabel`), and **Reset ranking to defaults** can also be edited on the phone under **Settings > Search and predictions > Ranking** using the same codec bounds and undo journal as `frecencyUpdate`. The score is `(frequency*log1p(decayedLaunches) + recency*0.5^(daysSinceLastUsed/halfLife) + foreground*log1p(foregroundMinutes) + search*log1p(decayedSearchSelections) + notification*log1p(decayedNotifications)) * boost`, where per-day counts decay with the half-life. Launch counts derive from activity-resumed usage events, foreground and last-used from aggregate usage stats (both need Usage access; without it the order is pins, boosts, then label). Search selections (drawer search launches) and notification posts accumulate as private per-day counters — package and day only, never query text or notification content; the notification signal stays empty in builds that declare no notification listener, and posts are counted only while the phone's notification access for automation is on (with Power mode on) and the app is not `hidden` in the notification policy.

`exclusions` never appear on the frequent surface (dock). `hidden` apps leave the drawer, drawer search, command sheet, dock, chrome mini-shortcut row, group previews, the app/intent catalogues and state snapshots. Hide is presentation, not access control: an explicit component launch still works and already-placed widgets remain. Unhide from Settings > Apps > Hidden apps, or edit here / through `frecencyUpdate` (MCP `frecency_frecency_update`); per-app rules (`pins`, `tempPins` with expiry and optional tray, `demotions`, `boosts`, `exclusions`, `dontLearn`, `aliases`, `tags`, `notes`) as well as `smartGroups` and `savedSearches` can also be edited on the phone under **Settings > Search and predictions > App rules** (and from **What Frecency learned**) using the same codec bounds and undo journal as `frecencyUpdate`, with hidden apps shown only behind the existing Hidden apps reveal and never counted before it, and setting `dontLearn` immediately pruning graph and query memory. `frecencyGet` returns the effective model plus signal availability, and `frecencyExplain` breaks every score down per app. Drawer and catalogue search rank by keyboard-aware fuzzy tier and score (with a capped frecency prior) before pins, so a frequent scattered match never buries an exact name.

Entries made on the phone name one copy of an app. Under `hidden`, `archived`, `demotions` and `dontLearn` the personal copy is `package#u0`; a work copy is `package/activity#u<number>`, also under `pins`. A bare package name still applies to both copies. Versions before 0.115.0 refuse a configuration with a `#u` entry under `hidden` or `archived`, and set the ranking choices aside when one is under `pins`, `demotions` or `dontLearn`.

Tranche D fields (0.58.0, omitted when default/empty): `chargingContext`, `bluetoothContext`, `calendarChip`, `unlockPageAutoSelect` + `unlockPageRules` (`{pageId, hourStart, hourEnd, charging?, priority?}`) are opt-in and default off; `negativeSignals`, `coldStartGrace`, `seasonalReactivation`, `providerConditionalRanking` and `catalogAliasesEnabled` (Tier 2.5 static catalog aliases in app search, below exact, prefix, user-alias, and strong literal fuzzy matches (above weak scattered literal matches). Setting catalogAliasesEnabled = false disables catalog alias admission while preserving base literal ranking; Settings > Search and predictions > Everyday words for apps (experimental)) and `newInstallBoostEnabled` (a freshly installed app is easier to find in search for its first hours and can take the last cell of a dynamic Frequent widget; `false` disables both, Settings > Search and predictions > Boost new installs) default on. Both are omitted from the saved file at their default; a saved `false` for `newInstallBoostEnabled` is refused by older builds, which do not know the key. App-graph learning (AG-W, all default off and omitted from the saved file while off; a saved `true` is refused by older builds): `graphSearchEnabled` learns which apps follow each other from the launcher's own starts (automation starts are never learned and end the session) and uses it in drawer search; `queryPriorEnabled` remembers search picks per typed prefix, hashed under a Keystore-wrapped key, only on this phone and never in a backup (turning it off deletes the memory and its key); `graphSurfacesEnabled` uses the graph follow signal in the taskbar and dynamic Frequent instead of today's pair-follow lift. The graph is included in backups with usage history; turning both graph switches off deletes it, turning either graph switch back on rebuilds it from launch history (a start that cannot be learned ends the session in replay, so no link is invented across it; don't-learn, frozen and automation starts are absent from the history, so replay can still link across one of those), and a graph built by an older build is rebuilt once from that history. `freezeStartedAtEpochMilliseconds` + `freezeUntilEpochMilliseconds` (+ `freezeLabel`) freeze learning and decay for travel/projects. `tags` maps package to single-word tags, `notes` package to a searchable note, `smartGroups`/`savedSearches` are `{name, query}` lists using the search grammar (`a: g: s: > c: f: e: ?`, `-exclude`, `"exact"`, `in:group`, `tag:name`). A `frecencyUpdate` patch with `"simulate": true` returns the proposed diff, a proposal ID and rank movement without saving. Calendar search needs the `calendar` provider added explicitly plus calendar enrolment; the next-event chip needs `calendarChip` plus the same enrolment.

## Gestures, search providers and profiles

Optional `launcher.*` namespaces, same strictness as chrome/frecency: unknown keys and out-of-range values reject the document. A legacy `launcher.contextModes` namespace (context modes removed in 0.53) is preserved inertly and never parsed or applied.

`launcher.gestures` maps gesture names to actions; absent means swipe-up opens the drawer and everything else is unmapped. The gesture map: canvas swipes page — horizontal changes column, vertical changes row — whenever a neighbour page exists that way; swipe-up follows its own order, first match: (1) from the dock/recents row or the bottom 140dp it opens the drawer, unless `swipeUp` is mapped to another action, which runs there, or to `none`, which does nothing there; (2) content under the finger that can still scroll up scrolls (a widget's edge strip still pages); (3) a `swipeUp` mapping other than `openDrawer` runs (`openDrawer` counts here only with `edgeOnly: false`); (4) a page below is shown; (5) otherwise the drawer opens, unless `swipeUp` is mapped to `none`. Above the bottom band, agent cards and chrome keep their own touches, and no gesture starts in a bundled widget's declared gesture region. No gesture fires over keyguard, the drawer, a dialog, safe mode or widget editing. For the other gestures, widgets own their touches and `edgeOnly` (default true) makes a mapped swipe yield to canvas paging and fire only where paging cannot; `edgeOnly: false` is the explicit takeover of that swipe from paging. A `toggleDnd` mapping in this file (or a profile override) is inert until the exact mapping is pinned by a DND-authorized command save (owner or explicit `command.dndSet`); direct file edits never pin. Actions may also be `notifications`, `quickSettings`, `recentApps`, `lockScreen` or `homeMenu`; none is assigned by default, and they are written only when chosen. An older launcher does not read a configuration that uses one of these five.

```json
"gestures": {
  "version": 1,
  "mappings": {
    "doubleTapEmpty": { "kind": "openSearch" },
    "swipeLeft": { "kind": "selectPage", "pageId": "work", "edgeOnly": true },
    "longPressEmpty": { "kind": "toggleDnd" }
  }
}
```

`launcher.searchProviders` is the ordered provider registry only. Custom actions, file roots and the web template are private security-policy state in `filesDir/control/search-providers.json` and never appear in this document; a config-file edit cannot create them, and writing them through `searchProvidersUpdate` needs search-execute authority on top of update (see automation control). Custom actions are a closed VIEW/DIAL/SENDTO allowlist with shape-checked data; file roots are stored canonicalized with app-private/system roots rejected.

```json
"searchProviders": {
  "version": 1,
  "providers": [
    { "id": "apps", "kind": "apps", "enabled": true },
    { "id": "settings", "kind": "settings", "enabled": true },
    { "id": "actions", "kind": "actions", "enabled": true },
    { "id": "web", "kind": "web", "enabled": true },
    { "id": "contacts", "kind": "contacts", "enabled": false },
    { "id": "files", "kind": "files", "enabled": false }
  ]
}
```

`launcher.appNames` holds your own app names (PL-2.5): a map from serialized target key (`pkg/cls` for the personal copy, `pkg/cls#u<serial>` for a work copy) to a name of at most 40 characters, at most 512 entries. Absent or empty means original names everywhere; search finds both the own name and the original. Own names are included in backups and left out when a layout is shared, because names can be private. Read and written through the whole-document config commands (`frecency_config_get` / `frecency_config_replace`); there is no separate app-names tool.

`launcher.appearance` also holds the PL-3 icon and name options, each written only when changed from its default: `iconSize` (`small` 40dp, `standard` 48dp default, `large` 56dp), `iconShape` (`system` default, `circle`, `roundedSquare`, `square`), `themedIcons` (tinted monochrome icons where the app provides one, default off) and `labelLines` (app name lines, 2 default, 1 restores one line). They are read and written through `appearanceGet`/`appearanceSet` with `scope: mode` and through the whole-document config commands.

`launcher.drawer` holds the PL-4 app list options, each written only when changed from its default (an untouched configuration omits the namespace so it stays byte-identical): `layout` (`grid` default, or `list`), `openKeyboard` (raise keyboard after the app list opens; written `true` by the fresh starter and the one-time smart-defaults change, absent reads as `false` for older documents; the Home search bar and `openSearch` always focus search), `showSuggestions` (Suggested as the scrollable first browse row, default `false`) and `searchHidden` (find explicitly hidden apps by exact full-name search only, never in browse, default `false`). Read and written through `appearanceGet`/`appearanceSet` with `scope: drawer`, through Settings > Search and predictions, and through the whole-document config commands (`frecency_config_get` / `frecency_config_replace`).

`launcher.drawerNavigation` holds the Back/swipe choice in its own strict sibling namespace (`{"version": 1, "backBehavior": "one_press" | "layered"}`), because `launcher.drawer` keeps the exact shape older builds accept; builds up to 0.118 copy the sibling verbatim and ignore it. Absent means `one_press` (the default) and the namespace is omitted; choosing **One press at top** in Settings writes it explicitly. Through `appearanceGet`/`appearanceSet` `scope: drawer` it is `document.backBehavior` (present only when explicitly chosen; `effective.backBehavior` always shows what applies): a missing key preserves it, `null` clears it back to unset, and any other value refuses the whole request. `clear: true` resets the drawer options and `backBehavior` together, keeps `organization`, and cannot be combined with a `document`. A full backup and a shared layout both carry it (it is only an enum preference); a shared layout from an older build without it imports as the one-press default.

Which namespaces are frozen, which siblings each release added, and what upgrade, undo, restore and downgrade preserve is frozen in [schema compatibility](schema-compatibility.md).

`launcher.smartDefaults` is the one-time smart-features record: `{version, state, notice, changes}`, where `state` is `applied`, `offer` or `declined`, `notice` is `pending` or `done`, and `changes` holds the previous values while a notice is pending. New and reset configurations write it applied with the notice done. An existing configuration without it is migrated once after the first Home frame (keyboard, graph search and surfaces, query memory, charging and Bluetooth context, calendar chip, everyday-word search, dynamic Frequent ranking if unset, smart in-category sort if unset, and automatic categorising if unset with at least two categories), with a notice card and targeted Undo; graph and query recording are held until the card has been shown. If the record is missing but this phone has seen one before — an old backup restored, for example — nothing changes and an offer card asks first. Whole-document writes, journal undo and last-good recovery keep the current record and ignore one in the incoming document. A full backup keeps its own record with the notice done; an unstamped backup gets the offer; shared layouts never carry it. Older builds keep the namespace unchanged. Settings > Search and predictions > Turn on all smart features applies the full set (including the default-on ranking switches, smart category order and, with at least two categories, grouped browsing) after a confirmation, with Undo. It never changes the grouping axis, drawer suggestions, hidden-app search, notification dots, providers, bridges or privileged gates.

`launcher.categoryOrganization` holds how your categories organize the app list, in its own namespace so that `launcher.drawer` and `launcher.categories` keep the shape older builds accept. It is written only when something differs from the default:

```json
"categoryOrganization": {
  "version": 1,
  "drawerBrowseMode": "grouped",
  "pinnedMemberships": [
    { "categoryId": "travel", "component": "com.example/.Main" }
  ],
  "dismissedSuggestions": []
}
```

`drawerBrowseMode` is `grouped` or `alphabetical`. Absent means `alphabetical`, so an existing installation keeps its A–Z list until you change it; a new or reset configuration starts as `grouped`, or `alphabetical` when the introduction chose **No categories**. Grouped browsing appears once at least two categories hold an installed app, and the list is A–Z below that. `pinnedMemberships` and `dismissedSuggestions` are lists of at most 512 `{categoryId, component}` pairs each. A pin records a membership you decided yourself (adding an app in the UI or through `categoryManage` `assign`/`create`, or applying a reviewed suggestion); the on-device category classifier never proposes changing a pinned membership, and **Unpin / Allow suggestions** in an app's **Add to category** sheet releases it. Removing an app by hand (`categoryManage` `unassign`, or moving it to Ungrouped) removes the pin and records a negative pin in `launcher.drawerOrganization.excludedMemberships` (below), so auto-organisation never re-adds what you removed; adding it back by hand clears the negative pin. Pins and negative pins are copy-level: a work copy (`pkg/cls#u<serial>`) and the personal copy are decided separately, and a decision recorded under a stale activity still holds for that copy. Deleting a category drops both its pins and its negative pins. A dismissed pair is a suggestion you unchecked in **Review suggestions**; **Settings > Apps > Categories** can reset dismissed suggestions. Suggestions in the review sheet are suggest-only: nothing is written until you apply checked rows, opened from the **Suggest** pill on the grouped list's **Ungrouped** header, which shows while ungrouped apps still need a decision (a dismissed suggestion does not bring it back). Apps the classifier abstains on are listed there too, under **No confident suggestion**, for manual filing through the category picker; dismissing the sheet dismisses only unticked suggestions. The on-device classifier uses, in this evidence order, a bundled popular-app table, Android manifest roles and categories, a bundled known-apps table of 2,609 labelled packages the popular table lacks, a bundled embedding student (a small model distilled from MiniLM, reading only the label and package name; suggest-only, and below the encryption-name rule below so it never calls such an app Finance; **Suggest similar apps** under **Settings**, **Apps** turns it off, and it is on by default), a bundled keyword model over the package name, label, description and your own notes and tags, same-developer and app-graph links (the graph only while graph search or graph surfaces are on), and similarity to your existing categories. Two guards bound the keyword model. Permissions and the icon may strengthen a guess but never choose it: a model hit only counts when the text alone (package, label, description, your notes) already points at the same category. And an app whose name says encryption (PGP, GPG, OpenKeychain, KeePass, authenticator and the like) is never suggested for Finance by the model, by NFC host-card emulation, or by similarity to your existing categories; it is suggested for Security & Privacy instead, for your review, unless an explicit Android role or category says otherwise, or the known-apps table labels it: a known-apps Finance label for an encryption-named app is vetoed into that Security & Privacy suggestion, while a known-apps label in any other category stands and files like any other known answer. Only the bundled popular-app table may still call such an app Finance. Both tables are keyed by package name with no certificate check, so a spoofed package name could inherit a known app's category; the harm is a wrong folder, and a category is never a trust signal. It runs offline, needs no new permission, and leaves hidden, archived and don't-learn apps out. Each suggestion carries an evidence tier; the score and confidence automation sees are ordinal encodings of that tier only, not probabilities or calibrated confidence. When `launcher.drawerOrganization.autoCategorizeNewApps` is `true`, a newly installed personal-profile app is also filed by itself, but only on the four strongest tiers (popular-app table, manifest role confirmed by the keyword model, explicit manifest role, or the known-apps table while `launcher.knownApps.autoFile` is on, which is the default), and one undo reverts it. Turning **File known apps** off under **Settings**, **Apps** makes known-apps answers suggestions only, on every automatic path; apps already filed stay filed until you move them or apply a grouping change, whose preview counts them moving to Ungrouped. With no taxonomy chosen it only joins an existing category, and with axis `none` nothing is filed. Unknown keys, unknown values and duplicate pairs quarantine the namespace and leave the list A–Z. Change the mode with **View style** in the app list overflow menu, under **Settings** in **Search and predictions**, or through the whole-document config commands. A full backup keeps the namespace; a shared layout keeps only `drawerBrowseMode`. Build 0.115.0 keeps the namespace verbatim and ignores it. Which sections are collapsed is device state and is not part of the configuration or of backups.

`launcher.drawerOrganization` holds the drawer-organisation settings newer than 0.116.0, in a sibling namespace because `launcher.categoryOrganization` keeps the exact shape 0.116.0 accepts (that build rejects unknown keys inside it, while both 0.115.0 and 0.116.0 copy an unknown sibling verbatim and ignore it). It is written only when something differs from the default:

```json
"drawerOrganization": {
  "version": 1,
  "categoryPresentation": "sections",
  "taxonomyAxis": "purpose",
  "autoCategorizeNewApps": false,
  "sectionCollapseMode": "remember",
  "withinCategorySort": "alphabetical",
  "categoryOrder": "custom",
  "gestureFilterMode": "filter",
  "excludedMemberships": [
    { "categoryId": "travel", "component": "com.example/.Main" }
  ]
}
```

Every field is optional and absent means the existing-install behaviour, so an upgrade never reshuffles your list by itself: `categoryPresentation` (`sections` or `items`) defaults to `sections`, `taxonomyAxis` (`purpose`, `life_context`, `activity_mode` or `none`) defaults to absent (no taxonomy chosen; your categories stay as they are), `autoCategorizeNewApps` defaults to `false`, `sectionCollapseMode` (`remember`, `one_row` or `collapsed`) defaults to `remember`, `withinCategorySort` (`smart`, `alphabetical`, `recent` or `installed`) defaults to `alphabetical`, `categoryOrder` (`smart`, `custom`, `alphabetical` or `count`) defaults to `custom`, and `gestureFilterMode` (`filter` or `jump`) defaults to `filter`. A new or reset configuration is the exception: it writes `taxonomyAxis` `purpose` (or the introduction's choice), `autoCategorizeNewApps` `true` (`false` with `none`), `categoryPresentation` `sections`, `sectionCollapseMode` `remember`, `withinCategorySort` `smart`, `categoryOrder` `smart` and `gestureFilterMode` `filter`. After it first loads, while it still has no category, the apps the classifier is sure about are filed once and saved as a second change by the system actor `freshOrganize`, so after `frecency_config_reset` read the configuration again before you replace it. `excludedMemberships` is the negative-pin list described above, at most 512 `{categoryId, component}` pairs. Unknown keys, unknown values and duplicate copies quarantine only this namespace and leave the rest of the configuration loading. `taxonomyAxis` and `autoCategorizeNewApps` are **Category grouping** and **Group new apps** under **Settings**, **Apps**; choosing a grouping there also refiles the categories after a preview. `withinCategorySort` orders apps inside each section (and the flat list): `smart` is pins first, then frecency lifted by context and, only while graph surfaces are on, graph affinity, plus a new-install term, frozen for the opening so nothing moves under your finger; `recent` is last launch from Frecency's own launch log, `installed` is first-install time, and unknown times sort last. `categoryOrder` orders the categories: `smart` is the top three members' smart scores plus half the best member's predictive lift, with Work and then Ungrouped always anchored at the end; `count` is most apps first. Both tie-break A-Z, so a cold start with no usage yet is simply alphabetical. `categoryPresentation`, `sectionCollapseMode`, `withinCategorySort`, `categoryOrder` and `gestureFilterMode` are rows under **Settings**, **Search and predictions**, and the presentation and sorts are also in the app list overflow menu, where a choice applies at once; a Settings choice applies on the next opening. The whole-document config commands (`frecency_config_get` / `frecency_config_replace`) write any of them too, and write `taxonomyAxis` without refiling anything. A full backup keeps the namespace; a shared layout keeps only the structural fields (presentation, taxonomy axis, collapse mode, sorts, order and gesture mode) and never `excludedMemberships` or `autoCategorizeNewApps`.

`launcher.knownApps` holds the known-apps filing switch in its own strict sibling namespace (`{"version": 1, "autoFile": true | false}`), because `launcher.drawerOrganization` is a frozen shape older builds quarantine on unknown keys; builds up to 0.119.1 copy the sibling verbatim and ignore it, so the choice survives a downgrade and applies again on upgrade. Absent means on (the smart default) and the namespace is omitted; it is written only when you change **File known apps** under **Settings**, **Apps**. A full backup keeps it; a shared layout never carries it and restoring one keeps your own setting.

`launcher.embeddingStudent` holds the similar-name suggestion switch the same way (`{"version": 1, "suggestions": true | false}`): absent means on and the namespace is omitted; it is written only when you change **Suggest similar apps** under **Settings**, **Apps**. Older builds copy the sibling verbatim and ignore it. A full backup keeps it; a shared layout never carries it and restoring one keeps your own setting. The student only suggests; this switch never gates automatic filing.

Automation changes the drawer layout without touching where apps are filed: `appearanceGet` and `appearanceSet` with `scope: drawer` carry an inner `organization` object with exactly six keys, `browseMode` (from `launcher.categoryOrganization.drawerBrowseMode`), `categoryPresentation`, `sectionCollapseMode`, `withinCategorySort`, `categoryOrder` and `gestureFilterMode`, with the values listed above. A read gives `document.organization` as stored, `null` meaning never chosen, and `effective.organization` as what applies; it returns no counts, names, pins or exclusions. In a write a missing key is unchanged, `null` makes it never chosen again, and any other key or value (`taxonomyAxis` and `autoCategorizeNewApps` included) refuses the whole request, so nothing is applied. `clear: true` resets the `launcher.drawer` options and `backBehavior`, keeps `organization`, and cannot be combined with a `document`. Both namespaces are saved as one change with one undo entry, and memberships, pins, exclusions and the category list are not rewritten. A `sequence` step cannot carry `appearanceSet`, and HTML widgets cannot call it.

```json
{
  "scope": "drawer",
  "document": {
    "organization": { "browseMode": "grouped", "categoryOrder": null }
  }
}
```

The native categories widget was removed. A placed `"type": "categories"` widget in an older configuration, backup or whole-document replace migrates on load: the widget is dropped (its page stays), its raw JSON is archived to private `migrations/removed-categories-widgets/` storage that is never backed up or exported, and `launcher.categories` is preserved verbatim. When an enabled widget migrated and no `drawerBrowseMode` was chosen, grouped browsing turns on; a chosen mode and a disabled widget change nothing. While a configuration is quarantined the widget drops in memory only and nothing is archived or auto-saved on load; the next save that would prune its raw file archives it first. Backup preview and restore and `frecency_config_replace` / `frecency_config_seed` report the count as `migratedCategoriesWidgets`; preview writes no archive. Automation can no longer place one: `frecency_add_widget` and layout `widgetAdd` with `widgetType: categories` fail with the migration message, and `frecency_widget_manage` no longer accepts `topCount` or `showSearch`.

`launcher.profiles` holds named views over the shared page set. Absent means one implicit all-pages `default` profile. Pages in no profile are reported as unassigned, not silently dropped; explicit page selection to a profile-hidden page still renders it.

```json
"profiles": {
  "version": 1,
  "activeProfileId": "focus",
  "profiles": [
    { "id": "all", "title": "All", "pageIds": ["home", "work"],
      "homePageId": "home", "selectedPageId": "home" },
    { "id": "focus", "title": "Focus", "pageIds": ["work"],
      "homePageId": "work", "selectedPageId": "work", "themeId": "dark" }
  ]
}
```


Edit these through the T4 commands (see [automation control](automation-control.md)); direct file edits are validated the same way on load.

## HTML widgets

The assembled HTML widget record returned by `configGet` is a normal, resizable home widget:

```json
{
  "id": "device-card",
  "type": "html",
  "title": "Device card",
  "html": "<main><output id=\"status\">Loading</output></main>",
  "css": "main { padding: 16px; color: white; }",
  "javascript": "window.addEventListener('frecency-ready', () => {});",
  "state": { "status": "ready" },
  "heightMode": "content",
  "enabled": true,
  "cell": { "column": 0, "row": 0, "columnSpan": 2, "rowSpan": 2 }
}
```

Widgets show no title chrome by default. An HTML widget may set `"showTitle": true` for a small native title label above its content; toggling it does not deactivate the widget. `heightMode` is `fixed` when omitted. `content` fits the rendered document inside the widget's assigned row span without expanding its cells or the page. Long press the move handle, content or background for the same whole-widget edit, appearance, resize, fit-content, lock and delete actions. Edit exposes HTML, CSS, JavaScript and JSON state together. HTML elements and `data-*` attributes are document content, not native preset objects. Page and widget locks protect editing. Frecency consumes long presses so the WebView does not start browser text selection or browser controls.

HTML widgets hide native and CSS scrollbars, including those in nested scroll containers. Touch, keyboard and programmatic scrolling still work. In **Appearance**, set **Border / Widths / All sides** to `0` to remove the native outline (`style.border.widths.all: 0`). Set individual side widths to `0` too if the widget or theme supplies them; individual widths take precedence over `all`. Borders drawn by the HTML itself are controlled by its CSS.

The native WebView viewport is clipped to the widget frame even when document CSS overflows. During resize, Frecency draws the native outline and handles over the WebView, so the frame stays visible and remains the resize boundary.

The public widget descriptor `<widget-id>.json` stores source and layout. Wrapper `state` is stored separately in `<widget-id>/state.json`. Card `itemStates` are split into `<widget-id>/items/<instance-id>/state.json`, under that widget's page directory. `configGet` and `widgetGet` assemble those values into the same record. Legacy state embedded in a widget descriptor migrates after the complete configuration passes validation.

JSON state patches preserve null values in objects and arrays; null does not remove a key.

State changes do not reload the WebView. The document receives `frecency-state`, and `selfWidget.state` becomes the full replacement state. Update only the DOM nodes that changed.

The native editor is a source editor, not an HTML preview. Its labeled `HTML`, `CSS`, and `JavaScript` fields use code text and a boxed editor frame. They show literal source, including tags, comments, and entities. For example, a divider is shown as `<hr class="dikciz-block dikciz-block-divider" />`, not as a rendered rule. Opening **Edit HTML widget** always reads the current saved widget record, including source changed after the long-press menu opened.

HTML packages are reusable starters under `widget-library/<package-id>/`. A package has strict metadata in `widget.json`, `index.html`, and optional `style.css` and `script.js`. `widget.json` is at version 2 and declares a `span` with `columnSpan` and `rowSpan` instead of a pixel `size`. The Frecency category lists packages directly with searchable titles and descriptions. Selecting one opens its preview; Load copies its source into a new sibling widget placed on the grid. Empty HTML widget inserts a blank document without a library submenu. The bundled data widgets (`agenda`, `contacts-quick`,
`frecency-apps`, `device-status`, `clock-alarm`,
`notifications-important`, and `weather`) are ordinary
packages: placing one grants it no data access. Each renders
only a plain-language hint
until the owner consents that exact placed address (bound to
its source hash) for the projection kind in Settings >
Automation > Data surface; editing the source suspends the
consent and a copied widget inherits none. See
[Data surface](data-surface.md). Choosing a package never edits an existing widget's source. On upgrade, placed widgets and library copies whose source is an unedited shipped bundled version refresh from the APK assets (placement, title, state and subscriptions preserved; consent carries over while projection fields are unchanged); owner-edited source is never overwritten — duplicate a bundled widget to customise it. Save an edited widget to make or replace a package. Frecency stages and validates a complete replacement before it publishes it. If a save is interrupted, the next library read either completes a valid retained stage or restores the last valid package. The picker never shows a partial package.

### Complete WebView templates

The library contains whole documents: `agenda`, `clock-alarm`, `contacts-quick`, `device-status`, `frecency-apps`, `notifications-important`, `weather`, `home-dashboard`, `command-deck`, `quick-apps`, `quick-note` and `muse-status`. Each placed widget owns its full HTML, CSS, JavaScript and state. Library source is copied at insertion; there are no native card preset objects or fragment picker. Ordinary DOM sections remain programmable through the document's own JavaScript.

The device and system templates draw a battery ring, RAM/storage bars, bounded process CPU history and per-core tiles from `deviceState`. Process CPU uses the available-processor capacity scale. System/per-core load and clock frequencies appear only where Android exposes them; protected values stay unknown and cannot be unlocked by a runtime permission. Effects respect reduced motion and visibility. Sensor inventory lists hardware, not live readings. The market template uses explicit Coinbase and GDELT requests and retains dated results in its widget state. See [starter templates](starter-home.md#bundled-widget-catalog) for sources and refresh behavior.

Frecency seeds a bundled package when that package ID has no public directory yet, and on upgrade overwrites a library copy whose source is an unedited shipped bundled version (manifest included). A user-edited starter remains the user's version: its source hash matches no shipped version, so it is never overwritten. Retired bundled packages (`most-used-apps`, `app-launcher`, `brightness`, retired in 0.104.0) are no longer seeded; already-seeded copies in shared storage are never deleted, keep listing in the picker, and already-placed copies stay grandfathered and untouched by refresh.

The JavaScript bridge and event model are documented in [Automation control](automation-control.md#html-widget-javascript).

Each placed HTML widget and package preview loads from its own hashed `https://w<hash>.invalid` origin, so IndexedDB, Cache Storage and BroadcastChannel are isolated per instance; cookies are refused and DOM storage stays off. Documented state is the config `state`/`itemStates` and instance files below. Data a widget stored in the pre-0.40.0 shared origin's IndexedDB or Cache Storage is orphaned, not migrated.

## Legacy scripts and automation (removed in 0.97.0)

The built-in Lua/JavaScript background script runtime was removed in 0.97.0. HTML widgets subscribe to events through their `eventSubscriptions` field and receive them only while rendered; background automation belongs in an external app or a remote client reading the event journal. See the [scripting tutorial](scripting-tutorial.md).

Migration is non-destructive: legacy top-level `scripts`/`automation` config sections are ignored on load and dropped on the next save, a placed `scriptDashboard` widget is dropped so the layout loads, `manual`/`widgetChanged` widget subscriptions are dropped, legacy `runScript` gesture mappings load inert as `none`, and existing `scripts/` and `automation/` directories on disk are never read or deleted. Old backups ignore their `scripts/` and `automation/` sections on restore; new backups do not archive them.

## Android access

The Frecency manifest declares a bounded Android access surface: network state, notification policy (DND), accessibility and notification-listener services, foreground services, internet, shared-storage management, usage access, notifications, package queries and deletion requests, battery-optimization exemption, calendar and contacts reads. Overlay (`SYSTEM_ALERT_WINDOW`) permission is not declared (removed in 0.104.0; the overlay device-access requirement reports unavailable). Exact-alarm permission is not declared (removed in 0.103.0; automation alarms use inexact scheduling and the exact-alarm device-access requirement reports unavailable). Telephony/SMS, camera, microphone, Bluetooth, sensors, health, clipboard and device-administration access were removed in 0.53 and are not declared.

The declaration allows Frecency to request access. Android, the installer, the selected device role, the OEM, and root manager still decide whether it is available. Enable the automation policy first, then use **Settings**, then **Automation**, then **Set up full device access**. Setup opens a separate **Full device access** task in Recents. Its checklist refreshes when you return from an Android access panel or another app, including after activity recreation. Closing it removes the setup task. Each missing access has its own button, and the next setup button follows current Android grants. `automationStatus` and `frecency_automation_status` return the same machine-readable status.

Cross-app Android UI automation is an Accessibility service requirement. Its record is `deviceAccess.requirements[id="accessibility"]`; its current Boolean is `automationStatus.androidAccess.accessibility`. The state is `needsSetup` until the phone owner enables Frecency in Android's Accessibility settings, then becomes `granted`. This is not a runtime permission and is not configurable in `config.json`, an HTML widget, WebSocket, or MCP. Those surfaces can inspect the state and open the Android panel only.

The local `shell` command and `frecency_shell` tool default to the ordinary `/system/bin/sh` app sandbox (`root: false`, `executionScope: "app_sandbox"`), reporting exit code, output, and truncation state. Passing `root: true` or `backend: "root"` requires the owner's phone-only Root access gate to be On in **Settings**, then **Power and automation**, then **Root access**, plus a working approved `su` (`executionScope: "root"`). When Root is off, disabled, suspended, denied, missing, malformed, or timed out, Frecency returns an explicit error (`root_gate_disabled`, `root_gate_suspended`, `root_gate_corrupt`, or `root_unavailable`) through WebSocket and MCP and never falls back to Frecency's app user. While Root is off and unchecked after turning off, limited tokens cannot use app-level shell until Frecency is removed in Magisk and **Check** confirms no root.

## Remote bearer authentication

`remote-auth.json` lives in private app storage (`filesDir/control/`), separate from `config.json` and outside the public tree. It stores the owner bcrypt verifier, cost and enabled state. Named-token records add bounded metadata, grant lists and generated-token SHA-256 digests. Plaintext credentials are never stored. Password-only records retain their existing format. Set, replace, clear, enable, or disable the password from **Settings**, then **Automation**. The phone does not ask for the old password when changing it.

Create named credentials through **Manage access tokens**; see [token grants and administration](remote-access-tokens.md). Pausing authentication keeps every token intact and refuses all remote callers until resumed on the phone; only clearing authentication requires revoking tokens first. When enabled, HTTP, WebSocket and MCP requests on every interface need `Authorization: Bearer <password-or-token>`. A remote client can check, enable, or disable the setting with the documented remote-auth commands. The remote-auth commands cannot retrieve, replace or clear the password. File APIs deny the verifier and its atomic aliases, but an independently authorized app-UID/root shell is not restricted by those file-command guards; see [Android access](android-access.md#credentials-and-privilege-limits). Disabling (pausing) remotely requires an owner credential; while paused no remote caller resolves, so resuming is phone-only (MCP tile or Settings), which also restarts the listeners/tsnet. An invalid auth record refuses connections until repaired or cleared on the phone.

## Control ports

The listener record (`ports.json`) lives in private app storage
(`filesDir/control/ports.json`), not in the public tree. A legacy
public copy at `/sdcard/Frecency/control/ports.json` is migrated
into private storage once and deleted; editing or recreating the
public file has no effect. The embedded tsnet node is the primary
private-network path and needs no network bind at all; direct
binding below is the fallback.

Change the listen address and ports in **Settings**, then
**Automation**, then **Configure control ports**. The listen
address is phone-only by design: no remote command can widen the
bind, just as none can set, replace or clear the owner password.
Remotely, `controlPortsGet`/`frecency_control_ports_get` reads the
current address and ports, and the owner-only
`controlPortsSet`/`frecency_control_ports_set` changes the two
ports only, preserving the phone-set listen address. Saving a
changed address or port restarts both listeners and closes their
open connections. **Reset to defaults** on the phone restores
loopback and the default ports.

`listenAddress` is a numeric IPv4 or IPv6 address, defaulting to
`127.0.0.1`. The owner can set it to `0.0.0.0` on the phone to
accept connections on all IPv4 interfaces, including Wi-Fi and a
reachable VPN interface, or choose a specific local interface
address. Hostnames, empty values and malformed addresses are
rejected. A non-loopback bind is refused (forced to loopback)
until owner authentication is configured and enabled. Network
binding preserves the existing bearer authentication and browser
Origin checks.

Ports must be whole numbers from 1024 to 65535 and must differ.
Without a record, Frecency uses `127.0.0.1` on ports 19001 and
19002. If the record is invalid, Frecency logs
`control_ports_invalid`, uses the defaults and says so in
Settings, and reports the fallback in its status. A port conflict
can still prevent a listener from starting. `controlStatus`
reports each listener's `listenAddress` and `port` under
`transports`.

For direct access, connect to the phone's reachable private
hostname or IP and the configured device ports. Enable bearer
authentication and allow computer-to-phone traffic in the network
policy. `0.0.0.0` is a binding value, not a client destination; it
also accepts reachable Wi-Fi clients. Follow [Connect without
USB](automation-control.md#connect-without-usb) for setup and
troubleshooting.

If using ADB forwarding, update the mappings after a port change, for example `make forward ANDROID_LAB_FORWARD_DEVICE_PORT=<websocket-port> ANDROID_LAB_MCP_DEVICE_PORT=<mcp-port>`.

## Themes and fonts

`launcher.home.selectedThemeId` selects a reusable JSON file under `themes/`. Theme data is never copied into every widget. The selected theme supplies the base widget style, `styleDefaults.widget` overrides it, and a widget's `style` object overrides individual background, border, spacing, text, and font fields. Applying a theme from the picker clears the launcher background override, style defaults, and widget style overrides; later appearance edits mark the theme as modified. A missing selected theme is reported as missing.

Android app widgets (provider widgets) bring their own surface, so they follow a narrower rule. Without a style they get no frame, no clipping by Frecency, and a 6dp inset inside their grid cell. A widget's own `style` applies its background, border, margin, padding and corner radius; a background or border is drawn only when the style names one, and the corners are clipped only when it sets `border.radius`. A padding edge the style leaves out stays at 6dp. The connect and retry cards Frecency shows for a widget it cannot host fill the cell, with only the padding the style asks for. The theme's widget style never applies to them. `styleDefaults.widget` applies only when it sets a visible background (a colour, or an opacity above 0), and then as a whole, including its padding.

Fonts can be bundled, Android system choices, or a plain `.ttf`, `.otf`, or `.ttc` filename in `fonts/`. Wallpapers are PNG, JPEG, or WebP files in `wallpapers/`.

Bundled HTML widgets built on the shared card (Agenda, Clock, weather & alarm, Frequent apps, Device status, Favourite contacts, Important notifications, Weather and Muse status) have one frame: the native one, with the widget's background colour and opacity, border and corner radius. Their document is transparent, so a translucent background shows the wallpaper through. Command deck, Home dashboard, Quick apps and Quick note keep their own cards inside that frame. The `--fr-*` colour variables given to HTML documents keep transparency, written as `#RRGGBBAA` when a colour is not opaque. Icons read with `appIcon` use the same `iconShape` and `themedIcons` as native icons, and a paused app is grey. Frequent apps reads its icons again when an app is installed, updated, removed, paused or resumed; other widgets get the new pixels when they next load. `appIcon` reads the personal profile only, so it draws no work mark.

The home surface is transparent over the system wallpaper by default, including the starting window, so returning home never flashes black over the wallpaper. Theme background colours apply to sheets, dialogs and widgets, not the home surface. Only an explicit launcher background override paints home: a wallpaper file from `wallpapers/` renders as the home background, and an explicit background colour with no wallpaper file paints it opaque, as an owner choice.

The override is the `launcher.home.background` object. `color` (`#RRGGBB`) is required and `wallpaper` names a file in `wallpapers/`. Two optional keys act on that file:

| Key | Values | Default | Effect |
|---|---|---|---|
| `fit` | `crop`, `fit`, `stretch` | `crop` | Fill the screen and cut the overhang; show the whole picture with `color` around it; or stretch it to the screen |
| `dim` | whole number `0` to `80` | `0` | Percent of black laid over the picture and the colour around it |

Frecency writes `fit` and `dim` only when they differ from the default. The colour of names on Home is judged on the picture as drawn, fit and dim included. An older version rejects a background that carries either key.

Names that sit straight on the wallpaper (app and folder tiles, Frequent without a card, shortcut row names, the empty page) are white with a shadow on a dark wallpaper and dark on a pale one, in both light and dark mode. A theme's text colour applies where the theme's widget card is painted; a text colour set in `styleDefaults.widget` or in a widget's `style` always wins.

Remotely, `launcherCatalogue` lists template packages, themes (with selected state), fonts, wallpapers and limits without exposing template source; `themeApply` applies a theme like the picker except style overrides on locked pages/widgets are preserved. `pageManage`/`widgetManage` edit page and widget structure (create/delete/rename/move/lock/set-home; delete/patch/save-to-library) with the same lock rules as the native menus, and `configValidate` dry-runs a complete document before `configReplace`. See [automation control](automation-control.md#page-and-widget-management).

## Logs

Frecency writes JSON Lines diagnostics under `/sdcard/Frecency/logs/YYYY-MM-DD.log`, with UTC dates in filenames and complete UTC timestamps in each record. Open **Settings**, **Configure logging** to choose the minimum level (`debug`, `info`, `warn` or `error`) and retention from 1 to 90 days. Saving applies immediately; Cancel does not change configuration. DEBUG includes all levels; INFO includes INFO, WARN and ERROR. Native edits preserve the other logging values. Existing file-based logging edits also reload automatically. Defaults are INFO, seven days and a 16 MiB cleanup budget. Cleanup removes older daily files; the active UTC day's file stays even if it exceeds the budget. HTML widget console warnings and errors are included as HTML-kind records with the stable widget ID. Assignment-shaped credentials and bearer values in console text are redacted before persistence. If an Android WebView renderer is lost, Frecency destroys and recreates only that widget in its existing native frame. The Settings viewer returns a bounded safe record list. App-action records retain the action and target as `actionType` and nullable `componentPackage` in the viewer and both control planes. The raw files use `action` and `component_package`. Successful app launches remain logged without a success popup. They do not return raw state, widget text, or configuration.

## Quarantined (broken) saved items

One corrupt widget, page or settings namespace no longer takes the whole
home down. Loading sets the broken item aside — quarantined — and the rest
of the home loads and works normally. The broken files are kept byte-for-byte
unchanged on disk until you fix them externally (the next load picks the fix
up automatically) or remove them on the phone. Unrelated edits never rewrite
or delete quarantined raw data, and the last-good snapshot is never replaced
by a quarantined load.

On Home, a placed broken widget shows an "Unavailable widget" placeholder
card occupying its saved cell, with Details and Remove. A banner counts the
set-aside items; its Details list covers broken pages, unplaced widgets and
broken settings namespaces, each with Remove or Reset to default. Removing
or resetting first archives the raw files to app-private
`quarantine-archive/` (newest 10 snapshots, 4 MiB total) and asks for
confirmation showing the count. Semantic IDs:
`quarantine:widget:<id>:details`, `quarantine:widget:<id>:remove`,
`quarantine:banner`, `quarantine:banner:details`,
`quarantine:banner:dismiss`, `quarantine:page:<id>:remove`,
`quarantine:unplaced:<id>:remove`, `quarantine:namespace:<key>:reset`.

Still fatal (last-good/safe-mode recovery, unchanged): a missing, unreadable,
oversized or wrong-version root `config.json`, unknown `launcher.home` keys,
corrupt limits/logging/native grid, zero healthy pages, and a frecency
namespace whose `hidden`/`archived` privacy lists cannot be extracted — the
launcher fails closed rather than risk unhiding apps. When only other
frecency fields are corrupt, the valid `hidden`/`archived` lists are
preserved and stay in effect.

Automation contract: `configGet` returns the clean document (quarantined
items are never in it) plus `quarantineDigest` (empty when clean) and
`quarantined[{kind,id,pageId?,path,errorCode,headline}]` — no raw content,
no technical detail. `homeGet`, `widgetGet` and UI snapshots show
placeholders redacted (`type:"quarantined"`, title "Unavailable widget", no
path); `stateSnapshot` reports `quarantinedCount` and the digest;
`configDiff` diffs clean documents and notes quarantined items. Mutating a
placeholder fails with `item_quarantined`; creating an id that collides with
a quarantined item fails with `id_already_exists_quarantined`;
`layoutApply` refuses while anything is quarantined
(`configuration_quarantined`). Any write that would delete or overwrite
quarantined data — `configReplace`/`configSeed`/`configReset`, deleting a
page that holds broken widgets, overwriting a broken namespace
(`chromeSet`, `frecencyUpdate`, `gesturesUpdate`,
`searchProvidersUpdate`, `categoryManage`, `profilesUpdate`,
`appearanceSet`), backup restore — requires the owner plus an explicit
`discardQuarantined:true` signal (backup restore: owner plus its confirm),
archives the raw files first, and denies scoped tokens with
`owner_required_to_discard_quarantine`. A namespace overwrite without the
signal fails with `namespace_quarantined`. If a broken file is fixed
externally between load and save, the save aborts with
`external_config_changed` instead of clobbering the fix. Undo is paused
while quarantined (`undo_unavailable_while_quarantined`); pre-quarantine
journal entries are invalidated by the first quarantined-era save.

## Recovery

**Reset Frecency home** restores the bundled home, grid and validation limits. It keeps other root namespaces and unrelated Android launcher data. It removes obsolete Frecency AppWidget allocations.

**Safe mode** starts the bundled first page without writing the current public configuration. It keeps read-only file browsing and downloads, install-status queries, diagnostics, snapshots, logs, screenshot, UI dump, reset, and normal-restart recovery paths available while it blocks normal home edits and device mutation commands. It can be entered remotely with `restart` `safeMode:true` under the explicit `launcher.safeMode` grant. In safe mode `configReplace`/`configSeed` are save-only: the document is strictly validated and atomically written (`saved_pending_restart`) but never rendered or executed until a normal restart, so a broken home can be repaired without activating untrusted content. `configValidate` dry-runs a document in any mode.

## Source map

The [Frecency source map](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/README.md) identifies the configuration store, style codec, theme loader, widget libraries, and automation runtime that implement this contract.

### HTML instance state and files

The complete ownership path is `/sdcard/Frecency/pages/<page-id>/widgets/<webview-id>/items/<instance-id>/`. `selfWidget.storagePath` identifies the wrapper directory. `selfWidget.itemFor(element)` resolves the nearest saved `data-dikciz-item-id`, while `selfWidget.item(id)` selects that instance explicitly. An instance exposes `state`, `getState()`, `patchState(values)`, `storagePath`, `readFile(name, options)` and `writeFile(name, dataBase64, options)`. State patches replace that instance's object while preserving its siblings. Native edits and automation state patches read the latest saved configuration inside a shared file transaction, preserving unrelated state during concurrent changes. File methods accept basenames; use `patchState` for the reserved `state.json`.

Card state changes deliver `dikciz-item-state`, whose detail is the wrapper's current item-state map. `selfWidget.itemStates` and each instance's `state` getter update without reloading the WebView. Valid external edits to a wrapper or card state file use the same watcher. Malformed state retains the last valid running home. Instance IDs use 1 to 80 ASCII letters, digits, underscores, dots or hyphens, starting with a letter or digit. A wrapper accepts at most 1024 instance states; normal configuration size and state-value limits also apply.

Optional item-state namespaces remain available to document scripts. Removing their HTML marker and state entry removes their owned files on save. Deleting a wrapper removes its descriptor and owned state directory. Moving the same wrapper ID to another page moves its owned files with it. Adding a complete template creates fresh state; saving a library package excludes live state. The `.dikciz-widget` marker identifies wrapper directories owned by Frecency for cleanup. Files outside those owned directories remain untouched.


## Lifecycle state

Lifecycle configuration is **not** configuration-document state:
update source, NAS backup target/schedule/passphrase, heartbeat,
watch packages, token policy, sync base revision and the dormant
epoch live in private `filesDir/control/lifecycle.json`, are
phone-configured (Settings > Power and automation > Lifecycle), and are
excluded from backup, sync and undo. No `launcher.lifecycle`
config namespace exists, so a config writer cannot redirect
backups, set an egress URL or reaffirm a dormant holder. Sync
bundles are the ordinary encrypted backup archive plus a
versioned manifest at the owner-configured target; applying one
preserves destination auth/ports/private state and leaves synced
executable config inactive unless the owner activates it. See

## Settings command contract (0.50.5)

`logging`, `limits`, widget-default style and background are editable through
typed commands (`loggingSet`, `limitsSet`, `appearanceSet`) with the same whole-
document validation, revision CAS, and undo journal as file
edits. Hard caps apply on the command path even where the file
format allows more: logging retention 1-90 days and 64 KiB-128 MiB
total; limits fields are individually capped (for example
`maxPages` 1-256, `maxConfigBytes` 1 KiB-8 MiB). Theme files are
read-only over commands (`appearanceGet` with `scope: themeFile`,
explicit grant only); writes are refused because no undo
pre-image exists.
