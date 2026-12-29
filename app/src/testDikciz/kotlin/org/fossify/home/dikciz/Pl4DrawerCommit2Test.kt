package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import java.time.Duration
import java.util.Locale
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.fossify.home.dikciz.drawer.DrawerBackMode
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.drawer.DrawerChips
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.fossify.home.dikciz.drawer.DrawerMarkNavigation
import org.fossify.home.dikciz.drawer.DrawerQuerySession
import org.fossify.home.dikciz.drawer.DrawerSearchInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * PL-4 Commit 2 tests (units 4.3, 4.5, 4.6, 4.7):
 * - swipe-up precedence table, row by row
 * - finger-follow claim, release and cancel
 * - chips filter without writing into the field; typed g:/in: lights a chip
 * - keyboard hides on scroll, arrows and Escape
 * - exact-name Muse row in second place
 * - typing-to-picture time at 512 apps
 */
@RunWith(RobolectricTestRunner::class)
class Pl4DrawerCommit2Test {

    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    private fun app(
        label: String,
        serial: Long = AppTargetKey.PERSONAL_USER_SERIAL,
        pkg: String = "example.invented." +
            label.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), ""),
    ) = DikcizLaunchableApp(
        label = label,
        component = ComponentName(pkg, "$pkg.Main"),
        packageName = pkg,
        componentString = "$pkg/$pkg.Main",
        userSerialNumber = serial,
    )

    private fun many(count: Int) = (0 until count).map { index ->
        app("App ${'A' + index % 26}$index")
    }

    private fun category(title: String, vararg apps: DikcizLaunchableApp) =
        DrawerCategory(
            title.lowercase(Locale.ROOT),
            title,
            apps.mapTo(mutableSetOf()) { it.serializedTargetKey },
        )

    private fun laidOut(view: DikcizAppDrawerView): DikcizAppDrawerView {
        // Attached to a window: posted work (the keyboard) runs.
        val activity = org.robolectric.Robolectric
            .buildActivity(android.app.Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        host.addView(view, FrameLayout.LayoutParams(1080, 2000))
        activity.setContentView(host)
        remeasure(host)
        return view
    }

    private fun remeasure(host: View) {
        host.measure(
            MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(2000, MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, 1080, 2000)
    }

    private fun idle() = shadowOf(android.os.Looper.getMainLooper())
        .idleFor(Duration.ofSeconds(1))

    private fun appLabels(view: DikcizAppDrawerView): List<String> {
        val adapter = view.recyclerView.adapter
            as org.fossify.home.dikciz.drawer.DrawerAdapter
        return adapter.items.filterIsInstance<DrawerItem.AppEntry>()
            .map { it.app.label }
    }

    // ---- 4.3 swipe-up precedence table ----------------------------

    private fun swipeUp(
        context: DikcizGestureContext,
        configuration: DikcizGesturesConfiguration = DikcizGesturesConfiguration(),
    ) = DikcizGesturePrecedence.resolve(
        DikcizGesture.SwipeUp,
        configuration,
        context,
    )

    private fun mapping(
        kind: DikcizGestureActionKind,
        edgeOnly: Boolean = true,
    ) = DikcizGesturesConfiguration(
        mapOf(
            DikcizGesture.SwipeUp to
                DikcizGestureMapping(DikcizGestureAction(kind), edgeOnly),
        ),
    )

    private val appList =
        DikcizGestureDecision.Fire(DikcizGestureAction.OPEN_DRAWER)
    private val nextPage =
        DikcizGestureDecision.Paging(PageMoveDirection.Down)

    @Test
    fun precedenceFirstMatchWins() {
        val search = mapping(DikcizGestureActionKind.OpenSearch)
        val searchFires = DikcizGestureDecision.Fire(
            DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
        )
        val full = DikcizGestureContext(
            startOnScrollableWidget = true,
            widgetCanScrollDown = true,
            hasPageBelow = true,
        )
        // 1. Dock or bottom 140dp: the app list, over everything below.
        assertEquals(appList, swipeUp(full.copy(startOnDock = true)))
        assertEquals(appList, swipeUp(full.copy(startInBottomZone = true)))
        // 2. Content that can still scroll up scrolls, mapping or not.
        for (configuration in listOf(DikcizGesturesConfiguration(), search)) {
            assertTrue(swipeUp(full, configuration) is DikcizGestureDecision.Ignore)
        }
        // ... but an edge-strip start is not the content's.
        assertEquals(nextPage, swipeUp(full.copy(startInWidgetEdgeStrip = true)))
        // 3. An assigned free gesture beats paging.
        val free = DikcizGestureContext(hasPageBelow = true)
        assertEquals(searchFires, swipeUp(free, search))
        assertEquals(
            appList,
            swipeUp(free, mapping(DikcizGestureActionKind.OpenDrawer, false))
                .let { decision ->
                    DikcizGestureDecision.Fire(
                        (decision as DikcizGestureDecision.Fire).action,
                    )
                },
        )
        // 4. A page below: paging, also over widgets.
        assertEquals(nextPage, swipeUp(free))
        assertEquals(nextPage, swipeUp(free.copy(startOnWidget = true)))
        assertEquals(
            nextPage,
            swipeUp(free, mapping(DikcizGestureActionKind.OpenDrawer)),
        )
        // 5. Otherwise the app list, also from mid-canvas and widgets.
        assertEquals(appList, swipeUp(DikcizGestureContext()))
        assertEquals(appList, swipeUp(DikcizGestureContext(startOnWidget = true)))
        assertEquals(
            appList,
            swipeUp(
                DikcizGestureContext(
                    startOnScrollableWidget = true,
                    widgetCanScrollDown = false,
                ),
            ),
        )
        // The owner's "nothing" stays nothing on the canvas.
        assertTrue(
            swipeUp(DikcizGestureContext(), mapping(DikcizGestureActionKind.None))
                is DikcizGestureDecision.Ignore,
        )
    }

    @Test
    fun ownerSwipeUpSettingWinsInDockAndBottomZone() {
        val search = mapping(DikcizGestureActionKind.OpenSearch)
        val searchFires = DikcizGestureDecision.Fire(
            DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
        )
        val crowded = DikcizGestureContext(
            startOnScrollableWidget = true,
            widgetCanScrollDown = true,
            hasPageBelow = true,
        )
        for (band in listOf(
            crowded.copy(startOnDock = true),
            crowded.copy(startInBottomZone = true),
            DikcizGestureContext(startOnChrome = true, startInBottomZone = true),
        )) {
            // Unset: the app list.
            assertEquals("$band", appList, swipeUp(band))
            // Remapped: that action, whatever edgeOnly says.
            assertEquals("$band", searchFires, swipeUp(band, search))
            assertEquals(
                "$band",
                searchFires,
                swipeUp(band, mapping(DikcizGestureActionKind.OpenSearch, false)),
            )
            // None: nothing, not even the page below.
            assertTrue(
                "$band",
                swipeUp(band, mapping(DikcizGestureActionKind.None))
                    is DikcizGestureDecision.Ignore,
            )
            // Explicitly the app list stays the app list.
            assertEquals(
                "$band",
                appList,
                swipeUp(band, mapping(DikcizGestureActionKind.OpenDrawer)),
            )
        }
    }

    @Test
    fun remappedBottomZoneSwipeFiresInsteadOfDraggingTheList() {
        val drag = RecordingDrag()
        val detector = detector(
            drag,
            DikcizGestureContext(startInBottomZone = true),
            configuration = mapping(DikcizGestureActionKind.OpenSearch),
        )
        detector.touch(MotionEvent.ACTION_DOWN, 300f, 1500f, 0)
        detector.touch(MotionEvent.ACTION_MOVE, 300f, 1200f, 16)
        detector.touch(MotionEvent.ACTION_UP, 300f, 1200f, 32)
        assertEquals(listOf("fired"), drag.events)
    }

    @Test
    fun ownershipAndSafetyStillRefuseTheSwipe() {
        for (context in listOf(
            DikcizGestureContext(keyguardLocked = true, startOnDock = true),
            DikcizGestureContext(drawerOpen = true),
            DikcizGestureContext(dialogOpen = true, startInBottomZone = true),
            DikcizGestureContext(safeMode = true, startInBottomZone = true),
            DikcizGestureContext(editing = true),
            DikcizGestureContext(
                startOnWidgetGestureRegion = true,
                startInBottomZone = true,
            ),
            DikcizGestureContext(startOnCards = true),
            DikcizGestureContext(startOnChrome = true),
            // A widget that has not said whether it scrolls keeps the drag.
            DikcizGestureContext(startOnWidget = true, widgetScrollUnknown = true),
        )) {
            assertTrue("$context", swipeUp(context) is DikcizGestureDecision.Ignore)
        }
        // Unknown content never blocks paging.
        assertEquals(
            nextPage,
            swipeUp(
                DikcizGestureContext(
                    startOnWidget = true,
                    widgetScrollUnknown = true,
                    hasPageBelow = true,
                ),
            ),
        )
    }

    // ---- 4.3 finger on the home screen ----------------------------

    private class RecordingDrag : DikcizDrawerDrag {
        val events = mutableListOf<String>()
        var travel = 0f
        var velocity = 0f
        override fun begin() { events.add("begin") }
        override fun move(travelPixels: Float) {
            events.add("move")
            travel = travelPixels
        }
        override fun end(travelPixels: Float, velocityPixelsPerSecond: Float) {
            events.add("end")
            travel = travelPixels
            velocity = velocityPixelsPerSecond
        }
        override fun cancel() { events.add("cancel") }
    }

    private fun detector(
        drag: RecordingDrag,
        gestureContext: DikcizGestureContext,
        paged: MutableList<PageMoveDirection> = mutableListOf(),
        configuration: DikcizGesturesConfiguration = DikcizGesturesConfiguration(),
    ) = DikcizHomeGestureDetector(
        context = context,
        configuration = { configuration },
        gestureContext = { _, _ -> gestureContext },
        onGesture = { _, _ -> drag.events.add("fired") },
        onPaging = { paged.add(it) },
        drawerDrag = drag,
    )

    private fun DikcizHomeGestureDetector.touch(
        action: Int,
        x: Float,
        y: Float,
        time: Long,
    ): Boolean {
        val event = MotionEvent.obtain(1_000, 1_000 + time, action, x, y, 0)
        val claimed = onTouchEvent(event)
        event.recycle()
        return claimed
    }

    @Test
    fun appListFollowsTheFingerFromTouchSlop() {
        val drag = RecordingDrag()
        val detector = detector(drag, DikcizGestureContext(startInBottomZone = true))
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        detector.touch(MotionEvent.ACTION_DOWN, 300f, 1500f, 0)
        assertFalse(detector.touch(MotionEvent.ACTION_MOVE, 300f, 1500f - slop, 8))
        assertTrue(drag.events.isEmpty())
        // One pixel past slop claims: far short of the 64dp trigger.
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 300f, 1500f - slop - 1, 16))
        assertEquals(listOf("begin", "move"), drag.events)
        assertEquals(1f, drag.travel, 0f)
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 300f, 1300f, 116))
        assertEquals(200f - slop, drag.travel, 0f)
        // Back down again: the list is still under the finger.
        assertTrue(detector.touch(MotionEvent.ACTION_MOVE, 300f, 1510f, 216))
        assertEquals(0f, drag.travel, 0f)
        assertTrue(detector.touch(MotionEvent.ACTION_UP, 300f, 1510f, 226))
        assertEquals("end", drag.events.last())

        // A quick upward lift reports upward speed as positive.
        detector.touch(MotionEvent.ACTION_DOWN, 300f, 1500f, 1_000)
        detector.touch(MotionEvent.ACTION_MOVE, 300f, 1300f, 1_016)
        detector.touch(MotionEvent.ACTION_MOVE, 300f, 1100f, 1_032)
        detector.touch(MotionEvent.ACTION_UP, 300f, 900f, 1_048)
        assertTrue("upward speed is positive: ${drag.velocity}", drag.velocity > 0f)
        assertEquals(600f - slop, drag.travel, 0f)
        assertFalse("fired" in drag.events)
    }

    @Test
    fun cancelReturnsTheListAndOtherSwipesNeverStartIt() {
        val drag = RecordingDrag()
        val detector = detector(drag, DikcizGestureContext())
        detector.touch(MotionEvent.ACTION_DOWN, 300f, 900f, 0)
        detector.touch(MotionEvent.ACTION_MOVE, 300f, 700f, 16)
        detector.touch(MotionEvent.ACTION_CANCEL, 300f, 700f, 32)
        assertEquals(listOf("begin", "move", "cancel"), drag.events)

        val other = RecordingDrag()
        val paged = mutableListOf<PageMoveDirection>()
        val pager = detector(other, DikcizGestureContext(hasPageToRight = true), paged)
        pager.touch(MotionEvent.ACTION_DOWN, 900f, 900f, 0)
        pager.touch(MotionEvent.ACTION_MOVE, 500f, 850f, 16)
        pager.touch(MotionEvent.ACTION_UP, 500f, 850f, 32)
        assertTrue(other.events.isEmpty())
        assertEquals(listOf(PageMoveDirection.Right), paged)

        val down = RecordingDrag()
        val below = detector(down, DikcizGestureContext(hasPageBelow = true), paged)
        below.touch(MotionEvent.ACTION_DOWN, 300f, 900f, 0)
        below.touch(MotionEvent.ACTION_MOVE, 300f, 500f, 16)
        assertTrue(down.events.isEmpty())
        assertEquals(PageMoveDirection.Down, paged.last())
    }

    @Test
    fun releaseOpensAtThirtyPercentElseReturns() {
        val view = laidOut(DikcizAppDrawerView(context))
        var opened: Boolean? = null
        view.open(many(40), entrance = DrawerEntrance.Finger)
        assertEquals(0f, view.openProgress, 0f)
        view.dragOpen(500f)
        assertEquals(0.25f, view.openProgress, 0.001f)
        assertEquals(1500f, view.translationY, 1f)
        view.releaseOpen(500f, 0f) { opened = it }
        idle()
        assertEquals(false, opened)
        assertEquals(0f, view.openProgress, 0.001f)

        view.close()
        view.open(many(40), entrance = DrawerEntrance.Finger)
        view.releaseOpen(700f, 0f) { opened = it }
        idle()
        assertEquals(true, opened)
        assertEquals(0f, view.translationY, 1f)
        assertFalse(view.isClosing)
    }

    @Test
    fun buttonCloseKeepsTheListUntilTheMovementEnds() {
        val view = laidOut(DikcizAppDrawerView(context))
        view.open(many(12))
        var closed = false
        view.slideClosed { closed = true }
        assertTrue(view.isClosing)
        assertFalse(closed)
        idle()
        assertTrue(closed)
    }

    @Test
    fun keyboardArrivesAfterTheListAndFirstBackOnlyHidesIt() {
        val view = laidOut(DikcizAppDrawerView(context))
        // DW-3: opt-in; the default opening raises no keyboard.
        view.applyDrawerConfiguration(
            DikcizDrawerConfiguration(openKeyboard = true),
        )
        val keyboard = shadowOf(
            context.getSystemService(InputMethodManager::class.java),
        )
        view.open(many(12), entrance = DrawerEntrance.Tap)
        assertFalse("no keyboard while the list travels", keyboard.isSoftInputVisible)
        idle()
        assertTrue(keyboard.isSoftInputVisible)

        view.keyboardVisible = { true }
        assertTrue(view.hideKeyboardIfShown())
        assertFalse(keyboard.isSoftInputVisible)
        assertTrue(view.isOpen)
        view.keyboardVisible = { false }
        assertFalse(view.hideKeyboardIfShown())
    }

    @Test
    fun defaultOpeningRaisesNoKeyboardButExplicitSearchDoes() {
        val keyboard = shadowOf(
            context.getSystemService(InputMethodManager::class.java),
        )
        val view = laidOut(DikcizAppDrawerView(context))
        view.open(many(12), entrance = DrawerEntrance.Tap)
        idle()
        assertFalse("DW-3 default OFF", keyboard.isSoftInputVisible)
        assertFalse(view.searchInput.isFocused)
        view.close()

        view.open(
            many(12),
            entrance = DrawerEntrance.Tap,
            focusSearch = true,
        )
        idle()
        assertTrue("explicit search focuses", keyboard.isSoftInputVisible)
        assertTrue(view.searchInput.isFocused)
    }

    @Test
    fun suggestionsAreAbsentByDefaultAndScrollableFirstRowWhenOptedIn() {
        val entry = DikcizSuggestionStripView.Entry(
            key = "example.invented.app0/.Main",
            label = "Aurora Notes",
            why = "Often",
            icon = null,
            semanticID = "launcher:drawerSuggestion:0",
            onSelected = {},
            onLongPressed = {},
        )
        val view = laidOut(DikcizAppDrawerView(context))
        view.primeSuggestionsBeforeOpen(listOf(entry))
        view.open(many(12))
        idle()
        var items = (view.recyclerView.adapter as
            org.fossify.home.dikciz.drawer.DrawerAdapter).items
        assertTrue(
            "DW-3 default OFF: no Suggested row",
            items.none { it is DrawerItem.SuggestionsStripRow },
        )
        assertFalse(view.suggestionsVisible)
        view.close()

        view.applyDrawerConfiguration(
            DikcizDrawerConfiguration(showSuggestions = true),
        )
        view.primeSuggestionsBeforeOpen(listOf(entry))
        view.open(many(12))
        idle()
        items = (view.recyclerView.adapter as
            org.fossify.home.dikciz.drawer.DrawerAdapter).items
        assertTrue(
            "opted-in Suggested is the first, scrollable row",
            items.first() is DrawerItem.SuggestionsStripRow,
        )
        assertTrue(view.suggestionsVisible)
        assertEquals(
            org.fossify.home.R.id.dikciz_drawer_suggestions,
            view.suggestionStrip.id,
        )
        // Typing removes the row; clearing restores it.
        view.searchInput.setText("app")
        idle()
        items = (view.recyclerView.adapter as
            org.fossify.home.dikciz.drawer.DrawerAdapter).items
        assertTrue(items.none { it is DrawerItem.SuggestionsStripRow })
        assertFalse(view.suggestionsVisible)
    }

    @Test
    fun keyboardHidesWhenTheListIsScrolled() {
        val view = laidOut(DikcizAppDrawerView(context))
        val keyboard = shadowOf(
            context.getSystemService(InputMethodManager::class.java),
        )
        view.applyDrawerConfiguration(
            DikcizDrawerConfiguration(
                layout = DrawerLayoutMode.List,
                openKeyboard = true,
            ),
        )
        view.open(many(60))
        idle()
        remeasure(view.parent as View)
        assertTrue(keyboard.isSoftInputVisible)

        val list = view.recyclerView
        fun drag(action: Int, y: Float, time: Long) {
            val event = MotionEvent.obtain(1_000, 1_000 + time, action, 100f, y, 0)
            list.dispatchTouchEvent(event)
            event.recycle()
        }
        drag(MotionEvent.ACTION_DOWN, 900f, 0)
        drag(MotionEvent.ACTION_MOVE, 600f, 16)
        drag(MotionEvent.ACTION_MOVE, 500f, 32)
        assertFalse(keyboard.isSoftInputVisible)
    }

    // ---- 4.6 keys -------------------------------------------------

    @Test
    fun pullDownOnTheHeaderClosesEvenThoughNoChildTakesTheFinger() {
        val (view, _) = filterFixture()
        remeasure(view.parent as View)
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(0L, 0L, action, 40f, y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        val start = 30f
        send(MotionEvent.ACTION_DOWN, start)
        send(MotionEvent.ACTION_MOVE, start + view.height * 0.2f)
        send(MotionEvent.ACTION_MOVE, start + view.height * 0.6f)
        assertTrue("drawer follows the finger", view.translationY > 0f)
        send(MotionEvent.ACTION_UP, start + view.height * 0.6f)
        assertTrue(view.isClosing)
    }

    private fun key(view: View, code: Int) {
        val now = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    @Test
    fun arrowsMoveTheMarkAndEnterLaunchesIt() {
        val view = laidOut(DikcizAppDrawerView(context))
        val launched = mutableListOf<String>()
        view.onLaunchRequested = { launched.add(it.label) }
        view.open(listOf(app("Nova One"), app("Nova Two"), app("Nova Three")))
        view.searchInput.setText("nova")
        remeasure(view.parent as View)
        assertTrue(view.searchInput.requestFocus())
        val labels = appLabels(view)
        key(view, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(labels[1], (view.markedItem as DrawerItem.AppEntry).app.label)
        key(view, KeyEvent.KEYCODE_DPAD_DOWN)
        key(view, KeyEvent.KEYCODE_DPAD_UP)
        view.searchInput.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_GO)
        assertEquals(listOf(labels[1]), launched)
    }

    @Test
    fun escapeOnePressClosesAndLayeredClearsFirst() {
        // Default (one-press, D30-1): at the drawer top Escape
        // closes in one press even with a query typed, exactly
        // like Back.
        val view = laidOut(DikcizAppDrawerView(context))
        var closes = 0
        view.onCloseRequested = { closes += 1 }
        view.open(many(4))
        view.searchInput.setText("app")
        view.searchInput.requestFocus()
        key(view, KeyEvent.KEYCODE_ESCAPE)
        assertEquals(1, closes)

        // Layered: Escape walks the hierarchy, clearing the
        // query first and closing on the next press.
        val layered = laidOut(DikcizAppDrawerView(context).apply {
            applyDrawerNavigation(
                DikcizDrawerNavigation(
                    backBehavior = DrawerBackMode.Layered,
                ),
            )
        })
        var layeredCloses = 0
        layered.onCloseRequested = { layeredCloses += 1 }
        layered.open(many(4))
        layered.searchInput.setText("app")
        layered.searchInput.requestFocus()
        key(layered, KeyEvent.KEYCODE_ESCAPE)
        assertEquals("", layered.currentQuery)
        assertEquals(0, layeredCloses)
        key(layered, KeyEvent.KEYCODE_ESCAPE)
        assertEquals(1, layeredCloses)
    }

    @Test
    fun gridArrowsMoveByRowAcrossSections() {
        val apps = listOf("Aa", "Ab", "Ac", "Ad", "Ae", "Ba", "Bb").map { app(it) }
        val (items, _) = DrawerQuerySession.buildBrowseItems(
            apps, isGrid = true, locale = Locale.US, inputs = DrawerSearchInputs(),
        )
        // 0:A 1..5:Aa..Ae 6:B 7..8:Ba,Bb
        fun move(from: Int, move: DrawerMarkNavigation.Move) =
            DrawerMarkNavigation.target(items, 4, from, move)
        assertEquals(1, move(-1, DrawerMarkNavigation.Move.Down))
        assertEquals(-1, move(-1, DrawerMarkNavigation.Move.Up))
        assertEquals(5, move(1, DrawerMarkNavigation.Move.Down))
        assertEquals(5, move(3, DrawerMarkNavigation.Move.Down))
        assertEquals(7, move(5, DrawerMarkNavigation.Move.Down))
        assertEquals(5, move(7, DrawerMarkNavigation.Move.Up))
        assertEquals(2, move(1, DrawerMarkNavigation.Move.Next))
        assertEquals(1, move(1, DrawerMarkNavigation.Move.Previous))
        assertEquals(8, move(8, DrawerMarkNavigation.Move.Down))
    }

    @Test
    fun printableKeysAreTypingAndShortcutsAreNot() {
        fun event(code: Int, meta: Int = 0) =
            KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta)
        assertEquals("g", typedCharacter(event(KeyEvent.KEYCODE_G)))
        assertNull(typedCharacter(event(KeyEvent.KEYCODE_G, KeyEvent.META_CTRL_ON)))
        assertNull(typedCharacter(event(KeyEvent.KEYCODE_G, KeyEvent.META_META_ON)))
        assertNull(typedCharacter(event(KeyEvent.KEYCODE_SPACE)))
        assertNull(typedCharacter(event(KeyEvent.KEYCODE_ENTER)))
        assertNull(typedCharacter(event(KeyEvent.KEYCODE_DPAD_DOWN)))
    }

    // ---- 4.5 filters (DW-10: overflow + active pill) --------------

    private fun filterFixture(): Pair<DikcizAppDrawerView, List<DikcizLaunchableApp>> {
        val apps = listOf(
            app("Atlas"), app("Beacon"), app("Cobalt"),
            app("Atlas", serial = 10L),
        )
        val view = laidOut(DikcizAppDrawerView(context))
        view.setCategorySources(
            listOf(category("Travel", apps[0], apps[1])),
            hasContacts = false,
        )
        view.open(apps)
        return view to apps
    }

    @Test
    fun filterFiltersWithoutWritingIntoTheField() {
        val (view, _) = filterFixture()
        // Unfiltered: no pill row at all.
        assertTrue(view.filterPillViews.isEmpty())
        view.selectFilter(
            DrawerChip.Category(category("Travel", app("Atlas"), app("Beacon"))),
        )
        assertEquals("", view.currentQuery)
        assertEquals(listOf("Atlas", "Beacon"), appLabels(view))
        assertEquals(setOf("category.travel"), view.filterPillViews.keys)

        // Typing searches inside the chosen filter; the pill
        // clears the filter without touching the query.
        view.searchInput.setText("cobalt")
        assertTrue(appLabels(view).isEmpty())
        view.filterPillViews.getValue("category.travel").performClick()
        assertEquals("cobalt", view.currentQuery)
        assertEquals(listOf("Cobalt"), appLabels(view))
        assertTrue(view.filterPillViews.isEmpty())

        view.clearSearch()
        view.selectFilter(DrawerChip.Work)
        assertEquals(listOf("Atlas"), appLabels(view))
        view.selectFilter(DrawerChip.Ungrouped)
        assertEquals(listOf("Atlas", "Cobalt"), appLabels(view).sorted())
        assertEquals("", view.currentQuery)
    }

    @Test
    fun typedGroupOperatorShowsTheScopePill() {
        val (view, apps) = filterFixture()
        view.groupMembersByPackage =
            apps.take(2).associate { it.packageName to setOf("Travel") }
        for (query in listOf("g:travel", "in:travel", "tag:travel")) {
            view.searchInput.setText(query)
            assertTrue(query, "scope" in view.filterPillViews)
            assertEquals(query, view.currentQuery)
            assertEquals(DrawerChip.All, view.activeFilter)
        }
        view.searchInput.setText("")
        assertTrue(view.filterPillViews.isEmpty())
        assertEquals(DrawerChip.All, view.activeFilter)
    }

    @Test
    fun optionalFiltersOnlyWhenTheyHaveSomethingToShow() {
        val apps = listOf(app("Atlas"), app("Beacon"))
        val keys = { categories: List<DrawerCategory>, contacts: Boolean ->
            DrawerChips.chips(apps, categories, contacts).map { it.key }
        }
        assertEquals(listOf("all"), keys(emptyList(), false))
        assertEquals(listOf("all", "contacts"), keys(emptyList(), true))
        assertEquals(
            listOf("all", "category.travel"),
            keys(listOf(category("Travel", apps[0], apps[1])), false),
        )
        assertEquals(
            "c:ann",
            DrawerChips.effectiveQuery("ann", DrawerChip.Contacts),
        )
        assertEquals("", DrawerChips.effectiveQuery("", DrawerChip.Contacts))
        assertEquals("s:ann", DrawerChips.effectiveQuery("s:ann", DrawerChip.Contacts))
        assertEquals("ann", DrawerChips.effectiveQuery("ann", DrawerChip.All))
    }

    @Test
    fun workFilterShowsThePauseSwitchAndEnterNeverFlipsIt() {
        val (view, _) = filterFixture()
        val adapter = view.recyclerView.adapter
            as org.fossify.home.dikciz.drawer.DrawerAdapter
        view.workState = DrawerWorkState(paused = false, hasHomeRole = false)
        assertTrue(adapter.items.none { it is DrawerItem.WorkPauseRow })
        view.selectFilter(DrawerChip.Work)
        val row = adapter.items.first() as DrawerItem.WorkPauseRow
        assertFalse(row.hasHomeRole)
        assertFalse(row.actionable)
    }

    @Test
    fun noAppMatchSaysSearchingNotLoadingApps() {
        val session = DrawerQuerySession()
        session.onQuery("zzzz", listOf(app("Atlas")), emptyList(), DrawerSearchInputs())
        val waiting = session.buildSearchItems(
            DrawerSearchInputs(),
            providersLoading = true,
        )
        assertTrue(waiting[0] is DrawerItem.EmptyStateRow)
        assertTrue(waiting[1] is DrawerItem.SearchingRow)
        assertEquals(
            "Searching more places",
            context.getString(org.fossify.home.R.string.dikciz_drawer_searching),
        )
    }

    @Test
    fun exactMuseNameLandsSecond() {
        val provider = DikcizSearchProvider("muse", DikcizSearchProviderKind.Muse)
        val session = DrawerQuerySession()
        session.onQuery(
            "muse",
            listOf(app("Muse"), app("Museum")),
            emptyList(),
            DrawerSearchInputs(),
            initialProviders = listOf(
                DikcizSearchProviders.museResult(
                    org.robolectric.RuntimeEnvironment.getApplication().resources,
                    provider, "muse", 0,
                ),
            ),
        )
        val items = session.buildSearchItems(DrawerSearchInputs())
        assertEquals("muse", (items[1] as DrawerItem.ProviderEntry).result.actionId)
        assertTrue(items[0] is DrawerItem.AppEntry)
    }

    // ---- 4.7 typing to picture ------------------------------------

    /**
     * Method: 512 synthetic apps in a laid-out drawer at 1080x2000.
     * Each sample is one field edit through the real TextWatcher
     * (ranking, item building, adapter submit) plus the measure and
     * layout that rebinds the visible rows, on the JVM (Robolectric,
     * no GPU draw). Warm-up rounds are discarded.
     */
    @Test
    fun typingToPictureAt512Apps() {
        val words = listOf(
            "Atlas", "Beacon", "Cobalt", "Delta", "Ember", "Fjord", "Garnet",
            "Harbor", "Iris", "Juniper", "Kestrel", "Lumen", "Maple", "Nimbus",
            "Orbit", "Pylon",
        )
        val apps = (0 until 512).map { index ->
            app("${words[index % words.size]} ${words[(index / 16) % words.size]} $index")
        }
        val view = laidOut(DikcizAppDrawerView(context))
        view.frecencyScores =
            apps.associate { it.packageName to (it.packageName.hashCode() % 97).toDouble() }
        view.open(apps)
        val host = view.parent as View
        val typed = listOf("a", "at", "atl", "c", "co", "cob", "m", "ma", "n", "orbit")
        val samples = mutableListOf<Long>()
        repeat(8) { round ->
            for (query in typed) {
                val start = System.nanoTime()
                view.searchInput.setText(query)
                remeasure(host)
                if (round >= 3) samples.add(System.nanoTime() - start)
            }
            view.clearSearch()
            remeasure(host)
        }
        samples.sort()
        val median = samples[samples.size / 2] / 1e6
        val p90 = samples[samples.size * 9 / 10] / 1e6
        println(
            "PL-4.7 typing-to-picture 512 apps: median %.2f ms, p90 %.2f ms, max %.2f ms, n=%d"
                .format(Locale.US, median, p90, samples.last() / 1e6, samples.size),
        )
        assertTrue("median $median ms", median <= TYPING_BUDGET_MS)
    }

    private companion object {
        const val TYPING_BUDGET_MS = 16.0
    }
}
