---
title: "Settings back navigation"
description: "Enumerated transition table for the settings dialog back stack: every dialog entry path, Back behavior, Close behavior, and refresh semantics."
permalink: /settings-back-navigation/
---

# Settings back navigation

Settings dialogs form a stack. Opening a subpage from a parent
pushes the parent's reopen action; system Back pops one level and
reopens the parent (posted to the main handler after dismiss).
Close, programmatic dismiss, and configuration re-render clear
the whole stack and exit settings. Self-refreshes (a page
re-showing itself after a toggle/save) keep the stack. Reopen
actions are canonical pages bound with Keep (`settingsReopen`):
a bare page reference would reopen with its default Clear and
wipe every ancestor below the parent, so Back would work only
one level. Transient state (confirmation focus, one-time secrets) is not
captured and does not reappear on Back.

## Transition table

| Entry path | Back returns to | Notes |
| --- | --- | --- |
| Settings root (page menu, command sheet, launcher control) | home (no stack) | Direct entry clears any prior stack |
| Settings > Default appearance (style editor) | Settings root | Save/reset preserve stack, then pop |
| Settings > Themes | Settings root | Apply preserves stack, then pops |
| Settings > Configure logging | Settings root | Save pops |
| Settings > Automation | Settings root | |
| Automation > Remote access auth | Automation | Token helper: first dialog Back to Remote access auth, later dialogs keep |
| Automation > Control ports | Automation | |
| Automation > Tailscale node | Automation | |
| Automation > Policy | Automation | Confirmation handoff from outside opens Policy directly with a clear stack |
| Automation > Bridges | Automation | One-time secret display is not captured on reopen |
| Automation > Privileged | Automation | |
| Automation > Lifecycle | Automation | |
| Automation > Data surface | Automation | |
| Settings > Hidden apps | Settings root | Unhide preserves stack and refreshes in place |
| Settings > Reset confirmation | Settings root | |
| Settings > Diagnostics | Settings root | Section picker: Overview, Automation debugger, Command activity, Resources, logging |
| Diagnostics > Overview / logging | Diagnostics picker | Overview refresh/copy/share keep the page; share chooser leaves it underneath |
| Backup settings (first dialog) | Settings root | Subsequent dialogs keep |
| Widget appearance (style editor from a widget) | home (no stack) | Not a settings subpage; save/reset dismiss |
| Full-device-access / assistant handoffs | home | Launching dismisses and clears the stack |
| Diagnostics activity launch (debugger/activity/resources) | dialog remains | Picker dialog stays underneath, stack unchanged |
| Close button on any settings page | home | Clears the whole stack |
| Configuration re-render / cached page show | home | Clears the whole stack |
