package org.fossify.home.dikciz.home

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import org.fossify.home.dikciz.DikcizGesture
import org.fossify.home.dikciz.DikcizGestureContext
import org.fossify.home.dikciz.DikcizGestureDecision
import org.fossify.home.dikciz.DikcizGesturePrecedence
import org.fossify.home.dikciz.DikcizGesturesConfiguration
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.PageMoveDirection
import org.fossify.home.dikciz.PageNavigationAxis
import org.fossify.home.dikciz.columnIndex
import org.fossify.home.dikciz.pagesByColumn
import org.fossify.home.dikciz.pagesInColumn
import org.fossify.home.dikciz.rowIndex

/**
 * PL-5.2 rules for pages under a finger. Pure.
 *
 * A position counts pages along one axis of the page grid,
 * from the page the movement started on: +1 is the next
 * column (or row), -1 the previous one. A finger moving left
 * or up raises it.
 */
internal object PageMotionRules {
    const val COMMIT_FRACTION = 0.40f
    const val COMMIT_VELOCITY_DP = 500f

    /** How far the end of a row gives way. */
    const val LIMIT_DP = 48f

    /** A movement this close to arriving is finished, not caught. */
    const val ARRIVED_FRACTION = 0.03f
    private const val STILL = 0.001f
    private const val ROUNDING = 0.0001f

    /**
     * The page to settle on after letting go. [velocityDp] is
     * along the position axis (positive = towards higher
     * pages). [caughtAt] is where this finger took hold and
     * [heading] where the movement was going then: a finger
     * that catches and lets go without moving lets it go on.
     */
    fun target(
        position: Float,
        caughtAt: Float,
        heading: Int,
        velocityDp: Float,
    ): Int {
        val low = floor(position).toInt()
        val high = ceil(position).toInt()
        return when {
            velocityDp >= COMMIT_VELOCITY_DP -> low + 1
            velocityDp <= -COMMIT_VELOCITY_DP -> high - 1
            abs(position - caughtAt) < STILL -> heading
            position > caughtAt ->
                if (position - low >= COMMIT_FRACTION - ROUNDING) low + 1 else low
            else ->
                if (high - position >= COMMIT_FRACTION - ROUNDING) high - 1 else high
        }
    }

    /** Resistance past a row end: approaches [limit], never passes it. */
    fun givesWay(over: Float, limit: Float): Float =
        if (over <= 0f || limit <= 0f) 0f else limit * over / (over + limit)

    /** The neighbour a finger moving toward [step] asks for. */
    fun direction(axis: PageNavigationAxis, step: Int): PageMoveDirection = when (axis) {
        PageNavigationAxis.Horizontal ->
            if (step > 0) PageMoveDirection.Right else PageMoveDirection.Left
        PageNavigationAxis.Vertical ->
            if (step > 0) PageMoveDirection.Down else PageMoveDirection.Up
    }

    /** The swipe whose precedence decides a move to [direction]. */
    fun gestureFor(direction: PageMoveDirection): DikcizGesture = when (direction) {
        PageMoveDirection.Right -> DikcizGesture.SwipeLeft
        PageMoveDirection.Left -> DikcizGesture.SwipeRight
        PageMoveDirection.Down -> DikcizGesture.SwipeUp
        PageMoveDirection.Up -> DikcizGesture.SwipeDown
    }

    /**
     * False when the owner's mapping takes that swipe over from
     * paging: a finger dragging back must not reach the page
     * that swipe no longer opens.
     */
    fun pagingAllowed(
        direction: PageMoveDirection,
        configuration: DikcizGesturesConfiguration,
    ): Boolean = DikcizGesturePrecedence.resolve(
        gestureFor(direction),
        configuration,
        DikcizGestureContext(
            hasPageToLeft = true,
            hasPageToRight = true,
            hasPageAbove = true,
            hasPageBelow = true,
        ),
    ) is DikcizGestureDecision.Paging

    /**
     * Whether a swipe toward [direction] may start a page drag:
     * it pages, or it would do nothing at the end of a row,
     * which then gives way. That includes a swipe starting on
     * a widget: paging already claims widget swipes toward an
     * existing neighbour, so the end of the row answers the
     * same way instead of going dead under the finger, and a
     * mapped swipe that widgets block from firing still only
     * gives way, never fires. A widget that owns the swipe
     * itself (a declared gesture region, or content that can
     * still scroll that way), a mapped gesture that would
     * fire, and the app list keep their swipes.
     */
    fun follows(
        direction: PageMoveDirection,
        configuration: DikcizGesturesConfiguration,
        context: DikcizGestureContext,
    ): Boolean {
        val gesture = gestureFor(direction)
        return when (
            val decision =
                DikcizGesturePrecedence.resolve(gesture, configuration, context)
        ) {
            is DikcizGestureDecision.Paging -> decision.direction == direction
            is DikcizGestureDecision.Fire -> false
            is DikcizGestureDecision.Ignore ->
                (decision.reason == "unmapped" ||
                    decision.reason == "widget") &&
                    // A swipe-up set to "nothing" stays nothing
                    // at the dock and the bottom edge (PL-4).
                    !(direction == PageMoveDirection.Down &&
                        (context.startOnDock || context.startInBottomZone)) &&
                    hasNeighborOpposite(direction, context)
        }
    }

