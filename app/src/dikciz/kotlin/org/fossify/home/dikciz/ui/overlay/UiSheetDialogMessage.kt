package org.fossify.home.dikciz.ui.overlay

import org.fossify.home.R
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * Kit sheet (plan 1.7): from below, handle, follows the
 * finger (host drag), at most 75% height, then scrolls.
 * Width at most 640dp.
 *
 * The card has no horizontal padding: the title brings its
 * own 16dp, rows bring theirs (as in the menu), and a
 * caller wraps any other content in 16dp itself. The host
 * adds the system bar to the bottom padding.
 */
internal object UiSheet {
    fun show(
        host: UiOverlayHost,
        title: CharSequence?,
        content: View,
        onDismiss: () -> Unit = {},
    ): UiOverlayHost.Entry {
        val context = host.context
        val palette = UiTheme.current
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable()
                .apply {
                    shape =
                        android.graphics.drawable.GradientDrawable
                            .RECTANGLE
                    setColor(palette.surfaceRaised)
                    val radius = uiDp(UiSize.CORNER_DIALOG_DP)
                        .toFloat()
                    // Top corners rounded, bottom square: the
                    // sheet is full-bleed at the window edge.
                    cornerRadii = floatArrayOf(
                        radius, radius, radius, radius,
                        0f, 0f, 0f, 0f,
                    )
                }
            elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
            clipToOutline = true
            isClickable = true
            setPadding(
                0,
                uiDp(UiSize.spacingDp[2]),
                0,
                uiDp(UiSize.SCREEN_MARGIN_DP),
            )
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            )
            minimumWidth = 0
        }
        // Handle.
        card.addView(View(context).apply {
            background = uiSurfaceDrawable(
                fill = palette.outline,
                cornerDp = UiSize.CORNER_DIALOG_DP,
            )
            val width = uiDp(32)
            val height = uiDp(4)
            layoutParams = LinearLayout.LayoutParams(width, height)
                .apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = uiDp(UiSize.spacingDp[3])
                }
            contentDescription = context.getString(R.string.dikciz_kit_drag_to_close)
        })
        if (title != null) {
            card.addView(TextView(context).apply {
                text = title
                applyUiType(
                    UiTypeRole.DialogTitle,
                    color = palette.onSurface,
                )
                maxLines = Int.MAX_VALUE
                ellipsize = null
                val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
                setPadding(
                    horizontal,
                    0,
                    horizontal,
                    uiDp(UiSize.spacingDp[1]),
                )
            })
        }
        val scroll = CappedScrollView(
            context,
            maxHeightPx = 0,
            maxHeightProvider = {
                val h = host.height.takeIf { it > 0 }
                    ?: context.resources.displayMetrics.heightPixels
                (h * UiSize.SHEET_MAX_HEIGHT_FRACTION).toInt()
            },
        )
        (content.parent as? android.view.ViewGroup)?.removeView(content)
        scroll.addView(content)
        card.addView(scroll)
        return host.showSheet(card, title?.toString() ?: "Sheet", onDismiss)
    }

}

/**
 * Kit dialog (plan 1.7): only for questions that need an
 * answer. At most one filled button; the verb is on the
 * button; Close if nothing can be lost, Cancel if something
 * was entered. The host sets the width: host width minus
 * 32dp, at most 560dp.
 */
internal data class UiDialogAction(
    val label: CharSequence,
    val kind: UiButtonKind = UiButtonKind.Text,
    /** Close/Cancel: goes last when the actions stack. */
    val dismisses: Boolean =
        label.toString() == "Close" || label.toString() == "Cancel",
    val onClick: () -> Unit = {},
)

