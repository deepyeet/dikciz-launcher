package org.fossify.home.dikciz

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before

/**
 * Dock identity is usage data (ordered recents/frecents). Every
 * surface that could hand it to a holder without usage authority —
 * semantic snapshot, accessibility snapshot, screenshots, dock
 * long-press — gates on [DikcizActorPipeline.mayReadUsage].
 */
class DikcizDockPrivacyTest {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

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

    // The dock long-press gate is on press physics, not gesture
    // kind: any stroke starting in/near the row whose effective
    // dwell can reach the long-press timeout with margin (>= 200 ms
    // at the default 400 ms timeout) is denied without usage
    // authority, whatever it calls itself.

    @Test
    fun longTapAndSlowSwipeOverDockDeniedWithoutUsageAuthority() {
        // A 1000 ms tap is a hold with a different name.
        assertTrue(denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 1_000)))
        assertTrue(
            denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 1_000, humanize = false)),
        )
        // A slow swipe starting on the row can dwell inside touch
        // slop past the timeout before it moves.
        assertTrue(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.Swipe,
                    duration = 2_000,
                    coordinates = swipeFromDock,
                ),
            ),
        )
        // Defaults dwell long enough too: a humanized tap press can
        // draw up to 380 ms and a default swipe is 520 ms before
        // jitter, so neither is a short press near the dock.
        assertTrue(denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = null)))
        assertTrue(
            denied(gesture(DikcizAccessibilityGestureKind.Swipe, duration = null, coordinates = swipeFromDock)),
        )
        // The original hold gate still holds.
        assertTrue(denied(gesture(DikcizAccessibilityGestureKind.Hold, duration = null)))
        // Humanize jitter counts toward the dwell: 130 ms requested
        // can press for over 200 ms, 120 ms cannot reach the gate.
        assertTrue(denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 130)))
        assertFalse(denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 120)))
    }

    @Test
    fun twoFingerSwipeGatesBothStrokes() {
        val secondOnDock = mapOf(
            "startX" to 400, "startY" to 400, "endX" to 400, "endY" to 200,
            "secondStartX" to DOCK_CENTER_X, "secondStartY" to DOCK_CENTER_Y,
            "secondEndX" to DOCK_CENTER_X, "secondEndY" to 800,
        )
        assertTrue(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.TwoFingerSwipe,
                    duration = 1_000,
                    coordinates = secondOnDock,
                ),
            ),
        )
        val firstOnDock = mapOf(
            "startX" to DOCK_CENTER_X, "startY" to DOCK_CENTER_Y,
            "endX" to DOCK_CENTER_X, "endY" to 800,
            "secondStartX" to 400, "secondStartY" to 400,
            "secondEndX" to 400, "secondEndY" to 200,
        )
        assertTrue(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.TwoFingerSwipe,
                    duration = 1_000,
                    coordinates = firstOnDock,
                ),
            ),
        )
        // Both strokes short: allowed even starting on the row.
        assertFalse(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.TwoFingerSwipe,
                    duration = 80,
                    humanize = false,
                    coordinates = firstOnDock,
                ),
            ),
        )
    }

    @Test
    fun shortPressOverDockAllowed() {
        assertFalse(denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 80)))
        assertFalse(
            denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 100, humanize = false)),
        )
        // The gate boundary itself: 199 ms lifts before it, 200 ms
        // is treated as able to reach the timeout with margin.
        assertFalse(
            denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 199, humanize = false)),
        )
        assertTrue(
            denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 200, humanize = false)),
        )
        // A double tap's presses are each capped well under the
        // gate, and a fast swipe lifts before it too.
        assertFalse(denied(gesture(DikcizAccessibilityGestureKind.DoubleTap, duration = null)))
        assertFalse(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.Swipe,
                    duration = 100,
                    humanize = false,
                    coordinates = swipeFromDock,
                ),
            ),
        )
    }

    @Test
    fun usageAuthorityAndOtherAppsAllowed() {
        val longTap = gesture(DikcizAccessibilityGestureKind.Tap, duration = 1_000)
        assertFalse(denied(longTap, allowDockLongPress = true))
        // The same rectangle in another app is that app's content.
        assertFalse(denied(longTap, foregroundIsFrecency = false))
        // No dock row published: nothing to protect.
        assertFalse(denied(longTap, dockBounds = null))
    }

    @Test
    fun outsideDockBoundsAllowedNearBoundsGatedByLandingRadius() {
        // Well above the row: a long press there is not the dock's.
        assertFalse(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.Tap,
                    duration = 1_000,
                    coordinates = mapOf("x" to DOCK_CENTER_X, "y" to 800),
                ),
            ),
        )
        // Just above the row, a humanized landing can reach into it
        // (unsized spread plus drift is 37 px at the test density),
        // so a long press there is gated; the exact gesture lands
        // where asked and stays allowed outside the bounds.
        val nearDock = mapOf("x" to DOCK_CENTER_X, "y" to DOCK_TOP - 20)
        assertTrue(
            denied(gesture(DikcizAccessibilityGestureKind.Tap, duration = 1_000, coordinates = nearDock)),
        )
        assertFalse(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.Tap,
                    duration = 1_000,
                    humanize = false,
                    coordinates = nearDock,
                ),
            ),
        )
        // A named target expands by its radius: a 200 px target
        // centred 80 px above the row can land in it, one centred
        // 130 px above cannot.
        assertTrue(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.Tap,
                    duration = 1_000,
                    targetWidth = 200,
                    targetHeight = 200,
                    coordinates = mapOf("x" to DOCK_CENTER_X, "y" to DOCK_TOP - 80),
                ),
            ),
        )
        assertFalse(
            denied(
                gesture(
                    DikcizAccessibilityGestureKind.Tap,
                    duration = 1_000,
                    targetWidth = 200,
                    targetHeight = 200,
                    coordinates = mapOf("x" to DOCK_CENTER_X, "y" to DOCK_TOP - 130),
                ),
            ),
        )
    }

    private val swipeFromDock = mapOf(
        "startX" to DOCK_CENTER_X, "startY" to DOCK_CENTER_Y,
        "endX" to DOCK_CENTER_X, "endY" to 800,
    )

    private fun gesture(
        kind: DikcizAccessibilityGestureKind,
        duration: Long?,
        humanize: Boolean = true,
        targetWidth: Int? = null,
        targetHeight: Int? = null,
        coordinates: Map<String, Int> = mapOf("x" to DOCK_CENTER_X, "y" to DOCK_CENTER_Y),
    ): DikcizAccessibilityGesture = DikcizAccessibilityGesture.fromFields(
        snapshotID = "snapshot",
        kind = kind,
        durationMilliseconds = duration,
        humanize = humanize,
        targetWidth = targetWidth,
        targetHeight = targetHeight,
    ) { field -> coordinates.getValue(field) }

    private fun denied(
        gesture: DikcizAccessibilityGesture,
        allowDockLongPress: Boolean = false,
        foregroundIsFrecency: Boolean = true,
        dockBounds: IntArray? = intArrayOf(100, DOCK_TOP, 700, DOCK_TOP + 120),
    ): Boolean = dikcizDockLongPressGestureDenied(
        gesture = gesture,
        allowDockLongPress = allowDockLongPress,
        foregroundIsFrecency = foregroundIsFrecency,
        dockBounds = dockBounds,
        pixelsPerMillimetre = 10f,
        longPressTimeoutMilliseconds = 400L,
    )

    private fun token(vararg permissions: String): DikcizActor = DikcizActor.token(
        DikcizRemoteAccess(
            id = "0123456789abcdef",
            name = "test",
            permissions = permissions.toSet(),
        ) { true },
    )

    private companion object {
        const val DOCK_TOP = 1_000
        const val DOCK_CENTER_X = 400
        const val DOCK_CENTER_Y = DOCK_TOP + 60
    }
}
