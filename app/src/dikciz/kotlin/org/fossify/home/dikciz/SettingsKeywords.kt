package org.fossify.home.dikciz

/**
 * Extra search words per settings row (P3a-T3): the words
 * people type that are not in the row title. Every key must
 * be a registry row ID (pinned by test).
 */
internal object SettingsKeywords {
    val byRowId: Map<String, String> = mapOf(
        "settings:screen:home-grid" to "pages layout columns rows",
        "settings:screen:search-predictions" to
            "suggestions ranking frecency learn",
        "settings:screen:appearance" to "colour color icon labels",
        "settings:screen:gestures-dock" to
            "swipe taskbar dock gestures double tap",
        "settings:screen:apps" to "hidden archive",
        "settings:screen:backup" to "backup restore export import undo",
        "settings:screen:power-automation" to
            "token access developer power",
        "settings:screen:about" to "version licence license privacy crash",
        "settings:item:pages" to "rename page title",
        "settings:item:grid" to "columns rows spacing size",
        "settings:top-search-bar" to "search bar top",
        "settings:new-install-boost" to "new app boost ranking",
        "settings:catalog-aliases" to "everyday words aliases search",
        "settings:themes" to "dark light theme colour color",
        "settings:appearance:widget" to "widget style labels icons",
        "settings:dock-mode" to "taskbar dock recents frequent",
        "settings:home-return" to "home page return remember",
        "settings:dock-show-reasons" to "why reasons taskbar labels",
        "settings:hidden-apps" to "hide hidden unhide",
        "settings:archived-apps" to "archive archived restore app",
        "settings:backups" to "restore export import passphrase",
        "settings:automation" to "mcp automation access grants permission",
        "settings:automation:full-access" to "device access setup permission",
        "settings:item:device-access" to "device access setup permission",
        "settings:automation:remote-auth" to "remote token password bearer",
        "settings:automation:control-ports" to "ports mcp websocket listen",
        "settings:automation:tsnet" to "tailscale tsnet remote node",
        "settings:policy" to "policy confirmations approve deny",
        "settings:bridges" to "tasker termux bridges",
        "settings:privileged" to "accessibility notifications shizuku",
        "settings:dataSurface" to "data surface widgets consent",
        "settings:item:html-widgets" to "html widgets packages",
        "settings:diagnostics" to "diagnostics logs health debugger",
        "settings:lifecycle" to "token lifecycle expiry",
        "settings:logging" to "logs logging retention",
        "settings:reset" to "reset erase factory start over",
        "settings:safe-mode" to "safe mode restart recovery",
        "settings:screen:learned" to "learn",
        "settings:item:reset-learned" to "forget clear history learn",
        "settings:item:usage-access" to "usage access permission recency",
        "settings:item:dynamic-frequent" to "frequent dynamic widget",
        "settings:item:graph-search" to
            "learn next follow predict order history",
        "settings:item:query-memory" to
            "learn picks remember typed history",
        "settings:item:graph-surfaces" to
            "taskbar dock Frequent suggestions after",
        "settings:item:undo" to "undo revert restore layout",
        "settings:item:crash-report" to "crash report bug share",
        "settings:item:signing-cert" to "signing certificate sha fingerprint",
        "settings:item:dock-count" to "dock count number apps taskbar",
        "settings:item:gesture-swipe-up" to "gesture swipe tap",
        "settings:item:gesture-swipe-down" to "gesture swipe tap",
        "settings:item:gesture-swipe-left" to "gesture swipe tap",
        "settings:item:gesture-swipe-right" to "gesture swipe tap",
        "settings:item:gesture-double-tap" to "gesture swipe tap",
        "settings:item:gesture-long-press" to "gesture swipe tap",
        "settings:item:gesture-two-finger-up" to "gesture swipe tap",
        "settings:item:gesture-two-finger-down" to "gesture swipe tap",
        "settings:item:version" to "version about build",
    )

    fun forRow(rowId: String): String = byRowId[rowId].orEmpty()
}
