package org.fossify.home.dikciz

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import java.time.Duration
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerBrowsePlanBuilder
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerMinimapBand
import org.fossify.home.dikciz.drawer.DrawerMinimapModel
import org.fossify.home.dikciz.drawer.DrawerMinimapSheetRow
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/**
 * D29-11: the Filter map in the real drawer view. Invented
 * apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
class DrawerMinimapViewTest : UiStageTest() {

    @After
    fun restore() {
        UiKitScenes.restorePalette()
        applyFontScale(1.0f)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper())
        .idleFor(Duration.ofMillis(500))

    private val apps = UiFixtures.apps(20) +
        UiFixtures.app(2, work = true) + UiFixtures.app(8, work = true)

    private fun category(title: String, vararg indexes: Int) = DrawerCategory(
        id = title.lowercase(),
        title = title,
        memberKeys = indexes.mapTo(mutableSetOf()) { apps[it].serializedTargetKey },
    )

    private val categories = listOf(
        category("Travel", 1, 13, 18, 0),
        category("Media", 4, 19, 17),
        category("Finance", 7, 8),
        category("Productivity", 2, 14, 16, 0, 6),
    )

    private fun icon(app: DikcizLaunchableApp) =
        UiFixtures.icon(app.packageName.removePrefix("example.invented.app").toInt())

    private fun drawer(
        widthDp: Int = 412,
        heightDp: Int = 915,
        dark: Boolean = false,
        of: List<DrawerCategory> = categories,
        /** Apps whose icon is not loaded yet: neutral circles. */
        unloaded: Set<Int> = emptySet(),
    ): DikcizAppDrawerView {
        UiKitScenes.installPalette(dark = dark)
        val view = DikcizAppDrawerView(context)
        view.iconProvider = { app, _ -> icon(app) }
        view.cachedIconProvider = { wanted ->
            wanted.filter { apps.indexOf(it) !in unloaded }
                .associate { it.serializedTargetKey to icon(it) }
        }
        view.applyDrawerConfiguration(
            DikcizDrawerConfiguration(openKeyboard = false, showSuggestions = false),
        )
        view.lastUsedMsByPackage = mapOf(
            apps[1].packageName to 200L,
            apps[4].packageName to 100L,
        )
        view.setCategorySources(of, hasContacts = false)
        view.workState = DrawerWorkState(paused = false, hasHomeRole = true)
        view.applyBrowseMode(DrawerBrowseMode.Grouped)
        attach(view, widthDp, heightDp)
        view.open(apps)
        view.applyPalette()
        idle()
        attach(view, widthDp, heightDp)
        idle()
        return view
    }

    private fun relayout(view: View) {
        val width = view.width
        val height = view.height
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
    }

    /** A touch at one screen spot, routed by the whole drawer as the window would. */
    private fun rootTouch(view: DikcizAppDrawerView, action: Int, x: Float, y: Float, atMs: Long) {
        val event = MotionEvent.obtain(atMs, atMs, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    /**
     * 4.5 keyboard table: the keyboard goes first, the drawer
     * grows, the handle moves away from under the finger. A
     * finger that did not move must not change the sector.
     */
    @Test
    fun keyboardGoingAwayUnderTheThumbDoesNotMoveTheSector() {
        val view = drawer()
        val density = view.resources.displayMetrics.density
        var keyboard = true
        view.keyboardVisible = { keyboard }
        val keyboardPx = (300 * density).toInt()
        view.setPadding(0, 0, 0, keyboardPx)
        relayout(view)
        idle()
        val handle = view.filterHandle
        val x = handle.left + handle.width / 2f
        val y = handle.top + handle.height / 2f
        val now = SystemClock.uptimeMillis()
        rootTouch(view, MotionEvent.ACTION_DOWN, x, y, now)
        // The keyboard leaves and the drawer gets its height back.
        keyboard = false
        view.setPadding(0, 0, 0, 0)
        relayout(view)
        assertTrue("handle moved down", view.filterHandle.top + view.filterHandle.height / 2f > y)
        rootTouch(view, MotionEvent.ACTION_MOVE, x, y, now + 200)
        assertEquals("all", view.activeFilter.key)
        rootTouch(view, MotionEvent.ACTION_UP, x, y, now + 1000)
    }

    private fun handleTouch(view: DikcizAppDrawerView, action: Int, upDp: Float, atMs: Long) {
        val handle = view.filterHandle
        val density = view.resources.displayMetrics.density
        val event = MotionEvent.obtain(
            atMs, atMs, action, handle.width / 2f, handle.height / 2f - upDp * density, 0,
        )
        handle.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun hold(view: DikcizAppDrawerView, upDp: Float = 60f) {
        val now = SystemClock.uptimeMillis()
        handleTouch(view, MotionEvent.ACTION_DOWN, 0f, now)
        handleTouch(view, MotionEvent.ACTION_MOVE, upDp, now + 100)
        idle()
    }

    private fun release(view: DikcizAppDrawerView, upDp: Float = 60f) {
        handleTouch(view, MotionEvent.ACTION_UP, upDp, SystemClock.uptimeMillis() + 500)
        idle()
    }

    private fun picture(
        name: String,
        view: View,
        widthDp: Int = 412,
        heightDp: Int = 915,
        fontScale: Float = 1.0f,
    ) {
        capture(name, view, widthDp, heightDp, fontScale)
        val findings = UiAudit.audit(view).map { it.key() }
            .filterNot { it.startsWith("r7|") && "RecyclerView" in it }
        assertEquals(name, "", findings.joinToString("\n"))
    }

    /** Fourteen invented categories of one or two apps each. */
    private val fourteen = listOf(
        "Audio", "Banking", "Cameras", "Drawing", "Email", "Fitness", "Games",
        "Health", "Journals", "Keys", "Learning", "Maps", "News", "Office",
    ).mapIndexed { index, title ->
        if (index < 6) category(title, index, index + 14) else category(title, index)
    }

    @Test
    fun mapWithFourteenSectors() {
        val view = drawer(of = fourteen)
        hold(view, 70f)
        val layout = checkNotNull(view.gestureOverlay.mapLayout)
        assertEquals(1, layout.iconRows)
        assertEquals(24, layout.iconDp)
        picture("258-drawer-map-14-sectors-light", view)
        release(view, 70f)
    }

    @Test
    fun mapAtFontScaleOnePointThree() {
        applyFontScale(1.3f)
        val view = drawer(of = fourteen, dark = true)
        hold(view, 70f)
        checkNotNull(view.gestureOverlay.mapLayout)
        picture("259-drawer-map-14-sectors-font13-dark", view, fontScale = 1.3f)
        // D30-4: panel top below the font-scaled reserve.
        val density = view.resources.displayMetrics.density
        assertTrue(
            view.gestureOverlay.overlayBoxTopPx >=
                DrawerMinimapModel.topReserveDp(1.3f) * density - 1f,
        )
        release(view, 70f)
    }

    /** A narrow screen overflows into "+n"; icons not loaded are circles. */
    @Test
    @org.robolectric.annotation.Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun mapShowsCountsAndCirclesForIconsNotLoaded() {
        val crowded = listOf(
            DrawerCategory(
                id = "everything",
                title = "Everything",
                memberKeys = apps.take(20).mapTo(mutableSetOf()) { it.serializedTargetKey },
            ),
            category("Finance", 7, 8),
        )
        val view = drawer(widthDp = 320, heightDp = 640, of = crowded, unloaded = setOf(1, 7))
        hold(view, 30f)
        val layout = checkNotNull(view.gestureOverlay.mapLayout)
        assertTrue(20 > layout.iconsPerRow * layout.iconRows)
        // The whole panel is on screen, clear of the handle.
        assertTrue(view.filterHandle.bottom <= view.height)
        picture("260-drawer-map-overflow-narrow-light", view, widthDp = 320, heightDp = 640)
        release(view, 30f)
    }

    @Test
    fun theMapKeepsTheSameIconsTheSheetShows() {
        val view = drawer()
        val sectors = view.buildGestureSectors()
        val map = view.gestureMinimap(sectors)
        assertEquals(sectors.map { it.key }, map.bands.map { it.sectorKey })
        assertEquals(
            map.bands.flatMap { it.appKeys }.toSet(),
            view.cachedMinimapIcons(map).keys,
        )
    }

    /** The warm plan carries the map off main, without excluded apps (I-8). */
    @Test
    fun warmPlanCarriesTheMapAndTheGestureUsesIt() {
        val view = drawer()
        val excluded = setOf(apps[7].serializedTargetKey)
        view.gestureExcludedKeys = excluded
        val inputs = checkNotNull(view.snapshotNextOpenPlanInputs(apps))
        val plan = DrawerBrowsePlanBuilder.build(inputs)
        val warm = checkNotNull(plan.minimap)
        assertEquals(1, warm.bands.single { it.sectorKey == "category.finance" }.total)
        assertTrue(warm.bands.flatMap { it.appKeys }.none { it in excluded })
        view.warmCache.store(plan)
        assertSame(warm, view.gestureMinimap(view.buildGestureSectors()))
        // Changed inputs: the warm map is stale and is not used.
        view.gestureExcludedKeys = emptySet()
        val rebuilt = view.gestureMinimap(view.buildGestureSectors())
        assertNotSame(warm, rebuilt)
        assertEquals(2, rebuilt.bands.single { it.sectorKey == "category.finance" }.total)
    }

    @Test
    fun planBuiltAtOpenPaysForNoMap() {
        val view = drawer()
        val inputs = checkNotNull(view.snapshotNextOpenPlanInputs(apps))
        assertNull(DrawerBrowsePlanBuilder.build(inputs.copy(gestureSpec = null)).minimap)
    }

    @Test
    fun theMapZoomsInUnlessMotionIsReduced() {
        val view = drawer()
        handleTouch(view, MotionEvent.ACTION_DOWN, 0f, SystemClock.uptimeMillis())
        assertEquals(1.12f, view.gestureOverlay.scaleX, 0.001f)
        idle()
        assertEquals(1f, view.gestureOverlay.scaleX, 0.001f)
        assertEquals(1f, view.gestureOverlay.alpha, 0.001f)
        release(view, 0f)

        UiTheme.install(UiPalette.default(dark = false), null, true, true)
        handleTouch(view, MotionEvent.ACTION_DOWN, 0f, SystemClock.uptimeMillis())
        assertEquals(1f, view.gestureOverlay.scaleX, 0.001f)
        assertEquals(1f, view.gestureOverlay.alpha, 0.001f)
        release(view, 0f)
    }

    private fun keyboardUp(view: DikcizAppDrawerView, state: BooleanArray) {
        state[0] = true
        view.keyboardVisible = { state[0] }
        view.setPadding(0, 0, 0, (300 * view.resources.displayMetrics.density).toInt())
        relayout(view)
        idle()
    }

    private fun keyboardGone(view: DikcizAppDrawerView, state: BooleanArray) {
        state[0] = false
        view.setPadding(0, 0, 0, 0)
        relayout(view)
    }

    @Test
    fun withTheKeyboardUpTheMapWaitsForItAndUsesTheFullHeight() {
        val view = drawer(of = fourteen)
        hold(view)
        val full = checkNotNull(view.gestureOverlay.mapLayout)
        release(view)
        view.handleBackStep()
        idle()

        val keyboard = BooleanArray(1)
        keyboardUp(view, keyboard)
        handleTouch(view, MotionEvent.ACTION_DOWN, 0f, SystemClock.uptimeMillis())
        assertEquals("not yet", View.GONE, view.gestureOverlay.visibility)
        keyboardGone(view, keyboard)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, view.gestureOverlay.visibility)
        relayout(view)
        assertEquals(full, view.gestureOverlay.mapLayout)
        release(view, 0f)
        assertEquals(View.GONE, view.gestureOverlay.visibility)
        assertFalse(view.searchInput.isFocused)
    }

    @Test
    fun aSlowKeyboardIsNotWaitedForLongerThan150Milliseconds() {
        val view = drawer(of = fourteen)
        hold(view)
        val full = checkNotNull(view.gestureOverlay.mapLayout)
        release(view)
        view.handleBackStep()
        idle()

        val keyboard = BooleanArray(1)
        keyboardUp(view, keyboard)
        handleTouch(view, MotionEvent.ACTION_DOWN, 0f, SystemClock.uptimeMillis())
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(100))
        assertEquals(View.GONE, view.gestureOverlay.visibility)
        looper.idleFor(Duration.ofMillis(60))
        assertEquals(View.VISIBLE, view.gestureOverlay.visibility)
        // Laid out for the height the drawer is about to have.
        assertEquals(full, view.gestureOverlay.mapLayout)
        release(view, 0f)
    }

    @Test
    fun releaseBeforeTheKeyboardLeftDrawsNothingLater() {
        val view = drawer()
        val keyboard = BooleanArray(1)
        keyboardUp(view, keyboard)
        val now = SystemClock.uptimeMillis()
        handleTouch(view, MotionEvent.ACTION_DOWN, 0f, now)
        handleTouch(view, MotionEvent.ACTION_CANCEL, 0f, now + 50)
        keyboardGone(view, keyboard)
        idle()
        assertEquals(View.GONE, view.gestureOverlay.visibility)
    }

    @Test
    fun sheetRowsAreNamedTargetsInSectorOrder() {
        val view = drawer()
        val sectors = view.buildGestureSectors()
        val map = view.gestureMinimap(sectors)
        val icons = view.cachedMinimapIcons(map)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.surfaceRaised)
        }
        val rows = map.bands.mapIndexed { index, band ->
            DrawerMinimapSheetRow(context, band, icons, current = index == 1).also {
                it.setOnClickListener {}
                column.addView(it)
            }
        }
        picture("261-drawer-map-sheet-rows-light", column, heightDp = 480)
        val density = context.resources.displayMetrics.density
        assertTrue(rows.all { it.height >= 48 * density && it.isFocusable })
        assertEquals("Finance, 2 apps", rows[0].contentDescription)
        assertEquals(
            listOf("Finance", "Media", "Productivity", "Travel", "Work", "Recent", "Ungrouped"),
            rows.map { it.contentDescription.toString().substringBefore(',') },
        )
        assertTrue(rows[1].isSelected)
        assertFalse(rows[0].isSelected)
    }

    /** Narrow and large text: names keep their words whole. */
    @Test
    @org.robolectric.annotation.Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun narrowSheetRowsStackTheIconsUnderTheName() {
        applyFontScale(1.3f)
        UiKitScenes.installPalette(dark = false)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.surfaceRaised)
        }
        val rows = listOf("Communication", "Photos & Camera").mapIndexed { index, title ->
            val keys = apps.take(12).map { it.serializedTargetKey }
            val band = DrawerMinimapBand("category.$index", title, keys, 30)
            DrawerMinimapSheetRow(
                context, band, apps.take(12).associate { it.serializedTargetKey to icon(it) },
                current = index == 0,
            ).also {
                it.setOnClickListener {}
                column.addView(it)
            }
        }
        picture(
            "263-drawer-map-sheet-rows-narrow-font13-light", column,
            widthDp = 320, heightDp = 240, fontScale = 1.3f,
        )
        assertTrue(rows.all { it.orientation == LinearLayout.VERTICAL })
    }

    @Test
    fun oneAppIsSpokenInTheSingular() {
        val view = drawer()
        val row = DrawerMinimapSheetRow(
            context,
            DrawerMinimapBand("category.one", "Solo", emptyList(), 1),
            emptyMap(),
            current = false,
        )
        assertEquals("Solo, 1 app", row.contentDescription)
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun landscapeKeepsTheListbox() {
        val view = drawer(widthDp = 640, heightDp = 320)
        hold(view, 30f)
        assertEquals(View.VISIBLE, view.gestureOverlay.visibility)
        assertNull(view.gestureOverlay.mapLayout)
        picture("262-drawer-map-landscape-listbox-light", view, widthDp = 640, heightDp = 320)
        // D30-4: listbox top never rises into the search bar.
        val density = view.resources.displayMetrics.density
        assertTrue(
            view.gestureOverlay.overlayBoxTopPx >=
                DrawerMinimapModel.topReserveDp(1f) * density - 1f,
        )
        release(view, 30f)
    }

    /** DW-13: the handle at font 2.0 in landscape, with something to filter. */
    @Test
    @org.robolectric.annotation.Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun handleStaysOnScreenInLandscapeAtDoubleFont() {
        applyFontScale(2.0f)
        val view = drawer(widthDp = 640, heightDp = 320)
        val density = view.resources.displayMetrics.density
        val handle = view.filterHandle
        assertEquals(View.VISIBLE, handle.visibility)
        assertTrue(handle.height >= 48 * density)
        assertTrue(handle.top >= 0)
        assertTrue(handle.bottom <= view.height)
        assertTrue(handle.left >= 0 && handle.right <= view.width)
    }
}
