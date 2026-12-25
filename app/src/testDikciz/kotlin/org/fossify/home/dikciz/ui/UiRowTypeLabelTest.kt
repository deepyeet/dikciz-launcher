package org.fossify.home.dikciz.ui

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-1 closeout CO-1: row geometry (F1, F6), real Medium
 * instead of fake bold (F2) and no broken first word in a
 * cut app name (F16), all measured with real text layout.
 */
@RunWith(RobolectricTestRunner::class)
class UiRowTypeLabelTest : UiStageTest() {

    @After
    fun resetFontScale() = applyFontScale(1.0f)

    private val density: Float
        get() = context.resources.displayMetrics.density

    private fun px(dp: Int): Int = UiSize.dp(dp, density)

    private fun measure(view: View, widthDp: Int): View {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(
                px(widthDp),
                View.MeasureSpec.EXACTLY,
            ),
            View.MeasureSpec.makeMeasureSpec(
                0,
                View.MeasureSpec.UNSPECIFIED,
            ),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun row(
        subtitle: String? = null,
        trailing: UiRowTrailing = UiRowTrailing.Nothing,
        value: String? = null,
        title: String = "Appearance",
        widthDp: Int = 412,
    ): UiRow = UiRow(context).configure(
        title = title,
        subtitle = subtitle,
        trailing = trailing,
        value = value,
    ).also { measure(it, widthDp) }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is android.view.ViewGroup -> (0 until view.childCount)
            .flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun text(row: UiRow, value: String): TextView =
        texts(row).single { it.text.toString() == value }

    @Test
    fun oneLineRowsAre48dpWithAndWithoutSwitch() {
        assertEquals(px(48), row().height)
        assertEquals(px(48), row(trailing = UiRowTrailing.Switch).height)
    }

    @Test
    fun twoLineRowsAreAbout63dpWithAndWithoutSwitch() {
        val plain = row(subtitle = "Theme and icons")
        val switched = row(
            subtitle = "Theme and icons",
            trailing = UiRowTrailing.Switch,
        )
        assertEquals(63f, plain.height / density, 1f)
        assertEquals(plain.height, switched.height)
        val title = text(plain, "Appearance")
        val subtitle = text(plain, "Theme and icons")
        assertEquals(px(4), subtitle.top - title.bottom)
        assertEquals(px(12), title.top)
        assertEquals(0, plain.paddingTop + plain.paddingBottom)
    }

    @Test
    fun longValueTakesAtMost40PercentAndWraps() {
        val long = "Follow the system setting of this phone"
        val row = row(
            title = "Light or dark",
            trailing = UiRowTrailing.Value,
            value = long,
            widthDp = 360,
        )
        val value = text(row, long)
        val inner = row.width - row.paddingLeft - row.paddingRight
        assertTrue(value.width <= (inner * 0.4f).toInt())
        assertTrue(value.lineCount > 1)
        assertEquals(
            Gravity.END,
            value.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK,
        )
        assertEquals(
            px(12),
            (value.layoutParams as LinearLayout.LayoutParams).marginStart,
        )
        assertEquals(px(12), value.paddingTop)
        assertEquals(px(12), value.paddingBottom)
        assertEquals(1, text(row, "Light or dark").lineCount)
    }

    @Test
    fun mediumRolesUseARealCutNotFakeBold() {
        listOf(UiTypeRole.DialogTitle, UiTypeRole.Button).forEach { role ->
            val view = TextView(context).apply { applyUiType(role) }
            assertEquals(500, view.typeface.weight)
            assertFalse(view.paint.isFakeBoldText)
        }
        val section = TextView(context).apply {
            applyUiType(UiTypeRole.Section)
        }
        assertEquals(600, section.typeface.weight)
        assertFalse(section.paint.isFakeBoldText)
        val label = UiLabel(context).apply { configure("Aurora Notes") }
        assertEquals(500, label.typeface.weight)
        assertFalse(label.paint.isFakeBoldText)
    }

    @Test
    fun themeFontKeepsItsFaceAtTheRoleWeight() {
        val label = UiLabel(context).apply {
            configure("Aurora Notes", typeface = Typeface.SERIF)
        }
        assertEquals(500, label.typeface.weight)
        assertFalse(label.paint.isFakeBoldText)
    }

    @Test
    fun beforeApi28UsesNamedCuts() {
        val medium = uiTypefaceBeforeApi28(500)
        assertEquals(
            Typeface.create("sans-serif-medium", Typeface.NORMAL),
            medium.typeface,
        )
        assertFalse(medium.fakeBold)
        assertTrue(uiTypefaceBeforeApi28(600).typeface.isBold)
        assertEquals(Typeface.DEFAULT, uiTypefaceBeforeApi28(400).typeface)
        // A theme font stays itself at 500; it has a bold cut,
        // so nothing is drawn artificially.
        val theme = uiTypefaceBeforeApi28(500, Typeface.SERIF)
        assertEquals(Typeface.SERIF, theme.typeface)
        assertFalse(theme.fakeBold)
        assertTrue(uiTypefaceBeforeApi28(600, Typeface.SERIF).typeface.isBold)
    }

    private fun labelAt72dp(name: String): UiLabel {
        applyFontScale(2.0f)
        return UiLabel(context).apply { configure(name) }
            .also { measure(it, 72) }
    }

    @Test
    fun cutNameWithAWideFirstWordStaysOnOneLine() {
        val label = labelAt72dp("Northwind Railways")
        assertEquals(UiLabelStage.Ellipsis, label.stage)
        assertEquals(1, label.lineCount)
        assertTrue(label.layout.getEllipsisCount(0) > 0)
    }

    @Test
    fun cutNameWithAFittingFirstWordKeepsTwoLines() {
        val label = labelAt72dp("A Very Long Invented Application Name")
        assertEquals(UiLabelStage.Ellipsis, label.stage)
        assertEquals(2, label.lineCount)
        assertTrue(label.layout.getEllipsisCount(1) > 0)
    }
}
