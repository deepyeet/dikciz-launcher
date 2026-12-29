---
title: "Frecency user guide"
description: "Navigate the Frecency home, edit pages and widgets, manage shortcuts and scripts, and recover from common setup problems with illustrated steps."
permalink: /user-guide/
nav_order: 1
parent: "Tutorial"
---

# Frecency user guide

Once Frecency is installed, your home screen is yours to mess with. Start here to move an icon, crack open an HTML widget or put a page back together when an edit goes sideways.

Tap the assistant button beside the launcher controls to open the Muse app. If it is not installed, Frecency says so and opens the app drawer instead.

Use [Screens and guided workflows](screens.md) for complete app management, tokens, backups, permission reviews and device forms.

## Install Frecency and make it your home screen

1. Open the Frecency APK from your browser, file manager, or Downloads app.
2. If Android asks, allow that app to install unknown apps, then accept Android's installation screen.
3. Open Frecency. If Android asks which Home app to use, choose **Frecency** and make it the default. If it does not ask, press the Home button and choose Frecency there.
4. On a cold start, Frecency shows its mark and startup status lines. The bottom of this screen shows the running version and build type, such as release or debug. Tap anywhere to skip it.
5. A new install starts on a welcome screen and asks for no access. It keeps your home in the app's private storage.

### The introduction

The first start has five short screens. Dots show where you are, **Back** returns one screen, and **Skip** ends the introduction from any of them.

1. **Welcome.** **Start** continues. **Restore a backup** brings an earlier home back. **I already have a Frecency folder** is for a home saved on this phone.
2. **Home app.** **Choose Home app** opens Android's own question. **Later** moves on; the card stays at the top of Settings. Frecency shows it on the home once more after three days, and again if another app takes the Home role.
3. **Search.** Type the misspelled name it suggests and the app appears while you type. This screen is left out with fewer than five apps.
4. **Look.** Choose **System**, **Light** or **Dark**, or open **More themes**.
5. **Group your apps.** Choose **Purpose** (already selected), **Life context**, **Activity mode** or **No categories**. Each choice lists its groups. **Skip**, on this or any earlier screen, takes **Purpose**.

