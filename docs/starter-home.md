---
title: "Starter home"
description: "The bundled Frecency starter page, widget templates and optional Lua scripts."
permalink: /starter-home/
nav_order: 3
parent: "Tutorial"
---

# Starter home

Fresh installations and **Reset Frecency home** use one page: Home.
Customized homes survive APK updates; a still-pristine starter may refresh
to the bundled layout. Reset replaces pages, restores the bundled utility
scripts and the 8-column, 6-row grid, and preserves unrelated saved scripts
and policies.

Each placed widget is your copy. Its HTML, CSS, JavaScript, state and files
belong to that widget. Long press its content or handle to edit, resize,
move, change appearance or delete it. Library templates create independent
copies; later template changes do not modify placed widgets or copies
already seeded under `/sdcard/Frecency/widget-library/`.

## Home

**Find an app** (`quick-apps`) searches installed apps and launches the
selected result.

**Most used apps** (`most-used-apps`) shows up to eight installed apps with
Android icons. Optional Android Usage access lets it rank foreground time
over seven days. Without access or recent history, it shows **Your apps**.
Tap **Use app history**, allow access in Android and return. The document
subscribes to Android package changes and removes an uninstalled app
immediately. App icons use the same checked launch action as other
entrypoints.

The final row contains native Phone, Camera and Android Settings shortcuts,
then Obtainium, F-Droid or Play Store in that preference order, when those
handlers are installed. These are ordinary movable and editable shortcuts.

## Bundled widget catalog

Choose these by name in the Frecency widget picker. Each insertion copies
the entire HTML, CSS and JavaScript document with independent saved state.

| Template | What it does |
| --- | --- |
| **Find an app** (`quick-apps`) | Search installed apps and launch a selected result. Placed on Home. |
| **Most used apps** (`most-used-apps`) | Real app icons, optional usage ranking and checked launches. Placed on Home. |
| **Home dashboard** (`home-dashboard`) | Full-page clock, app search with Android icons and saved note. |
| **Clock and search** (`command-deck`) | Compact clock, date and web-search launcher. |
| **Quick note** (`quick-note`) | Save a short editable note on this widget. |
| **Android app settings** (`app-launcher`) | Open Android installed-app settings. |
| **Android display settings** (`brightness`) | Open Android display settings. |
| **Lock screen** (`lock-screen`) | Request native screen lock with owner-enabled Device Administration. |
| **Frequent apps** (`frecency-apps`) | Most-used apps by frecency rank (pins, then score; hidden/excluded out) as a tappable icon grid that fills its cell, with in-widget fuzzy search and hold-and-swipe letter search (dwell on a letter or swipe through its centre to add it; Del or swipe off the left edge deletes; release applies). Packages already shown in the predictive dock row are omitted, so a full-page Frequent widget complements the dock instead of duplicating it. Consent on the widget first. |
| **Clock, weather & alarm** (`clock-alarm`) | Compact time/date, next alarm (tap it to open the system alarms page), current weather, rain outlook, hourly and daily forecast for a typed city (Open-Meteo). Consent on the widget first. |
| **Agenda** (`agenda`) | Next calendar events. Consent on the widget first. |
| **Contacts quick** (`contacts-quick`) | Starred contact names only. Consent on the widget first. |
| **Device status** (`device-status`) | Battery, storage and network state. Consent on the widget first. |
| **Important notifications** (`notifications-important`) | Policy-filtered important notifications, after owner enrolment in Privileged settings. |

## Optional Lua utilities

Two examples start disabled. Review them in **Settings**, **Scripts**
before enabling them.

| Script | Behavior |
| --- | --- |
| `low-battery` | One notification at 20 percent or lower while discharging. Charging or reaching 30 percent resets it. |
| `charge-ready` | One notification at 80 percent or higher while charging. Unplugging or dropping below 75 percent resets it. |

Notification reminders need Android notification permission. See
[Lua scripting](scripting-tutorial.md).
