package org.fossify.home.dikciz

import android.appwidget.AppWidgetHostView
import android.graphics.Outline
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import kotlin.math.roundToInt

/**
 * What a provider (Android) widget's frame draws (D30-2a). A provider brings its own surface, so
 * the frame is transparent and only draws what was asked for.
 */
internal data class ProviderWidgetFrame(
    /** The requested style, with the provider inset filled into padding edges nobody set. */
    val style: DikcizStyle,
    /** Padding the style itself asks for, without the inset. */
    val askedPadding: DikcizBoxEdges?,
    val drawsSurface: Boolean,
    val clipsToRadius: Boolean,
)

internal object ProviderWidgetFramePolicy {
    /** Frame padding around the host view unless the style sets that edge. */
    const val INSET_DP = 6

    /**
     * [defaultStyle] (`styleDefaults.widget`) counts only when it sets a visible background (a
     * colour or an opacity, and not opacity 0), so a text or spacing default never puts a card
     * behind a clock or a media pill. The shipped starter's defaults are opacity 0 with every
     * edge 0, which must not remove the inset either. The theme's widget style never counts.
     * [widgetStyle] always counts.
     */
    fun resolve(widgetStyle: DikcizStyle?, defaultStyle: DikcizStyle): ProviderWidgetFrame {
        val background = defaultStyle.background
        val honoursDefaults = (background?.color != null || background?.opacity != null) &&
            background.opacity != 0.0
        val base = if (honoursDefaults) defaultStyle else DikcizStyle()
        val requested = base.mergedWith(widgetStyle)
        val padding = requested.padding
        val inset = DikcizBoxEdges(
            left = padding?.resolveLeft(INSET_DP) ?: INSET_DP,
            top = padding?.resolveTop(INSET_DP) ?: INSET_DP,
            right = padding?.resolveRight(INSET_DP) ?: INSET_DP,
            bottom = padding?.resolveBottom(INSET_DP) ?: INSET_DP,
        )
        val border = requested.border
        return ProviderWidgetFrame(
            style = requested.copy(padding = inset),
            askedPadding = padding,
            drawsSurface = requested.background?.color != null ||
                requested.background?.opacity != null ||
                border?.color != null ||
                border?.widths != null,
            clipsToRadius = border?.radiusDP != null,
        )
    }
}

/** Clips [view] to the same rounded rectangle [DikcizStyleRenderer.createBackground] draws. */
internal fun clipToFrameRadius(view: View, radiusPixels: Float) {
    view.outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val largest = minOf(view.width, view.height) / 2f
            outline.setRoundRect(0, 0, view.width, view.height, radiusPixels.coerceIn(0f, largest.coerceAtLeast(0f)))
        }
    }
    view.clipToOutline = true
}

/**
 * Tells the provider the size of the box it really draws into. The frame inset is already gone
 * from the host view's bounds. The framework subtracts its own default widget padding from
 * whatever it is given, and Frecency zeroes that padding on the host view, so it is added back
 * here to avoid taking it off twice. [onReported] gets the content size in dp when it changes.
 */
internal class ProviderWidgetSizeReporter(private val onReported: (widthDp: Int, heightDp: Int) -> Unit) :
    View.OnLayoutChangeListener {
    private var lastReported: Pair<Int, Int>? = null

    override fun onLayoutChange(
        view: View,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        oldLeft: Int,
        oldTop: Int,
        oldRight: Int,
        oldBottom: Int,
    ) {
        val hostView = view as? AppWidgetHostView ?: return
        if (view.width <= 0 || view.height <= 0) return
        val widthPx = (view.width - view.paddingLeft - view.paddingRight).coerceAtLeast(0)
        val heightPx = (view.height - view.paddingTop - view.paddingBottom).coerceAtLeast(0)
        if (lastReported == widthPx to heightPx) return
        lastReported = widthPx to heightPx

        val density = view.resources.displayMetrics.density
        val frameworkPadding = hostView.appWidgetInfo?.provider
            ?.let { AppWidgetHostView.getDefaultPaddingForWidget(view.context, it, null) }
            ?: Rect()
        val paddingWidthDp = (frameworkPadding.left + frameworkPadding.right) / density
        val paddingHeightDp = (frameworkPadding.top + frameworkPadding.bottom) / density
        val widthDp = widthPx / density
        val heightDp = heightPx / density
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hostView.updateAppWidgetSize(
                Bundle(),
                listOf(SizeF(widthDp + paddingWidthDp, heightDp + paddingHeightDp)),
            )
        } else {
            val reportedWidth = widthDp.roundToInt() + paddingWidthDp.toInt()
            val reportedHeight = heightDp.roundToInt() + paddingHeightDp.toInt()
            @Suppress("DEPRECATION")
            hostView.updateAppWidgetSize(null, reportedWidth, reportedHeight, reportedWidth, reportedHeight)
        }
        onReported(widthDp.roundToInt(), heightDp.roundToInt())
    }
}

/** The height left for the host view inside a cell of [cellHeightPixels]: margins and inset come off once. */
internal fun providerHostHeight(frameView: View, hostView: View, cellHeightPixels: Int): Int {
    val margins = frameView.layoutParams as? ViewGroup.MarginLayoutParams
    val content = hostView.parent as? View
    val taken = (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0) +
        (content?.paddingTop ?: 0) + (content?.paddingBottom ?: 0)
    return (cellHeightPixels - taken).coerceAtLeast(0)
}
