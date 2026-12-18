package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DikcizDialogsTest {
    @Test
    fun destructiveRoleIsNeverAccentFilled() {
        assertEquals(0, DikcizDialogPalette.fillColor(DikcizButtonRole.Destructive))
        assertEquals(
            DikcizDialogPalette.DESTRUCTIVE,
            DikcizDialogPalette.textColor(DikcizButtonRole.Destructive),
        )
        assertNotEquals(
            DikcizDialogPalette.ACCENT,
            DikcizDialogPalette.fillColor(DikcizButtonRole.Destructive),
        )
    }

    @Test
    fun primaryRoleIsAccentFilledWithDarkLabel() {
        assertEquals(
            DikcizDialogPalette.ACCENT,
            DikcizDialogPalette.fillColor(DikcizButtonRole.Primary),
        )
        assertEquals(
            DikcizDialogPalette.BACKGROUND,
            DikcizDialogPalette.textColor(DikcizButtonRole.Primary),
        )
    }

    @Test
    fun neutralRoleIsUnfilledWithForegroundLabel() {
        assertEquals(0, DikcizDialogPalette.fillColor(DikcizButtonRole.Neutral))
        assertEquals(
            DikcizDialogPalette.FOREGROUND,
            DikcizDialogPalette.textColor(DikcizButtonRole.Neutral),
        )
    }

    @Test
    fun deliberateCallerColorsSurviveStyling() {
        // Palette spellings and colors.xml spellings alike.
        assertTrue(DikcizDialogPalette.preservesCallerColor(DikcizDialogPalette.MUTED))
        assertTrue(DikcizDialogPalette.preservesCallerColor(0xFFAFB3BC.toInt()))
        assertTrue(
            DikcizDialogPalette.preservesCallerColor(DikcizDialogPalette.DESTRUCTIVE),
        )
        assertTrue(DikcizDialogPalette.preservesCallerColor(DikcizDialogPalette.ERROR))
        assertTrue(DikcizDialogPalette.preservesCallerColor(DikcizDialogPalette.ACCENT))
    }

    @Test
    fun defaultCallerColorsAreRestyled() {
        // Platform defaults (black/white/transparent) are not a
        // deliberate palette choice and get unified.
        assertFalse(DikcizDialogPalette.preservesCallerColor(0xFF000000.toInt()))
        assertFalse(DikcizDialogPalette.preservesCallerColor(0xFFFFFFFF.toInt()))
        assertFalse(DikcizDialogPalette.preservesCallerColor(0))
    }
}
