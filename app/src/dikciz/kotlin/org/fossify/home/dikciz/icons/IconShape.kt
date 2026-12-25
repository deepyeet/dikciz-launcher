package org.fossify.home.dikciz

import android.graphics.Path
import android.graphics.RectF

/**
 * PL-3.1 icon shapes (plan 1.8/3.3): System (default),
 * circle, rounded square, square with small corners.
 * System follows the platform mask where Android exposes
 * it through the adaptive icon itself; the path here is
 * the squircle approximation used for legacy icons and
 * placeholders.
 */
internal enum class IconShape(val persistedValue: String) {
    System("system"),
    Circle("circle"),
    RoundedSquare("roundedSquare"),
    Square("square"),
    ;

    fun path(sizePx: Float): Path {
        val rect = RectF(0f, 0f, sizePx, sizePx)
        return Path().apply {
            when (this@IconShape) {
                Circle -> addOval(rect, Path.Direction.CW)
                RoundedSquare -> addRoundRect(
                    rect, sizePx * ROUNDED_FRACTION,
                    sizePx * ROUNDED_FRACTION, Path.Direction.CW,
                )
                Square -> addRoundRect(
                    rect, sizePx * SQUARE_FRACTION,
                    sizePx * SQUARE_FRACTION, Path.Direction.CW,
                )
                System -> addRoundRect(
                    rect, sizePx * SYSTEM_FRACTION,
                    sizePx * SYSTEM_FRACTION, Path.Direction.CW,
                )
            }
        }
    }

    /** Fraction of the square the shape covers. */
    fun areaFraction(): Float = when (this) {
        Circle -> Math.PI.toFloat() / 4f
        RoundedSquare -> roundedArea(ROUNDED_FRACTION)
        Square -> roundedArea(SQUARE_FRACTION)
        System -> roundedArea(SYSTEM_FRACTION)
    }

    private fun roundedArea(cornerFraction: Float): Float {
        val r = cornerFraction
        return 1f - (4f - Math.PI.toFloat()) * r * r
    }

    companion object {
        private const val ROUNDED_FRACTION = 0.28f
        private const val SQUARE_FRACTION = 0.12f
        private const val SYSTEM_FRACTION = 0.30f

        fun fromPersistedValue(value: String): IconShape? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/** PL-3.3 icon size (plan 1.4): 40 / 48 / 56 dp. */
internal enum class IconSize(
    val persistedValue: String,
    val dp: Int,
) {
    Small("small", 40),
    Standard("standard", 48),
    Large("large", 56),
    ;

    companion object {
        fun fromPersistedValue(value: String): IconSize? =
            entries.firstOrNull { it.persistedValue == value }
    }
}
