package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Bundle
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.ViewCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.home.PageDotRules
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics

internal data class PageIndicatorInteraction(
    val action: PageIndicatorAction,
    val fromPageIndex: Int,
    val toPageIndex: Int,
)

internal enum class PageIndicatorAction(
    val persistedValue: String,
) {
    Drag("drag"),
    LongPress("long_press"),
    Tap("tap"),
    TouchCancelled("touch_cancelled"),
    TouchDown("touch_down"),
    ;
}

internal enum class PageIndicatorAxis {
    Horizontal,
    Vertical,
}

internal enum class PageInsertionSide(
    val semanticID: String,
) {
    Before("before"),
    After("after"),
}

internal class DikcizPageIndicatorView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : View(context, attributes, defaultStyleAttribute) {
    var axis: PageIndicatorAxis = PageIndicatorAxis.Horizontal
        set(value) {
            if (field == value) {
                return
            }
            field = value
            requestLayout()
            invalidate()
    }
    /**
     * Compact rails (the compact, overlay and auto-hide chrome modes) draw
     * smaller dots on a thinner rail so the dots stop taking a full 48dp
     * band of the home screen. The full-size rail keeps 48dp targets.
     */
    var isCompact: Boolean = false
        set(value) {
            if (field == value) {
                return
            }
            field = value
            val minimum = densityPixels(
                if (value) COMPACT_MINIMUM_TOUCH_SIZE_DP else MINIMUM_TOUCH_SIZE_DP,
            )
            minimumHeight = minimum
            minimumWidth = minimum
            requestLayout()
            invalidate()
        }
    /**
     * Overlay rails float over the page canvas at full width/height, so
     * claiming every touch in the strip steals taps from widgets under
     * it. In overlay mode only touches near the dot strip (plus the
     * edge-insertion targets) are claimed; the rest fall through.
     */
    var isOverlay: Boolean = false

    /**
     * Auto-hidden (faded out) rails stay VISIBLE at alpha 0 so
     * they remain in the accessibility tree for TalkBack page
     * navigation; touches pass through while hidden, and an
     * accessibility focus restores visibility via
     * [onAccessibilityFocusRequested].
     */
    var isAutoHidden: Boolean = false
    var onAccessibilityFocusRequested: (() -> Unit)? = null
    var onPageSelectionRequested: ((Int) -> Unit)? = null
    var onOverviewRequested: (() -> Unit)? = null
    var onPageEdgeLongPressed: ((PageInsertionSide) -> Unit)? = null
    var onInteraction: ((PageIndicatorInteraction) -> Unit)? = null

