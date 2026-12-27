package org.fossify.home.dikciz.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import kotlin.math.abs
import org.fossify.home.R
import org.fossify.home.dikciz.AppHomeWidget
import org.fossify.home.dikciz.BlockedState
import org.fossify.home.dikciz.DikcizAccessibilityActions
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizMessages
import org.fossify.home.dikciz.DikcizPageGridLayout
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.selectedPage
import org.fossify.home.dikciz.showDragBlockedNotice
import org.fossify.home.dikciz.showFreeSpaceMenu
import org.fossify.home.dikciz.showWidgetPicker
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * PL-5.8 Home states:
 * 1. Empty page with "Add app or widget" button.
 * 2. Locked page/widget lock corner shown only while holding.
 * 3. Missing app: "Not installed any more — Remove" (with Undo).
 * 4. Broken widget with "Try again".
 * 5. Loading widget still shape (no shimmer or animation).
 */
internal object HomeStates {

    fun emptyPageView(
        context: Context,
        pageLocked: Boolean,
        canEdit: Boolean,
        onAddClick: () -> Unit,
        onUnlockClick: () -> Unit,
        onLongPress: (View) -> Boolean,
    ): LinearLayout {
        val sentence = context.getString(
            if (pageLocked) {
                R.string.dikciz_empty_page_locked_title
            } else {
                R.string.dikciz_empty_page_title
            },
        )
        val buttonLabel = when {
            pageLocked && canEdit -> context.getString(R.string.frecency_hold_unlock)
            !pageLocked && canEdit -> context.getString(R.string.dikciz_empty_page_add_action)
            else -> null
        }
        val state = UiState(context).configure(
            icon = if (pageLocked) UiIcon.Lock else UiIcon.Widgets,
            sentence = sentence,
            buttonLabel = buttonLabel,
            onButton = if (pageLocked) onUnlockClick else onAddClick,
            onWallpaper = true,
        )
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            minimumHeight = uiDp(EMPTY_PAGE_MIN_HEIGHT_DP)
            contentDescription = sentence
            isClickable = true
            setOnLongClickListener { onLongPress(this) }
            DikcizAccessibilityActions.installHoldAction(this, context.getString(R.string.dikciz_a11y_home_menu))
            addView(
                state,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    /**
     * E6 Check-2 P2: Missing app tile shows saved title + two separate lines:
     * "Not installed" (Reason, onSurfaceMuted) and "Remove" (Label, error) so
     * "Remove" never clips in a real 1x1 cell. Tap removes with Undo; TalkBack
     * gets a named Remove action.
     */
    fun missingAppTileView(
        context: Context,
        title: String,
        onRemove: () -> Unit,
    ): LinearLayout {
        val palette = UiTheme.current
        val statusLine = context.getString(R.string.dikciz_missing_app_status)
        val removeWord = context.getString(R.string.dikciz_dialog_remove)
        val removeAction = context.getString(R.string.dikciz_missing_app_remove_label)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            val pad = uiDp(UiSize.spacingDp[1])
            setPadding(pad, pad, pad, pad)
            // A2 rule: missing app card stays corner 16dp + 1dp divider stroke.
            background = uiSurfaceDrawable(
                fill = palette.surface,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.divider,
                ripple = uiRippleColor(palette.accent),
            )
            contentDescription = "$title. $statusLine. $removeWord"
            addView(
                UiIcon.Warning.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                    sizeDp = UiSize.LINE_ICON_DP,
                    description = null,
                ),
                LinearLayout.LayoutParams(
                    uiDp(UiSize.LINE_ICON_DP),
                    uiDp(UiSize.LINE_ICON_DP),
                ),
            )
            addView(
                TextView(context).apply {
                    text = title
                    applyUiType(UiTypeRole.Label, color = palette.onSurface)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[0]) },
            )
            addView(
                TextView(context).apply {
                    text = statusLine
                    applyUiType(UiTypeRole.Reason, color = palette.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                TextView(context).apply {
                    text = removeWord
                    applyUiType(UiTypeRole.Label, color = palette.error)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            setOnClickListener { onRemove() }
            ViewCompat.addAccessibilityAction(
                this,
                removeAction,
            ) { _, _ ->
                onRemove()
                true
            }
        }
    }

    /**
     * PL-6.7 restore-reconnect widget card (A2: surface + corner 24dp + 1dp divider):
     * shows widget title, quiet explanation, and one "Connect again" (or "Connect all (N)")
     * button that connects every restored widget needing rebinding in turn.
     */
    fun reconnectWidgetView(
        context: Context,
        widgetTitle: String,
        totalNeedingReconnect: Int = 1,
        onConnect: () -> Unit,
    ): LinearLayout {
        val palette = UiTheme.current
        val headline = context.getString(R.string.dikciz_widget_reconnect_headline)
        val buttonLabel = if (totalNeedingReconnect > 1) {
            context.getString(R.string.dikciz_widget_connect_all, totalNeedingReconnect)
        } else {
            context.getString(R.string.dikciz_widget_connect_again)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = uiDp(UiSize.spacingDp[2])
            setPadding(pad, pad, pad, pad)
            background = uiSurfaceDrawable(
                fill = palette.surface,
                cornerDp = UiSize.CORNER_MENU_DP,
                stroke = palette.divider,
            )
            contentDescription = "$widgetTitle. $headline. $buttonLabel"
            setTag(R.id.dikciz_a11y_state, headline)
            addView(
                UiIcon.Widgets.imageView(
                    context,
                    tint = palette.accent,
                    sizeDp = UiSize.LINE_ICON_DP,
                    description = null,
                ),
            )
            addView(
                TextView(context).apply {
                    text = widgetTitle
                    applyUiType(UiTypeRole.Row, color = palette.onSurface)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[1]) },
            )
            addView(
                TextView(context).apply {
                    text = headline
                    applyUiType(UiTypeRole.Body, color = palette.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[0]) },
            )
            addView(
                UiButton.create(
                    context,
                    buttonLabel,
                    UiButtonKind.Filled,
                    onClick = onConnect,
                ),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[2]) },
            )
        }
    }