Your home is written when the introduction ends, and the apps Frecency is sure about are then filed into their groups. If Frecency is closed halfway, it opens on the same screen next time. It does not start in Safe Mode, and no backup records it. To see the screens again, open **Settings**, **About**, **Introduction again**. That changes nothing unless you pick another look there. The grouping screen is not repeated; [change the grouping in Settings](#choose-what-apps-are-grouped-by).

### Use a saved Frecency folder

To use a home that an earlier install saved in `/sdcard/Frecency/`, choose **I already have a Frecency folder** on the welcome screen. Frecency names the folder, says why it needs file access, and asks Android only when you tap **Allow file access**. If you refuse, or the folder holds no home, you return to the welcome screen and nothing is written. If Android shows the switch greyed out, tap **Switch greyed out?** for the steps.

Installs that already kept their home in `/sdcard/Frecency/` stay there after the update and see no introduction. They need the file access they already had.

## Power mode

**Settings**, **Power and automation**, **Power mode** is the one switch for connections, bridges and automation. It is off on a new install and on for an install that was already in use.

While it is off, no network port listens, the Tailscale node is stopped, bridges to other apps refuse, background widget updates and schedules do not run, and running commands and shell sessions are cancelled. The Power group then shows only the switch. Your settings, tokens and widgets are kept.

Turning it on shows what becomes possible and needs a tap on the phone itself. Turning it off lists what stops before it stops it. The value belongs to this install: it is not part of the configuration or of any backup.

The bundled home opens on `Home (1H1V)`. Its bottom and right rails show the current horizontal and vertical page coordinates. Focus a rail and use its arrow keys or accessibility actions to move between pages. Use **Search Frecency pages** to jump to a named page. Each page is a fixed grid. A full page rejects extra widgets.

![Bundled home](images/user-guide/01-first-launch.png)

If release and debug builds are installed together, Android lists them as **Frecency** and **Frecency (debug)**. Choose **Frecency** as Home when using Obtainium releases. Updates replace only the matching package; updating release does not replace or restart the debug app.

After an APK update, Frecency reopens automatically when it is the default Home app. If it stays closed, tap **Frecency updated** in notifications or open the app. [Update recovery](remote-device-control.md#recover-after-an-apk-update) explains the required access and reconnecting remote clients.

## Move around the home

Apps opened from the drawer or a native shortcut run in their own Android task. Press Home to return to Frecency, then use Android Recent apps to resume the app.

### Switch pages or search by name

Swipe across a page toward a neighbouring page, or tap a rail dot, to move one page. Swipe up from the bottom 140 dp still opens the drawer instead of paging down. Tap the magnifier beside the horizontal rail to search all pages. Search matches the page name and its stable address. The bundled pages are `Home (1H1V)`, `Tools (2H1V)`, `Device (3H1V)` and `Goblin (4H1V)`. Home combines time/weather, frequently used app icons and a native bottom row of Phone, Camera, Settings and an installed store. Tools has agenda and voice notes. Device has a battery ring, resource bars, CPU history and core tiles. Goblin has manual speech, alien sounds, torch pulses and outdoor weather checks, Each WebView owns its complete source and state. Weather uses permitted location or a chosen city; calendar and microphone access are requested from their widgets. Read the [starter home guide](starter-home.md) for details.

![Tools page](images/user-guide/03-insights-page.png)


### Choose what a gesture does

Under **Settings, Gestures and taskbar**, each gesture (swipes, double tap and long press on an empty place, two-finger swipes) has its own action. Nothing new is assigned for you. Besides opening the app list or search, going to a page, launching an app and the others, a gesture can open Android's **Notifications**, **Quick settings** or **Recent apps**, **Lock screen**, or open the **Home menu** (the one that holding an empty place opens). A gesture that did something gives one short vibration.

Notifications and Quick settings open through the status bar. **Recent apps** and **Lock screen** work only while Frecency's accessibility service is on in Android's Accessibility settings (lock needs Android 9 or later). Without it, the list says so next to the action, and the gesture says so with an **Open settings** button instead of doing nothing. Turning the service on for a gesture does not give automation anything: remote clients still need the [phone-only second gate](accessibility-notifications.md#accessibility-second-gate).

Holding and double tapping follow Android's own touch and hold time and double-tap timing and distance.

### How apps open, and apps that cannot

An app tapped on Home, in the taskbar, Frequent, the app list, a folder or a shortcut grows out of its icon. **Settings, Appearance, Reduce motion** (or turning animations off in Android) turns that off. Some phone makers ignore it and use their own transition.

An app that Android has paused (a focus mode or app timer), and a work app while work apps are paused, shows a grey icon; tapping it lets Android say why and how to get it back. A Home tile for an app you turned off in Android stays, grey, and tapping it offers **App info** so you can turn it on again.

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

## Add apps and widgets

### Find, launch, or manage an installed app

Tap the grid icon labelled **All Android apps** in the Home controls, or swipe up on the home screen. The app list follows your finger: let go past about a third of the screen, or flick upward, and it opens. Swiping up from the dock or the bottom 140 dp opens it unless you assigned swipe-up to something else or to nothing. Higher up, content that can still scroll scrolls, a swipe you assigned to something else does that, and a page below is shown before the list. Swipe down from the top of the list to close it, or use Close or Back. With the keyboard up, the first Back hides it and the second closes the list.

The top bar is just the search field, an overflow menu and Close. The overflow (**App list options**) holds the view style (**Sections**, **Category items** or **A–Z**), how apps and categories are sorted, a **Filter** list (**All**, **Work** with a work profile, your categories, **Ungrouped**, and **Contacts** when contact search is already allowed), collapse and expand, **New category**, **Review suggestions**, **Search scopes** and **App list settings**. Filtering never changes what you typed; while a filter or a typed scope such as `g:` or `in:` is on, a pill under the search field names it, and tapping the pill (or Back) clears it. The floating **Filter** button in the bottom corner is the one-thumb way in: hold it and the whole app list appears drawn small, one band of icons per group with `+n` for apps that do not fit; slide up to scrub through your categories (A-Z, so the bands stay put), then **Work**, **Recent** and **Ungrouped**. The current band is highlighted and named above your thumb; the list filters live as you slide, returning to where you started clears it, letting go keeps it, and a second finger or Back cancels back to the filter you had. With more categories than fit one sweep, the least-used ones share a **More** row. A plain tap on **Filter** opens the same bands as a scrollable sheet to tap instead; TalkBack reads each as its name and count, and a tap is the way in while TalkBack is on. Where the bands would not fit, as in landscape, on a short screen with many groups or at very large text, holding shows a compact list instead. **Settings**, **Search and predictions**, **Filter handle** can switch the slide to **Jump**, which scrolls the grouped list to the category instead of filtering it. The button stays above the keyboard; using it puts the keyboard away, and it does not come back by itself. With a hardware keyboard, start typing on Home to search; arrows move the highlighted result, Enter opens it, and Escape clears the search and then closes the list. The Frecency mark opens utilities, including **Frecency apps** for editable bundles.

![App drawer](images/user-guide/07-app-drawer.png)

### Browse the app list by category

With at least two categories that hold installed apps, the grouped views show your categories, then **Work** for work apps without a category, then **Ungrouped** for the rest; below two categories the list stays A–Z. An app in several categories appears in each. In **Sections**, tap a section header to collapse or expand it; a collapsed header previews its first apps as small icons. **Section collapse** in Settings chooses whether sections remember their folds, start showing one row with a **+N more** row, or start collapsed. In **Category items**, each category is a card with a preview of its apps; tap a card to open that category in place, and Back or the back arrow returns to the cards. Hold a header or a card for the category options (rename, reorder, delete, add apps). The A–Z letter rail is hidden while categories show. Apps inside a category and the categories themselves can each be sorted **Smart** (by how you use them), **A–Z**, or by recency, size or your own order, from the overflow menu or **Settings**, **Search and predictions**; the order is fixed while the list is open, so nothing moves under your finger. While ungrouped apps still need a decision, the **Ungrouped** header carries a **Suggest** pill: it opens **Review suggestions**, where each suggested app shows why, and nothing changes until you tap **Apply selected**. Unchecked rows are remembered as dismissed. Ungrouped apps with no confident suggestion are listed in the same sheet under **No confident suggestion** (a weak lean, when there is one, shows as a question, such as "Maybe Travel & Transit?"); tap one to file it yourself through the category picker. **Dismiss** dismisses only the unticked suggestions, never those apps. Each row also names its source: **Popular** (the bundled table of well-known apps), **Manifest** (what the app declares to Android), **Co-used** (opened together with apps already in that category) or **Similar** (its name, description, developer or likeness to the apps already there). Adding or moving an app yourself pins that membership so suggestions never propose undoing it; hold the app, open **Add to category**, tap a ticked category to unpin it, or tap **Remove from** that category to take the app out; the removal is remembered the same way.

Typing searches the whole list as usual, and clearing the search brings the categories back; a filter you chose stays on, shown by its pill, until you clear it. Choose the view style in the overflow menu, or **App list grouping** and the category presentation, collapse and sort rows under **Settings**, **Search and predictions**. An installation that already had a configuration keeps its A–Z list, its category order and alphabetical apps until you switch; a new one starts grouped with smart sorting, unless you chose **No categories**.

### Choose what apps are grouped by

A new home is grouped by **Purpose** unless the introduction chose otherwise, and **Reset Frecency home** goes back to **Purpose**. Frecency files the installed apps once, in the background, after it first shows that home. Only apps it is sure about are filed; the rest stay **Ungrouped**. An update never regroups a home you already have.

**Settings**, **Apps**, **Category grouping** changes the choice. Pick another one and a preview counts the apps that would be assigned, moved, kept because they are pinned, left ungrouped, or left out because a category is full. Nothing changes until you tap **Apply**, and **Undo** on the message that follows puts everything back. Pinned apps stay where they are and apps you removed are not put back. Other grouped apps are filed again, and a category left with no app is removed, including one you made. Apps you add yourself are pinned; memberships made before Frecency recorded pins may not be, so check the preview.

**Group new apps**, in the same place, files a newly installed app when Frecency is sure. It is on for a new home unless you chose **No categories**, and off for a home you already had.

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

Apps that publish Android widgets have their own category. Frecency hosts their real Android widget. It does not redraw it or put it inside a WebView. On Android 12 and later the picker shows the widget's own preview layout when it has one, except for work profile widgets; otherwise it shows the app's preview picture or icon. An added widget has no frame of its own. Use **Style** on the widget to give it a background, border, spacing or rounded corners.

![Third-party provider widgets](images/user-guide/23-provider-widgets.png)

If the page has no free grid rectangle, Frecency shows a refusal. It does not place a widget off-screen, on top of another widget, or outside the page.

![Full-page refusal](images/user-guide/24-page-full.png)

### Accept a shortcut or widget another app offers

When Frecency is your Home app, an app can ask to add a shortcut or a widget (for example a browser's **Add to Home screen**). Frecency shows the question as a sheet over that app: what it is, which page, and **Add**. Locked and full pages are named and cannot be chosen; if every page is locked, the sheet says so and nothing is added. **Cancel**, Back or a tap outside leaves nothing behind. The new item takes the first free place on the page, and the next time you are on Home a message offers **Undo** (for ten minutes). Shortcuts from a work profile are refused with a message.

### Search and Settings from the app icon

Holding Frecency's icon in another launcher or in Android's app list offers **Search** and **Settings** shortcuts.

### Move, resize, group, lock, or remove an item

Newly added items return to normal interaction without an editing outline. Choose Move or Resize from their edit actions when you want to change their placement.

Touch a native app shortcut or folder to see it highlight. Hold still until it lifts, then drag to move it. Frecency follows Android's **Touch & hold delay**. A quick swipe keeps its normal navigation behavior. Hold and release to open edit actions. Long press a native widget, or the top move handle of an HTML widget, for **Move**, **Resize**, **Edit**, **Appearance**, **Fit content**, **Lock**, and **Delete**. The available actions depend on the item type. HTML widgets keep the top 24Dp for moving, while their content keeps normal taps and scrolling. Long press anywhere in the HTML content or background for the same whole-widget controls.

On a locked page or a locked item, holding an app shortcut or folder opens the same menu, with the way to unlock a locked page; lifting your finger opens nothing. Pressing Home closes an open folder, the **Add widget** screen and the resize frame. With a hardware keyboard, Escape closes **Add widget**, clearing a typed filter first.

![Widget action sheet](images/user-guide/11-widget-actions.png)

While moving, the item follows your finger continuously. Small grid dots and a landing outline show where it will settle when you release it. Placement and resizing snap to whole cells. A collision keeps the last valid placement. Page changes slide horizontally or vertically in the direction selected on the page rail.

Moving a shortcut keeps the other widgets running. Moving or resizing an HTML widget keeps its live document too, so an unfinished input or an unsaved change inside it survives. Returning to a cached page resumes its existing widgets. Editing a widget source replaces that widget; removing a page from the cache or closing the launcher releases its live documents.

![Move grid](images/user-guide/12-move-grid.png)

![Resize grid](images/user-guide/13-resize-grid.png)

Hold one app shortcut over another until the target grows and you feel a vibration, then release to make a folder. Passing across an icon briefly keeps the shortcuts separate. Tap a folder to open a panel anchored to its tile. Tap an app to launch it. Tap outside the panel or press Back to close it. Use **Edit** to change its name or apps. Hold a member and drag it beyond the folder onto an empty home cell. The folder clears out of the way as you drag. Once the folder clears, keep dragging to an empty home cell. Dropping onto an occupied cell leaves everything in place. Hold and release a member for **Move to page** or **Remove**. A folder with one member becomes a normal shortcut again.

Prefer to let an external agent sort the apps? Through MCP it can look up Android components and [create the populated folder in one call](automation-control.md#placement-commands). Open the folder to check which apps it picked.

![Folder](images/user-guide/10-app-group.png)

**Delete** removes the widget and its Frecency-owned public file. Use it only when you want to remove that widget. Removing a widget from Home offers **Undo**, which puts it back where it was with its saved state; if something else has taken its place, Frecency says so instead. Removing an Android app widget cannot be undone, so Frecency asks first.

![Widget removed from the page](images/user-guide/15-widget-delete.png)

## Build an HTML dashboard

### Edit an HTML widget

Long press the move handle at the top of an HTML widget and choose **Edit**. Use **Widget source file** to switch between HTML, CSS, JavaScript and JSON state. All changes stay in the form as you switch files. If the state is invalid, Save selects the state field and shows the error beside it.

An HTML widget is one programmable document. Long press anywhere in its content or background to open the same whole-widget controls. **Edit** exposes all HTML, CSS, JavaScript and JSON state. To change one section, edit its markup and the code that renders it. **Delete** removes the entire WebView widget; it never means delete the section under your finger. Page and widget locks protect editing.

![HTML editor](images/user-guide/16-widget-editor.png)

Save the change. Frecency validates it and updates the running widget in place.

![Saved HTML rendered in the widget](images/user-guide/33-html-saved.png)

Use **Appearance** to set its background, border, corner radius, spacing, and font. A sample at the top follows your changes. Each field names its limits: 0 to 512 dp for radius, widths and spacing, 1 to 256 sp for text size, 0 to 1 for opacity and `#RRGGBB` or `#RRGGBBAA` for colors. A value outside them is not saved, and the field says why. Under **Border**, set **Widths / All sides** to `0` to remove the outer widget border. If the widget or theme sets individual widths, enable **Set individual edges** and set all four sides to `0` too. Borders inside the HTML are part of its CSS. HTML widgets hide scrollbars while keeping their content scrollable. An inherited field continues to follow the active theme.

![Appearance editor](images/user-guide/17-appearance-editor.png)

### Reuse a complete WebView template

Open the page's widget picker, expand **Frecency** and choose a complete template directly. The starter templates are **Time and weather**, **Most used apps**, **Agenda**, **Voice notes** and **Device status**. **Home dashboard** remains an optional combined clock, app search and note document. **System dashboard** displays local RAM, storage, battery, CPU samples and sensor inventory. **Live sensors** displays actual hardware samples and explicit unavailable states. **BTC and economic news** fetches price and headlines when you tap Refresh. Each template supplies the entire HTML, CSS and JavaScript document; the placed widget owns its state.

To reuse your own document, open **Edit**, enter a package ID, and use **Save to library**. Adding that package creates another independent WebView. Edit the new widget's complete source to customize it. Live state is not copied into the library.

Inside an HTML widget, use `selfWidget` to refer to the widget itself even after you move it. Use `dikciz.pages()` when you need the page map or another widget. The [scripting tutorial](scripting-tutorial.md) explains bridge APIs, state, events, and cross-widget work. [Automation control](automation-control.md) is the protocol reference.

## Automation and Android access

There is no built-in background script runtime (removed in 0.97.0): HTML widgets react to events only while rendered, and background automation belongs in an external app (Tasker, Termux) or a remote client reading the event journal. **Settings > Diagnostics > Automation debugger** shows retained event and command traces.

### Stop remote automation

Open **Settings**, then **Power and automation**, then **Access**, and tap **Stop all automation** at the end of the page, then **Stop**. Every remote app, agent and token is refused at once; tokens and the password are kept. Work that already started may finish, and widgets on the phone and bridges you turned on keep running. To start again, open **Remote access** and turn it on.

The same pages show what is on, off or missing a permission. Actions that remove something (revoke, reset, forget, prune, clear) sit in red at the end of their page and ask first, saying what goes and what stays.

### Grant the Android access an automation needs

Open **Settings**, then **Automation**, then **Set up full device access**. Tap the next setup button or choose a specific missing access. Use **Skip** to move on. Denying a request also advances setup. Return to a skipped row to retry, or open Android Settings from the row when Android no longer offers a prompt. Reopen **Full device access** from Recents after an app switch. SMS automation uses read, receive and send SMS permissions. Your default messaging app stays in place.

![Automation access](images/user-guide/31-automation-access.png)

The [scripting tutorial](scripting-tutorial.md) walks through widget subscriptions, custom events, HTML bridge use, typed actions, and logs.

## Change themes, recover, and connect another machine

### Change theme or inspect launcher settings

Settings contains the grid controls, themes, remote-control settings, diagnostics, reset, and safe mode.

![Frecency settings](images/user-guide/27-settings.png)

Choose a theme to apply its saved colors, fonts, and style defaults. Applying a theme clears the launcher background override, appearance defaults, and every widget style override. Edit individual widget appearance afterwards to customize it.

![Themes](images/user-guide/29-themes.png)

### Wallpaper and Home's own picture

**Settings, Appearance, Wallpaper** (also in the menu that holding an empty place opens) shows Android's choice of wallpaper apps. Frecency needs no extra access for it.

A configuration file or a remote command can give Home a [picture or colour of its own](configuration.md#themes-and-fonts). Android's wallpaper is then hidden behind it, and the Wallpaper row says so. For a picture, **Picture fit** chooses between filling the screen, showing the whole picture and stretching it, and **Picture dim** darkens it so names stay readable. Without a picture of its own both rows say there is none. Applying a theme removes Home's own picture.

### Recover from a broken configuration

**Reset Frecency home** replaces the current Frecency home with the bundled home. **Safe mode** starts the bundled home without overwriting your files. Use safe mode when a broken configuration stops the normal home from opening, then repair or replace the files below `/sdcard/Frecency/`.

![Reset and safe mode](images/user-guide/30-safe-mode.png)

### Connect Frecency to a computer

Open **Settings**, then **Automation**, to configure the WebSocket and MCP listen address and ports and set, replace, clear, enable, or disable their optional bearer password. The password protects remote connections only. Changing or clearing it on the phone does not require knowing the old password.

The interfaces default to the phone's loopback address. Choose a network listen address, such as `0.0.0.0` for all IPv4 interfaces, to connect directly over a reachable private network or VPN. ADB forwarding remains available with the default loopback binding. The technical commands, protocol, event stream, remote authentication, logs, screenshots, UI inspection, and configuration actions are documented in [automation control](automation-control.md).

### Connect without keeping a USB cable attached

Connect the phone and controlling computer to your private network or Tailscale network. In **Settings**, **Automation**, set and enable a remote bearer password, then open **Configure control ports**, enter `0.0.0.0` as the listen address and save. Connect the computer's client to the phone's private hostname or IP on device ports `19001` for WebSocket and `19002` for MCP. The network policy must allow traffic from that computer to the phone. `0.0.0.0` means listen on all IPv4 interfaces; it is not the hostname to enter in the computer's client.

Saving a changed endpoint closes existing connections, so reconnect with the new settings. Keep `127.0.0.1` if you prefer ADB forwarding. The [USB-free walkthrough](automation-control.md#connect-without-usb) covers client commands, password handling, network exposure and troubleshooting.

### Choose log detail and retention

Open **Settings**, **Configure logging**. Choose **DEBUG**, **INFO**, **WARN** or **ERROR**, set retention from 1 to 90 days, then save. Changes apply immediately. Defaults are INFO and seven days. DEBUG includes all four levels; each other setting includes its own level and more severe levels. Cancel leaves the saved settings unchanged.

Frecency appends structured records to `/sdcard/Frecency/logs/YYYY-MM-DD.log`, using UTC dates and full timestamps within each file. **View logs** shows recent records, including app-action targets and outcomes. Credentials remain redacted at every level.

## Edit the public files directly

All user-editable files live below the home folder: `/sdcard/Frecency/` for an install that uses shared storage, or private app storage for a new install, where other apps cannot open them. `config.json` is the root. Pages, widgets, themes, fonts, wallpapers, HTML packages, and logs each have their own directory. Listener and remote-auth records are not user-editable files: they live in private app storage, the listen address is set on the phone in Configure control ports, and a legacy public copy is migrated into private storage and deleted. Legacy `scripts/` and `automation/` directories from older versions are left untouched and ignored. Valid configuration and rendering-asset changes reload automatically and refresh their owning component. An invalid file leaves the last accepted home running and adds the reason to the local log.

Use a file manager on the phone, an ADB connection, or a remote-control client to edit those files. The [configuration guide](configuration.md) lists every path, field, validation rule, and recovery path.

## Review remote permission requests

A controller can ask for one Android permission or special access. Frecency names it in a notification and an in-app dialog. Tap **Allow access** to open the relevant Android permission screen. Grant only access you want the controller to have. If notifications are disabled, open Frecency to see the pending request. Closing the dialog grants nothing. Granting access never runs the original operation automatically; the controller checks access and retries it.

## Activity, rules and backups

Settings > Diagnostics shows command outcomes (Command activity) and pause controls (Resources), plus the health overview, automation debugger and logging configuration. See [the guide](operations.md).
