package org.fossify.home.dikciz

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.overlay.UiOverlayKind
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.widgets.showWidgetPickerHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-10.7 repair round 1, touch findings F1-F4, F6, F7 (invented apps only, P-11).
 * Each test names the finding it pins; F5 (landing outline) is deferred, see PL10-REPAIR1.md.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl10Repair1TouchTest {
    private companion object {
        const val SAVE_WAIT_SECONDS = 10L
        const val FRAME_MS = 16L
    }

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizAppState.forgetAll()
        UiTheme.install(UiPalette.default(dark = true), UiMode.Dark, reduceMotion = false, hapticsEnabled = true)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @After
    fun restore() {
        DikcizLastGoodGuard.setActive(false)
        DikcizAppState.forgetAll()
        UiHomeScenes.reset()
    }

    private val looper get() = Shadows.shadowOf(Looper.getMainLooper())

    private fun idle(ms: Long = 500) = looper.idleFor(Duration.ofMillis(ms))

    private fun atHome(
        widgets: List<HomeWidget> = UiHomeScenes.tiles(4),
        locked: Boolean = false,
        block: DikcizHomeActivity.() -> Unit,
    ) {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScene(
                widgets = widgets,
                locked = locked,
                after = { activity ->
                    // The scene hands Home its configuration directly; saves read the stored one.
                    activity.homeConfigStore.save(
                        checkNotNull(activity.homeConfiguration),
                        DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), "test"),
                    )
                    activity.block()
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }

    private fun DikcizHomeActivity.layOut() {
        val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
        repeat(2) {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(824, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1830, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 824, 1830)
            looper.idle()
        }
    }

    private fun DikcizHomeActivity.widgetsNow(): List<HomeWidget> = homeConfiguration!!.selectedPage()!!.widgets

    private fun DikcizHomeActivity.texts(): List<String> = buildList {
        fun walk(view: View) {
            if (view.visibility != View.VISIBLE) return
            (view as? TextView)?.text?.toString()?.let(::add)
            if (view is ViewGroup) for (index in 0 until view.childCount) walk(view.getChildAt(index))
        }
        walk(window.decorView)
    }

    private fun DikcizHomeActivity.menuRow(id: String): View = checkNotNull(automationViews[id]) { "no row $id" }

    // --- F1 -------------------------------------------------------------

    /** Paused frames advance one per step, not across one long idle. */
    private fun runFrames(count: Int) = repeat(count) { idle(FRAME_MS + 1) }

    /** By default Robolectric ends an animator at once, which hides the F1 race: run real frames. */
    private fun realFrames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS))
    }

    /** The real drop path: lift, drag to [target], release, wait for the save, let animators run. */
    private fun DikcizHomeActivity.moveTo(widget: HomeWidget, target: DikcizGridRectangle) {
        val view = checkNotNull(automationViews[widgetSemanticID(widget.id)])
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        val grabX = at[0] + view.width / 2f
        val grabY = at[1] + view.height / 2f
        assertTrue(startWidgetMove(widget, view, grabX, grabY))
        val move = checkNotNull(dragState.activeWidgetMove)
        val bounds = widgetContainer.cellBounds(target)
        val origin = widgetContainer.cellBounds(widget.cell)
        move.lastRawX = grabX + (bounds.left - origin.left)
        move.lastRawY = grabY + (bounds.top - origin.top)
        updateWidgetMove(move)
        assertEquals("the drag is aimed at the target", target, move.targetCell)
        finishWidgetMove(move)
        // The save runs on an executor; wait for it there, then post back a few frames into
        // the 150 ms settle, as a quick save does on a device.
        configurationPollExecutor.submit {}.get(SAVE_WAIT_SECONDS, TimeUnit.SECONDS)
        idle(3 * FRAME_MS)
        assertFalse("save did not post back", dragState.isWidgetDropPending)
        runFrames(30)
        layOut()
    }

    /** Saved cell, no leftover offset or scale, view bounds equal to the cell. */
    private fun DikcizHomeActivity.assertSettledAt(widgetID: String, cell: DikcizGridRectangle) {
        assertEquals(cell, homeConfigStore.loadOrCreate().selectedPage()!!.findWidget(widgetID)!!.cell)
        val frame = checkNotNull(automationViews[widgetSemanticID(widgetID)])
        assertEquals("$widgetID x offset", 0f, frame.translationX, 0f)
        assertEquals("$widgetID y offset", 0f, frame.translationY, 0f)
        assertEquals(1f, frame.scaleX, 0f)
        val saved = widgetContainer.cellBounds(cell)
        assertEquals(widgetContainer.paddingLeft + saved.left, frame.left)
        assertEquals(widgetContainer.paddingTop + saved.top, frame.top)
    }

    /** A same-page finger move with animations on: settled picture = saved cell, no leftover offset. */
    @Test
    fun f1MovedTileIsDrawnAtItsSavedCellWithAnimationsOn() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0)),
    ) {
        realFrames()
        layOut()
        val widget = widgetsNow().single()
        val target = DikcizGridRectangle(4, 2, widget.cell.columnSpan, widget.cell.rowSpan)
        moveTo(widget, target)
        assertSettledAt(widget.id, target)
    }

    /** A real swap drop with animations on: both tiles end at their new cells with no offset. */
    @Test
    fun f1SwappedTilesAreBothDrawnAtTheirSavedCells() = atHome(
        // Pinned-shortcut tiles never combine into a folder, so dropping one on another swaps.
        widgets = listOf(
            UiHomeScenes.appTile(0, 0, 0).copy(shortcutId = "first"),
            UiHomeScenes.appTile(1, 4, 2).copy(shortcutId = "second"),
        ),
    ) {
        realFrames()
        layOut()
        val (source, partner) = widgetsNow()
        moveTo(source, partner.cell)
        assertSettledAt(source.id, partner.cell)
        assertSettledAt(partner.id, source.cell)
    }

    /** A repaint that moves the item being dragged puts it down at once, at its new cell. */
    @Test
    fun f1RepaintDuringADragLeavesNothingLiftedOrOffset() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0)),
    ) {
        realFrames()
        layOut()
        val widget = widgetsNow().single()
        val view = checkNotNull(automationViews[widgetSemanticID(widget.id)])
        assertTrue(startWidgetMove(widget, view, 10f, 10f))
        val move = checkNotNull(dragState.activeWidgetMove)
        // As after a page turn and back: the item rides in the Home overlay.
        move.lastRawX = 250f
        move.lastRawY = 90f
        liftDraggedViewToOverlay(move)
        updateWidgetMove(move)
        val moved = widget.withCell(DikcizGridRectangle(4, 2, widget.cell.columnSpan, widget.cell.rowSpan))
        val page = homeConfiguration!!.selectedPage()!!
        val changed = homeConfiguration!!.replacePage(page.id) { it.copy(widgets = listOf(moved)) }
        homeConfigStore.save(changed, DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), "test"))
        homeConfiguration = changed
        renderConfiguration()
        runFrames(30)
        layOut()
        assertNull(dragState.activeWidgetMove)
        assertSettledAt(widget.id, moved.cell)
        assertEquals(0f, checkNotNull(automationViews[widgetSemanticID(widget.id)]).elevation, 0f)
    }

    /** A swap partner's slide that is still running when the new cell is laid out must stop. */
    @Test
    fun f1ReconcileStopsAnimatorBeforeZeroingTranslation() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0)),
    ) {
        realFrames()
        layOut()
        val widget = widgetsNow().single()
        val frame = checkNotNull(automationViews[widgetSemanticID(widget.id)])
        frame.animate().translationX(240f).translationY(80f).setDuration(300).start()
        runFrames(6)
        assertTrue("the slide is mid-way", frame.translationX > 0f && frame.translationX < 240f)
        val moved = widget.withCell(DikcizGridRectangle(4, 2, widget.cell.columnSpan, widget.cell.rowSpan))
        val page = homeConfiguration!!.selectedPage()!!
        homeConfiguration = homeConfiguration!!.replacePage(page.id) { it.copy(widgets = listOf(moved)) }
        renderConfiguration()
        runFrames(30)
        layOut()
        val after = checkNotNull(automationViews[widgetSemanticID(widget.id)])
        assertEquals(0f, after.translationX, 0f)
        assertEquals(0f, after.translationY, 0f)
        assertEquals(moved.cell, (after.layoutParams as DikcizPageGridLayout.LayoutParams).cell)
    }

    @Test
    fun f1StopMoveAnimationsAtRestZeroesARunningAnimator() = atHome {
        realFrames()
        layOut()
        val view = checkNotNull(automationViews[widgetSemanticID("tile1")])
        view.animate().translationX(90f).setDuration(300).start()
        runFrames(6)
        assertTrue(view.translationX > 0f)
        stopMoveAnimationsAtRest(view, null)
        runFrames(30)
        assertEquals(0f, view.translationX, 0f)
    }

    // --- F2 -------------------------------------------------------------

    private fun hold(target: View, holdMs: Long = ViewConfiguration.getLongPressTimeout() + 150L) {
        val now = SystemClock.uptimeMillis()
        val x = target.width / 2f
        val y = target.height / 2f
        target.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0))
        looper.idleFor(Duration.ofMillis(holdMs))
        val up = SystemClock.uptimeMillis()
        target.dispatchTouchEvent(MotionEvent.obtain(now, up, MotionEvent.ACTION_UP, x, y, 0))
        looper.idle()
    }

    private fun tap(target: View) {
        val now = SystemClock.uptimeMillis()
        val x = target.width / 2f
        val y = target.height / 2f
        target.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0))
        target.dispatchTouchEvent(MotionEvent.obtain(now, now + 30, MotionEvent.ACTION_UP, x, y, 0))
        looper.idle()
    }

    /** The view that takes the finger on a tile (what the zone overlay covers when unlocked). */
    private fun DikcizHomeActivity.fingerTarget(widgetID: String): View {
        val frame = checkNotNull(automationViews[widgetSemanticID(widgetID)])
        lateinit var found: View
        var depth = -1
        fun walk(view: View, level: Int) {
            if (view !== frame && view.isClickable && level > depth) {
                found = view
                depth = level
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) walk(view.getChildAt(index), level + 1)
        }
        walk(frame, 0)
        check(depth >= 0) { "nothing clickable in $widgetID" }
        return found
    }

    @Test
    fun f2HoldOnALockedTileOpensTheMenuAndDoesNotLaunch() = atHome(locked = true) {
        layOut()
        val target = fingerTarget("tile0")
        hold(target)
        assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
        assertNull("lifting after a hold launched the app", Shadows.shadowOf(this).nextStartedActivity)
        val unlock = getString(R.string.frecency_app_menu_unlock_page)
        assertEquals("F7: said once", 1, texts().count { it == unlock })
    }

    /** Through the Activity's own dispatch: a hold then an upward drag is not read as swipe-up. */
    @Test
    fun f2HoldThenDragFromALockedTileDoesNotOpenTheAppList() = atHome(locked = true) {
        layOut()
        val target = fingerTarget("tile0")
        val at = IntArray(2)
        target.getLocationOnScreen(at)
        val x = at[0] + target.width / 2f
        val y = at[1] + target.height / 2f
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, dy: Float) {
            dispatchTouchEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y + dy, 0))
            looper.idle()
        }
        send(MotionEvent.ACTION_DOWN, 0f)
        looper.idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 150L))
        assertEquals("the finger reached the tile", UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
        for (step in 1..6) send(MotionEvent.ACTION_MOVE, -step * 100f)
        send(MotionEvent.ACTION_UP, -600f)
        idle()
        assertFalse("app list opened", appDrawer.isOpen)
        assertNull(Shadows.shadowOf(this).nextStartedActivity)
    }

    /** Control: a plain tap still launches on a locked page. */
    @Test
    fun f2TapOnALockedTileStillLaunches() = atHome(locked = true) {
        layOut()
        tap(fingerTarget("tile0"))
        assertNotNull("tap launches", Shadows.shadowOf(this).nextStartedActivity)
        assertNull(overlayHostOrNull()?.topKind)
    }

    /** An app update rebuilds the tile's content in place; the new views must answer a hold too. */
    @Test
    fun f2HoldAfterAPackageRefreshOfALockedTileStillOpensTheMenu() = atHome(locked = true) {
        layOut()
        val tile = widgetsNow().first { it.id == "tile0" } as AppHomeWidget
        val before = fingerTarget("tile0")
        refreshHomeAppTiles(checkNotNull(tile.component).substringBefore('/'))
        layOut()
        val after = fingerTarget("tile0")
        assertTrue("the content was rebuilt", before !== after)
        hold(after)
        assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
        assertNull("lifting after a hold launched the app", Shadows.shadowOf(this).nextStartedActivity)
    }

    @Test
    fun f2HoldOnALockedFolderOpensTheFolderMenuNotThePanel() = atHome(
        widgets = UiHomeScenes.tiles(4) + UiHomeScenes.folder(0, 1),
        locked = true,
    ) {
        layOut()
        hold(fingerTarget("travel"))
        assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
        assertTrue(getString(R.string.frecency_hold_open) in texts())
        val unlock = getString(R.string.frecency_app_menu_unlock_page)
        assertEquals("F7: HoldMenu Unlock row says Page locked once", 1, texts().count { it == unlock })
    }

    @Test
    fun f2HoldOnATileOfALockedWidgetOpensTheMenu() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0).copy(locked = true), UiHomeScenes.appTile(1, 2, 0)),
    ) {
        layOut()
        hold(fingerTarget("tile0"))
        assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
        assertNull(Shadows.shadowOf(this).nextStartedActivity)
    }

    @Test
    fun f2HoldInSafeModeOpensTileAndFolderMenusWithoutLaunching() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), UiHomeScenes.folder(2, 0)),
    ) {
        intent.putExtra(DikcizHomeActivity.EXTRA_SAFE_MODE, true)
        pageHost.clear()
        renderConfiguration()
        layOut()
        hold(fingerTarget("tile0"))
        assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
        assertNull("lifting in safe mode launched the app", Shadows.shadowOf(this).nextStartedActivity)
        overlayHostOrNull()?.handleBack()
        idle()
        hold(fingerTarget("travel"))
        assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
        assertTrue(getString(R.string.frecency_hold_open) in texts())
    }

    @Test
    fun f2HoldInLastGoodCopyOpensTileAndFolderMenusWithoutLaunching() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), UiHomeScenes.folder(2, 0)),
    ) {
        try {
            lastGoodFallbackActive = true
            pageHost.clear()
            renderConfiguration()
            layOut()
            hold(fingerTarget("tile0"))
            assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
            assertNull("lifting in last-good copy launched the app", Shadows.shadowOf(this).nextStartedActivity)
            overlayHostOrNull()?.handleBack()
            idle()
            hold(fingerTarget("travel"))
            assertEquals(UiOverlayKind.Menu, overlayHostOrNull()?.topKind)
            assertTrue(getString(R.string.frecency_hold_open) in texts())
        } finally {
            lastGoodFallbackActive = false
            DikcizLastGoodGuard.setActive(false)
        }
    }

    // --- F3 -------------------------------------------------------------

    private fun undoButton(activity: DikcizHomeActivity): TextView {
        var found: TextView? = null
        fun walk(view: View) {
            if (view is TextView && view.text.toString() == "Undo") found = view
            if (view is ViewGroup) for (index in 0 until view.childCount) walk(view.getChildAt(index))
        }
        walk(activity.window.decorView)
        return checkNotNull(found) { "no Undo shown" }
    }

    @Test
    fun f3UndoOfARemovedAppTileGoesBackToItsOwnCell() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), UiHomeScenes.appTile(1, 4, 2)),
    ) {
        val tile = widgetsNow().first { it.id == "tile1" } as AppHomeWidget
        showHomeTileAppMenu(tile, findViewById(R.id.dikciz_home_root))
        idle()
        menuRow(AppMenuSemanticIds.HOME_TOGGLE).performClick()
        idle()
        assertTrue(widgetsNow().none { it.id == "tile1" })

        undoButton(this).performClick()
        idle()
        val back = widgetsNow().first { it.id == "tile1" }
        assertEquals("same cell, not the first free one", tile.cell, back.cell)
        assertEquals(tile.cell, homeConfigStore.loadOrCreate().selectedPage()!!.findWidget("tile1")!!.cell)
        assertEquals("same place in the page order", listOf("tile0", "tile1"), widgetsNow().map { it.id })
    }

    @Test
    fun f3UndoOfARemovedPinnedShortcutTileGoesBackToItsOwnCell() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), UiHomeScenes.appTile(1, 4, 2).copy(shortcutId = "pinned")),
    ) {
        val tile = widgetsNow().first { it.id == "tile1" } as AppHomeWidget
        showHomeTileAppMenu(tile, findViewById(R.id.dikciz_home_root))
        idle()
        menuRow(HoldMenuBuilder.semanticId(HoldMenuKind.ShortcutTile, HoldMenuAction.Remove)).performClick()
        idle()
        assertTrue(widgetsNow().none { it.id == "tile1" })
        undoButton(this).performClick()
        idle()
        assertEquals(tile.cell, widgetsNow().first { it.id == "tile1" }.cell)
    }

    @Test
    fun f3UndoOfARemovedFolderGoesBackToItsOwnCell() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), UiHomeScenes.folder(4, 2)),
    ) {
        val folder = widgetsNow().first { it.id == "travel" } as AppGroupHomeWidget
        showFolderMenu(folder, findViewById(R.id.dikciz_home_root))
        idle()
        menuRow(HoldMenuBuilder.semanticId(HoldMenuKind.Folder, HoldMenuAction.MoreActions)).performClick()
        idle()
        menuRow(HoldMenuBuilder.semanticId(HoldMenuKind.Folder, HoldMenuAction.Remove)).performClick()
        idle()
        assertTrue(widgetsNow().none { it.id == "travel" })
        undoButton(this).performClick()
        idle()
        assertEquals(folder.cell, widgetsNow().first { it.id == "travel" }.cell)
    }

    /** Move first (the view and its listeners are reused), then hold it, remove it, Undo. */
    private fun DikcizHomeActivity.moveRemoveUndo(
        id: String,
        remove: DikcizHomeActivity.() -> Unit,
    ) {
        realFrames()
        layOut()
        val target = DikcizGridRectangle(4, 4, 2, 1)
        moveTo(widgetsNow().first { it.id == id }, target)
        checkNotNull(automationViews[moveHandleSemanticID(id)]).performLongClick()
        runFrames(30)
        remove()
        runFrames(30)
        assertTrue(widgetsNow().none { it.id == id })
        undoButton(this).performClick()
        runFrames(30)
        assertEquals("the cell it was removed from", target, widgetsNow().first { it.id == id }.cell)
    }

    private fun DikcizHomeActivity.tapRow(kind: HoldMenuKind, action: HoldMenuAction) {
        menuRow(HoldMenuBuilder.semanticId(kind, action)).performClick()
        runFrames(30)
    }

    @Test
    fun f3UndoAfterAMoveReturnsAFolderToWhereItWasRemovedFrom() = atHome(
        widgets = listOf(UiHomeScenes.folder(0, 1)),
    ) {
        moveRemoveUndo("travel") {
            tapRow(HoldMenuKind.Folder, HoldMenuAction.MoreActions)
            tapRow(HoldMenuKind.Folder, HoldMenuAction.Remove)
        }
    }

    @Test
    fun f3UndoAfterAMoveReturnsAShortcutTileToWhereItWasRemovedFrom() = atHome(
        widgets = listOf(UiHomeScenes.appTile(1, 0, 0).copy(shortcutId = "pinned")),
    ) {
        moveRemoveUndo("tile1") { tapRow(HoldMenuKind.ShortcutTile, HoldMenuAction.Remove) }
    }

    @Test
    fun f3UndoAfterAMoveReturnsAnAppTileToWhereItWasRemovedFrom() = atHome(
        widgets = listOf(UiHomeScenes.appTile(1, 0, 0)),
    ) {
        moveRemoveUndo("tile1") {
            menuRow(AppMenuSemanticIds.HOME_TOGGLE).performClick()
            runFrames(30)
        }
    }

    @Test
    fun f3UndoSaysWhyWhenTheCellWasTaken() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), UiHomeScenes.appTile(1, 4, 2)),
    ) {
        val tile = widgetsNow().first { it.id == "tile1" } as AppHomeWidget
        showHomeTileAppMenu(tile, findViewById(R.id.dikciz_home_root))
        idle()
        menuRow(AppMenuSemanticIds.HOME_TOGGLE).performClick()
        idle()
        val squatter = UiHomeScenes.appTile(2, 4, 2)
        val page = homeConfiguration!!.selectedPage()!!
        val withSquatter = homeConfiguration!!.replacePage(page.id) { it.copy(widgets = it.widgets + squatter) }
        homeConfigStore.save(withSquatter, DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), "test"))
        homeConfiguration = withSquatter
        undoButton(this).performClick()
        idle()
        assertTrue(widgetsNow().none { it.id == "tile1" })
        val shown = texts()
        assertTrue(shown.toString(), getString(R.string.dikciz_widget_undo_cell_taken, tile.title) in shown)
    }

    @Test
    fun f3UndoOfTakeAllOutPutsTheFolderBackAndTheTilesAway() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), UiHomeScenes.folder(4, 2)),
    ) {
        val folder = widgetsNow().first { it.id == "travel" } as AppGroupHomeWidget
        showFolderMenu(folder, findViewById(R.id.dikciz_home_root))
        idle()
        menuRow(HoldMenuBuilder.semanticId(HoldMenuKind.Folder, HoldMenuAction.MoreActions)).performClick()
        idle()
        menuRow(HoldMenuBuilder.semanticId(HoldMenuKind.Folder, HoldMenuAction.TakeAllOut)).performClick()
        idle()
        assertTrue("the apps came out", widgetsNow().none { it.id == "travel" })
        val after = widgetsNow().size
        assertTrue(after > 1)
        undoButton(this).performClick()
        idle()
        assertEquals(folder.cell, widgetsNow().first { it.id == "travel" }.cell)
        assertEquals(listOf("tile0", "travel"), widgetsNow().map { it.id })
    }

    // --- F4 / F6 ---------------------------------------------------------

    private val travel get() = UiHomeScenes.folder(4, 2)

    @Test
    fun f4HomeIntentClosesAnOpenFolderButOnStartKeepsIt() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), travel),
    ) {
        layOut()
        showAppGroupContents(travel)
        idle()
        assertEquals(UiOverlayKind.Dialog, overlayHostOrNull()?.topKind)
        resetSurfacesForHomeReturn(closeSettingsHost = false)
        idle()
        assertEquals("returning from another app keeps it", UiOverlayKind.Dialog, overlayHostOrNull()?.topKind)
        resetSurfacesForHomeReturn(closeSettingsHost = true)
        idle()
        assertTrue("Home closes the folder", overlayHostOrNull()?.isEmpty == true)
    }

    @Test
    fun f4HomeIntentClosesFolderBeingRenamed() = atHome(
        widgets = listOf(UiHomeScenes.appTile(0, 0, 0), travel),
    ) {
        layOut()
        showAppGroupContents(travel, startRenaming = true)
        idle()
        val panel = checkNotNull(
            automationViews[appGroupSemanticID(travel.id)] as? org.fossify.home.dikciz.folders.FolderPanelView,
        )
        panel.header.renameField.setText("Trips")
        resetSurfacesForHomeReturn(closeSettingsHost = true)
        idle()
        assertTrue(overlayHostOrNull()?.isEmpty == true)
        assertEquals("the typed name is saved, as Back does", "Trips",
            (homeConfigStore.loadOrCreate().selectedPage()!!.findWidget("travel") as AppGroupHomeWidget).title)
    }

    @Test
    fun f4HomeIntentClosesTheWidgetPicker() = atHome {
        layOut()
        showWidgetPickerHost(WidgetInsertionTarget(homeConfiguration!!.selectedPage()!!.id, 0))
        idle()
        assertTrue(overlayHostOrNull()?.hasModal == true)
        resetSurfacesForHomeReturn(closeSettingsHost = false)
        idle()
        assertTrue("onStart keeps the picker", overlayHostOrNull()?.hasModal == true)
        resetSurfacesForHomeReturn(closeSettingsHost = true)
        idle()
        assertTrue(overlayHostOrNull()?.isEmpty == true)
    }

    @Test
    fun f4HomeIntentFinishesTheResizeFrame() = atHome {
        layOut()
        val widget = widgetsNow().first()
        beginWidgetResize(widget, checkNotNull(automationViews[widgetSemanticID(widget.id)]))
        assertNotNull(dragState.activeWidgetResize)
        resetSurfacesForHomeReturn(closeSettingsHost = true)
        idle()
        assertNull(dragState.activeWidgetResize)
    }

    @Test
    fun f4HomeIntentKeepsAConfirmDialog() = atHome {
        layOut()
        val host = checkNotNull(overlayHostOrNull())
        host.showDialog(TextView(this).apply { text = "Delete?" }, "Confirm")
        idle()
        assertEquals(UiOverlayKind.Dialog, host.topKind)
        resetSurfacesForHomeReturn(closeSettingsHost = true)
        idle()
        assertEquals("a confirmation stays", UiOverlayKind.Dialog, host.topKind)
    }

    private fun DikcizHomeActivity.openPickerWithFieldFocused(): org.fossify.home.dikciz.widgets.WidgetPickerView {
        layOut()
        showWidgetPickerHost(WidgetInsertionTarget(homeConfiguration!!.selectedPage()!!.id, 0))
        idle()
        layOut()
        fun find(view: View): org.fossify.home.dikciz.widgets.WidgetPickerView? =
            view as? org.fossify.home.dikciz.widgets.WidgetPickerView
                ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        val picker = checkNotNull(find(window.decorView))
        picker.searchInput.requestFocus()
        assertTrue("the filter field has the keyboard", picker.searchInput.isFocused)
        return picker
    }

    private fun DikcizHomeActivity.pressEscape() {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            dispatchKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_ESCAPE, 0))
        }
        idle()
    }

    @Test
    fun f6OneEscapeClosesTheWidgetPickerFromItsFilterField() = atHome {
        openPickerWithFieldFocused()
        pressEscape()
        assertTrue(overlayHostOrNull()?.isEmpty == true)
    }

    @Test
    fun f6EscapeClearsATypedFilterFirst() = atHome {
        val picker = openPickerWithFieldFocused()
        picker.searchInput.setText("cal")
        pressEscape()
        assertEquals("", picker.searchInput.text.toString())
        assertTrue(overlayHostOrNull()?.hasModal == true)
        pressEscape()
        assertTrue(overlayHostOrNull()?.isEmpty == true)
    }
}