    /** Broken widget surface: icon, quiet explanation, and "Try again" button. */
    fun brokenWidgetView(
        context: Context,
        widgetTitle: String,
        onRetry: () -> Unit,
    ): LinearLayout {
        val palette = UiTheme.current
        val headline = context.getString(R.string.dikciz_widget_broken)
        val retryLabel = context.getString(R.string.dikciz_widget_try_again)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = uiDp(UiSize.spacingDp[2])
            setPadding(pad, pad, pad, pad)
            background = uiSurfaceDrawable(
                fill = palette.surface,
                cornerDp = UiSize.CORNER_MENU_DP,
                stroke = palette.divider,
            )
            contentDescription = "$widgetTitle. $headline"
            setTag(R.id.dikciz_a11y_state, headline)
            addView(
                UiIcon.Warning.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                    sizeDp = UiSize.LINE_ICON_DP,
                    description = null,
                ),
            )
            addView(
                TextView(context).apply {
                    text = headline
                    applyUiType(UiTypeRole.Body, color = palette.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[1]) },
            )
            addView(
                UiButton.create(
                    context,
                    retryLabel,
                    UiButtonKind.Quiet,
                    onClick = onRetry,
                ),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[2]) },
            )
        }
    }

    /**
     * Lock corner badge shown ONLY while holding on a locked page/widget.
     * Hidden at rest (GONE) so locked pages stay clean until touched.
     */
    fun createLockedCornerBadge(context: Context): FrameLayout {
        val palette = UiTheme.current
        val size = context.uiDp(LOCK_BADGE_DP)
        return FrameLayout(context).apply {
            background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.divider,
            )
            elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
            contentDescription = context.getString(R.string.dikciz_locked_page_indicator)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            visibility = View.GONE
            addView(
                UiIcon.Lock.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                    sizeDp = UiSize.LINE_ICON_DP,
                    description = null,
                ),
                FrameLayout.LayoutParams(
                    uiDp(UiSize.LINE_ICON_DP),
                    uiDp(UiSize.LINE_ICON_DP),
                    Gravity.CENTER,
                ),
            )
            layoutParams = FrameLayout.LayoutParams(
                size,
                size,
                Gravity.TOP or Gravity.END,
            ).apply {
                val margin = uiDp(UiSize.spacingDp[2])
                topMargin = margin
                marginEnd = margin
            }
        }
    }

    private const val EMPTY_PAGE_MIN_HEIGHT_DP = 160
    private const val LOCK_BADGE_DP = 40
}

/**
 * PL-5.8 widget loading still shape: calm, non-animated placeholder card
 * painted in kit surface tones until the widget renders its first frame.
 */
