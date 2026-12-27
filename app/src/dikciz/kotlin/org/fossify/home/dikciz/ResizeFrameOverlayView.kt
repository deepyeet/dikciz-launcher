package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * PL-6.4 unified resize frame overlay: ONE frame in the home overlay host
 * that moves with every resize step, draws only allowed handles, displays
 * the live "3 × 2" cell size pill, and places the two Fill Width / Fill
 * Height buttons OUTSIDE the widget content (A2 frame rule: surfaceRaised
 * + 1dp divider stroke).
 */
internal class ResizeFrameOverlayView(
    context: Context,
    widgetTitle: String,
    private val constraints: WidgetResizeConstraints,
    private val tuning: GestureTuning,
    private val onFillWidth: () -> Unit,
    private val onFillHeight: () -> Unit,
) : FrameLayout(context) {

    val allowedHandles: Set<WidgetResizeHandle> =
        DikcizResizeGeometry.allowedHandles(constraints)

    var currentFrameDp: DpRect = DpRect(0f, 0f, 0f, 0f)
        private set

    var isRejected: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            updateFrameOutline()
        }

    val frameOutlineView: FrameLayout = FrameLayout(context).apply {
        contentDescription = context.getString(
            R.string.dikciz_widget_resize_frame_description,
            widgetTitle,
        )
        elevation = uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
    }

    val handleViews: Map<WidgetResizeHandle, View>

    val sizeBadgeView: TextView = TextView(context).apply {
        gravity = Gravity.CENTER
        applyUiType(UiTypeRole.Label, color = UiTheme.current.onSurface)
        val padH = uiDp(10)
        val padV = uiDp(4)
        setPadding(padH, padV, padH, padV)
        elevation = uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
        background = uiSurfaceDrawable(
            fill = UiTheme.current.surfaceRaised,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = UiTheme.current.divider,
            strokeDp = 1,
        )
    }

    val fillWidthButton: TextView = createFillControl(
        symbol = context.getString(R.string.dikciz_widget_resize_fill_width_symbol),
        description = context.getString(R.string.dikciz_widget_resize_fill_width, widgetTitle),
        visible = constraints.allowHorizontal,
        onClick = onFillWidth,
    )

    val fillHeightButton: TextView = createFillControl(
        symbol = context.getString(R.string.dikciz_widget_resize_fill_height_symbol),
        description = context.getString(R.string.dikciz_widget_resize_fill_height, widgetTitle),
        visible = constraints.allowVertical,
        onClick = onFillHeight,
    )

    private val borderView: FrameBorderView = FrameBorderView(context)
    private var actionBarView: View? = null
    private var lastWidgetRectDp: DpRect? = null
    private var lastScreenRectDp: DpRect? = null
    private var lastCell: DikcizGridRectangle? = null

    /**
     * PL-6 S3: attach a kit horizontal widget action bar (Style/Edit/Lock/Remove)
     * inside this overlay so [updateLayout] keeps it clear of both the widget
     * frame and the outside fill buttons without using a legacy PopupWindow.
     */
    fun attachActionBar(bar: View) {
        detachActionBar()
        (bar.parent as? android.view.ViewGroup)?.removeView(bar)
        actionBarView = bar
        addView(
            bar,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )
        val wRect = lastWidgetRectDp
        val sRect = lastScreenRectDp
        val cell = lastCell
        if (wRect != null && sRect != null && cell != null) {
            updateLayout(wRect, sRect, cell)
        }
    }

    fun detachActionBar() {
        actionBarView?.let { removeView(it) }
        actionBarView = null
    }

    fun isTouchOnActionBar(rawX: Float, rawY: Float): Boolean =
        actionBarView?.let {
            it.visibility == VISIBLE && rawPointInsideView(it, rawX, rawY)
        } == true

    init {
        clipChildren = false
        clipToPadding = false
        frameOutlineView.addView(
            borderView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        val handles = linkedMapOf<WidgetResizeHandle, View>()
        for (handle in allowedHandles) {
            val dot = HandleDotView(context).apply {
                contentDescription = context.getString(
                    R.string.dikciz_widget_resize_handle_description,
                    handle.semanticSuffix,
                )
                tag = handle
            }
            handles[handle] = dot
            frameOutlineView.addView(
                dot,
                LayoutParams(uiDp(HANDLE_DOT_DP), uiDp(HANDLE_DOT_DP)),
            )
        }
        handleViews = handles
        addView(frameOutlineView)
        addView(
            sizeBadgeView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT),
        )
        addView(
            fillWidthButton,
            LayoutParams(uiDp(UiSize.TOUCH_TARGET_DP), uiDp(UiSize.TOUCH_TARGET_DP)),
        )
        addView(
            fillHeightButton,
            LayoutParams(uiDp(UiSize.TOUCH_TARGET_DP), uiDp(UiSize.TOUCH_TARGET_DP)),
        )
        updateFrameOutline()
    }

    private fun createFillControl(
        symbol: String,
        description: String,
        visible: Boolean,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        text = symbol
        contentDescription = description
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        visibility = if (visible) VISIBLE else GONE
        applyUiType(UiTypeRole.Button, color = UiTheme.current.onSurface)
        background = uiSurfaceDrawable(
            fill = UiTheme.current.surfaceRaised,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = UiTheme.current.divider,
            ripple = uiRippleColor(UiTheme.current.accent),
            strokeDp = 1,
        )
        elevation = uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
        setOnClickListener { onClick() }
    }

    private fun updateFrameOutline() {
        borderView.rejected = isRejected
        handleViews.values.forEach { view ->
            (view as? HandleDotView)?.rejected = isRejected
        }
        val palette = UiTheme.current
        sizeBadgeView.background = uiSurfaceDrawable(
            fill = if (isRejected) palette.errorContainer else palette.surfaceRaised,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = if (isRejected) palette.error else palette.divider,
            strokeDp = 1,
        )
        sizeBadgeView.setTextColor(
            if (isRejected) palette.onErrorContainer else palette.onSurface,
        )
    }

    /** Moves the frame, handles, "3 × 2" badge, outside fill buttons, and action bar in lockstep. */
    @SuppressLint("RtlHardcoded")
    fun updateLayout(
        widgetRectDp: DpRect,
        screenRectDp: DpRect,
        cell: DikcizGridRectangle,
    ) {
        lastWidgetRectDp = widgetRectDp
        lastScreenRectDp = screenRectDp
        lastCell = cell
        val density = resources.displayMetrics.density
        val frame = DikcizResizeGeometry.frameRect(widgetRectDp, screenRectDp, tuning)
        currentFrameDp = frame
        val frameW = (frame.width * density).roundToInt().coerceAtLeast(1)
        val frameH = (frame.height * density).roundToInt().coerceAtLeast(1)
        val frameL = (frame.left * density).roundToInt()
        val frameT = (frame.top * density).roundToInt()
        frameOutlineView.layoutParams = LayoutParams(frameW, frameH, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = frameL
            topMargin = frameT
        }

        val targets = DikcizResizeGeometry.handleTargets(frame, tuning)
        val dotPx = uiDp(HANDLE_DOT_DP)
        for ((handle, dotView) in handleViews) {
            val target = targets[handle] ?: continue
            val targetPx = (target.width * density).roundToInt()
            dotView.layoutParams = LayoutParams(dotPx, dotPx, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = ((target.left - frame.left) * density).roundToInt() +
                    (targetPx - dotPx) / 2
                topMargin = ((target.top - frame.top) * density).roundToInt() +
                    (targetPx - dotPx) / 2
            }
        }

        // Size badge "3 × 2" + outside fill buttons: guaranteed zero overlap.
        sizeBadgeView.text = DikcizResizeGeometry.sizeLabel(cell)
        sizeBadgeView.contentDescription = context.getString(
            R.string.dikciz_resize_size_description,
            cell.columnSpan,
            cell.rowSpan,
        )
        sizeBadgeView.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val badgeW = sizeBadgeView.measuredWidth
        val badgeH = sizeBadgeView.measuredHeight
        val gapPx = uiDp(BADGE_GAP_DP)
        val screenWPx = (screenRectDp.width * density).roundToInt()
        val btnPx = uiDp(UiSize.TOUCH_TARGET_DP)

        val fillRects = DikcizResizeGeometry.fillButtonRects(
            frame = frame,
            screen = screenRectDp,
            buttonSizeDp = UiSize.TOUCH_TARGET_DP.toFloat(),
            gapDp = BADGE_GAP_DP.toFloat(),
        )
        val fillTopPx = (fillRects.widthButton.top * density).roundToInt()
        val fillBelowFrame = fillTopPx + btnPx / 2 >= frameT + frameH / 2

        val badgeFitsOpposite = if (fillBelowFrame) {
            frameT - gapPx - badgeH >= gapPx
        } else {
            val screenHPx = (screenRectDp.height * density).roundToInt()
            frameT + frameH + gapPx + badgeH <= screenHPx - gapPx
        }

        val showWidth = fillWidthButton.visibility == VISIBLE
        val showHeight = fillHeightButton.visibility == VISIBLE

        if (badgeFitsOpposite) {
            // Badge sits centred on the opposite outside edge from the fill buttons.
            val badgeLeft = (frameL + (frameW - badgeW) / 2)
                .coerceIn(gapPx, (screenWPx - badgeW - gapPx).coerceAtLeast(gapPx))
            val badgeTop = if (fillBelowFrame) {
                frameT - gapPx - badgeH
            } else {
                frameT + frameH + gapPx
            }
            sizeBadgeView.layoutParams = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.LEFT,
            ).apply {
                leftMargin = badgeLeft
                topMargin = badgeTop
            }
            val visibleButtons = (if (showWidth) 1 else 0) + (if (showHeight) 1 else 0)
            val rowW = visibleButtons * btnPx + (visibleButtons - 1).coerceAtLeast(0) * gapPx
            var curX = (frameL + (frameW - rowW) / 2)
                .coerceIn(gapPx, (screenWPx - rowW - gapPx).coerceAtLeast(gapPx))
            if (showWidth) {
                fillWidthButton.layoutParams = LayoutParams(btnPx, btnPx, Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = curX
                    topMargin = fillTopPx
                }
                curX += btnPx + gapPx
            }
            if (showHeight) {
                fillHeightButton.layoutParams = LayoutParams(btnPx, btnPx, Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = curX
                    topMargin = fillTopPx
                }
            }
        } else {
            // Near top/bottom screen edge: place badge + fill buttons in one clean non-overlapping outside row.
            val itemCount = 1 + (if (showWidth) 1 else 0) + (if (showHeight) 1 else 0)
            val totalW = badgeW +
                (if (showWidth) btnPx else 0) +
                (if (showHeight) btnPx else 0) +
                (itemCount - 1) * gapPx
            var curX = (frameL + (frameW - totalW) / 2)
                .coerceIn(gapPx, (screenWPx - totalW - gapPx).coerceAtLeast(gapPx))
            val badgeTop = fillTopPx + ((btnPx - badgeH) / 2).coerceAtLeast(0)
            sizeBadgeView.layoutParams = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.LEFT,
            ).apply {
                leftMargin = curX
                topMargin = badgeTop
            }
            curX += badgeW + gapPx
            if (showWidth) {
                fillWidthButton.layoutParams = LayoutParams(btnPx, btnPx, Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = curX
                    topMargin = fillTopPx
                }
                curX += btnPx + gapPx
            }
            if (showHeight) {
                fillHeightButton.layoutParams = LayoutParams(btnPx, btnPx, Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = curX
                    topMargin = fillTopPx
                }
            }
        }
        layoutActionBar(
            ActionBarLayoutContext(
                frameL = frameL,
                frameT = frameT,
                frameW = frameW,
                frameH = frameH,
                fillTopPx = fillTopPx,
                btnPx = btnPx,
                fillBelowFrame = fillBelowFrame,
                badgeFitsOpposite = badgeFitsOpposite,
                badgeH = badgeH,
                gapPx = gapPx,
                screenWPx = screenWPx,
                screenHPx = (screenRectDp.height * density).roundToInt(),
            ),
        )
        requestLayout()
    }

    private data class ActionBarLayoutContext(
        val frameL: Int,
        val frameT: Int,
        val frameW: Int,
        val frameH: Int,
        val fillTopPx: Int,
        val btnPx: Int,
        val fillBelowFrame: Boolean,
        val badgeFitsOpposite: Boolean,
        val badgeH: Int,
        val gapPx: Int,
        val screenWPx: Int,
        val screenHPx: Int,
    )

    @SuppressLint("RtlHardcoded")
    private fun layoutActionBar(ctx: ActionBarLayoutContext) {
        val bar = actionBarView ?: return
        val maxBarW = (ctx.screenWPx - 2 * ctx.gapPx).coerceAtLeast(1)
        bar.measure(
            MeasureSpec.makeMeasureSpec(maxBarW, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val barW = bar.measuredWidth.coerceAtMost(maxBarW)
        val barH = bar.measuredHeight
        val barLeft = (ctx.frameL + (ctx.frameW - barW) / 2)
            .coerceIn(ctx.gapPx, (ctx.screenWPx - barW - ctx.gapPx).coerceAtLeast(ctx.gapPx))
        val barTop = if (ctx.fillBelowFrame) {
            val belowFill = ctx.fillTopPx + ctx.btnPx + ctx.gapPx
            val aboveAnchor = if (ctx.badgeFitsOpposite) {
                ctx.frameT - ctx.gapPx - ctx.badgeH - ctx.gapPx
            } else {
                ctx.frameT - ctx.gapPx
            }
            when {
                belowFill + barH <= ctx.screenHPx - ctx.gapPx -> belowFill
                aboveAnchor - barH >= ctx.gapPx -> aboveAnchor - barH
                else -> (ctx.screenHPx - barH - ctx.gapPx).coerceAtLeast(ctx.gapPx)
            }
        } else {
            val belowAnchor = if (ctx.badgeFitsOpposite) {
                ctx.frameT + ctx.frameH + ctx.gapPx + ctx.badgeH + ctx.gapPx
            } else {
                ctx.frameT + ctx.frameH + ctx.gapPx
            }
            val aboveFill = ctx.fillTopPx - ctx.gapPx - barH
            when {
                belowAnchor + barH <= ctx.screenHPx - ctx.gapPx -> belowAnchor
                aboveFill >= ctx.gapPx -> aboveFill
                else -> ctx.gapPx
            }
        }
        bar.layoutParams = LayoutParams(barW, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = barLeft
            topMargin = barTop
        }
    }

    /** True when raw screen coordinates hit one of the outside fill buttons. */
    fun isTouchOnFillButton(rawX: Float, rawY: Float): Boolean =
        (fillWidthButton.visibility == VISIBLE && rawPointInsideView(fillWidthButton, rawX, rawY)) ||
            (fillHeightButton.visibility == VISIBLE && rawPointInsideView(fillHeightButton, rawX, rawY))

    private class FrameBorderView(context: Context) : View(context) {
        var rejected: Boolean = false
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val palette = UiTheme.current
            val stroke = uiDp(BORDER_STROKE_DP).toFloat()
            val inset = stroke / 2f
            rect.set(inset, inset, width - inset, height - inset)
            strokePaint.strokeWidth = stroke
            strokePaint.color = if (rejected) palette.error else palette.accent
            val radius = uiDp(UiSize.CORNER_CARD_DP).toFloat()
            canvas.drawRoundRect(rect, radius, radius, strokePaint)
        }
    }

    private class HandleDotView(context: Context) : View(context) {
        var rejected: Boolean = false
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val palette = UiTheme.current
            val stroke = uiDp(2).toFloat()
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f - stroke / 2f).coerceAtLeast(1f)
            fillPaint.color = if (rejected) palette.error else palette.accent
            canvas.drawCircle(cx, cy, r, fillPaint)
            strokePaint.color = palette.background
            strokePaint.strokeWidth = stroke
            canvas.drawCircle(cx, cy, r, strokePaint)
        }
    }

    private companion object {
        const val HANDLE_DOT_DP = 14
        const val BORDER_STROKE_DP = 2
        const val BADGE_GAP_DP = 8
    }
}
