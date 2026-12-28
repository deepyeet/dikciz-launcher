package org.fossify.home.dikciz

import android.view.Gravity
import android.view.View
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSearchFieldDrawable

/**
 * Top search bar (P4-T2, `chrome.topSearchBar`): a search
 * field above the pages, on for fresh installs and off
 * by default for existing homes. Tapping it opens the
 * app drawer search, the same surface swipe-up reaches;
 * it holds no query of its own.
 *
 * Colours come from the palette, which already follows
 * the theme and the light/dark mode, so the bar matches
 * the field in the app list (E6 A3). A colour the owner
 * set in the style defaults still wins.
 */
internal fun DikcizHomeActivity.bindTopSearchBar() {
    val view: TextView = findViewById(R.id.dikciz_top_search_bar)
    topSearchBarView = view
    view.contentDescription =
        getString(R.string.dikciz_p4_top_search_hint)
    view.setOnClickListener {
        openAppDrawer("topSearchBar", focusSearch = true)
        DikcizOwnShortcuts.used(this, DikcizOwnShortcuts.SEARCH)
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
        UiTheme.current.surface,
    )
    val text = DikcizRenderedText.argb(
        style.text?.color,
        UiTheme.current.onSurface,
    )
    view.styleAsSearchField(surface, text)
    view.setHintTextColor(
        if (style.text?.color == null) {
            UiTheme.current.onSurfaceMuted
        } else {
            DikcizRenderedText.hintArgb(text, surface)
        },
    )
    registerAutomationView("launcher:top-search-bar", view)
}

/**
 * A3: the same pill field the app list opens with: 48dp,
 * search icon, Row type. A style colour is the fill.
 */
private fun TextView.styleAsSearchField(surface: Int, text: Int) {
    background = uiSearchFieldDrawable(fill = surface)
    applyUiType(UiTypeRole.Row, color = text)
    gravity = Gravity.CENTER_VERTICAL
    minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
    val side = uiDp(SEARCH_SIDE_PADDING_DP)
    setPaddingRelative(side, 0, side, 0)
    val size = uiDp(SEARCH_ICON_DP)
    val icon = context.getDrawable(UiIcon.Search.drawableRes)?.mutate()?.apply {
        setTint(UiTheme.current.onSurfaceMuted)
        setBounds(0, 0, size, size)
    }
    setCompoundDrawablesRelative(icon, null, null, null)
    compoundDrawablePadding = uiDp(SEARCH_ICON_GAP_DP)
}

private const val SEARCH_SIDE_PADDING_DP = 14
private const val SEARCH_ICON_DP = 20
private const val SEARCH_ICON_GAP_DP = 10

/**
 * B1 chrome colours: dock reason from the effective
 * style (theme merged with style defaults), top bar from
 * the owner's style defaults.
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
    // The theme's own widget colours are dark in light mode:
    // the bar takes only what the owner set (palette else).
    refreshTopSearchBar(chrome, configuration.styleDefaults.widget)
}