internal class WidgetLoadingShapeView(
    context: Context,
    widgetTitle: String,
) : View(context) {
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        contentDescription = context.getString(
            R.string.dikciz_widget_loading_description,
            widgetTitle,
        )
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val palette = UiTheme.current
        val corner = uiDp(UiSize.CORNER_MENU_DP).toFloat()
        cardPaint.style = Paint.Style.FILL
        cardPaint.color = palette.surface
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, corner, corner, cardPaint)
        // A2: the same 1dp edge as every Home card.
        val stroke = uiDp(1).toFloat()
        cardPaint.style = Paint.Style.STROKE
        cardPaint.strokeWidth = stroke
        cardPaint.color = palette.divider
        rect.inset(stroke / 2f, stroke / 2f)
        canvas.drawRoundRect(rect, corner, corner, cardPaint)

        barPaint.color = palette.surfaceRaised
        val pad = uiDp(UiSize.spacingDp[3]).toFloat()
        val usableW = (width - pad * 2f).coerceAtLeast(0f)
        val usableH = (height - pad * 2f).coerceAtLeast(0f)
        if (usableW <= 0f || usableH <= 0f) return
        val barH = minOf(uiDp(12).toFloat(), usableH * 0.25f)
        val barCorner = barH / 2f
        rect.set(pad, pad, pad + usableW * 0.55f, pad + barH)
        canvas.drawRoundRect(rect, barCorner, barCorner, barPaint)

        val secondTop = pad + barH + uiDp(UiSize.spacingDp[2]).toFloat()
        if (secondTop + barH <= height - pad) {
            rect.set(pad, secondTop, pad + usableW * 0.85f, secondTop + barH)
            canvas.drawRoundRect(rect, barCorner, barCorner, barPaint)
        }
    }
}

/**
 * PL-5.8 hold-only lock corner controller attached to the page area.
 * Invisible at rest; reveals only while a finger holds on a locked page
 * (and hides immediately on move-past-slop or finger lift).
 */
internal class LockedHoldCorner(
    private val activity: DikcizHomeActivity,
) {
    private var badge: View? = null
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private val touchSlop by lazy {
        ViewConfiguration.get(activity).scaledTouchSlop
    }
    private val revealRunnable = Runnable {
        if (tracking && isPageLocked()) {
            ensureBadge().visibility = View.VISIBLE
        }
    }

    val isShown: Boolean
        get() = badge?.visibility == View.VISIBLE

    fun onTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                hide()
                if (!isPageLocked() || !isInsidePageArea(event.rawX, event.rawY)) {
                    return
                }
                downX = event.rawX
                downY = event.rawY
                tracking = true
                activity.mainHandler.postDelayed(revealRunnable, HOLD_REVEAL_DELAY_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracking && !isShown) {
                    if (abs(event.rawX - downX) > touchSlop ||
                        abs(event.rawY - downY) > touchSlop
                    ) {
                        hide()
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> hide()
        }
    }

    fun hide() {
        tracking = false
        activity.mainHandler.removeCallbacks(revealRunnable)
        badge?.visibility = View.GONE
    }

    private fun isPageLocked(): Boolean =
        activity.homeConfiguration?.selectedPage()?.locked == true

    private fun isInsidePageArea(rawX: Float, rawY: Float): Boolean {
        val area = activity.pageArea
        if (area.width <= 0 || area.height <= 0) return false
        val loc = IntArray(2)
        area.getLocationOnScreen(loc)
        return rawX >= loc[0] && rawX <= loc[0] + area.width &&
            rawY >= loc[1] && rawY <= loc[1] + area.height
    }

    private fun ensureBadge(): View {
        val existing = badge
        if (existing != null && existing.parent === activity.pageArea) {
            return existing
        }
        val created = HomeStates.createLockedCornerBadge(activity)
        activity.pageArea.addView(created)
        badge = created
        return created
    }

    private companion object {
        const val HOLD_REVEAL_DELAY_MS = 140L
    }
}

internal fun DikcizHomeActivity.buildEmptyPageView(page: HomePage): LinearLayout {
    val canEdit = !isSafeMode && !lastGoodFallbackActive
    return HomeStates.emptyPageView(
        context = this,
        pageLocked = page.locked,
        canEdit = canEdit,
        onAddClick = { showWidgetPicker(page, 0) },
        onUnlockClick = {
            setPageLocked(page.id, false)
            DikcizMessages.show(this, R.string.frecency_app_menu_page_unlocked)
        },
        onLongPress = { anchor ->
            if (lastGoodFallbackActive) {
                false
            } else {
                showFreeSpaceMenu(page, anchor)
                true
            }
        },
    ).apply {
        layoutParams = DikcizPageGridLayout.LayoutParams(fullPageCell())
    }
}

internal fun DikcizHomeActivity.removeMissingAppWidget(widget: AppHomeWidget) {
    val page = homeConfiguration?.selectedPage() ?: return
    if (page.locked) {
        showDragBlockedNotice(BlockedState.PageLocked, pageID = page.id)
        return
    }
    if (widget.locked) {
        showDragBlockedNotice(BlockedState.WidgetLocked, widget = widget)
        return
    }
    val before = homeConfiguration ?: return
    if (updateSelectedPage { current ->
            current.copy(widgets = current.widgets.filterNot { it.id == widget.id })
        }
    ) {
        DikcizMessages.showUndo(
            this,
            getString(R.string.dikciz_missing_app_removed, widget.title),
        ) {
            updateConfiguration { before }
        }
    }
}