internal object UiDialog {
    fun show(
        host: UiOverlayHost,
        title: CharSequence,
        message: CharSequence? = null,
        content: View? = null,
        actions: List<UiDialogAction>,
        cancellable: Boolean = true,
        onDismiss: () -> Unit = {},
    ): UiOverlayHost.Entry? {
        require(actions.count { it.kind == UiButtonKind.Filled } <= 1) {
            "a dialog has at most one filled button"
        }
        val context = host.context
        val palette = UiTheme.current
        lateinit var entryRef: () -> UiOverlayHost.Entry?
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_DIALOG_DP,
            )
            elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
            clipToOutline = true
            isClickable = true
            val padding = uiDp(UiSize.spacingDp[4])
            setPadding(padding, padding, padding, padding)
        }
        card.addView(TextView(context).apply {
            text = title
            applyUiType(
                UiTypeRole.DialogTitle,
                color = palette.onSurface,
            )
            maxLines = Int.MAX_VALUE
            ellipsize = null
        })
        // Message and content scroll under a height cap so
        // the title and actions never leave the screen
        // (large font, long text, keyboard up).
        if (message != null || content != null) {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            if (message != null) {
                column.addView(TextView(context).apply {
                    text = message
                    applyUiType(
                        UiTypeRole.Body,
                        color = palette.onSurfaceMuted,
                    )
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                    setPadding(0, uiDp(UiSize.spacingDp[2]), 0, 0)
                })
            }
            if (content != null) {
                (content.parent as? android.view.ViewGroup)
                    ?.removeView(content)
                column.addView(content)
            }
            val scroll = CappedScrollView(
                context,
                maxHeightPx = 0,
                maxHeightProvider = {
                    val windowHeight = host.height.takeIf { it > 0 }
                        ?: context.resources.displayMetrics.heightPixels
                    (windowHeight * UiSize.DIALOG_MAX_HEIGHT_FRACTION).toInt()
                },
            )
            scroll.addView(column)
            // Weighted: the scroll gives way, never the
            // (possibly stacked) actions below it.
            card.addView(
                scroll,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
        }
        val actionRow = UiDialogActionRow(context).apply {
            setPadding(0, uiDp(UiSize.spacingDp[4]), 0, 0)
        }
        actions.forEach { action ->
            actionRow.addAction(
                UiButton.create(
                    context,
                    action.label,
                    action.kind,
                    onClick = {
                        entryRef()?.let { host.dismiss(it) }
                        action.onClick()
                    },
                ),
                action.dismisses,
            )
        }
        card.addView(actionRow)
        var shown: UiOverlayHost.Entry? = null
        entryRef = { shown }
        shown = host.showDialog(
            card,
            title.toString(),
            cancellable = cancellable,
            onDismiss = onDismiss,
        )
        return shown
    }

    /** Confirmation with the verb on the button (P-8). */
    fun confirm(
        host: UiOverlayHost,
        title: CharSequence,
        message: CharSequence,
        confirmLabel: CharSequence,
        destructive: Boolean = false,
        hasInput: Boolean = false,
        onConfirm: () -> Unit,
    ): UiOverlayHost.Entry? = show(
        host = host,
        title = title,
        message = message,
        actions = listOf(
            UiDialogAction(
                label = if (hasInput) "Cancel" else "Close",
            ),
            UiDialogAction(
                label = confirmLabel,
                kind = if (destructive) {
                    UiButtonKind.Delete
                } else {
                    UiButtonKind.Filled
                },
                onClick = onConfirm,
            ),
        ),
    )
}

/**
 * Kit message (plan 1.7): at the bottom, one at a time,
 * with Undo if Undo is possible, read out by TalkBack.
 * Replaces toasts inside the Home window.
 */