    private fun hasNeighborOpposite(
        direction: PageMoveDirection,
        context: DikcizGestureContext,
    ): Boolean = when (direction) {
        PageMoveDirection.Right -> context.hasPageToLeft && !context.hasPageToRight
        PageMoveDirection.Left -> context.hasPageToRight && !context.hasPageToLeft
        PageMoveDirection.Down -> context.hasPageAbove && !context.hasPageBelow
        PageMoveDirection.Up -> context.hasPageBelow && !context.hasPageAbove
    }
}

/**
 * The page one swipe away: the next column's page nearest to
 * this row, or the next row of this column.
 */
internal fun HomeConfiguration.neighborPage(
    pageID: String,
    direction: PageMoveDirection,
): HomePage? {
    val page = pages.firstOrNull { it.id == pageID } ?: return null
    return when (direction) {
        PageMoveDirection.Left, PageMoveDirection.Right ->
            pagesByColumn()
                .getOrNull(columnIndex(page) + direction.columnOffset)
                ?.minByOrNull { abs(it.position.row - page.position.row) }
        PageMoveDirection.Up, PageMoveDirection.Down ->
            pagesInColumn(page.position.column)
                .getOrNull(rowIndex(page) + direction.rowOffset)
    }
}

/**
 * The pages along one axis from [startPageID], found one
 * neighbour at a time so the pages already passed stay where
 * they were.
 */
internal class PageStrip(
    private val startPageID: String,
    private val neighbor: (pageID: String, step: Int) -> String?,
) {
    private val after = mutableListOf<String>()
    private val before = mutableListOf<String>()

    fun pageAt(index: Int): String? {
        if (index == 0) return startPageID
        val side = if (index > 0) after else before
        val step = if (index > 0) 1 else -1
        while (side.size < abs(index)) {
            side += neighbor(side.lastOrNull() ?: startPageID, step) ?: return null
        }
        return side[abs(index) - 1]
    }

    /** The nearest existing page to [index], toward the start. */
    fun existing(index: Int): Int {
        var result = index
        while (result != 0 && pageAt(result) == null) {
            result += if (result > 0) -1 else 1
        }
        return result
    }

    /** Where a finger asking for [raw] gets: row ends give way. */
    fun resisted(raw: Float, limit: Float): Float {
        if (raw == 0f) return raw
        val sign = if (raw > 0f) 1 else -1
        val furthest = ceil(abs(raw)).toInt() * sign
        if (pageAt(furthest) != null) return raw
        val end = existing(furthest)
        val over = (raw - end) * sign
        if (over <= 0f) return raw
        return end + sign * PageMotionRules.givesWay(over, limit)
    }
}

/**
 * One movement of the pages: held by a finger, then settling,
 * and caught again by the next finger. Pure; the host draws it.
 */
internal class PageMovement(private val strip: PageStrip) {
    var position = 0f
        private set

    /** The page index the movement is going to. */
    var heading = 0
        private set
    var held = true
        private set

    /** The finger asks for more than the row has. */
    var resisting = false
        private set
    private var caughtAt = 0f

    fun pageAt(index: Int): String? = strip.pageAt(index)

    /**
     * [travel] is the finger's way since it took hold, in pages,
     * right/down positive; [limit] is the give at a row end.
     */
    fun drag(travel: Float, limit: Float) {
        if (!held) return
        val raw = caughtAt - travel
        position = strip.resisted(raw, limit)
        resisting = position != raw
    }

    /** [velocityDp] is the finger's, right/down positive. */
    fun release(velocityDp: Float): Int {
        held = false
        heading = strip.existing(
            PageMotionRules.target(position, caughtAt, heading, -velocityDp),
        )
        return heading
    }

    /**
     * The touch was taken away: go on to where it was going, or
     * to the page at hand when the finger had dragged past that.
     */
    fun cancel(): Int {
        held = false
        heading = strip.existing(
            heading.coerceIn(floor(position).toInt(), ceil(position).toInt()),
        )
        return heading
    }

    fun catchNow() {
        held = true
        caughtAt = position
    }

    /** The settling movement reports where it is. */
    fun settleAt(value: Float) {
        position = value
    }

    /** At most two pages are ever on screen. */
    fun visiblePages(): List<Pair<Int, String>> =
        listOf(floor(position).toInt(), ceil(position).toInt())
            .distinct()
            .mapNotNull { index -> strip.pageAt(index)?.let { index to it } }
}
