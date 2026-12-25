package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DrawerDragRules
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
    fun `release at 30 percent or a fling completes, else returns`() {
        assertTrue(DrawerDragRules.commits(0.30f, 0f))
        assertFalse(DrawerDragRules.commits(0.29f, 0f))
        assertTrue(DrawerDragRules.commits(0.05f, 800f))
        assertFalse(DrawerDragRules.commits(0.05f, 799f))
        // A fling back the other way returns, however far in.
        assertFalse(DrawerDragRules.commits(0.9f, -800f))
        assertTrue(DrawerDragRules.commits(0.5f, -799f))
    }

    @Test
    fun `finger distance maps to a bounded fraction of the travel`() {
        assertEquals(0f, DrawerDragRules.fraction(-30f, 1000f), 0f)
        assertEquals(0.25f, DrawerDragRules.fraction(250f, 1000f), 0f)
        assertEquals(1f, DrawerDragRules.fraction(1400f, 1000f), 0f)
        assertEquals(0f, DrawerDragRules.fraction(10f, 0f), 0f)
    }
}