internal object UiMessage {
    fun show(
        host: UiOverlayHost,
        text: CharSequence,
        actionLabel: CharSequence? = null,
        onAction: (() -> Unit)? = null,
        secondActionLabel: CharSequence? = null,
        onSecondAction: (() -> Unit)? = null,
        timeoutMs: Long = UiOverlayHost.MESSAGE_TIMEOUT_MS,
    ): UiOverlayHost.Entry {
        val context = host.context
        val palette = UiTheme.current
        lateinit var entry: UiOverlayHost.Entry
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.divider,
            )
            elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
            clipToOutline = true
            isClickable = true
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            val start = uiDp(UiSize.SCREEN_MARGIN_DP)
            if (actionLabel != null && onAction != null) {
                // The 48dp action makes the height.
                val vertical = uiDp(UiSize.spacingDp[0])
                setPaddingRelative(
                    start,
                    vertical,
                    uiDp(UiSize.spacingDp[1]),
                    vertical,
                )
            } else {
                val vertical = uiDp(UiSize.spacingDp[2])
                setPaddingRelative(start, vertical, start, vertical)
            }
        }
        card.addView(TextView(context).apply {
            this.text = text
            applyUiType(UiTypeRole.Body, color = palette.onSurface)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            )
        })
        fun addAction(
            label: CharSequence?,
            action: (() -> Unit)?,
        ) {
            if (label == null || action == null) return
            card.addView(
                UiButton.create(
                    context,
                    label,
                    UiButtonKind.Text,
                    onClick = {
                        host.dismiss(entry)
                        action()
                    },
                ).apply {
                    val minimum = uiDp(UiSize.TOUCH_TARGET_DP)
                    minWidth = minimum
                    minimumWidth = minimum
                    val horizontal = uiDp(UiSize.spacingDp[2])
                    setPaddingRelative(
                        horizontal,
                        paddingTop,
                        horizontal,
                        paddingBottom,
                    )
                    setTextColor(palette.accent)
                },
            )
        }
        addAction(actionLabel, onAction)
        addAction(secondActionLabel, onSecondAction)
        entry = host.showMessage(card, text.toString(), timeoutMs)
        return entry
    }

    fun showUndo(
        host: UiOverlayHost,
        text: CharSequence,
        onUndo: () -> Unit,
    ): UiOverlayHost.Entry = show(
        host = host,
        text = text,
        actionLabel = "Undo",
        onAction = onUndo,
        timeoutMs = UNDO_TIMEOUT_MS,
    )

    private const val UNDO_TIMEOUT_MS = 6_000L
}


/**
 * Scroll view capped at a maximum height (sheet 75%, menu 60%).
 * Draws a 24dp bottom fade into the card surface colour while more
 * content follows below the viewport (N5, shared by menus and sheets).
 */
internal class CappedScrollView(
    context: Context,
    private val maxHeightPx: Int,
    private val fadeColorProvider: () -> Int = { UiTheme.current.surfaceRaised },
    private val maxHeightProvider: (() -> Int)? = null,
) : ScrollView(context) {
    private val fadePaint = android.graphics.Paint()
    private var lastFadeTop: Float = Float.NaN
    private var lastFadeBottom: Float = Float.NaN
    private var lastFadeColor: Int = 0

    internal val bottomFadeHeightPx: Int
        get() = uiDp(BOTTOM_FADE_DP)

    internal val isShowingBottomFade: Boolean
        get() = canScrollVertically(1)

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val effectiveMax = maxHeightProvider?.invoke() ?: maxHeightPx
        val capped = if (effectiveMax > 0) {
            MeasureSpec.makeMeasureSpec(
                minOf(
                    MeasureSpec.getSize(heightMeasureSpec)
                        .takeIf { it > 0 } ?: effectiveMax,
                    effectiveMax,
                ),
                MeasureSpec.AT_MOST,
            )
        } else {
            heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, capped)
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        if (width <= 0 || height <= 0 || !canScrollVertically(1)) return
        val fadePx = bottomFadeHeightPx
        if (fadePx <= 0) return
        val insetPx = uiDp(UiSize.spacingDp[1]).toFloat()
        val left = (scrollX + paddingLeft).toFloat() + insetPx
        val right = (scrollX + width - paddingRight).toFloat() - insetPx
        val bottom = (scrollY + height - paddingBottom).toFloat()
        val top = (bottom - fadePx).coerceAtLeast((scrollY + paddingTop).toFloat())
        if (right <= left || bottom <= top) return
        val fadeColor = fadeColorProvider()
        val transparent = fadeColor and 0x00FFFFFF
        if (lastFadeTop != top || lastFadeBottom != bottom || lastFadeColor != fadeColor) {
            fadePaint.shader = android.graphics.LinearGradient(
                0f,
                top,
                0f,
                bottom,
                transparent,
                fadeColor,
                android.graphics.Shader.TileMode.CLAMP,
            )
            lastFadeTop = top
            lastFadeBottom = bottom
            lastFadeColor = fadeColor
        }
        canvas.drawRect(left, top, right, bottom, fadePaint)
    }

    internal companion object {
        const val BOTTOM_FADE_DP = 24
    }
}
