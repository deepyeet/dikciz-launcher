package org.fossify.home.dikciz.home

import kotlin.math.roundToInt
import org.fossify.home.dikciz.DikcizPageIndicatorMode

/**
 * The owner's three answers for the dots, over the existing
 * `chrome.pageIndicatorMode`: no new key. Picking the answer
 * already in force keeps the finer mode set from outside.
 */
internal enum class PageDotsChoice {
    Always,
    WhileMoving,
    Off,
    ;

    fun modeFrom(current: DikcizPageIndicatorMode): DikcizPageIndicatorMode = when {
        of(current) == this -> current
        this == Always -> DikcizPageIndicatorMode.Overlay
        this == WhileMoving -> DikcizPageIndicatorMode.AutoHide
        else -> DikcizPageIndicatorMode.Hidden
    }

    companion object {
        fun of(mode: DikcizPageIndicatorMode): PageDotsChoice = when (mode) {
            DikcizPageIndicatorMode.Auto,
            DikcizPageIndicatorMode.Compact,
            DikcizPageIndicatorMode.Overlay,
            -> Always
            DikcizPageIndicatorMode.AutoHide -> WhileMoving
            DikcizPageIndicatorMode.Hidden -> Off
        }
    }
}

/** PL-5.3 page dots: which are drawn, and how a held finger scrubs. Pure. */
internal object PageDotRules {
    const val MAXIMUM_DOTS = 9
    const val OUTER_SCALE = 0.55f
    private const val MINIMUM_DOTS_TO_SHRINK = 3

    data class Dot(val page: Int, val scale: Float)

    /**
     * At most [capacity] dots around [selected]. An outer dot
     * with more pages beyond it is smaller; the selected one
     * never is.
     */
    fun window(total: Int, selected: Int, capacity: Int): List<Dot> {
        val count = minOf(total, capacity, MAXIMUM_DOTS).coerceAtLeast(0)
        if (count == 0) return emptyList()
        val first = (selected - count / 2).coerceIn(0, total - count)
        return List(count) { position ->
            val page = first + position
            val moreBeyond = (position == 0 && page > 0) ||
                (position == count - 1 && page < total - 1)
            val shrink = moreBeyond && count >= MINIMUM_DOTS_TO_SHRINK && page != selected
            Dot(page, if (shrink) OUTER_SCALE else 1f)
        }
    }

    /** The page under a finger that held page [anchor] and slid [distance]. */
    fun scrub(anchor: Int, distance: Float, step: Float, total: Int): Int =
        (anchor + (distance / step).roundToInt()).coerceIn(0, (total - 1).coerceAtLeast(0))
}
