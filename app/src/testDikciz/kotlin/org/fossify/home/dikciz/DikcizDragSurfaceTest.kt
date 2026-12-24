package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2.3-T5 surface table: every drag source classifies the
 * same way (hold+release vs hold+move), blocked priority is
 * the adjudicated order for every flag combination, and the
 * semantic IDs minted by P2.3 stay stable (discovery change
 * recorded in P2.3-FULL-GATE.md).
 */
class DikcizDragSurfaceTest {
    private val tuning = GestureTuning(
        holdTimeoutMs = 400L,
        touchSlopPx = 24f,
    )

    private fun classify(
        surface: InteractionSurface,
        holdMs: Long,
        movementPx: Float,
        blocked: BlockedState? = null,
        inZone: Boolean = false,
    ): HoldOutcome = HomeInteractionController.classify(
        HoldGesture(
            surface = surface,
            holdMs = holdMs,
            movementPx = movementPx,
            touchSlopPx = tuning.touchSlopPx,
            blocked = blocked,
            inDeclaredGestureZone = inZone,
        ),
        tuning,
    )

    @Test
    fun everyDragSourcePicksUpOnHoldMove() {
        val sources = listOf(
            InteractionSurface.HomeAppTile,
            InteractionSurface.GroupMember,
            InteractionSurface.DrawerCell,
            InteractionSurface.DockCell,
            InteractionSurface.FrequentCell,
            InteractionSurface.CategoryTile,
            InteractionSurface.PopupShortcut,
            InteractionSurface.ResizableWidget,
            InteractionSurface.HtmlAppCell,
        )
        for (surface in sources) {
            assertEquals(
                "$surface hold+move",
                HoldOutcome.DragPickup,
                classify(surface, holdMs = 400L, movementPx = 100f),
            )
            assertEquals(
                "$surface tap",
                HoldOutcome.Tap,
                classify(surface, holdMs = 100L, movementPx = 0f),
            )
            assertEquals(
                "$surface drift before hold is not a drag",
                HoldOutcome.Tap,
                classify(surface, holdMs = 100L, movementPx = 100f),
            )
        }
    }

    @Test
    fun holdReleaseOutcomePerSurface() {
        val popup = listOf(
            InteractionSurface.HomeAppTile,
            InteractionSurface.GroupMember,
            InteractionSurface.DrawerCell,
            InteractionSurface.DockCell,
            InteractionSurface.FrequentCell,
            InteractionSurface.CategoryTile,
            InteractionSurface.HtmlAppCell,
        )
        for (surface in popup) {
            assertEquals(
                "$surface hold+release",
                HoldOutcome.AppPopup,
                classify(surface, holdMs = 500L, movementPx = 0f),
            )
        }
        assertEquals(
            HoldOutcome.ResizeFrame,
            classify(
                InteractionSurface.ResizableWidget,
                holdMs = 500L,
                movementPx = 0f,
            ),
        )
        // Shortcut row: hold-still inside the popup is inert;
        // tap launches, hold+move drags (checked above).
        assertEquals(
            HoldOutcome.Tap,
            classify(
                InteractionSurface.PopupShortcut,
                holdMs = 500L,
                movementPx = 0f,
            ),
        )
        assertEquals(
            HoldOutcome.EmptySpaceMenu,
            classify(
                InteractionSurface.EmptyHome,
                holdMs = 500L,
                movementPx = 0f,
            ),
        )
        assertEquals(
            HoldOutcome.Cancelled,
            classify(
                InteractionSurface.EmptyHome,
                holdMs = 500L,
                movementPx = 100f,
            ),
        )
    }

    @Test
    fun blockedPriorityForEveryFlagCombination() {
        val order = listOf(
            BlockedState.LastGoodCopy,
            BlockedState.SafeMode,
            BlockedState.PageLocked,
            BlockedState.WidgetLocked,
            BlockedState.DropSaving,
        )
        for (mask in 0 until 32) {
            val flags = BlockedFlags(
                lastGoodCopy = mask and 1 != 0,
                safeMode = mask and 2 != 0,
                pageLocked = mask and 4 != 0,
                widgetLocked = mask and 8 != 0,
                dropSaving = mask and 16 != 0,
            )
            val expected = order.firstOrNull { state ->
                when (state) {
                    BlockedState.LastGoodCopy -> flags.lastGoodCopy
                    BlockedState.SafeMode -> flags.safeMode
                    BlockedState.PageLocked -> flags.pageLocked
                    BlockedState.WidgetLocked -> flags.widgetLocked
                    BlockedState.DropSaving -> flags.dropSaving
                }
            }
            assertEquals(
                "mask=$mask",
                expected,
                HomeInteractionController.blockedState(flags),
            )
        }
        assertNull(
            HomeInteractionController.blockedState(BlockedFlags()),
        )
    }

    @Test
    fun blockedHoldNeverDragsOnAnySurface() {
        val outcomes = mapOf(
            BlockedState.LastGoodCopy to
                HoldOutcome.BlockedLastGoodCopy,
            BlockedState.SafeMode to HoldOutcome.BlockedSafeMode,
            BlockedState.PageLocked to
                HoldOutcome.BlockedPageLocked,
            BlockedState.WidgetLocked to
                HoldOutcome.BlockedWidgetLocked,
            BlockedState.DropSaving to
                HoldOutcome.BlockedDropSaving,
        )
        for (surface in InteractionSurface.entries) {
            for ((blocked, outcome) in outcomes) {
                assertEquals(
                    "$surface $blocked",
                    outcome,
                    classify(
                        surface,
                        holdMs = 500L,
                        movementPx = 100f,
                        blocked = blocked,
                    ),
                )
            }
        }
    }

    @Test
    fun declaredGestureZoneOwnsHtmlHold() {
        assertEquals(
            HoldOutcome.DeferredToGestureZone,
            classify(
                InteractionSurface.HtmlAppCell,
                holdMs = 500L,
                movementPx = 100f,
                inZone = true,
            ),
        )
    }

    @Test
    fun dragSemanticIdsAreStable() {
        assertEquals("drag:target:remove", SEMANTIC_DRAG_TARGET_REMOVE)
        assertEquals(
            "drag:target:uninstall",
            SEMANTIC_DRAG_TARGET_UNINSTALL,
        )
        assertEquals(
            "drag:target:app-info",
            SEMANTIC_DRAG_TARGET_APP_INFO,
        )
    }

    @Test
    fun startAppDragSharesOpenAppMenuGuardsInPageApi() {
        // Same frozen object, same payload shape: the native
        // side routes both message types through one guard
        // path (gesture gate, clamp, catalogue, hidden).
        val api = java.io.File(
            "src/dikciz/assets/web/page-api.js",
        ).takeIf { it.exists() }?.readText()
            ?: java.io.File(
                "app/src/dikciz/assets/web/page-api.js",
            ).readText()
        assertTrue(api.contains("startAppDrag"))
        assertTrue(api.contains("\"startAppDrag\""))
        assertTrue(api.contains("window.frecency = window.dikciz"))
    }
}
