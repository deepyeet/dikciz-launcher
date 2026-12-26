package org.fossify.home.dikciz

import android.app.ActivityOptions
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.isVisible
import org.fossify.home.dikciz.ui.UiMotion

/**
 * PL-9.5: the icon the owner touched, for the start made inside [from], so the app's window can grow out of it.
 *
 * Every start path reads [bounds] and [options]; outside [from] both are null and Android's own transition runs,
 * which is what gestures and remote commands get. Reduce motion (the setting or Android's animator scale) drops the
 * animation and keeps the bounds. Android and device makers are free to ignore either. Main thread only.
 */
internal object DikcizOpeningOrigin {
    private class Origin(val bounds: Rect, val options: Bundle?)

    private var current: Origin? = null

    /** The icon rectangle in screen pixels, as `Intent.sourceBounds` wants it. */
    val bounds: Rect? get() = current?.bounds?.let(::Rect)

    /** Options for the start call. */
    val options: Bundle? get() = current?.options

    /**
     * Runs [launch] as a start from [view]. The rectangle is read now, because the list or folder holding [view] may
     * close before the start. [area] narrows it, in [view]'s own pixels; without it the view's first icon is used.
     */
    fun <T> from(view: View, area: Rect? = null, launch: () -> T): T {
        val previous = current
        current = origin(view, area ?: iconArea(view))
        return try {
            launch()
        } finally {
            current = previous
        }
    }

    private fun origin(view: View, area: Rect): Origin? {
        if (!view.isAttachedToWindow || area.width() <= 0 || area.height() <= 0) return null
        val position = IntArray(2)
        view.getLocationOnScreen(position)
        val bounds = Rect(area).apply { offset(position[0], position[1]) }
        val options = if (UiMotion.reducedMotion(view.context)) {
            null
        } else {
            // A maker's ActivityOptions failing must never stop the app from opening.
            runCatching {
                ActivityOptions.makeClipRevealAnimation(view, area.left, area.top, area.width(), area.height())
                    .toBundle()
            }.getOrNull()
        }
        return Origin(bounds, options)
    }

    /** The first shown picture inside [view], or the whole view. */
    internal fun iconArea(view: View): Rect {
        val whole = Rect(0, 0, view.width, view.height)
        val group = view as? ViewGroup ?: return whole
        val icon = firstIcon(group) ?: return whole
        val area = Rect(0, 0, icon.width, icon.height)
        group.offsetDescendantRectToMyCoords(icon, area)
        return area
    }

    private fun firstIcon(group: ViewGroup): View? {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (!child.isVisible) continue
            if (child is ImageView && child.width > 0 && child.height > 0) return child
            val nested = (child as? ViewGroup)?.let(::firstIcon)
            if (nested != null) return nested
        }
        return null
    }
}
