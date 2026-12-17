package org.fossify.home.dikciz

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dock identity is usage data (ordered recents/frecents). Every
 * surface that could hand it to a holder without usage authority —
 * semantic snapshot, accessibility snapshot, screenshots, dock
 * long-press — gates on [DikcizActorPipeline.mayReadUsage].
 */
class DikcizDockPrivacyTest {
    @Test
    fun usageAuthorityIsExactlyTheForegroundCatalogueCell() {
        assertTrue(DikcizActorPipeline.mayReadUsage(DikcizActor.ownerUi("home")))
        assertTrue(
            DikcizActorPipeline.mayReadUsage(
                DikcizActor.script("usage", setOf("commandDataRead.usage")),
            ),
        )
        assertTrue(DikcizActorPipeline.mayReadUsage(token("apps.read")))
        assertTrue(DikcizActorPipeline.mayReadUsage(token("owner")))

        // Bare snapshot/screenshot/control holders do not pass: these
        // are the actors the dock redaction exists for.
        assertFalse(DikcizActorPipeline.mayReadUsage(null))
        assertFalse(
            DikcizActorPipeline.mayReadUsage(
                DikcizActor.script("ui", setOf("commandUiControl")),
            ),
        )
        assertFalse(
            DikcizActorPipeline.mayReadUsage(
                DikcizActor.script("inventory", setOf("commandDataRead.appInventory")),
            ),
        )
        assertFalse(DikcizActorPipeline.mayReadUsage(token("ui.read")))
        assertFalse(DikcizActorPipeline.mayReadUsage(token("ui.control")))
        assertFalse(DikcizActorPipeline.mayReadUsage(token("screen.capture")))
        assertFalse(DikcizActorPipeline.mayReadUsage(DikcizActor.htmlWidget("1H1V-x")))
        assertFalse(DikcizActorPipeline.mayReadUsage(DikcizActor.customApp("app")))
    }

    @Test
    fun accessibilityDockSubtreeRedactsContainerAndDescendantsOnly() {
        val dock = "eu.psyb0t.dikciz.launcher:id/dikciz_dock"
        assertTrue(dikcizIsDockResourceName(dock))
        assertTrue(dikcizIsDockResourceName("eu.psyb0t.dikciz.launcher.debug:id/dikciz_dock"))
        assertFalse(dikcizIsDockResourceName("eu.psyb0t.dikciz.launcher:id/dikciz_dock_extra"))
        assertFalse(dikcizIsDockResourceName(null))
        assertFalse(dikcizIsDockResourceName("android:id/content"))

        // Container redacts, its label-carrying buttons inherit, and
        // siblings outside the subtree stay readable.
        assertTrue(dikcizAccessibilityNodeDockRedacted(dock, parentDockRedacted = false))
        assertTrue(dikcizAccessibilityNodeDockRedacted(null, parentDockRedacted = true))
        assertFalse(dikcizAccessibilityNodeDockRedacted(null, parentDockRedacted = false))
        assertFalse(
            dikcizAccessibilityNodeDockRedacted(
                "eu.psyb0t.dikciz.launcher:id/dikciz_bottom_chrome_row",
                parentDockRedacted = false,
            ),
        )
    }

    @Test
    fun dockMaskRectClampsToBitmapAndRejectsEmpty() {
        assertArrayEquals(
            intArrayOf(10, 20, 110, 68),
            dikcizDockMaskRect(10, 20, 110, 68, width = 200, height = 100),
        )
        assertArrayEquals(
            intArrayOf(0, 0, 200, 100),
            dikcizDockMaskRect(-50, -50, 250, 150, width = 200, height = 100),
        )
        assertNull(dikcizDockMaskRect(200, 0, 300, 50, width = 200, height = 100))
        assertNull(dikcizDockMaskRect(10, 10, 10, 50, width = 200, height = 100))
        assertNull(dikcizDockMaskRect(10, 10, 50, 10, width = 200, height = 100))
    }

    @Test
    fun keepaliveStopLatchOutranksEnabledRecord() {
        assertTrue(dikcizKeepaliveShouldStart(true, stopOptOutLatched = false, isRunning = false))
        // Persist-failed Stop: record still enabled, latch set, the
        // watchdog must not restart the service.
        assertFalse(dikcizKeepaliveShouldStart(true, stopOptOutLatched = true, isRunning = false))
        assertFalse(dikcizKeepaliveShouldStart(false, stopOptOutLatched = false, isRunning = false))
        assertFalse(dikcizKeepaliveShouldStart(true, stopOptOutLatched = false, isRunning = true))
    }

    private fun token(vararg permissions: String): DikcizActor = DikcizActor.token(
        DikcizRemoteAccess(
            id = "0123456789abcdef",
            name = "test",
            permissions = permissions.toSet(),
        ) { true },
    )
}
