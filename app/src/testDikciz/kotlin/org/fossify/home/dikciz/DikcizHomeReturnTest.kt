package org.fossify.home.dikciz

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home-return flash fixes: a render-identical dock refresh must be
 * a visual no-op, and memory trims must never drop the visible
 * page (UI_HIDDEN fires on every backgrounding).
 */
class DikcizHomeReturnTest {
    private fun identity(
        key: String = "com.example/.Main",
        label: String = "Example",
        semanticID: String = "dock:0",
        iconToken: Any? = null,
    ) = DikcizDockRenderIdentity(key, label, semanticID, iconToken)

    @Test
    fun identicalDockRenderIsUnchanged() {
        val bitmap = Any()
        val old = listOf(identity(iconToken = bitmap), identity(key = "a/.B", semanticID = "dock:1"))
        val new = listOf(identity(iconToken = bitmap), identity(key = "a/.B", semanticID = "dock:1"))
        assertTrue(dikcizDockRenderUnchanged(old, new))
        assertTrue(dikcizDockRenderUnchanged(emptyList(), emptyList()))
    }

    @Test
    fun dockRenderChangesAreDetected() {
        val bitmap = Any()
        val base = listOf(identity(iconToken = bitmap))
        // Different component behind the same label.
        assertFalse(dikcizDockRenderUnchanged(base, listOf(identity(key = "other/.Main", iconToken = bitmap))))
        // Relabelled app.
        assertFalse(dikcizDockRenderUnchanged(base, listOf(identity(label = "Renamed", iconToken = bitmap))))
        // New icon bitmap (package update evicted the cache entry).
        assertFalse(dikcizDockRenderUnchanged(base, listOf(identity(iconToken = Any()))))
        // Icon appeared or disappeared.
        assertFalse(dikcizDockRenderUnchanged(base, listOf(identity(iconToken = null))))
        assertFalse(dikcizDockRenderUnchanged(listOf(identity()), base))
        // Order and count matter.
        val two = listOf(identity(iconToken = bitmap), identity(key = "a/.B", semanticID = "dock:1"))
        assertFalse(dikcizDockRenderUnchanged(two, two.reversed()))
        assertFalse(dikcizDockRenderUnchanged(two, base))
    }

    @Test
    fun trimPolicyProtectsVisiblePage() {
        // Every backgrounding: must not drop retained neighbors.
        assertEquals(
            DikcizTrimAction.LogOnly,
            dikcizTrimAction(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN),
        )
        assertEquals(
            DikcizTrimAction.LogOnly,
            dikcizTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE),
        )
        assertEquals(
            DikcizTrimAction.LogOnly,
            dikcizTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW),
        )
        // Foreground critical and LRU background levels free neighbors.
        assertEquals(
            DikcizTrimAction.TrimRetainedNeighbors,
            dikcizTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL),
        )
        assertEquals(
            DikcizTrimAction.TrimRetainedNeighbors,
            dikcizTrimAction(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND),
        )
        assertEquals(
            DikcizTrimAction.TrimRetainedNeighbors,
            dikcizTrimAction(ComponentCallbacks2.TRIM_MEMORY_MODERATE),
        )
        assertEquals(
            DikcizTrimAction.TrimRetainedNeighbors,
            dikcizTrimAction(ComponentCallbacks2.TRIM_MEMORY_COMPLETE),
        )
    }
}
