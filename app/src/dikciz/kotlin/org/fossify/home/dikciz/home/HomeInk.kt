package org.fossify.home.dikciz.home

import android.graphics.Color
import android.widget.TextView
import org.fossify.home.dikciz.DikcizCellInk
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizRenderedText
import org.fossify.home.dikciz.DikcizStyle
import org.fossify.home.dikciz.DikcizSuggestionsWidgetView
import org.fossify.home.dikciz.HomeWidget
import org.fossify.home.dikciz.SuggestionsHomeWidget
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.uiWallpaperShadow

/*
 * A1: one rule for text on Home. With no card behind it,
 * text uses onWallpaper and the wallpaper shadow. A colour
 * the user set in a style (the widget's own, or the style
 * defaults) wins. A theme's text colour belongs to the
 * theme's card, so it applies only where that card is drawn.
 */

private const val CARD_MINIMUM_ALPHA = 128

/** The colour the user set for this widget's text, if any. */
private fun DikcizHomeActivity.userTextColor(widget: HomeWidget): String? =
    widget.style?.text?.color
        ?: homeConfiguration?.styleDefaults?.widget?.text?.color

/** Apply the wallpaper pair to text with no card behind it. */
internal fun DikcizHomeActivity.applyWallpaperInk(
    view: TextView,
    widget: HomeWidget,
) {
    view.setTextColor(
        DikcizRenderedText.argb(
            userTextColor(widget),
            UiTheme.current.onWallpaper,
        ),
    )
    view.uiWallpaperShadow()
}

/** Every Home app or folder name: one label, one colour rule. */
internal fun DikcizHomeActivity.configureHomeName(
    label: UiLabel,
    widget: HomeWidget,
    name: CharSequence,
    style: DikcizStyle,
) {
    label.configure(
        name = name,
        allowSecondLine = org.fossify.home.dikciz.LauncherDesignTokens.labelLines >= 2,
        sizeSp = style.text?.sizeSP?.toFloat() ?: UiTypeRole.Label.sizeSp,
        color = UiTheme.current.onWallpaper,
        shadow = true,
    )
    dikcizStyleRenderer.applyTextStyle(label, style)
    applyWallpaperInk(label, widget)
}

/** Text colours of the Frequent widget, from what is behind it. */
internal fun DikcizHomeActivity.frequentInk(
    widget: SuggestionsHomeWidget,
): DikcizCellInk {
    val palette = UiTheme.current
    val style = selectedWidgetStyle(widget)
    val frame = dikcizStyleRenderer.resolveWidgetFrameStyle(
        style = style,
        isEnabled = widget.enabled,
        defaultCornerRadiusPixels = 0f,
    )
    val userColor = userTextColor(widget)
    if (Color.alpha(frame.backgroundColor) < CARD_MINIMUM_ALPHA) {
        val name = DikcizRenderedText.argb(userColor, palette.onWallpaper)
        return DikcizCellInk(name = name, reason = name, onWallpaper = true)
    }
    val name = DikcizRenderedText.argb(
        userColor ?: style.text?.color,
        palette.onSurface,
    )
    // The muted role is paired with the default card only.
    val plainCard = userColor == null && style.background?.color == null
    return DikcizCellInk(
        name = name,
        reason = if (plainCard) palette.onSurfaceMuted else name,
        onWallpaper = false,
    )
}

internal fun DikcizHomeActivity.applyFrequentInk(
    view: DikcizSuggestionsWidgetView,
    widget: SuggestionsHomeWidget,
) {
    val ink = frequentInk(widget)
    view.textColorArgb = ink.name
    view.reasonColorArgb = ink.reason
    view.onWallpaper = ink.onWallpaper
}