    private val activeDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = org.fossify.home.dikciz.ui.UiTheme.current.onSurface
    }
    private val inactiveDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted
    }
    private val pressedDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = org.fossify.home.dikciz.ui.UiTheme.current.accent
    }
    // Scrim behind the dot strip: dots float over arbitrary
    // wallpaper, so contrast cannot rely on the wallpaper.
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = SCRIM_COLOR
    }
    private val homePath = Path()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val pageTitles = mutableListOf<String>()
    private val longPressRunnable = Runnable { handleLongPress() }

    private var initialTouchX = 0F
    private var initialTouchY = 0F
    private var isLongPressHandled = false
    private var isPageSelectionRequested = false
    private var isTrackingTouch = false
    private var selectedPageIndex = 0
    private var homePageIndex = NO_PAGE
    private var isScrubbing = false
    private var scrubAnchor = 0
    private var scrubRequested = 0

    /** A finger is on the rail: it must not fade from under it. */
    val isHeld: Boolean
        get() = isTrackingTouch

    init {
        isClickable = true
        isLongClickable = true
        isFocusable = true
        minimumHeight = densityPixels(MINIMUM_TOUCH_SIZE_DP)
        minimumWidth = densityPixels(MINIMUM_TOUCH_SIZE_DP)
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.dikciz_page_indicator_add_before)) { _, _ ->
            insertPage(PageInsertionSide.Before)
        }
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.dikciz_page_indicator_add_after)) { _, _ ->
            insertPage(PageInsertionSide.After)
        }
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.dikciz_page_overview_title)) { _, _ ->
            val open = onOverviewRequested ?: return@addAccessibilityAction false
            open()
            true
        }
    }

    fun clear() {
        pageTitles.clear()
        selectedPageIndex = 0
        homePageIndex = NO_PAGE
        updateContentDescription()
        invalidate()
    }

    fun setPages(titles: List<String>) {
        pageTitles.clear()
        pageTitles.addAll(titles)
        selectedPageIndex = selectedPageIndex.coerceIn(0, pageTitles.lastIndex.coerceAtLeast(0))
        updateContentDescription()
        invalidate()
    }

    fun setSelectedPageIndex(index: Int) {
        if (pageTitles.isEmpty()) {
            selectedPageIndex = 0
            updateContentDescription()
            return
        }
        selectedPageIndex = index.coerceIn(0, pageTitles.lastIndex)
        updateContentDescription()
        invalidate()
    }

    /** The dot with the home page's own shape; negative when not on this rail. */
    fun setHomePageIndex(index: Int) {
        homePageIndex = index
        updateContentDescription()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = when (axis) {
            PageIndicatorAxis.Horizontal -> resolveSize(suggestedMinimumWidth, widthMeasureSpec)
            PageIndicatorAxis.Vertical -> resolveSize(minimumWidth, widthMeasureSpec)
        }
        val height = when (axis) {
            PageIndicatorAxis.Horizontal -> resolveSize(minimumHeight, heightMeasureSpec)
            PageIndicatorAxis.Vertical -> resolveSize(suggestedMinimumHeight, heightMeasureSpec)
        }
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // A single page has nothing to indicate; draw no dot.
        if (pageTitles.size < MINIMUM_PAGES_TO_DRAW) {
            return
        }
        drawScrim(canvas)
        val pressedIndex = when {
            isScrubbing -> selectedPageIndex
            isPressed -> nearestDotIndex(initialMainAxisCoordinate())
            else -> null
        }
        visibleDots().forEachIndexed { position, dot ->
            val isSelected = dot.page == selectedPageIndex
            val isTargetPressed = dot.page == pressedIndex
            val paint = when {
                isTargetPressed -> pressedDotPaint
                isSelected -> activeDotPaint
                else -> inactiveDotPaint
            }
            val radius = dot.scale *
                if (isSelected || isTargetPressed) activeDotRadius() else inactiveDotRadius()
            val x = dotXCoordinate(position)
            val y = dotYCoordinate(position)
            if (dot.page == homePageIndex) {
                drawHomeDot(canvas, x, y, radius, paint)
            } else {
                canvas.drawCircle(x, y, radius, paint)
            }
        }
    }

    /** The home page is a diamond among circles. */
    private fun drawHomeDot(canvas: Canvas, x: Float, y: Float, radius: Float, paint: Paint) {
        val reach = radius * HOME_DOT_REACH
        homePath.rewind()
        homePath.moveTo(x, y - reach)
        homePath.lineTo(x + reach, y)
        homePath.lineTo(x, y + reach)
        homePath.lineTo(x - reach, y)
        homePath.close()
        canvas.drawPath(homePath, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (pageTitles.isEmpty() ||
            (isAutoHidden && event.actionMasked == MotionEvent.ACTION_DOWN)
        ) {
            return false
        }
        if (isOverlay && event.actionMasked == MotionEvent.ACTION_DOWN &&
            !isNearDotStrip(mainAxisCoordinate(event))
        ) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return beginTouch(event)
            MotionEvent.ACTION_MOVE -> return continueTouch(event)
            MotionEvent.ACTION_UP -> {
                val isClick = isTrackingTouch &&
                    !isLongPressHandled &&
                    abs(mainAxisCoordinate(event) - initialMainAxisCoordinate()) < pageSwitchThreshold()
                finishTouch(event)
                if (isClick) {
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> cancelTouch()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = pageTitles.size > 1
        if (selectedPageIndex > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (selectedPageIndex < pageTitles.lastIndex) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> stepPage(NEXT_PAGE_OFFSET)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> stepPage(PREVIOUS_PAGE_OFFSET)
        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
            // TalkBack landed on an auto-hidden rail: bring it back
            // so the focused control is also visible.
            if (isAutoHidden) onAccessibilityFocusRequested?.invoke()
            super.performAccessibilityAction(action, arguments)
        }
        else -> super.performAccessibilityAction(action, arguments)
    }

    private fun drawScrim(canvas: Canvas) {
        if (!isOverlay && !isCompact) return
        val radius = densityPixels(SCRIM_RADIUS_DP)
        val padding = densityPixels(SCRIM_PADDING_DP)
        val stripStart = firstDotCoordinate() - padding
        val stripEnd = firstDotCoordinate() + dotStripLength() + padding
        val crossCenter = when (axis) {
            PageIndicatorAxis.Horizontal -> height / 2F
            PageIndicatorAxis.Vertical -> width / 2F
        }
        val halfThickness = activeDotRadius() + densityPixels(SCRIM_CROSS_PADDING_DP)
        val rect = when (axis) {
            PageIndicatorAxis.Horizontal -> android.graphics.RectF(
                stripStart,
                crossCenter - halfThickness,
                stripEnd,
                crossCenter + halfThickness,
            )
            PageIndicatorAxis.Vertical -> android.graphics.RectF(
                crossCenter - halfThickness,
                stripStart,
                crossCenter + halfThickness,
                stripEnd,
            )
        }
        canvas.drawRoundRect(rect, radius, radius, scrimPaint)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val horizontal = axis == PageIndicatorAxis.Horizontal
        val offset = when (keyCode) {
            if (horizontal) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_UP -> PREVIOUS_PAGE_OFFSET
            if (horizontal) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN -> NEXT_PAGE_OFFSET
            else -> return super.onKeyDown(keyCode, event)
        }
        if (event.isShiftPressed) return insertPage(if (offset < 0) PageInsertionSide.Before else PageInsertionSide.After)
        return stepPage(offset) || super.onKeyDown(keyCode, event)
    }

    private fun stepPage(offset: Int): Boolean {
        val target = selectedPageIndex + offset
        if (target !in pageTitles.indices) return false
        requestPageSelection(target, PageIndicatorAction.Tap)
        return true
    }

    private fun insertPage(side: PageInsertionSide): Boolean {
        val insert = onPageEdgeLongPressed ?: return false
        if (pageTitles.isEmpty()) return false
        insert(side)
        return true
    }

    private fun isNearDotStrip(mainAxisCoordinate: Float): Boolean {
        val margin = densityPixels(EDGE_TARGET_DP).toFloat()
        val stripStart = firstDotCoordinate() - margin
        val stripEnd = firstDotCoordinate() + dotStripLength() + margin
        return mainAxisCoordinate in stripStart..stripEnd
    }

    private fun beginTouch(event: MotionEvent): Boolean {
        initialTouchX = event.x
        initialTouchY = event.y
        isLongPressHandled = false
        isPageSelectionRequested = false
        isScrubbing = false
        isTrackingTouch = true
        isPressed = true
        invalidate()
        parent?.requestDisallowInterceptTouchEvent(true)
        reportInteraction(PageIndicatorAction.TouchDown, selectedPageIndex)
        mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
        return true
    }

    private fun continueTouch(event: MotionEvent): Boolean {
        if (!isTrackingTouch) return true
        if (isScrubbing) {
            // Sliding back to where the hold began counts too.
            scrub(mainAxisCoordinate(event) - initialMainAxisCoordinate())
            return true
        }
        if (movementIsWithinTouchSlop(event)) return true
        mainHandler.removeCallbacks(longPressRunnable)
        if (isPressed) {
            isPressed = false
            invalidate()
        }
        parent?.requestDisallowInterceptTouchEvent(true)
        val distance = mainAxisCoordinate(event) - initialMainAxisCoordinate()
        // A finger that already held elsewhere does not page.
        if (isLongPressHandled) return true
        if (!isPageSelectionRequested && abs(distance) >= pageSwitchThreshold()) {
            isPageSelectionRequested = true
            val offset = if (distance < 0F) NEXT_PAGE_OFFSET else PREVIOUS_PAGE_OFFSET
            requestPageSelection(selectedPageIndex + offset, PageIndicatorAction.Drag)
        }
        return true
    }

    private fun finishTouch(event: MotionEvent): Boolean {
        mainHandler.removeCallbacks(longPressRunnable)
        if (!isTrackingTouch) {
            return true
        }
        val wasLongPressHandled = isLongPressHandled
        val wasPageSelectionRequested = isPageSelectionRequested
        resetTouchTracking()
        if (wasLongPressHandled || wasPageSelectionRequested) {
            return true
        }
        val distance = mainAxisCoordinate(event) - initialMainAxisCoordinate()
        if (abs(distance) >= pageSwitchThreshold()) {
            val offset = if (distance < 0F) NEXT_PAGE_OFFSET else PREVIOUS_PAGE_OFFSET
            requestPageSelection(selectedPageIndex + offset, PageIndicatorAction.Drag)
        } else {
            val overview = onOverviewRequested
            if (overview != null) {
                reportInteraction(PageIndicatorAction.Tap, selectedPageIndex)
                overview()
            } else {
                requestPageSelection(pageIndexForTap(mainAxisCoordinate(event)), PageIndicatorAction.Tap)
            }
        }
        parent?.requestDisallowInterceptTouchEvent(false)
        return true
    }

    private fun cancelTouch() {
        mainHandler.removeCallbacks(longPressRunnable)
        resetTouchTracking()
        reportInteraction(PageIndicatorAction.TouchCancelled, selectedPageIndex)
    }

    private fun handleLongPress() {
        if (!isTrackingTouch) {
            return
        }
        isLongPressHandled = true
        performLongClick()
        reportInteraction(PageIndicatorAction.LongPress, selectedPageIndex)
        val side = pageInsertionSideFor(initialMainAxisCoordinate())
        if (side != null) {
            onPageEdgeLongPressed?.invoke(side)
        } else if (pageTitles.size > 1) {
            beginScrub()
        }
    }

    /** Hold on the dots, then slide: each step switches one page. */
    private fun beginScrub() {
        isScrubbing = true
        scrubAnchor = nearestDotIndex(initialMainAxisCoordinate())
        scrubRequested = selectedPageIndex
        scrubTo(scrubAnchor)
        invalidate()
    }

    private fun scrub(distance: Float) {
        val step = max(dotGap(), densityPixels(SCRUB_STEP_DP))
        scrubTo(PageDotRules.scrub(scrubAnchor, distance, step, pageTitles.size))
    }

    private fun scrubTo(index: Int) {
        if (index == scrubRequested) return
        scrubRequested = index
        UiHaptics.perform(this, UiHaptic.Step)
        requestPageSelection(index, PageIndicatorAction.Drag)
    }

    private fun pageIndexForTap(mainAxisCoordinate: Float): Int {
        return when (pageInsertionSideFor(mainAxisCoordinate)) {
            PageInsertionSide.Before -> selectedPageIndex + PREVIOUS_PAGE_OFFSET
            PageInsertionSide.After -> selectedPageIndex + NEXT_PAGE_OFFSET
            null -> nearestDotIndex(mainAxisCoordinate)
        }
    }

    private fun movementIsWithinTouchSlop(event: MotionEvent): Boolean {
        val mainAxisDistance = abs(mainAxisCoordinate(event) - initialMainAxisCoordinate())
        val crossAxisDistance = abs(crossAxisCoordinate(event) - initialCrossAxisCoordinate())
        return mainAxisDistance <= touchSlop && crossAxisDistance <= touchSlop
    }

    private fun requestPageSelection(index: Int, action: PageIndicatorAction) {
        val targetIndex = index.coerceIn(0, pageTitles.lastIndex)
        reportInteraction(action, targetIndex)
        if (targetIndex == selectedPageIndex) {
            return
        }
        onPageSelectionRequested?.invoke(targetIndex)
    }

    private fun reportInteraction(action: PageIndicatorAction, targetIndex: Int) {
        onInteraction?.invoke(
            PageIndicatorInteraction(
                action = action,
                fromPageIndex = selectedPageIndex,
                toPageIndex = targetIndex,
            ),
        )
    }

    private fun mainAxisCoordinate(event: MotionEvent): Float {
        return when (axis) {
            PageIndicatorAxis.Horizontal -> event.x
            PageIndicatorAxis.Vertical -> event.y
        }
    }

    private fun crossAxisCoordinate(event: MotionEvent): Float {
        return when (axis) {
            PageIndicatorAxis.Horizontal -> event.y
            PageIndicatorAxis.Vertical -> event.x
        }
    }

    private fun initialMainAxisCoordinate(): Float {
        return when (axis) {
            PageIndicatorAxis.Horizontal -> initialTouchX
            PageIndicatorAxis.Vertical -> initialTouchY
        }
    }

    private fun initialCrossAxisCoordinate(): Float {
        return when (axis) {
            PageIndicatorAxis.Horizontal -> initialTouchY
            PageIndicatorAxis.Vertical -> initialTouchX
        }
    }

    private fun nearestDotIndex(mainAxisCoordinate: Float): Int {
        val rawIndex = ((mainAxisCoordinate - firstDotCoordinate()) / dotGap()).roundToInt()
        val dots = visibleDots()
        return dots[rawIndex.coerceIn(0, dots.lastIndex)].page
    }

    private fun pageInsertionSideFor(mainAxisCoordinate: Float): PageInsertionSide? {
        val stripStart = firstDotCoordinate() - activeDotRadius()
        val stripEnd = firstDotCoordinate() + dotStripLength() + activeDotRadius()
        if (mainAxisCoordinate < stripStart) {
            return PageInsertionSide.Before
        }
        if (mainAxisCoordinate > stripEnd) {
            return PageInsertionSide.After
        }
        return null
    }

    private fun dotXCoordinate(index: Int): Float {
        return when (axis) {
            PageIndicatorAxis.Horizontal -> firstDotCoordinate() + index * dotGap()
            PageIndicatorAxis.Vertical -> width / 2F
        }
    }

    private fun dotYCoordinate(index: Int): Float {
        return when (axis) {
            PageIndicatorAxis.Horizontal -> height / 2F
            PageIndicatorAxis.Vertical -> firstDotCoordinate() + index * dotGap()
        }
    }

    private fun firstDotCoordinate(): Float {
        return mainAxisLength() / 2F - dotStripLength() / 2F
    }

    private fun mainAxisLength(): Int {
        return when (axis) {
            PageIndicatorAxis.Horizontal -> width
            PageIndicatorAxis.Vertical -> height
        }
    }

    private fun dotStripLength(): Float {
        return dotGap() * (visibleDotCount() - 1).coerceAtLeast(0)
    }

    private fun visibleDotCount(): Int = visibleDots().size

    private fun visibleDots(): List<PageDotRules.Dot> {
        val dotSpace = (mainAxisLength() - 2 * densityPixels(EDGE_TARGET_DP)).coerceAtLeast(0)
        return PageDotRules.window(
            total = pageTitles.size,
            selected = selectedPageIndex,
            capacity = (dotSpace / dotGap()).toInt() + 1,
        )
    }

    private fun dotGap(): Float =
        densityPixels(if (isCompact) COMPACT_DOT_GAP_DP else DOT_GAP_DP.toFloat())

    private fun activeDotRadius(): Float =
        densityPixels(if (isCompact) COMPACT_ACTIVE_DOT_RADIUS_DP else ACTIVE_DOT_RADIUS_DP.toFloat())

    private fun inactiveDotRadius(): Float =
        densityPixels(if (isCompact) COMPACT_INACTIVE_DOT_RADIUS_DP else INACTIVE_DOT_RADIUS_DP.toFloat())

    private fun pageSwitchThreshold(): Float {
        return max(densityPixels(PAGE_SWITCH_THRESHOLD_DP), touchSlop * TOUCH_SLOP_MULTIPLIER).toFloat()
    }

    private fun resetTouchTracking() {
        isLongPressHandled = false
        isPageSelectionRequested = false
        isScrubbing = false
        isTrackingTouch = false
        isPressed = false
        invalidate()
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    private fun updateContentDescription() {
        if (pageTitles.isEmpty()) {
            contentDescription = null
            return
        }
        contentDescription = context.getString(
            when (axis) {
                PageIndicatorAxis.Horizontal -> R.string.dikciz_horizontal_page_indicator_description
                PageIndicatorAxis.Vertical -> R.string.dikciz_vertical_page_indicator_description
            },
            selectedPageIndex + FIRST_PAGE_POSITION,
            pageTitles.size,
            pageTitles[selectedPageIndex],
        )
        // The diamond, spoken.
        ViewCompat.setStateDescription(
            this,
            if (selectedPageIndex == homePageIndex) {
                context.getString(R.string.dikciz_page_indicator_home_page)
            } else {
                null
            },
        )
    }

    private fun densityPixels(dp: Int): Int {
        return (dp * resources.displayMetrics.density).roundToInt()
    }

    private fun densityPixels(dp: Float): Float {
        return dp * resources.displayMetrics.density
    }

    private companion object {
        const val ACTIVE_DOT_RADIUS_DP = 5
        const val COMPACT_ACTIVE_DOT_RADIUS_DP = 3.5F
        const val COMPACT_DOT_GAP_DP = 12F
        const val COMPACT_INACTIVE_DOT_RADIUS_DP = 2F
        const val COMPACT_MINIMUM_TOUCH_SIZE_DP = 32
        const val DOT_GAP_DP = 14
        const val FIRST_PAGE_POSITION = 1
        const val INACTIVE_DOT_RADIUS_DP = 3
        const val MINIMUM_PAGES_TO_DRAW = 2
        const val MINIMUM_TOUCH_SIZE_DP = 48
        const val EDGE_TARGET_DP = 24
        const val NEXT_PAGE_OFFSET = 1
        const val PAGE_SWITCH_THRESHOLD_DP = 24
        const val PREVIOUS_PAGE_OFFSET = -1
        const val TOUCH_SLOP_MULTIPLIER = 2
        const val SCRIM_COLOR = 0x66000000
        const val SCRIM_RADIUS_DP = 12F
        const val SCRIM_PADDING_DP = 10F
        const val SCRIM_CROSS_PADDING_DP = 5F
        const val NO_PAGE = -1
        const val HOME_DOT_REACH = 1.35F
        const val SCRUB_STEP_DP = 20F
    }
}
