package org.fossify.home.dikciz

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.TextView
import org.fossify.home.R

/**
 * PL-10.2: one TalkBack stop per Home widget. The widget's frame
 * covers the whole cell, so it is what a finger finds: it speaks,
 * opens and offers every action. The tile and the drag surface
 * inside it stay in the tree, with their words and bounds, but are
 * not stops of their own.
 */
internal fun DikcizHomeActivity.installWidgetTalkBack(frame: ViewGroup, widget: HomeWidget) {
    if (widget is QuarantinedHomeWidget) return
    val editable = homeConfiguration?.pages
        ?.firstOrNull { it.findWidget(widget.id) != null }?.locked != true &&
        !widget.locked && !isSafeMode
    var appActions: (() -> Boolean)? = null
    var options: Pair<String, () -> Boolean>? = null
    var standsFor: DikcizAccessibilityActions.StandsFor? = null
    when (widget) {
        is AppHomeWidget -> {
            val component = tileTarget(widget).first
            if (component != null) {
                standsFor = standsForTile(frame) {
                    getString(R.string.dikciz_app_state_turned_off).takeIf {
                        DikcizAppState.isTurnedOff(this, component.packageName)
                    }
                }
                appActions = {
                    showHomeTileAppMenu(widget, frame)
                    true
                }
                quietWidgetChildren(frame)
            }
        }

        is AppGroupHomeWidget -> {
            val members = { (homeTileOf(frame) as? DikcizHomeActivity.AppGroupTile)?.applications?.size }
            standsFor = standsForTile(frame) {
                members()?.let { getString(R.string.dikciz_a11y_folder_state, it) }
            }
            options = getString(R.string.dikciz_a11y_folder_options) to {
                showFolderMenu(widget, frame)
                true
            }
            quietWidgetChildren(frame)
        }

        is HtmlHomeWidget -> {
            val page = homeConfiguration?.pages?.firstOrNull { it.findWidget(widget.id) != null }
            if (page != null) {
                options = getString(R.string.dikciz_a11y_widget_options) to {
                    showHtmlWidgetActions(page.id, widget.id)
                    true
                }
            }
            (0 until frame.childCount).forEach { installHoldActionsOnWords(frame.getChildAt(it)) }
            standsFor = DikcizAccessibilityActions.StandsFor(clickTarget = { null }, state = { stateWords(frame) })
        }

        else -> {
            if (editable) {
                options = getString(R.string.dikciz_a11y_widget_options) to { frame.performLongClick() }
            }
            quietSurfaces(frame)
            standsFor = DikcizAccessibilityActions.StandsFor(clickTarget = { null }, state = { stateWords(frame) })
        }
    }
    installWidgetDragAccessibilityActions(frame, widget, appActions, options, standsFor)
}

/** A finger holds the empty space of a page; TalkBack gets the page as a stop with that action. */
internal fun describePageForTalkBack(canvas: View, page: HomePage) {
    canvas.contentDescription = if (page.widgets.isEmpty()) {
        null
    } else {
        canvas.context.getString(R.string.dikciz_a11y_page, page.title)
    }
    if (page.widgets.isNotEmpty()) {
        DikcizAccessibilityActions.installHoldAction(
            canvas,
            canvas.context.getString(R.string.dikciz_a11y_home_menu),
        )
    }
}

private fun homeTileOf(frame: ViewGroup): View? {
    val content = frame.getChildAt(0) as? ViewGroup ?: return null
    return content.getChildAt(0)?.takeIf {
        it is DikcizAppShortcutTileView || it is DikcizHomeActivity.AppGroupTile || it is Button
    }
}

private fun standsForTile(frame: ViewGroup, state: () -> CharSequence?) =
    DikcizAccessibilityActions.StandsFor(clickTarget = { homeTileOf(frame) }, state = state)

private fun DikcizHomeActivity.quietWidgetChildren(frame: ViewGroup) {
    homeTileOf(frame)?.let { tile ->
        DikcizAccessibilityActions.quiet(tile)
        // The dot and "paused" are spoken by the stop, as they were by the tile.
        DikcizDots.speakFor(frame, tile)
    }
    for (index in 1 until frame.childCount) {
        DikcizAccessibilityActions.quiet(frame.getChildAt(index))
    }
}

/** "Widget could not load" and its like, which the frame's name would otherwise hide. */
private fun stateWords(view: View): CharSequence? =
    view.getTag(R.id.dikciz_a11y_state) as? CharSequence
        ?: (view as? ViewGroup)?.let { group ->
            (0 until group.childCount).firstNotNullOfOrNull { stateWords(group.getChildAt(it)) }
        }

/** A widget's own hold surface does what the frame's "Widget options" does. */
private fun quietSurfaces(view: View) {
    if (view is DikcizSuggestionsWidgetView || view is DikcizCategoriesWidgetView) {
        DikcizAccessibilityActions.quiet(view)
        return
    }
    if (view is ViewGroup) {
        (0 until view.childCount).forEach { quietSurfaces(view.getChildAt(it)) }
    }
}

/**
 * The "inactive" note and the activation and consent cards of an
 * HTML widget can be held for its options: name that. The web
 * page itself keeps Android's own accessibility.
 */
private fun installHoldActionsOnWords(view: View) {
    if (view.isLongClickable && view !is WebView && view !is Button) {
        DikcizAccessibilityActions.installHoldAction(
            view,
            view.context.getString(R.string.dikciz_a11y_widget_options),
        )
        return
    }
    if (view is ViewGroup) {
        (0 until view.childCount).forEach { installHoldActionsOnWords(view.getChildAt(it)) }
    }
}
