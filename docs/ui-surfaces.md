---
title: "UI surfaces map"
description: "Find which source files draw each Frecency surface, which golden pictures show it and which interface polish unit owns the change."
permalink: /ui-surfaces/
nav_order: 4
parent: "Source development"
---

# UI surfaces map (PL-0.8)

Surface → file → polish unit that owns it. Paths are relative to
`app/src/dikciz/kotlin/org/fossify/home/dikciz/` unless noted.
Scenes are the PL-0.3 goldens in `app/src/testDikciz/goldens/`.

| Surface | File(s) today | Scenes | Unit |
|---|---|---|---|
| Kit (colours, type, sizes, motion, parts, overlay) | `DikcizDialogs.kt`, `DikcizUiStyle.kt`, `DikcizTheme.kt`, `LauncherDesignTokens.kt`, `res/values/colors.xml` | 43–59 (see below) | PL-1 |
| Hold menu | `AppActionMenuModel.kt`, `AppAnchoredPopupView.kt`, `AppMenuHost.kt`, `AppFrecencyMoreSheet.kt`, `DikcizDragController.kt` | 10–16 | PL-2 |
| Icons and labels | `DikcizAppIcon.kt`, `DikcizAppIconCache.kt`, `DikcizTheme.kt` | 01–08, 17–23 | PL-3 |
| App list and search | `DikcizAppDrawerView.kt`, `drawer/` (sections, category items, gesture filter and its drawer map, warm cache), `DikcizSearchProviders.kt`, `DikcizGestures.kt` | 17–23, 40, 60, 226, 235–250, 258–263 | PL-4, DW-10–DW-12 |
| Home pages | `DikcizHomeActivity.kt` (14,790 lines at 0.114.0; only shrinks) | 01–09 | PL-5 |
| Taskbar and shortcut row | `DikcizDockView.kt`, `DikcizChrome.kt`, `AppsDockScreens.kt` | 07, 08 | PL-5 |
| Frequent and suggestions | `DikcizFrequentSurface.kt`, `DikcizFrequentRanker.kt` | 24, 26 | PL-5 |
| Dragging, folders, widgets | `DikcizDragController.kt`, `DikcizDragSession.kt`, `DikcizWidgetPickerCatalogue.kt` | 27–32 | PL-6 |
| Settings | `FrecencySettingsHost.kt`, `SettingsRegistry.kt`, `*Screens.kt`, `DikcizSettingsDialogs.kt` | 33–38 | PL-7 |
| First start and backup | `DikcizWalkthroughUi.kt`, `DikcizWalkthroughMachine.kt`, `DikcizHomeRole.kt`, `DikcizTrySearch.kt`, `ui/UiIntro.kt`, `DikcizBackups.kt`, `DikcizBackupRestore.kt`, `DikcizBackupScreens.kt`, `DikcizBackupContents.kt`, `DikcizBackupIndex.kt` | 39–42, 111–142 | PL-8 |
| Notification dots, pinning, wallpaper, gestures | `DikcizDots.kt`, `DikcizDotStore.kt`, `NotificationDotsScreens.kt`, `DikcizPinRequestActivity.kt`, `DikcizPinPlacement.kt`, `DikcizGestures.kt`, `DikcizGestureActions.kt`, `DikcizSystemActions.kt`, `DikcizHomeGestureDetector.kt`, `DikcizHomeBackground.kt`, `DikcizOpeningOrigin.kt`, `DikcizAppState.kt`, `ui/UiInsets.kt` | 01, 33, 35, 38, 85, 146–173 | PL-9 |
| Picture tests and checker | `app/src/testDikciz/kotlin/.../ui/UiStage.kt`, `UiAudit.kt`, `ui/scenes/` | all | PL-0 |
| Emulator flows | `scripts/ui-emulator.sh` (flows 17–23: drawer) | — | PL-0.5, DW-13 |

## Kit scenes

| Part | Light and dark, 412dp | Font 1.3 and 2.0, 360dp |
|---|---|---|
| Parts | 43 dark, 45 light | 50, 51 |
| Sheet with message | 44 dark, 46 light | 56, 57 |
| Dialog | 52 dark, 53 light | 54, 55 |
| Menu | 47 dark, 48 light, 49 second page (dark) | 58, 59 |

Scene 60 is the app list in light mode with system night on.

Invariants P-1..P-13 live in the polish plan section 1.10.
Tool-list capture from 0.114.0 is owed after the owner installs
it (Gate 0); the expected discovery delta is recorded in
`EXPECTED-DISCOVERY-DELTA.md`.
