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
        "settings:item:pages" to "rename page title overview arrange lock",
        "settings:item:grid" to "columns rows spacing size",
        "settings:item:page-dots" to "dots indicator always while moving off",
        "settings:item:notification-dots" to "badge badges unread dot notifications",
        "settings:item:lock-layout" to "lock unlock layout page widget freeze",
        "settings:item:drawer-layout" to "app list drawer grid list layout",
        "settings:item:drawer-category-presentation" to "category sections items cards presentation drawer",
        "settings:item:drawer-section-collapse" to "collapse expand sections one row quick look drawer",
        "settings:item:drawer-app-sort" to "sort apps smart alphabetical recent installed drawer",
        "settings:item:drawer-category-order" to "sort categories order smart custom count drawer",
        "settings:item:drawer-gesture-filter" to "gesture filter jump hold swipe thumb drawer",
        "settings:new-install-boost" to "new app boost ranking",
        "settings:catalog-aliases" to "everyday words aliases search",
        "settings:themes" to "dark light theme colour color",
        "settings:item:appearance-mode" to "system light dark night mode",
        "settings:item:icon-size" to "small standard large icon size",
        "settings:item:icon-shape" to "circle rounded square system icon shape",
        "settings:item:label-lines" to "one line two lines app name label",
        "settings:item:wallpaper" to "wallpaper background picture photo",
        "settings:item:background-fit" to "background picture fit crop stretch",
        "settings:item:background-dim" to "background picture dim darken brightness",
        "settings:appearance:widget" to "widget style labels icons",
        "settings:dock-mode" to "taskbar dock static recents frequent frecency predictive",
        "settings:home-return" to "home page return remember last page",
        "settings:dock-show-reasons" to "why reasons taskbar dock labels",
        "settings:hidden-apps" to "hide hidden unhide",
        "settings:archived-apps" to "archive archived restore app",
        "settings:backups" to "restore export import passphrase",
        "settings:automation" to "mcp automation access grants permission device access setup",
        "settings:automation:full-access" to "device access setup permission",
        "settings:item:device-access" to "device access setup permission",
        "settings:item:search-providers" to "providers web contacts files settings apps search",
        "settings:item:dock-height" to "dock bar height dp size taskbar",
        "settings:item:shortcut-row" to
            "shortcuts buttons chrome toggles row bottom dock",
        "settings:item:categories" to "categories groups filter organize",
        "settings:item:category-taxonomy" to "taxonomy grouping categories purpose life activity regroup",
        "settings:item:auto-categorize-new" to "auto categorize new installs sort into category",
        "settings:item:app-names" to "rename custom app names labels",
        "settings:item:profiles" to "layout profiles switch pages",
        "settings:item:limits" to "limits max pages widgets bytes size",
        "settings:automation:remote-auth" to "remote token password bearer",
        "settings:automation:control-ports" to "ports mcp websocket listen",
        "settings:automation:tsnet" to "tailscale tsnet remote node",
        "settings:policy" to "policy confirmations approve deny",
        "settings:bridges" to "tasker termux bridges",
        "settings:privileged" to "accessibility notifications shizuku",
        "settings:item:root-access" to "root su magisk superuser shell force stop",
        "settings:item:termux" to "termux run_command external apps f-droid github bridge",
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
        "settings:item:dock-labels" to "dock labels names taskbar",
        "settings:item:dock-variable-slot" to "dock slot prediction taskbar",
        "settings:item:suggestions" to "drawer app list predict next",
        "settings:item:group-auto-sort" to
            "groups group folder folders sort order",
        "settings:item:gesture-swipe-up" to "gesture swipe tap open app list search nothing do not disturb",
        "settings:item:gesture-swipe-down" to "gesture swipe tap open app list search nothing do not disturb",
        "settings:item:gesture-swipe-left" to "gesture swipe tap open app list search nothing",
        "settings:item:gesture-swipe-right" to "gesture swipe tap open app list search nothing",
        "settings:item:gesture-double-tap" to "gesture swipe tap open app list search nothing",
        "settings:item:gesture-long-press" to "gesture swipe tap open app list search nothing",
        "settings:item:gesture-two-finger-up" to "gesture swipe tap open app list search nothing",
        "settings:item:gesture-two-finger-down" to "gesture swipe tap open app list search nothing",
        "settings:item:version" to "version about build",
        "settings:item:introduction" to "introduction welcome tour first start setup again",
    )

    fun forRow(rowId: String): String = byRowId[rowId].orEmpty()
}
