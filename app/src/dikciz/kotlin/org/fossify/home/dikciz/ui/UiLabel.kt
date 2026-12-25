package org.fossify.home.dikciz.ui

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/** Which fitting stage a label landed on (plan 1.8). */
internal enum class UiLabelStage {
    Normal,
    TightLetters,
    SecondLine,
    Ellipsis,
}

/**
 * Pure fitting decision for app names, same everywhere:
 * 1. normal; 2. letters 3% closer; 3. second line where the
 * surface has one; 4. ellipsis at the end. Text is never
 * made smaller.
 */
internal object UiLabelFit {
    fun stage(
        normalWidthPx: Float,
        tightWidthPx: Float,
        availableWidthPx: Int,
        allowSecondLine: Boolean,
        secondLineFits: Boolean,
    ): UiLabelStage = when {
        normalWidthPx <= availableWidthPx -> UiLabelStage.Normal
        tightWidthPx <= availableWidthPx -> UiLabelStage.TightLetters
        allowSecondLine && secondLineFits -> UiLabelStage.SecondLine
        else -> UiLabelStage.Ellipsis
    }

    /** Theme label size is clamped to 11..16sp (plan 1.3). */
    fun clampLabelSizeSp(sizeSp: Float): Float =
        sizeSp.coerceIn(11f, 16f)
}

/**
 * PL-3.5/A1: the shadow half of the text-on-wallpaper pair.
 * The colour half is [UiPalette.onWallpaper].
 */
internal fun TextView.uiWallpaperShadow(onWallpaper: Boolean = true) {
    if (onWallpaper) {
        setShadowLayer(
            uiDp(2).toFloat(),
            0f,
            uiDp(1).toFloat(),
            UiTheme.current.wallpaperShadow,
        )
    } else {
        setShadowLayer(0f, 0f, 0f, 0)
    }
}

/**
 * Every app name (plan 1.7/1.8). The full name is always the
 * content description, so cut text is one hold / TalkBack
 * stop away (P-9). Height reserves the lines the surface
 * allows, from the font's own measurements.
 */
internal class UiLabel(context: Context) : TextView(context) {
    private var allowSecondLine: Boolean = true
    private var labelSizeSp: Float = UiTypeRole.Label.sizeSp

    var stage: UiLabelStage = UiLabelStage.Normal
        private set

    init {
        // A4: the name sits right under its icon; a spare
        // reserved line stays below it.
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        includeFontPadding = false
    }

    fun configure(
        name: CharSequence,
        allowSecondLine: Boolean = true,
        sizeSp: Float = UiTypeRole.Label.sizeSp,
        color: Int = UiTheme.current.onSurface,
        typeface: Typeface? = null,
        shadow: Boolean = false,
    ) {
        this.allowSecondLine = allowSecondLine
        labelSizeSp = UiLabelFit.clampLabelSizeSp(sizeSp)
        text = name
        contentDescription = name
        setTextSize(TypedValue.COMPLEX_UNIT_SP, labelSizeSp)
        setTextColor(color)
        applyUiWeight(UiTypeRole.Label.weight, typeface)
        uiWallpaperShadow(shadow)
        requestLayout()
    }

    /** Reserved height for the allowed lines at this font. */
    fun reserveHeightPx(): Int {
        val lines = if (allowSecondLine) 2 else 1
        val metrics = paint.fontMetrics
        val linePx = metrics.descent - metrics.ascent
        return (linePx * lines).toInt().coerceAtLeast(0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) -
            paddingLeft - paddingRight
        val name = text?.toString().orEmpty()
        if (available > 0 && name.isNotEmpty()) {
            letterSpacing = 0f
            val normalWidth = paint.measureText(name)
            letterSpacing = TIGHT_LETTER_SPACING
            val tightWidth = paint.measureText(name)
            letterSpacing = 0f
            // Second line fits when the longest word fits and
            // two lines hold the whole name at tight spacing.
            val longestWord = name.split(WHITESPACE)
                .maxOfOrNull { paint.measureText(it) } ?: normalWidth
            val secondLineFits = longestWord <= available &&
                tightWidth <= available * 2f
            stage = UiLabelFit.stage(
                normalWidthPx = normalWidth,
                tightWidthPx = tightWidth,
                availableWidthPx = available,
                allowSecondLine = allowSecondLine,
                secondLineFits = secondLineFits,
            )
            // Two cut lines only when the first word is whole:
            // "North / wind…" reads as a different name.
            letterSpacing = TIGHT_LETTER_SPACING
            val firstWordFits = paint.measureText(
                name.trim().split(WHITESPACE).first(),
            ) <= available
            when (stage) {
                UiLabelStage.Normal -> {
                    letterSpacing = 0f
                    maxLines = 1
                    ellipsize = null
                }
                UiLabelStage.TightLetters -> {
                    letterSpacing = TIGHT_LETTER_SPACING
                    maxLines = 1
                    ellipsize = null
                }
                UiLabelStage.SecondLine -> {
                    letterSpacing = TIGHT_LETTER_SPACING
                    maxLines = 2
                    ellipsize = null
                }
                UiLabelStage.Ellipsis -> {
                    letterSpacing = TIGHT_LETTER_SPACING
                    maxLines =
                        if (allowSecondLine && firstWordFits) 2 else 1
                    ellipsize = TextUtils.TruncateAt.END
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private companion object {
        const val TIGHT_LETTER_SPACING = -0.03f
        val WHITESPACE = Regex("\\s+")
    }
}
