package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DikcizDrawerDismissTest {
    @Test
    fun `downward drag at list top intercepts`() {
        assertTrue(DikcizDrawerDismiss.shouldIntercept(true, 4f, 40f, 16))
    }

    @Test
    fun `drag away from list top scrolls instead`() {
        assertFalse(DikcizDrawerDismiss.shouldIntercept(false, 0f, 200f, 16))
    }

    @Test
    fun `horizontal or upward drag does not intercept`() {
        assertFalse(DikcizDrawerDismiss.shouldIntercept(true, 80f, 40f, 16))
        assertFalse(DikcizDrawerDismiss.shouldIntercept(true, 0f, -40f, 16))
        assertFalse(DikcizDrawerDismiss.shouldIntercept(true, 0f, 10f, 16))
    }

    @Test
    fun `release past threshold closes, short drag snaps back`() {
        assertTrue(DikcizDrawerDismiss.shouldCloseOnRelease(96f * 2.625f, 2.625f))
        assertFalse(DikcizDrawerDismiss.shouldCloseOnRelease(40f * 2.625f, 2.625f))
    }

    @Test
    fun `drawer never translates above rest`() {
        assertEquals(0f, DikcizDrawerDismiss.dragTranslation(-30f), 0f)
        assertEquals(30f, DikcizDrawerDismiss.dragTranslation(30f), 0f)
    }
}
