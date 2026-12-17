---
title: "Frecency user guide"
description: "Navigate the Frecency home, edit pages and widgets, manage shortcuts and scripts, and recover from common setup problems with illustrated steps."
permalink: /user-guide/
nav_order: 1
parent: "Tutorial"
---

# Frecency user guide

Once Frecency is installed, your home screen is yours to mess with. Start here to move an icon, crack open an HTML widget or put a page back together when an edit goes sideways.

For a complete editable app, follow [Travel todo](todo-app-tutorial.md). For events, HTML widgets, Lua/JavaScript scripts, and typed actions, start with the [scripting tutorial](scripting-tutorial.md). Read [Frecency configuration](dikciz-configuration.md) for the editable-file layout and [automation control](automation-control.md) for WebSocket, MCP, and remote-control commands.

Tap the cheese beside the launcher controls to open the [on-device assistant](embedded-chat.md). **Chats** opens saved conversations and **New chat**. Use **Chat options** for provider profiles, models and quick tasks. Expand the panel or hide it while the agent works.

Use [Screens and guided workflows](screens.md) for complete app management, assistant controls, providers, tokens, backups, permission reviews and device forms.

## Install Frecency and make it your home screen

1. Open the Frecency APK from your browser, file manager, or Downloads app.
2. If Android asks, allow that app to install unknown apps, then accept Android's installation screen.
3. Open Frecency. If Android asks which Home app to use, choose **Frecency** and make it the default. If it does not ask, press the Home button and choose Frecency there.
4. On a cold start, Frecency shows its mark and five joke lines for five seconds. The bottom of this screen shows the running version and build type, such as release or debug. Tap anywhere to skip it.
5. The first Frecency screen asks for shared-storage access. Tap **Grant file access**, enable access for Frecency in the Android panel, then return to Frecency.

That access lets Frecency create and watch `/sdcard/Dikciz/`. It contains your pages, widgets, themes, scripts, packages, and logs. Frecency cannot load or save your home until Android grants it.

The bundled home opens on `Home (1H1V)`. Its bottom and right rails show the current horizontal and vertical page coordinates. Focus a rail and use its arrow keys or accessibility actions to move between pages. Use **Search Frecency pages** to jump to a named page. Each page is a fixed grid. A full page rejects extra widgets.

![Bundled home](images/user-guide/01-first-launch.png)

If release and debug builds are installed together, Android lists them as **Frecency** and **Frecency (debug)**. Choose **Frecency** as Home when using Obtainium releases. Updates replace only the matching package; updating release does not replace or restart the debug app.

