---
title: "Starter home"
description: "The bundled Frecency starter page and widget templates."
permalink: /starter-home/
nav_order: 3
parent: "Tutorial"
---

# Starter home

Fresh installations and **Reset Frecency home** use one page: Home.
Customized homes survive APK updates; a still-pristine starter may refresh
to the bundled layout. Reset replaces pages and restores the 8-column, 6-row grid. Legacy
`scripts/` and `automation/` directories are preserved untouched.

Each placed widget is your copy. Its HTML, CSS, JavaScript, state and files
belong to that widget. Long press its content or handle to edit, resize,
move, change appearance or delete it. Library templates create independent
copies; later template changes do not modify placed widgets or copies
already seeded under `/sdcard/Frecency/widget-library/`.

## Home

**Find an app** (`quick-apps`) searches installed apps and launches the
selected result.

**Frequent apps** (`frecency-apps`) shows your apps in frecency order
(pins first, then score; hidden and excluded apps stay out) as a tappable
icon grid that fills its cell, with in-widget fuzzy search. It reads your
app usage ranking only after you consent: on a fresh install it first
shows Frecency's native **Allow** card; tapping **Allow** and
confirming grants that placed widget — and only that widget — access to the ranking.
That first-run Allow card is intentional; it is the same consented data
surface every data widget uses, and declining leaves the widget showing
its hint instead of your apps. The document subscribes to Android package
changes, so an uninstalled app disappears immediately.

The final row contains native Phone, Camera and Android Settings shortcuts,
then Obtainium, F-Droid or Play Store in that preference order, when those
handlers are installed. These are ordinary movable and editable shortcuts.

## Bundled widget catalog

Choose these by name in the Frecency widget picker. Each insertion copies
the entire HTML, CSS and JavaScript document with independent saved state.

| Template | What it does |
| --- | --- |
| **Find an app** (`quick-apps`) | Search installed apps and launch a selected result. Placed on Home. |
| **Home dashboard** (`home-dashboard`) | Full-page clock, app search with Android icons and saved note. |
| **Clock and search** (`command-deck`) | Compact clock, date and web-search launcher. |
| **Quick note** (`quick-note`) | Save a short editable note on this widget. |
| **Frequent apps** (`frecency-apps`) | Most-used apps by frecency rank (pins, then score; hidden/excluded out) as a tappable icon grid that fills its cell, with in-widget fuzzy search and hold-and-swipe letter search (dwell on a letter or swipe through its centre to add it; Del or swipe off the left edge deletes; release applies). Packages already shown in the predictive dock row are omitted, so a full-page Frequent widget complements the dock instead of duplicating it. Placed on Home. Consent on the widget first. |
| **Clock, weather & alarm** (`clock-alarm`) | Compact time/date, next alarm (tap it to open the system alarms page), current weather, rain outlook, hourly and daily forecast for a typed city (Open-Meteo). Consent on the widget first. |
| **Agenda** (`agenda`) | Next calendar events. Consent on the widget first. |
| **Contacts quick** (`contacts-quick`) | Starred contact names only. Consent on the widget first. |
| **Device status** (`device-status`) | Battery, storage and network state. Consent on the widget first. |
| **Important notifications** (`notifications-important`) | Policy-filtered important notifications, after owner enrolment in Accessibility, notifications and Shizuku. |
| **Weather** (`weather`) | Weather for a city you choose, from Open-Meteo; no location permission. |
| **Muse status** (`muse-status`) | Muse bridge status, pending notifications and Frecency approvals, counts only. Consent on the widget first. |

## Retired templates

The `most-used-apps`, `app-launcher` and `brightness` templates were
retired in 0.104.0 and are no longer seeded on new installs. Existing
installs keep any already-seeded copies under
`/sdcard/Frecency/widget-library/` — retirement stops new seeding only,
deletes nothing from shared storage, and those copies keep listing in
the widget picker. An already-placed copy of a retired template stays
active without an activation prompt and is never overwritten by an APK
update; delete it from Home or the picker if you no longer want it.

## No bundled scripts

The starter seeds no background scripts: the built-in Lua/JavaScript runtime was removed in 0.97.0. Existing `scripts/` and `automation/` directories on disk are left untouched and ignored. See the [scripting tutorial](scripting-tutorial.md) for HTML widget events.
