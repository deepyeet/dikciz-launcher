package org.fossify.home.dikciz

import android.view.MotionEvent
import org.junit.Assert.assertEquals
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

    @Test
    fun popupShortcutDragKeepsWindowAndOwnsStream() {
        // B3: drag start hides the popup, never dismisses
        // it; dismissal happens after the drop, restore
        // after a cancel; activity dispatch never consumes
        // a source-owned stream; detach cancels a stuck
        // drag instead of leaving it for the next tap.
        val host = source("AppMenuHost.kt")
        val install = host.substring(
            host.indexOf("onShortcutDragInstall"),
        )
        val installBlock = install.substring(
            0, install.indexOf("override fun onQuickAction"),
        )
        assertTrue(installBlock.contains("ownsTouchStream = true"))
        assertTrue(installBlock.contains("hideForDrag()"))
        assertTrue(installBlock.contains("restoreAfterDrag()"))
        val started = installBlock.substring(
            installBlock.indexOf("onDragStarted"),
            installBlock.indexOf("onDragEnded"),
        )
        assertTrue(
            "drag start must not dismiss the popup window",
            !started.contains("dismissAll"),
        )
        val route = functionBody(
            "DikcizDragController.kt", "routeDragTouch",
        )
        assertTrue(route.contains("sourceOwnsTouch"))
        val sourceInstall = functionBody(
            "DikcizDragController.kt", "installExternalDragSource",
        )
        assertTrue(
            sourceInstall.contains("addOnAttachStateChangeListener"),
        )
        assertTrue(sourceInstall.contains("onDragEnded(true)"))
        assertTrue(sourceInstall.contains("onDragEnded(false)"))
        // Popup alpha residual (re-review): the ended
        // callback is stored on the drag and invoked from
        // clearExternalDrag, so session cancelAll
        // (Home/screen-off/page change) and detach restore
        // the hidden popup even though the row listener
        // never sees UP/CANCEL. Clear always passes false
        // (restore, never dismiss a replaced popup).
        assertTrue(sourceInstall.contains("onDragEnded = onDragEnded"))
        val begin = functionBody(
            "DikcizDragController.kt", "beginExternalDrag",
        )
        assertTrue(begin.contains("drag.onDragEnded = onDragEnded"))
        val clear = functionBody(
            "DikcizDragController.kt", "clearExternalDrag",
        )
        assertTrue(clear.contains("drag.onDragEnded(false)"))
        assertTrue(
            "clear must restore, never dismiss",
            !clear.contains("drag.onDragEnded(true)"),
        )
    }

    @Test
    fun crossPageQuickDropOnUnarmedCombineTargetRefuses() {
        // B1-R: finger-up inside the 350ms combine hover
        // window cross-page must refuse, not save a plain
        // move to the origin cell's coordinates on the
        // target page. The refusal sits after top-target
        // handling (Remove/Uninstall/App info unaffected
        // by a stale hover) and before any save starts.
        val finish = functionBody(
            "DikcizDragController.kt",
            "finishWidgetMoveAcrossPages",
        )
        val refusal = finish.indexOf(
            "activeMove.combineHoverTargetID != null && " +
                "components == null",
        )
        assertTrue("unarmed-combine refusal present", refusal >= 0)
        val topTarget = finish.indexOf("if (topTarget != null)")
        assertTrue(
            "refusal after top-target handling",
            topTarget >= 0 && refusal > topTarget,
        )
        val save = finish.indexOf("dragState.isWidgetDropPending = true")
        assertTrue(
            "refusal before the save starts",
            save >= 0 && refusal < save,
        )
        val refusalBlock = finish.substring(refusal, save)
        assertTrue(refusalBlock.contains("endHomeMoveSession()"))
        assertTrue(
            refusalBlock.contains(
                "showDropRejection(DropRejection.Collision, null)",
            ),
        )
        assertTrue(refusalBlock.contains("renderConfiguration()"))
        assertTrue(refusalBlock.contains("return"))
    }

    @Test
    fun htmlDragRequiresFingerDown() {
        // B3: pointer-count proof. After release the count
        // is zero, so a late JS startAppDrag is refused;
        // showHtmlAppDrag checks it, openAppMenu does not
        // need it.
        var count = 0
        count = nextActivityPointerCount(
            count, MotionEvent.ACTION_DOWN,
        )
        assertEquals(1, count)
        count = nextActivityPointerCount(
            count, MotionEvent.ACTION_MOVE,
        )
        assertEquals(1, count)
        count = nextActivityPointerCount(
            count, MotionEvent.ACTION_POINTER_DOWN,
        )
        assertEquals(2, count)
        count = nextActivityPointerCount(
            count, MotionEvent.ACTION_POINTER_UP,
        )
        assertEquals(1, count)
        count = nextActivityPointerCount(
            count, MotionEvent.ACTION_UP,
        )
        assertEquals(0, count)
        count = nextActivityPointerCount(
            1, MotionEvent.ACTION_CANCEL,
        )
        assertEquals(0, count)
        val drag = functionBody("AppMenuHost.kt", "showHtmlAppDrag")
        assertTrue(drag.contains("activityPointerCount"))
    }

    @Test
    fun wholeWidgetHoldNeverHijacksCellsOverWidgets() {
        // B4: candidate creation is suppressed over the
        // drawer, dock, registered drag sources and
        // category tiles; beginning an external drag
        // clears any candidate; the hold-time cancel uses
        // view-local coordinates.
        val suppressed = functionBody(
            "DikcizDragController.kt", "wholeWidgetHoldSuppressed",
        )
        assertTrue(suppressed.contains("appDrawer.isOpen"))
        assertTrue(suppressed.contains("dockView"))
        assertTrue(suppressed.contains("externalDragSourceViews"))
        assertTrue(suppressed.contains("tileViews"))
        val candidate = functionBody(
            "DikcizDragController.kt",
            "beginWholeWidgetHoldCandidate",
        )
        assertTrue(candidate.contains("wholeWidgetHoldSuppressed"))
        assertTrue(candidate.contains("hold.downRawX - viewLocation[0]"))
        val install = functionBody(
            "DikcizDragController.kt", "installExternalDragSource",
        )
        assertTrue(install.contains("externalDragSourceViews +="))
        val begin = functionBody(
            "DikcizDragController.kt", "beginExternalDrag",
        )
        assertTrue(begin.contains("clearWholeWidgetHold()"))
    }

    @Test
    fun nonBlockingReviewRulesStayWired() {
        // Cancel coverage: Home-while-home cancels.
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(activity.contains("DragCancelReason.HomePressed"))
        // Top-target rule: locked page refuses cell drops,
        // not pickup/top targets, on both drag kinds.
        val begin = functionBody(
            "DikcizDragController.kt", "beginExternalDrag",
        )
        assertTrue(begin.contains("BlockedState.PageLocked"))
        val plan = functionBody(
            "DikcizDragController.kt", "externalDropPlan",
        )
        assertTrue(
            plan.contains("takeIf { it != BlockedState.PageLocked }"),
        )
        val finish = functionBody(
            "DikcizDragController.kt",
            "finishWidgetMoveAcrossPages",
        )
        assertTrue(finish.contains("topBlocked"))
        // Resize cancel reverts the grab.
        val resize = source("DikcizWidgetResizeController.kt")
        assertTrue(resize.contains("cancelWidgetResizeGesture"))
        assertTrue(resize.contains("startCell"))
        // External insert/combine revalidate in-transform.
        val insert = functionBody(
            "DikcizDragController.kt", "insertExternalTileAtCell",
        )
        assertTrue(insert.contains("applied"))
        val combine = functionBody(
            "DikcizDragController.kt", "combineExternalTile",
        )
        assertTrue(combine.contains("currentTarget != target"))
        // TalkBack unlock targets the locked target page.
        val talkBack = functionBody(
            "DikcizDragController.kt", "talkBackMoveWidgetToPage",
        )
        assertTrue(talkBack.contains("pageID = targetPage.id"))
        // Hold disallows parent interception.
        val install = functionBody(
            "DikcizDragController.kt", "installExternalDragSource",
        )
        assertTrue(
            install.contains(
                "requestDisallowInterceptTouchEvent(true)",
            ),
        )
        // Resize-frame IDs unregister from the recorded
        // owner, not from possibly-cleared edit state.
        val hide = functionBody(
            "DikcizDragController.kt", "hideResizeFrameOverlay",
        )
        assertTrue(hide.contains("resizeFrameWidgetID"))
        // Category tiles carry TalkBack Add to Home.
        val categories = source("DikcizCategoriesWidgetView.kt")
        assertTrue(categories.contains("onAddToHome"))
        assertTrue(
            categories.contains("R.string.dikciz_drag_add_to_home"),
        )
    }
}
