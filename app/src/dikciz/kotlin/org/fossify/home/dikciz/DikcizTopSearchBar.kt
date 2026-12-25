package org.fossify.home.dikciz

import android.view.View
import android.widget.TextView
import org.fossify.home.R

/**
 * Top search bar (P4-T2, `chrome.topSearchBar`): a search
 * field above the pages, on for fresh installs and off
 * by default for existing homes. Tapping it opens the
 * app drawer search, the same surface swipe-up reaches;
 * it holds no query of its own.
 *
 * Colours come from the effective widget style (B1):
 * surface, text and hint follow the active theme, so a
 * light theme draws a light bar with dark text instead
 * of the fixed dark resources. No theme keeps the
 * shipped dark resources exactly.
 */
internal fun DikcizHomeActivity.bindTopSearchBar() {
    val view: TextView = findViewById(R.id.dikciz_top_search_bar)
    topSearchBarView = view
    view.contentDescription =
        getString(R.string.dikciz_p4_top_search_hint)
    view.setOnClickListener {
        openAppDrawer("topSearchBar")
    }
}

internal fun DikcizHomeActivity.refreshTopSearchBar(
    chrome: DikcizChromeConfiguration,
    style: DikcizStyle = DikcizStyle(),
) {
    val view = topSearchBarView ?: return
    val visible = chrome.topSearchBar && !isSafeMode
    view.visibility =
        if (visible) View.VISIBLE else View.GONE
    if (!visible) {
        automationViews.remove("launcher:top-search-bar")
        return
    }
    val surface = DikcizRenderedText.argb(
        style.background?.color,
        org.fossify.home.dikciz.ui.UiTheme.current.surface,
    )
    val text = DikcizRenderedText.argb(
        style.text?.color,
        org.fossify.home.dikciz.ui.UiTheme.current.onSurface,
    )
    view.setBackgroundColor(surface)
    view.setTextColor(text)
    view.setHintTextColor(
        if (style.text?.color == null) {
            org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted
        } else {
            DikcizRenderedText.hintArgb(text, surface)
        },
    )
    registerAutomationView("launcher:top-search-bar", view)
}

/**
 * B1 chrome colours: dock reason + top bar from the
 * effective style (theme merged with style defaults).
 * Extracted from the activity for its line ceiling.
 */
internal fun DikcizHomeActivity.refreshChromeColours(
    chrome: DikcizChromeConfiguration,
    configuration: HomeConfiguration,
) {
    val chromeStyle = (activeTheme?.widgetStyle
        ?: DikcizStyle())
        .mergedWith(configuration.styleDefaults.widget)
    dockView.textColorArgb = DikcizRenderedText.dockArgb(
        chromeStyle.text?.color,
        configuration.launcherBackground
            ?.takeIf { it.wallpaper == null }?.color,
    )
    refreshTopSearchBar(chrome, chromeStyle)
}
