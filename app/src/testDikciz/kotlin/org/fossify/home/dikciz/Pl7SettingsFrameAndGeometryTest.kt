package org.fossify.home.dikciz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowInsetsCompat
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.overlay.CappedScrollView
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * PL-7 Commit A tests:
 * - 7.1 frame: persistent search field identity/cursor, clear, matched-letter spans,
 *   choice-sheet search hits, >20 "Show all <n>", no-results + Clear, tap highlights
 *   without switching.
 * - 7.2 map: default Home card, no repeating/duplicate section headings, learned icons +
 *   single empty state + Reset at bottom, Safe Mode confirmation, 1H1V jargon removed.
 * - N5: 56dp menu/settings title alignment + CappedScrollView 24dp bottom fade.
 * - N6: Title 28/36 for app list and settings screens; DialogTitle 22/28 for menus/sheets.
 * - Owed PL-1: swipe-up in settings never opens drawer; system bar & IME insets applied.
 * - PL-6 S3: kit widget edit bar inside ResizeFrameOverlayView never overlaps fill buttons.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl7SettingsFrameAndGeometryTest {

    @After
    fun tearDown() {
        UiHomeScenes.reset()
        UiTheme.install(UiPalette.default(true), null, false, true)
    }

    private fun launchHome(
        mode: UiMode = UiMode.Dark,
        configure: (HomeConfiguration) -> HomeConfiguration = { it },
    ): DikcizHomeActivity {
        lateinit var captured: DikcizHomeActivity
        val root = UiHomeScenes.build(
            RuntimeEnvironment.getApplication(),
            UiHomeScene(
                mode = mode,
                configure = configure,
                after = { captured = it },
            ),
        )
        captured.setContentView(root)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return captured
    }

    private fun <T : View> findViews(root: View, type: Class<T>): List<T> {
        val result = mutableListOf<T>()
        if (type.isInstance(root)) result += type.cast(root)!!
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                result += findViews(root.getChildAt(i), type)
            }
        }
        return result
    }

    private fun leftInAncestor(view: View, ancestor: View): Int {
        var x = 0
        var cur: View? = view
        while (cur != null && cur !== ancestor) {
            x += cur.left
            cur = cur.parent as? View
        }
        return x
    }

    private fun layoutView(view: View, widthDp: Int = 412, heightDp: Int = 915) {
        val density = view.resources.displayMetrics.density
        val w = (widthDp * density).toInt()
        val h = (heightDp * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // --- 7.1 Search field identity, cursor, highlight, no-switch ---

    @Test
    fun searchFieldIdentityAndCursorPreservedWhileTypingAndClearing() {
        val activity = launchHome()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.ROOT)
        val fieldBefore = checkNotNull(host.searchInputView)
        val clearBtn = checkNotNull(host.searchClearView)
        assertEquals(View.GONE, clearBtn.visibility)

        fieldBefore.setText("d")
        fieldBefore.setSelection(1)
        assertSame(fieldBefore, host.searchInputView)
        assertEquals(1, fieldBefore.selectionStart)
        assertEquals(View.VISIBLE, clearBtn.visibility)

        // Insert text in the middle and verify same view + cursor stays put.
        fieldBefore.text.insert(1, "ock")
        assertSame(fieldBefore, host.searchInputView)
        assertEquals("dock", fieldBefore.text.toString())
        assertEquals(4, fieldBefore.selectionStart)

        fieldBefore.setSelection(2)
        fieldBefore.text.insert(2, " ")
        assertSame(fieldBefore, host.searchInputView)
        assertEquals(3, fieldBefore.selectionStart)

        // Clear button resets query and hides itself.
        clearBtn.performClick()
        assertSame(fieldBefore, host.searchInputView)
        assertEquals("", fieldBefore.text.toString())
        assertEquals(View.GONE, clearBtn.visibility)
    }

    /** A result tap ends the typing: the row it opens must be visible. */
    @Test
    fun searchResultTapHidesTheKeyboard() {
        val activity = launchHome()
        val host = activity.settingsHost()
        val keyboard = Shadows.shadowOf(
            activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java),
        )
        // A row result, and a result that opens a whole screen.
        for ((query, title) in listOf("taskbar" to "Taskbar mode", "Appearance" to "Appearance")) {
            host.open(SettingsScreenId.ROOT)
            val field = checkNotNull(host.searchInputView)
            field.requestFocus()
            field.setText(query)
            activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .showSoftInput(field, 0)
            assertTrue(keyboard.isSoftInputVisible)
            val hit = findViews(checkNotNull(host.hostView), UiRow::class.java)
                .first { it.contentDescription?.toString()?.startsWith(title) == true }

            hit.performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertFalse("keyboard still up after '$title'", keyboard.isSoftInputVisible)
            assertFalse(field.hasFocus())
        }
    }

    @Test
    fun searchFindsChoicesMarksLettersShowsShowAllAndNoResultsClear() {
        val activity = launchHome()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.ROOT)
        val field = checkNotNull(host.searchInputView)
        val root = checkNotNull(host.hostView)

        // Choice inside sheet: "circle" matches Icon shape.
        field.setText("circle")
        val circleRows = findViews(root, UiRow::class.java)
        assertTrue(
            "expected Icon shape in search results for 'circle'",
            circleRows.any { it.contentDescription?.toString()?.contains("Icon shape") == true },
        )

        // Matched letters marked with accent + bold spans.
        field.setText("theme")
        val spannedTitles = findViews(root, TextView::class.java)
            .mapNotNull { it.text as? Spanned }
            .filter {
                it.getSpans(0, it.length, ForegroundColorSpan::class.java).isNotEmpty() &&
                    it.getSpans(0, it.length, StyleSpan::class.java).isNotEmpty()
            }
        assertTrue("expected matched-letter spans in search results", spannedTitles.isNotEmpty())

        // >20 results shows "Show all <n>" button and expands on tap.
        field.setText("a")
        val beforeShowAll = findViews(root, UiRow::class.java).size
        val showAllBtn = findViews(root, TextView::class.java)
            .firstOrNull { it.text?.toString()?.startsWith("Show all ") == true }
        assertNotNull("expected Show all button when >20 results match 'a'", showAllBtn)
        assertEquals(20, beforeShowAll)
        showAllBtn!!.performClick()
        assertSame(field, host.searchInputView)
        val afterShowAll = findViews(root, UiRow::class.java).size
        assertTrue("expected >20 rows after Show all, got $afterShowAll", afterShowAll > 20)

        // No results shows UiState sentence + Clear button.
        field.setText("zzzznotasetting")
        val state = findViews(root, UiState::class.java).singleOrNull()
        assertNotNull("expected empty UiState", state)
        val clearAction = findViews(state!!, TextView::class.java)
            .firstOrNull { it.text?.toString() == "Clear" }
        assertNotNull("expected Clear button in empty state", clearAction)
        clearAction!!.performClick()
        assertEquals("", field.text.toString())
        assertTrue(findViews(root, UiState::class.java).isEmpty())
    }

    @Test
    fun tapSearchResultHighlightsRowWithoutSwitchingConfig() {
        val activity = launchHome()
        val host = activity.settingsHost()
        val beforeReduceMotion = activity.homeConfiguration!!.appearance.reduceMotion
        host.open(SettingsScreenId.ROOT)
        val field = checkNotNull(host.searchInputView)
        val root = checkNotNull(host.hostView)

        field.setText("Reduce motion")
        val resultRow = findViews(root, UiRow::class.java)
            .first { it.contentDescription?.toString()?.startsWith("Reduce motion") == true }
        resultRow.performClick()

        // Navigated to Appearance, highlighted row, and did NOT flip the switch.
        assertEquals(SettingsScreenId.APPEARANCE, host.currentScreen)
        assertEquals("settings:item:reduce-motion", host.lastHighlightedRowId)
        assertEquals(
            beforeReduceMotion,
            activity.homeConfiguration!!.appearance.reduceMotion,
        )
        // Highlight clears cleanly after ~1s.
        Shadows.shadowOf(Looper.getMainLooper())
            .idleFor(Duration.ofMillis(FrecencySettingsHost.HIGHLIGHT_DURATION_MS + 100L))
        assertEquals(
            beforeReduceMotion,
            activity.homeConfiguration!!.appearance.reduceMotion,
        )
    }

    // --- 7.2 Map: default home card, no duplicate headings, learned, safe mode, 1H1V ---

    @Test
    fun defaultHomeCardShownOnlyWhenNotDefaultHomeApp() {
        val activity = launchHome()
        val host = activity.settingsHost()
        host.defaultHomeCheck = { false }
        host.open(SettingsScreenId.ROOT)
        val root = checkNotNull(host.hostView)
        assertTrue(
            findViews(root, TextView::class.java)
                .any { it.text?.toString() == "Make Frecency your Home app" },
        )

        host.defaultHomeCheck = { true }
        host.open(SettingsScreenId.ROOT)
        assertFalse(
            findViews(root, TextView::class.java)
                .any { it.text?.toString() == "Make Frecency your Home app" },
        )
    }

    @Test
    fun learnedScreenShowsSingleEmptyStateOrIconsWithResetAtBottom() {
        val emptyActivity = launchHome()
        val emptyHost = emptyActivity.settingsHost()
        emptyHost.open(SettingsScreenId.LEARNED)
        val emptyRoot = checkNotNull(emptyHost.hostView)
        assertEquals(1, findViews(emptyRoot, UiState::class.java).size)
        val emptyRows = findViews(emptyRoot, UiRow::class.java)
        assertEquals(1, emptyRows.size)
        assertTrue(
            emptyRows.last().contentDescription?.toString()
                ?.contains("Reset learned history") == true,
        )

        val populatedActivity = launchHome { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    pins = listOf(UiHomeScenes.component(0)),
                    demotions = mapOf("example.invented.app1" to 0.5),
                    dontLearn = listOf("example.invented.app2"),
                ),
            )
        }
        val popHost = populatedActivity.settingsHost()
        popHost.open(SettingsScreenId.LEARNED)
        val popRoot = checkNotNull(popHost.hostView)
        assertEquals(0, findViews(popRoot, UiState::class.java).size)
        val popRows = findViews(popRoot, UiRow::class.java)
        assertEquals(4, popRows.size) // 3 apps + Reset at bottom
        assertTrue(
            popRows.last().contentDescription?.toString()
                ?.contains("Reset learned history") == true,
        )
    }

    @Test
    fun safeModeAsksBeforeRestartingAndNo1H1VInHomeGridSettings() {
        val activity = launchHome()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.HOME_GRID)
        val root = checkNotNull(host.hostView)
        val allTexts = findViews(root, TextView::class.java)
            .map { "${it.text} ${it.contentDescription}" }
        assertTrue(
            "1H1V jargon leaked into Home & grid settings",
            allTexts.none { it.contains("1H1V") },
        )

        host.open(SettingsScreenId.POWER_AUTOMATION)
        val safeModeRow = checkNotNull(activity.automationViews["settings:safe-mode"])
        safeModeRow.performClick()
        assertTrue(
            "expected confirmation dialog before Safe Mode restart",
            activity.overlayHostOrNull()?.hasModal == true || activity.activeDialog?.isShowing == true,
        )
    }

    @Test
    fun mapRulesNoDuplicateOrSingleRowSectionHeadings() {
        SettingsScreenId.entries.filter { it != SettingsScreenId.ROOT && it != SettingsScreenId.LEARNED }
            .forEach { screen ->
                val rendered = SettingsRegistry.of(screen).filter { it.rendered }
                if (rendered.size <= 2) {
                    assertTrue(
                        "$screen has <=2 rows and must not have section headings",
                        rendered.all { it.section == null },
                    )
                }
                val seenSections = mutableSetOf<Int>()
                var last: Int? = null
                rendered.forEach { row ->
                    val sec = row.section
                    if (sec != null && sec != last) {
                        assertTrue(
                            "duplicate section heading on $screen",
                            seenSections.add(sec),
                        )
                        last = sec
                    }
                    if (sec != null) {
                        val sectionCount = rendered.count { it.section == sec }
                        assertTrue(
                            "section on $screen has only 1 row (${row.id})",
                            sectionCount > 1 || screen == SettingsScreenId.POWER_AUTOMATION,
                        )
                    }
                }
            }
    }

    // --- N5: 56dp title alignment + CappedScrollView 24dp bottom fade ---

    @Test
    fun n5MenuSecondPageAndSettingsSubscreenTitlesAlignAt56dp() {
        UiTheme.install(UiPalette.default(true), null, false, true)
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val expected56 = UiSize.dp(56, density)

        val request = AppActionRequest(
            target = AppTargetKey("example.invented.app0/example.invented.app0.Main", "example.invented.app0", 0L),
            label = "Aurora Notes",
            surface = AppSurface.HOME_TILE,
            isSystemApp = false,
            canUninstall = true,
            shortcuts = emptyList(),
            frecencyWhyText = "Used often",
        )
        val menu = AppHoldMenuView(
            context = context,
            model = AppActionMenuBuilder.buildPopup(request),
            moreModel = AppActionMenuBuilder.buildMore(request),
            icon = UiFixtures.icon(0),
            windowHeightDp = 915,
            callbacks = AppHoldMenuCallbacks(
                register = { _, _ -> },
                onShortcut = {},
                onShortcutPin = {},
                onQuickAction = {},
                onMoreAction = {},
            ),
        )
        // Open page 2 ("More actions").
        val moreRow = findViews(menu, UiRow::class.java)
            .first { it.contentDescription?.toString()?.contains("More actions") == true }
        moreRow.performClick()
        layoutView(menu, widthDp = 280, heightDp = 500)

        val secondPageTitle = findViews(menu, TextView::class.java)
            .first { it.text?.toString() == context.getString(R.string.frecency_app_menu_more_actions) }
        val firstRowTitle = findViews(findViews(menu, UiRow::class.java).first(), TextView::class.java).first()
        assertEquals(expected56, leftInAncestor(secondPageTitle, menu))
        assertEquals(expected56, leftInAncestor(firstRowTitle, menu))

        // Settings subscreen title also starts at 56dp.
        val activity = launchHome()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.APPEARANCE)
        val hostView = checkNotNull(host.hostView)
        layoutView(hostView)
        val header = checkNotNull(host.headerContainer)
        val settingsTitle = findViews(header, TextView::class.java)
            .first { it.text?.toString() == activity.getString(R.string.dikciz_settings_screen_appearance) }
        assertEquals(expected56, leftInAncestor(settingsTitle, header))
    }

    @Test
    fun n5CappedScrollViewDraws24dpBottomFadeOnlyWhileMoreFollows() {
        UiTheme.install(UiPalette.default(true), null, false, true)
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val capPx = UiSize.dp(140, density)

        val scroll = CappedScrollView(context, capPx)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            repeat(10) { idx ->
                addView(
                    TextView(context).apply {
                        text = "Row $idx"
                        minimumHeight = UiSize.dp(48, density)
                        setBackgroundColor(UiTheme.current.accent)
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        UiSize.dp(48, density),
                    ),
                )
            }
        }
        scroll.addView(column)
        scroll.measure(
            View.MeasureSpec.makeMeasureSpec(UiSize.dp(280, density), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(UiSize.dp(400, density), View.MeasureSpec.AT_MOST),
        )
        scroll.layout(0, 0, scroll.measuredWidth, scroll.measuredHeight)

        assertEquals(UiSize.dp(24, density), scroll.bottomFadeHeightPx)
        assertTrue("expected bottom fade while more content follows", scroll.isShowingBottomFade)

        // Draw and verify bottom pixel fades smoothly into surfaceRaised (top stays accent).
        val bmp = Bitmap.createBitmap(scroll.width, scroll.height, Bitmap.Config.ARGB_8888)
        scroll.draw(Canvas(bmp))
        val topPixel = bmp.getPixel(scroll.width / 2, 1)
        val bottomPixel = bmp.getPixel(scroll.width / 2, scroll.height - 1)
        assertEquals(UiTheme.current.accent, topPixel)
        val target = UiTheme.current.surfaceRaised
        val maxDelta = maxOf(
            kotlin.math.abs(android.graphics.Color.red(bottomPixel) - android.graphics.Color.red(target)),
            kotlin.math.abs(android.graphics.Color.green(bottomPixel) - android.graphics.Color.green(target)),
            kotlin.math.abs(android.graphics.Color.blue(bottomPixel) - android.graphics.Color.blue(target)),
        )
        assertTrue("expected bottom pixel to fade into surfaceRaised (maxDelta=$maxDelta)", maxDelta <= 6)

        // Scroll to the very bottom: fade turns off.
        scroll.scrollTo(0, column.height - scroll.height)
        assertFalse("expected no bottom fade at bottom of scroll", scroll.isShowingBottomFade)
    }

    // --- N6: Title 28/36 for app list + PL-7 screens; DialogTitle 22/28 for menus/sheets ---

    @Test
    fun n6TypeRolesTitleOnAppListAndSettingsAndDialogTitleOnMenus() {
        UiTheme.install(UiPalette.default(true), null, false, true)
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density

        // App list title is UiTypeRole.Title (28sp).
        val drawer = DikcizAppDrawerView(context)
        val drawerTitle = findViews(drawer, TextView::class.java)
            .first { it.text?.toString() == context.getString(R.string.dikciz_app_drawer_title) }
        assertEquals(UiTypeRole.Title.sizeSp * density, drawerTitle.textSize, 0.5f)

        // Settings root and subscreen titles are UiTypeRole.Title (28sp).
        val activity = launchHome()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.ROOT)
        val rootTitle = findViews(checkNotNull(host.headerContainer), TextView::class.java).first()
        assertEquals(UiTypeRole.Title.sizeSp * density, rootTitle.textSize, 0.5f)

        host.open(SettingsScreenId.ABOUT)
        val subTitle = findViews(checkNotNull(host.headerContainer), TextView::class.java).first()
        assertEquals(UiTypeRole.Title.sizeSp * density, subTitle.textSize, 0.5f)

        // Menu header stays UiTypeRole.DialogTitle (22sp).
        val holdMenu = HoldMenuView(
            context = context,
            model = HoldMenuBuilder.build(HoldMenuKind.Folder, "Travel"),
            register = { _, _ -> },
            onAction = {},
        )
        val menuTitle = holdMenu.headerView as TextView
        assertEquals(UiTypeRole.DialogTitle.sizeSp * density, menuTitle.textSize, 0.5f)
    }

    // --- Owed PL-1: swipe-up in settings + system bar/IME insets ---

    @Test
    fun swipeUpInSettingsDoesNotOpenAppDrawer() {
        val activity = launchHome()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.POWER_AUTOMATION)
        assertTrue(activity.isSettingsOrModalOpen())
        assertFalse(activity.appDrawer.isOpen)

        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 200f, 800f, 0)
        val move1 = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_MOVE, 200f, 600f, 0)
        val move2 = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_MOVE, 200f, 300f, 0)
        val up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, 200f, 200f, 0)
        try {
            activity.dispatchTouchEvent(down)
            activity.dispatchTouchEvent(move1)
            activity.dispatchTouchEvent(move2)
            activity.dispatchTouchEvent(up)
        } finally {
            down.recycle()
            move1.recycle()
            move2.recycle()
            up.recycle()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("swipe-up inside settings must NOT open app drawer", activity.appDrawer.isOpen)
        assertTrue("settings host must remain open", host.isOpen)
    }

    @Test
    fun settingsAppliesSystemBarAndImeInsets() {
        val activity = launchHome()
        val host = activity.settingsHost()
        host.open(SettingsScreenId.ROOT)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = UiSize.dp(v, density)

        val insets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.systemBars(),
                androidx.core.graphics.Insets.toCompatInsets(
                    Insets.of(0, dp(32), 0, dp(48)),
                ),
            )
            .build()
        host.applyWindowInsets(insets)
        layoutView(checkNotNull(host.hostView))

        val header = checkNotNull(host.headerContainer)
        val scroll = checkNotNull(host.scrollContainer)
        val headerParent = header.parent as View
        assertEquals(dp(32), headerParent.paddingTop)
        assertTrue(scroll.paddingBottom >= dp(48))

        val imeInsets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.systemBars(),
                androidx.core.graphics.Insets.toCompatInsets(
                    Insets.of(0, dp(32), 0, dp(48)),
                ),
            )
            .setInsets(
                WindowInsetsCompat.Type.ime(),
                androidx.core.graphics.Insets.toCompatInsets(
                    Insets.of(0, 0, 0, dp(280)),
                ),
            )
            .build()
        host.applyWindowInsets(imeInsets)
        assertTrue(scroll.paddingBottom >= dp(280))
    }

    // --- PL-6 S3: kit widget action bar never overlaps fill buttons ---

    @Test
    fun widgetEditBarAnchoredClearOfResizeFrameAndFillButtons() {
        UiTheme.install(UiPalette.default(true), null, false, true)
        val activity = launchHome()
        val page = activity.homeConfiguration!!.selectedPage()!!
        val widget = page.widgets.first()
        val overlay = ResizeFrameOverlayView(
            context = activity,
            widgetTitle = widget.title,
            constraints = WidgetResizeConstraints(),
            tuning = GestureTuning(holdTimeoutMs = 500L),
            onFillWidth = {},
            onFillHeight = {},
        )
        val bar = activity.createWidgetEditBar(widget, View(activity))
        overlay.attachActionBar(bar)

        val screen = DpRect(0f, 0f, 412f, 915f)
        listOf(
            DpRect(12f, 16f, 200f, 160f),
            DpRect(12f, 340f, 300f, 520f),
            DpRect(12f, 700f, 300f, 860f),
        ).forEach { rect ->
            overlay.updateLayout(rect, screen, DikcizGridRectangle(0, 0, 4, 2))
            layoutView(overlay)
            val barRect = Rect(bar.left, bar.top, bar.right, bar.bottom)
            val fillW = Rect(
                overlay.fillWidthButton.left,
                overlay.fillWidthButton.top,
                overlay.fillWidthButton.right,
                overlay.fillWidthButton.bottom,
            )
            val fillH = Rect(
                overlay.fillHeightButton.left,
                overlay.fillHeightButton.top,
                overlay.fillHeightButton.right,
                overlay.fillHeightButton.bottom,
            )
            assertFalse("action bar overlaps fillWidth at $rect: $barRect vs $fillW", Rect.intersects(barRect, fillW))
            assertFalse("action bar overlaps fillHeight at $rect: $barRect vs $fillH", Rect.intersects(barRect, fillH))
            assertTrue("action bar left inside screen", barRect.left >= 0)
            assertTrue("action bar right inside screen", barRect.right <= overlay.width)
            assertTrue("action bar top inside screen", barRect.top >= 0)
            assertTrue("action bar bottom inside screen", barRect.bottom <= overlay.height)
        }
    }
}
