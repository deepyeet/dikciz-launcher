package org.fossify.home.dikciz.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-1 closeout CO-3: controls (F7, F8, F9, F10, F12, F13,
 * F15), measured and drawn for real. Light palette, where
 * the faults were weakest.
 */
@RunWith(RobolectricTestRunner::class)
class UiControlsTest : UiStageTest() {

    private val palette = UiPalette.default(dark = false)

    @Before
    fun installLight() = install(palette)

    /** The palette is a global: leave it as other tests expect. */
    @After
    fun restoreDefault() = install(UiPalette.default(dark = true))

    private fun install(installed: UiPalette) {
        UiTheme.install(
            palette = installed,
            mode = null,
            reduceMotion = false,
            hapticsEnabled = true,
        )
    }

    private val density: Float
        get() = context.resources.displayMetrics.density

    private fun px(dp: Int): Int = UiSize.dp(dp, density)

    private fun <T : View> measured(view: T, widthDp: Int? = null): T {
        val width = if (widthDp == null) {
            View.MeasureSpec.makeMeasureSpec(
                0,
                View.MeasureSpec.UNSPECIFIED,
            )
        } else {
            View.MeasureSpec.makeMeasureSpec(
                px(widthDp),
                View.MeasureSpec.EXACTLY,
            )
        }
        view.measure(
            width,
            View.MeasureSpec.makeMeasureSpec(
                0,
                View.MeasureSpec.UNSPECIFIED,
            ),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun draw(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(
            view.width,
            view.height,
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bitmap))
        return bitmap
    }

    /** The view's background alone, without its text. */
    private fun drawBackground(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(
            view.width,
            view.height,
            Bitmap.Config.ARGB_8888,
        )
        val background = view.background
        background.setBounds(0, 0, view.width, view.height)
        background.draw(Canvas(bitmap))
        return bitmap
    }

    private fun assertPixel(expected: Int, bitmap: Bitmap, x: Int, y: Int) {
        val actual = bitmap.getPixel(x, y)
        val close = listOf(
            Color.alpha(expected) - Color.alpha(actual),
            Color.red(expected) - Color.red(actual),
            Color.green(expected) - Color.green(actual),
            Color.blue(expected) - Color.blue(actual),
        ).all { kotlin.math.abs(it) <= 2 }
        assertTrue(
            "pixel $x,$y is ${Integer.toHexString(actual)}, " +
                "expected ${Integer.toHexString(expected)}",
            close,
        )
    }

    private fun assertEmpty(bitmap: Bitmap, x: Int, y: Int) =
        assertEquals(0, Color.alpha(bitmap.getPixel(x, y)))

    // --- F7 ------------------------------------------------------

    @Test
    fun disabledButtonsAreAnEmptyFrameNotTheQuietFill() {
        val framed = listOf(
            UiButtonKind.Filled,
            UiButtonKind.Quiet,
            UiButtonKind.Delete,
        )
        for (kind in framed) {
            val button = measured(
                UiButton.create(context, "Off", kind, enabled = false),
                widthDp = 160,
            )
            assertFalse(button.background is RippleDrawable)
            assertEquals(palette.outline, button.currentTextColor)
            val bitmap = drawBackground(button)
            assertPixel(palette.divider, bitmap, button.width / 2, 0)
            assertEmpty(bitmap, button.width / 2, px(6))
        }
    }

    @Test
    fun disabledTextButtonHasNoFrameAndNoRipple() {
        val button = measured(
            UiButton.create(
                context,
                "Off",
                UiButtonKind.Text,
                enabled = false,
            ),
            widthDp = 160,
        )
        assertFalse(button.background is RippleDrawable)
        assertEquals(palette.outline, button.currentTextColor)
        assertEmpty(drawBackground(button), button.width / 2, 0)
    }

    @Test
    fun enabledQuietKeepsItsFill() {
        val button = measured(
            UiButton.create(context, "Keep", UiButtonKind.Quiet),
            widthDp = 160,
        )
        assertTrue(button.background is RippleDrawable)
        assertEquals(palette.onSurface, button.currentTextColor)
    }

    // --- F8 ------------------------------------------------------

    @Test
    fun choiceRowHasOnlyTheMarkAndTheText() {
        val choice = UiChoice(context).configure(
            options = listOf("Light", "Dark"),
            selected = setOf(1),
            multiple = false,
        ) {}
        val selected = choice.getChildAt(1) as LinearLayout
        assertEquals(2, selected.childCount)
        assertTrue(selected.getChildAt(0) is UiMark)
        assertTrue(selected.getChildAt(1) is TextView)
        assertEquals("Dark, selected", selected.contentDescription)
    }

    private fun mark(selected: Boolean, square: Boolean): Bitmap {
        val mark = UiMark(context).configure(selected, square)
        mark.measure(
            View.MeasureSpec.makeMeasureSpec(
                px(24),
                View.MeasureSpec.EXACTLY,
            ),
            View.MeasureSpec.makeMeasureSpec(
                px(24),
                View.MeasureSpec.EXACTLY,
            ),
        )
        assertEquals(px(24), mark.layoutParams.width)
        mark.layout(0, 0, px(24), px(24))
        return draw(mark)
    }

    @Test
    fun selectedRoundMarkIsRingAndDot() {
        val bitmap = mark(selected = true, square = false)
        val middle = px(12)
        assertPixel(palette.accent, bitmap, middle, 1)
        assertPixel(palette.accent, bitmap, middle, px(2) - 2)
        // Gap between the 2dp ring and the 12dp dot.
        assertEmpty(bitmap, middle, px(4))
        assertPixel(palette.accent, bitmap, middle, px(7))
        assertPixel(palette.accent, bitmap, middle, middle)
    }

    @Test
    fun unselectedMarksAreA2dpOutline() {
        for (square in listOf(false, true)) {
            val bitmap = mark(selected = false, square = square)
            val middle = px(12)
            assertPixel(palette.outline, bitmap, middle, 1)
            assertPixel(palette.outline, bitmap, middle, px(2) - 2)
            assertEmpty(bitmap, middle, px(3))
            assertEmpty(bitmap, middle, middle)
        }
    }

    @Test
    fun selectedSquareMarkIsFilledWithACheck() {
        val bitmap = mark(selected = true, square = true)
        assertEmpty(bitmap, 0, 0)
        assertPixel(palette.accent, bitmap, px(12), 1)
        assertPixel(palette.accent, bitmap, px(3), px(3))
        val inside = (px(4) until px(20)).flatMap { x ->
            (px(4) until px(20)).map { y -> bitmap.getPixel(x, y) }
        }
        assertTrue(inside.any { it == palette.onAccent })
        assertTrue(inside.any { it == palette.accent })
    }

    // --- F9 ------------------------------------------------------

    @Test
    fun chipDraws32dpInsideA48dpTarget() {
        val chip = measured(
            UiChip(context).configure("Travel", selected = true),
            widthDp = 120,
        )
        assertEquals(px(16), chip.paddingTop)
        assertEquals(px(16), chip.paddingBottom)
        // 16 + one 14sp text line + 16.
        assertEquals(48f, chip.height / density, 1f)
        val bitmap = drawBackground(chip)
        val middle = chip.width / 2
        assertEmpty(bitmap, middle, px(8) - 1)
        assertPixel(palette.accentContainer, bitmap, middle, px(8) + 1)
        assertPixel(
            palette.accentContainer,
            bitmap,
            middle,
            chip.height - px(8) - 2,
        )
        assertEmpty(bitmap, middle, chip.height - px(8))
        // 8dp corner: 3dp in from the corner is inside it.
        assertPixel(palette.accentContainer, bitmap, px(3), px(11))
    }

    // --- F10 -----------------------------------------------------

    private fun switch(checked: Boolean): Bitmap {
        val view = UiSwitchView(context)
        view.configure(palette, checked)
        return draw(measured(view))
    }

    @Test
    fun switchOffHasA2dpOutlineFrame() {
        val bitmap = switch(checked = false)
        // Straight part of the track, right of the thumb.
        val x = px(30)
        val top = (bitmap.height - px(32)) / 2
        assertPixel(palette.outline, bitmap, x, top + 1)
        assertPixel(palette.outline, bitmap, x, top + px(2) - 2)
        assertPixel(palette.surfaceStrong, bitmap, x, top + px(3))
        assertEmpty(bitmap, x, top - 1)
        // Thumb stays outline, on the off side.
        assertPixel(palette.outline, bitmap, px(16), bitmap.height / 2)
    }

    @Test
    fun switchOnHasNoFrame() {
        val bitmap = switch(checked = true)
        val top = (bitmap.height - px(32)) / 2
        assertPixel(palette.accent, bitmap, px(18), top + 1)
    }

    // --- F12 -----------------------------------------------------

    @Test
    fun emptyStateSpacingIconAndButton() {
        val state = measured(
            UiState(context).configure(
                icon = UiIcon.Search,
                sentence = "Nothing found.",
                buttonLabel = "Clear search",
            ),
            widthDp = 360,
        )
        val icon = state.getChildAt(0) as ImageView
        val sentence = state.getChildAt(1) as TextView
        val button = state.getChildAt(2) as UiButton
        assertEquals(px(40), icon.width)
        assertEquals(px(40), icon.height)
        assertEquals(px(12), sentence.top - icon.bottom)
        assertEquals(px(16), button.top - sentence.bottom)
        assertEquals(UiButtonKind.Filled, button.kind)
        assertEquals(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            button.layoutParams.width,
        )
        assertTrue(button.width < state.width / 2 + px(48))
        assertEquals(
            (state.width - button.width) / 2f,
            button.left.toFloat(),
            1f,
        )
    }

    // --- F13 -----------------------------------------------------

    private fun field(error: String? = null): UiField {
        val field = UiField(context).configure(
            label = "Name",
            value = "Aurora",
            error = error,
        )
        // Focus needs an attached window.
        (context as Activity).setContentView(field)
        return measured(field, widthDp = 360)
    }

    private fun assertStroke(field: UiField, color: Int, widthDp: Int) {
        val bitmap = drawBackground(field.input)
        val x = field.input.width / 2
        assertPixel(color, bitmap, x, 0)
        assertPixel(color, bitmap, x, px(widthDp) - 1)
        assertPixel(palette.surface, bitmap, x, px(widthDp) + 1)
    }

    @Test
    fun fieldHas4dpGapsAroundTheBox() {
        val field = field(error = "A name is needed")
        val label = field.getChildAt(0)
        val error = field.getChildAt(2)
        assertEquals(px(4), field.input.top - label.bottom)
        assertEquals(px(4), error.top - field.input.bottom)
    }

    @Test
    fun setErrorSwapsTheStrokeAndKeepsThePadding() {
        val field = field()
        field.input.clearFocus()
        assertStroke(field, palette.outline, 1)
        field.setError("A name is needed")
        assertStroke(field, palette.error, 2)
        assertEquals(px(16), field.input.paddingLeft)
        assertEquals(px(16), field.input.paddingTop)
        field.setError(null)
        assertStroke(field, palette.outline, 1)
    }

    @Test
    fun focusedFieldHasA2dpAccentAndErrorWins() {
        val field = field()
        assertTrue(field.input.requestFocus())
        assertStroke(field, palette.accent, 2)
        field.setError("A name is needed")
        assertStroke(field, palette.error, 2)
        field.setError(null)
        assertStroke(field, palette.accent, 2)
        field.input.clearFocus()
        field.isFocusableInTouchMode = true
        field.requestFocus()
        assertFalse(field.input.isFocused)
        assertStroke(field, palette.outline, 1)
    }

    // --- F15 -----------------------------------------------------

    @Test
    fun missingAppearanceModeMarksWhatIsOnScreen() {
        assertEquals(UiMode.Dark, UiTheme.markedMode(null, dark = true))
        assertEquals(UiMode.Light, UiTheme.markedMode(null, dark = false))
        for (mode in UiMode.entries) {
            assertEquals(mode, UiTheme.markedMode(mode, dark = true))
            assertEquals(mode, UiTheme.markedMode(mode, dark = false))
        }
        assertNotEquals(UiMode.System, UiTheme.markedMode(null, true))
    }
}
