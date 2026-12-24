package org.fossify.home.dikciz

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2.3 review wiring pins: the four blocking defects were
 * all touch/session wiring between pure parts that JVM
 * tests cannot drive without a device. These source pins
 * lock the wiring shape each fix established, so a future
 * edit that reintroduces the defect fails here instead of
 * only on a phone. They complement, not replace, the
 * Gate 0 device checks recorded in P2.3-FULL-GATE.md.
 */
class DikcizDragWiringTest {

    private fun source(fileName: String): String {
        val relative =
            "src/dikciz/kotlin/org/fossify/home/dikciz/$fileName"
        return java.io.File(relative).takeIf { it.exists() }
            ?.readText()
            ?: java.io.File("app/$relative").readText()
    }

    private fun functionBody(
        fileName: String,
        functionName: String,
    ): String {
        val text = source(fileName)
        val start = text.indexOf("fun DikcizHomeActivity.$functionName")
            .takeIf { it >= 0 }
            ?: text.indexOf("fun $functionName")
        assertTrue("$functionName exists in $fileName", start >= 0)
        val rest = text.substring(start)
        val next = rest.indexOf("\ninternal fun ", 1)
        return if (next > 0) rest.substring(0, next) else rest
    }

    @Test
    fun pageTurnDuringDragSkipsDragTeardown() {
        // B1: showCachedPage must exempt the in-progress
        // drag from cancelAll/resize/move/pending teardown
        // when the switch is the drag's own edge page turn.
        val body = functionBody(
            "DikcizSettingsDialogs.kt", "showCachedPage",
        )
        val guard = body.indexOf("if (!dragState.dragPageTurnInProgress)")
        assertTrue("drag page-turn guard present", guard >= 0)
        val guarded = body.substring(guard)
        for (teardown in listOf(
            "session.cancelAll",
            "clearWidgetResizeState()",
            "cancelWidgetMove",
            "clearPendingWidgetMove()",
        )) {
            val at = guarded.indexOf(teardown)
            assertTrue("$teardown is inside the guard", at >= 0)
            // Teardown appears before the exemption comment
            // that ends the guarded block.
            val exemption = guarded.indexOf("Drag edge page turn")
            assertTrue(
                "$teardown precedes the exemption block",
                exemption < 0 || at < exemption,
            )
        }
        // The dragged view is lifted to the overlay (or
        // restored home) and the guide re-asserted.
        assertTrue(body.contains("liftDraggedViewToOverlay"))
        assertTrue(body.contains("restoreDraggedViewHome"))
        assertTrue(body.contains("isGridGuideVisible = true"))
    }

    @Test
    fun crossPageMoveRoutingResolvesSourcePage() {
        // B1: MOVE/UP/CANCEL routing and combine preview
        // resolve the dragged widget from its source page,
        // not the selected (target) page; swap never arms
        // across pages.
        val route = functionBody(
            "DikcizWidgetMoveController.kt", "routeWidgetMoveTouch",
        )
        assertTrue(route.contains("homeMoveSourcePageID"))
        val combine = functionBody(
            "DikcizWidgetMoveController.kt",
            "showWidgetCombinePreview",
        )
        assertTrue(combine.contains("homeMoveSourceWidget"))
        val swap = functionBody(
            "DikcizWidgetMoveController.kt",
            "showWidgetSwapPreview",
        )
        assertTrue(
            swap.contains("page.id != dragState.homeMoveSourcePageID"),
        )
        // Landing preview re-evaluates after a page turn
        // and treats every target-page widget as an
        // obstacle cross-page.
        val update = functionBody(
            "DikcizWidgetMoveController.kt",
            "updateWidgetMove(activeMove: ActiveWidgetMove)",
        )
        assertTrue(update.contains("previewPageID"))
        assertTrue(update.contains("DikcizGridLayoutEngine.place"))
    }

    @Test
    fun categoryLiftTransfersSessionAndDoesNotEndIt() {
        // B2: the lift transfers the tile's session ticket
        // to the external drag; the tile view must not end
        // the session after a successful lift, and a
        // refused lift latches instead of spamming notices.
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(activity.contains("transferSession = true"))
        val categories = source("DikcizCategoriesWidgetView.kt")
        val lift = categories.substring(
            categories.indexOf("inLiftZone"),
        )
        val liftBlock = lift.substring(
            0, lift.indexOf("if (dragging) {"),
        )
        assertTrue(liftBlock.contains("sessionHeld = false"))
        assertTrue(
            "lift must not end the transferred session",
            !liftBlock.contains("onDragSessionEnd"),
        )
        assertTrue(categories.contains("liftRefused"))
        val begin = functionBody(
            "DikcizDragController.kt", "beginExternalDrag",
        )
        assertTrue(begin.contains("transferDragSession"))
    }
}