After an APK update, Frecency reopens automatically when it is the default Home app or has overlay access. If it stays closed, tap **Frecency updated** in notifications or open the app. [Update recovery](remote-device-control.md#recover-after-an-apk-update) explains the required access and reconnecting remote clients.

## Move around the home

Apps opened from the drawer or a native shortcut run in their own Android task. Press Home to return to Frecency, then use Android Recent apps to resume the app.

### Switch pages or search by name

Swipe across a page or tap a rail dot to move one page. Tap the magnifier beside the horizontal rail to search all pages. Search matches the page name and its stable address. The bundled pages are `Home (1H1V)`, `Tools (2H1V)`, `Device (3H1V)` and `Goblin (4H1V)`. Home combines time/weather, frequently used app icons and a native bottom row of Phone, Camera, Settings and an installed store. Tools has agenda and voice notes. Device has a battery ring, resource bars, CPU history and core tiles. Goblin has manual speech, alien sounds, torch pulses and outdoor weather checks, with optional Lua automations that start disabled. Each WebView owns its complete source and state. Weather uses permitted location or a chosen city; calendar and microphone access are requested from their widgets. Read the [starter home guide](starter-home.md) for details.

![Tools page](images/user-guide/03-insights-page.png)


### Create, name, reorder, or lock a page

Long press a rail beyond its last dot to create a page at that edge. Long press before its first dot to create one on the other edge. Frecency selects and saves the new page immediately.

![New page selected and saved](images/user-guide/05-create-page.png)

Tap the Frecency mark beside the horizontal rail, choose **Manage this page**, then choose **Rename this page**. Use a name that tells you what belongs on the page. Scripts and configuration use the stable address, such as `2H3V`.

![Page rename](images/user-guide/20-page-rename.png)

Open page search, type the name, then tap the matching row to return to it.

![Named page filtered in search](images/user-guide/32-page-search-by-name.png)

**Manage this page** also lets you do the following:

- **Make this the home page** chooses the page Frecency opens when Android returns Home.
- **Lock this page** prevents accidental layout edits until you unlock it. Widget buttons and normal page navigation still work.
- **Move left**, **Move right**, **Move up**, and **Move down** exchange the page with its neighbour. A direction with no neighbour is disabled.
- **Delete this page** removes the current page after confirmation. Create pages from the rail edges.

![Page management actions](images/user-guide/19-page-menu.png)

### Set the grid to fit your layout

New and reset homes start with 8 columns and 6 rows. Open **Settings**, then change grid columns, rows, gap, or outer padding. Frecency shrinks widget rectangles to fit and relocates collisions into free cells. Full-width HTML follows the column count. Items that cannot fit are removed from their pages in saved order, and Settings reports the number removed. Removing a shortcut leaves its app installed. Removing a widget also removes its scoped state. The right and bottom pager rails provide their own outer spacing, so grid padding is not added twice beside them. Widget appearance margins still apply.

![Grid settings](images/user-guide/28-grid-settings.png)

## Open and edit complete Frecency apps

Open **Frecency > Frecency apps** for [Impact response](app-impact-response.md), [SOS and check-ins](app-sos-check-ins.md), [Voice notes](app-voice-notes.md), [Agenda and alarms](app-agenda.md), [Device status](app-device-status.md), and [Travel todo](app-travel-todo.md). These have their own UI, backend and state, independent of page widgets. Each opens in its own Android task without a permanent Apps/Close toolbar. Use Home or Back to leave, Recents to switch, and Frecency > Frecency apps for management. Open **More actions** beside an app title for **Edit bundle**, execution controls, export and removal. The file selector exposes complete HTML, CSS, UI JavaScript, backend and manifest drafts. Stop active work before changing source; saving preserves its running or stopped state. **Export reusable bundle** shares source, without private state or recordings. **Remove app and its state** deletes that instance's public data.

Impact Response opens disarmed. Save an exact contact, review Android access, and preview the message before arming. [Impact Response setup](app-impact-response.md#set-up-and-arm) covers the countdown, cancellation and optional actions.

Travel todo is a working reference. Use the checklist normally, or grant location access and explicitly choose **Watch New York**. A matching GPS event checks off the trip even with the UI closed. Read [the full walkthrough](todo-app-tutorial.md) before changing the destination or event. Installation and opening do not start its location watch.

<img src="images/custom-apps/custom-apps.png" alt="Custom apps manager with bundled source-editable apps" width="320">

## Add apps and widgets

### Find, launch, or manage an installed app

Tap the grid icon labelled **All Android apps** in the Home controls. You can also swipe up from the bottom 140 dp of the home screen, including the lower part of the page. Swipe down on the drawer header to close it, or use Close or Back. The Frecency mark opens utilities, including **Frecency apps** for editable bundles.

![App drawer](images/user-guide/07-app-drawer.png)

Search by app label or package name. For example, `Settings` and `com.android.settings` find the same app.

![Drawer search](images/user-guide/08-app-drawer-search.png)

Tap an app to open it. Successful launches do not show a popup; their action, target package and outcome remain in the logs. Launch failures still show feedback. Use its overflow button, or long press its row, for **Add shortcut**, Android **App info**, **Uninstall**, or **Force stop**. Android owns the app-info screen and uninstall confirmation. Force stop needs root. Without root, Frecency reports `root_unavailable` and does not pretend it worked.

![App actions](images/user-guide/09-app-actions.png)

### Add an app shortcut, Frecency widget, or provider widget

Tap the Frecency mark and choose **Add to this page**. New items use the next free grid rectangle, from left to right and then top to bottom. Move the item after it appears if you want another position. New app shortcuts appear without a selection outline. Long press one to open its editing controls.

![Launcher controls](images/user-guide/06-launcher-controls.png)

![Add-to-page picker](images/user-guide/21-widget-picker.png)

The **Frecency** category lists complete HTML templates directly, with a description below each title. Search matches titles and descriptions. Tap a template to preview it, then tap **Load** to create an independent widget. **Empty HTML widget** inserts a blank document immediately. The native **Script dashboard** is in the same list. Saved custom templates appear alongside the bundled choices. Choosing a template never adds HTML into an existing widget.

![Frecency widget packages](images/user-guide/22-html-package-library.png)

Apps that publish Android widgets have their own category. Frecency hosts their real Android widget. It does not redraw it or put it inside a WebView.

![Third-party provider widgets](images/user-guide/23-provider-widgets.png)

If the page has no free grid rectangle, Frecency shows a refusal. It does not place a widget off-screen, on top of another widget, or outside the page.

![Full-page refusal](images/user-guide/24-page-full.png)

### Move, resize, group, lock, or remove an item

Newly added items return to normal interaction without an editing outline. Choose Move or Resize from their edit actions when you want to change their placement.

Touch a native app shortcut or app group to see it highlight. Hold still until it lifts, then drag to move it. Frecency follows Android's **Touch & hold delay**. A quick swipe keeps its normal navigation behavior. Hold and release to open edit actions. Long press a native widget, or the top move handle of an HTML widget, for **Move**, **Resize**, **Edit**, **Appearance**, **Fit content**, **Lock**, and **Delete**. The available actions depend on the item type. HTML widgets keep the top 24Dp for moving, while their content keeps normal taps and scrolling. Long press anywhere in the HTML content or background for the same whole-widget controls.

![Widget action sheet](images/user-guide/11-widget-actions.png)

While moving, the item follows your finger continuously. Small grid dots and a landing outline show where it will settle when you release it. Placement and resizing snap to whole cells. A collision keeps the last valid placement. Page changes slide horizontally or vertically in the direction selected on the page rail.

Moving a shortcut keeps the other widgets running. Moving or resizing an HTML widget keeps its live document too, so an unfinished input or an unsaved change inside it survives. Returning to a cached page resumes its existing widgets. Editing a widget source replaces that widget; removing a page from the cache or closing the launcher releases its live documents.

![Move grid](images/user-guide/12-move-grid.png)

![Resize grid](images/user-guide/13-resize-grid.png)

Hold one app shortcut over another until the target grows and you feel a vibration, then release to make an app group. Passing across an icon briefly keeps the shortcuts separate. Tap a group to open a panel anchored to its tile. Tap an app to launch it. Tap outside the panel or press Back to close it. Use **Edit** to change its name or apps. Hold a member and drag it beyond the group onto an empty home cell. The group clears out of the way as you drag. Once the group clears, keep dragging to an empty home cell. Dropping onto an occupied cell leaves everything in place. Hold and release a member for **Move to page** or **Remove**. A group with one member becomes a normal shortcut again.

Prefer to let chat sort the apps? In a writable conversation, ask it to put your installed travel apps in a folder on main Home. It can look up Android components and [create the populated folder in one call](automation-control.md#placement-commands). Open the folder to check which apps it picked.

![App group](images/user-guide/10-app-group.png)

**Delete** removes the widget and its Frecency-owned public file. Use it only when you want to remove that widget.

![Widget removed from the page](images/user-guide/15-widget-delete.png)

## Build an HTML dashboard

### Edit an HTML widget

Long press the move handle at the top of an HTML widget and choose **Edit**. Use **Widget source file** to switch between HTML, CSS, JavaScript and JSON state. All changes stay in the form as you switch files. If the state is invalid, Save selects the state field and shows the error beside it.

An HTML widget is one programmable document. Long press anywhere in its content or background to open the same whole-widget controls. **Edit** exposes all HTML, CSS, JavaScript and JSON state. To change one section, edit its markup and the code that renders it. **Delete** removes the entire WebView widget; it never means delete the section under your finger. Page and widget locks protect editing.

![HTML editor](images/user-guide/16-widget-editor.png)

Save the change. Frecency validates it and updates the running widget in place.

![Saved HTML rendered in the widget](images/user-guide/33-html-saved.png)

Use **Appearance** to set its background, border, corner radius, spacing, and font. Under **Border**, set **Widths / All sides** to `0` to remove the outer widget border. If the widget or theme sets individual widths, enable **Set individual edges** and set all four sides to `0` too. Borders inside the HTML are part of its CSS. HTML widgets hide scrollbars while keeping their content scrollable. An inherited field continues to follow the active theme.

![Appearance editor](images/user-guide/17-appearance-editor.png)

### Reuse a complete WebView template

Open the page's widget picker, expand **Frecency** and choose a complete template directly. The starter templates are **Time and weather**, **Most used apps**, **Agenda**, **Voice notes** and **Device status**. **Home dashboard** remains an optional combined clock, app search and note document. **System dashboard** displays local RAM, storage, battery, CPU samples and sensor inventory. **Live sensors** displays actual hardware samples and explicit unavailable states. **BTC and economic news** fetches price and headlines when you tap Refresh. Each template supplies the entire HTML, CSS and JavaScript document; the placed widget owns its state.

To reuse your own document, open **Edit**, enter a package ID, and use **Save to library**. Adding that package creates another independent WebView. Edit the new widget's complete source to customize it. Live state is not copied into the library.

Inside an HTML widget, use `selfWidget` to refer to the widget itself even after you move it. Use `dikciz.pages()` when you need the page map or another widget. The [scripting tutorial](scripting-tutorial.md) explains bridge APIs, state, events, and cross-widget work. [Automation control](automation-control.md) is the protocol reference.

## Run scripts and see what they did

### Open, enable, and run a script

Lua and headless JavaScript scripts run in the background without keeping a widget open. Open **Settings**, then **Scripts**. Choose **New Lua script** or **New JavaScript script** for a standalone backend. The script dashboard shows each script's status, most recent run, enable state, and logs.

![Script manager](images/user-guide/25-script-manager.png)

Open the bundled `low-battery` script to view its source, policy, state, and enable control. A policy blocks an action that is missing from its capability list. Frecency records `capability_denied` in the script log rather than silently ignoring it.

![Bundled battery reminder](images/user-guide/26-script-editor.png)

For JavaScript, implement synchronous `onEvent(event)` in `main.js`. The [background JavaScript guide](background-javascript.md) covers events, state, limits and archives. For a complete UI/backend bundle, use the [Travel todo app tutorial](todo-app-tutorial.md).

![Native JavaScript source editor](images/user-guide/41-javascript-editor.png)

### Grant the Android access an automation needs

Open **Settings**, then **Automation**, then **Set up full device access**. Tap the next setup button or choose a specific missing access. Use **Skip** to move on. Denying a request also advances setup. Return to a skipped row to retry, or open Android Settings from the row when Android no longer offers a prompt. Reopen **Full device access** from Recents after an app switch. SMS automation uses read, receive and send SMS permissions. Your default messaging app stays in place.

![Automation access](images/user-guide/31-automation-access.png)

The battery reminders start disabled. Enable one after granting notification-posting access. It reacts to Android battery changes and records its result. Open **Settings**, **Script logs** to inspect outcomes and failures.

The [scripting tutorial](scripting-tutorial.md) walks through subscriptions, policies, custom events, HTML bridge use, typed actions, and logs.

### React to a battery event

The bundled battery reminders are event driven and start disabled. They listen to Android battery changes only after you enable them. They do not depend on a widget remaining on your home.

## Change themes, recover, and connect another machine

### Change theme or inspect launcher settings

Settings contains the grid controls, themes, remote-control settings, diagnostics, script tools, reset, and safe mode.

![Frecency settings](images/user-guide/27-settings.png)

Choose a theme to apply its saved colors, fonts, and style defaults. Applying a theme clears the launcher background override, appearance defaults, and every widget style override. Edit individual widget appearance afterwards to customize it.

![Themes](images/user-guide/29-themes.png)

### Recover from a broken configuration

**Reset Frecency home** replaces the current Frecency home with the bundled home, scripts, and policies. **Safe mode** starts the bundled home without overwriting your files. Use safe mode when a broken configuration stops the normal home from opening, then repair or replace the files below `/sdcard/Dikciz/`.

![Reset and safe mode](images/user-guide/30-safe-mode.png)

### Connect Frecency to a computer

Open **Settings**, then **Automation**, to configure the WebSocket and MCP listen address and ports and set, replace, clear, enable, or disable their optional bearer password. The password protects remote connections only. Changing or clearing it on the phone does not require knowing the old password.

The interfaces default to the phone's loopback address. Choose a network listen address, such as `0.0.0.0` for all IPv4 interfaces, to connect directly over a reachable private network or VPN. ADB forwarding remains available with the default loopback binding. The technical commands, protocol, event stream, remote authentication, logs, screenshots, UI inspection, and configuration actions are documented in [automation control](automation-control.md).

### Connect without keeping a USB cable attached

Connect the phone and controlling computer to your private network or Tailscale network. In **Settings**, **Automation**, set and enable a remote bearer password, then open **Configure control ports**, enter `0.0.0.0` as the listen address and save. Connect the computer's client to the phone's private hostname or IP on device ports `19001` for WebSocket and `19002` for MCP. The network policy must allow traffic from that computer to the phone. `0.0.0.0` means listen on all IPv4 interfaces; it is not the hostname to enter in the computer's client.

Saving a changed endpoint closes existing connections, so reconnect with the new settings. Keep `127.0.0.1` if you prefer ADB forwarding. The [USB-free walkthrough](automation-control.md#connect-without-usb) covers client commands, password handling, network exposure and troubleshooting.

### Transfer files, install APKs and run commands

A connected client can browse and transfer files anywhere Android lets Frecency access. MCP tools and WebSocket or HTTP commands can upload a standalone APK, request Android installation and read the final result. Grant installation from Frecency and approve the installer prompt on the phone when Android asks. Shell commands return output and exit status; set `root: false` for ordinary app access. The [files, APKs and shell guide](files-and-apks.md) provides examples. Plain HTTP shares the MCP port.

### Choose log detail and retention

Open **Settings**, **Configure logging**. Choose **DEBUG**, **INFO**, **WARN** or **ERROR**, set retention from 1 to 90 days, then save. Changes apply immediately. Defaults are INFO and seven days. DEBUG includes all four levels; each other setting includes its own level and more severe levels. Cancel leaves the saved settings unchanged.

Frecency appends structured records to `/sdcard/Dikciz/logs/YYYY-MM-DD.log`, using UTC dates and full timestamps within each file. **View logs** shows recent records, including app-action targets and outcomes. WebSocket `scriptLogs` and MCP `dikciz_script_logs` return the same bounded records. Credentials remain redacted at every level.

## Edit the public files directly

All user-editable files live below `/sdcard/Dikciz/`. `config.json` is the root. Pages, widgets, themes, fonts, wallpapers, HTML packages, scripts, policies, remote-auth settings, and logs each have their own directory. Valid configuration and rendering-asset changes reload automatically. Direct edits to `control/ports.json` automatically restart both listeners when the listen address or ports change. Other valid file edits refresh their owning component. An invalid file leaves the last accepted home running and adds the reason to the local log.

Use a file manager on the phone, an ADB connection, or a remote-control client to edit those files. The [configuration guide](dikciz-configuration.md) lists every path, field, validation rule, and recovery path.

## Review remote permission requests

A controller can ask for one Android permission or special access. Frecency names it in a notification and an in-app dialog. Tap **Allow access** to open the relevant Android permission screen. Grant only access you want the controller to have. If notifications are disabled, open Frecency to see the pending request. Closing the dialog grants nothing. Granting access never runs the original operation automatically; the controller checks access and retries it.

## Activity, rules and backups

Settings offers Getting started for permission, widget, assistant and remote-control setup. Activity & resources shows command outcomes and pause controls. Automation rules opens the visual trigger/condition/action editor. See [the guide](operations.md).

## Companion workflows

[Set up safety, journeys and connected devices](companion.md).
