# Apps and running tasks

Use app catalogue discovery or open the app drawer and inspect its semantic nodes. appCatalogue reports usageAvailable, usageReason and usageWindowDays. When Android Usage access is granted, each app includes foregroundMilliseconds over `windowDays` (default 7, 1 to 90); otherwise it is null. Page with `offset`/`limit` (default limit 512) following `nextOffset` while `hasMore`; `entryCount` is the full match count. `sort:"foreground"` ranks by descending foregroundMilliseconds server-side and falls back to label order with null values when usage access is missing; `sort:"label"` is the default. The read never opens a permission prompt. `launchApp` accepts an app node's `semanticId`. App actions and explicit intents have their own schemas. Confirm package identity with `packageInfo` when names are ambiguous.

App launch results distinguish an attempted launch from verified foreground state. Check the returned outcome and a fresh Accessibility snapshot or display screenshot. A backgrounded Home screen does not prove a launch worked. Apps can reject intents, be disabled, crash immediately, or be unavailable in the current Android profile.

The native dock row (`launcher:dock`, entries `launcher:dock:app:<package>`) shows recent or frecent apps from usage access; it is first-party UI and usage data stays denied to placed widgets. Configure it with `chromeGet`/`chromeSet` (MCP `dikciz_chrome_get`/`dikciz_chrome_set`): dockMode static|recents|frecency, dockCount, pageIndicatorMode, and the chromeShortcuts mini-shortcut row. chromeGet returns configuration only, never the dock list. Token access needs launcher.read.v2/launcher.edit.v2 or explicit command.chromeGet/command.chromeSet; launcher.read/edit do not include chrome.

An ordinary Frecency process cannot silently force-stop every app or inspect another app's private data. Optional root shell execution has a separate access boundary. A reachable socket is not evidence that Accessibility, overlay or usage access is enabled.

[Launch recipe](dikciz://docs/recipes/launch-app). [Permission review](dikciz://docs/guides/permissions).

Use `appIcon` or `dikciz_app_icon` with a launchable `component` from `appCatalogue`. Optional `sizePixels` defaults to 64 and accepts 16 through 128. The shared result includes PNG base64 in `pngBase64`, width, height and MIME type. HTML can use `dikciz.command("appIcon", {component})` and a `data:image/png;base64,` image URL. Cache only the icons needed by the visible list. Android supplies icons from installed package resources.
