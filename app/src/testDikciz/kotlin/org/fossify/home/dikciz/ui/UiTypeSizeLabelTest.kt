package org.fossify.home.dikciz.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** PL-1.2: type/size tokens and label fitting stages. */
class UiTypeSizeLabelTest {
    @Test
    fun typeRolesMatchPlanTable() {
        assertEquals(28f, UiTypeRole.Title.sizeSp)
        assertEquals(22f, UiTypeRole.DialogTitle.sizeSp)
        assertEquals(16f, UiTypeRole.Row.sizeSp)
        assertEquals(14f, UiTypeRole.Body.sizeSp)
        assertEquals(12f, UiTypeRole.Label.sizeSp)
        assertEquals(10f, UiTypeRole.Reason.sizeSp)
        assertEquals(13f, UiTypeRole.Reason.lineHeightSp)
    }

    @Test
    fun sizeTokensAndRounding() {
        assertEquals(48, UiSize.TOUCH_TARGET_DP)
        assertEquals(16, UiSize.SCREEN_MARGIN_DP)
        assertEquals(280, UiSize.MENU_MAX_WIDTH_DP)
        // Round once, never truncate: 12dp at 2.625 = 31.5 -> 32.
        assertEquals(32, UiSize.dp(12, 2.625f))
        assertEquals(31, UiSize.dp(12, 2.6f))
    }

    @Test
    fun labelStagesInOrder() {
        assertEquals(
            UiLabelStage.Normal,
            UiLabelFit.stage(90f, 87f, 100, true, true),
        )
        assertEquals(
            UiLabelStage.TightLetters,
            UiLabelFit.stage(102f, 99f, 100, true, true),
        )
        assertEquals(
            UiLabelStage.SecondLine,
            UiLabelFit.stage(150f, 145f, 100, true, true),
        )
        assertEquals(
            UiLabelStage.Ellipsis,
            UiLabelFit.stage(150f, 145f, 100, false, true),
        )
        assertEquals(
            UiLabelStage.Ellipsis,
            UiLabelFit.stage(300f, 290f, 100, true, false),
        )
    }

    @Test
    fun labelSizeClampedToPlanRange() {
        assertEquals(11f, UiLabelFit.clampLabelSizeSp(9f))
        assertEquals(16f, UiLabelFit.clampLabelSizeSp(20f))
        assertEquals(12f, UiLabelFit.clampLabelSizeSp(12f))
    }
}
