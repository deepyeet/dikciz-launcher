package org.fossify.home.dikciz

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.home.HomeStates
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.widgets.SearchableAppPickerView
import org.fossify.home.dikciz.widgets.WidgetPickerCallbacks
import org.fossify.home.dikciz.widgets.WidgetPickerFilter
import org.fossify.home.dikciz.widgets.WidgetPickerView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-6 Commit C unit & Robolectric tests:
 * - 6.6: WidgetSpanEstimator, WidgetPickerFilter, full-screen WidgetPickerView
 *        (New folder first, Android widgets by app with size/desc, Work section,
 *        Frecency widgets, live search, P-4 semantic registrations, tap placement)
 * - E6 Check-2 P4: SearchableAppPickerView removes 60-app cap and searches all apps
 * - 6.7: ProviderReconnectQueue (one button connects all restored widgets in turn),
 *        HomeStates.reconnectWidgetView ("Connect again" / "Connect all (N)")
 * - E6 Check-2 P2: HomeStates.missingAppTileView renders two separate lines
 *        ("Not installed" + "Remove") and invokes removal + TalkBack action
 * - 6.8: DikcizAccessibilityActions named actions for every drag outcome
 *        (Move, Resize, Move into folder, Move onto page) + delegate chaining
 */
@RunWith(RobolectricTestRunner::class)
class Pl6WidgetAndAccessibilityTest : UiStageTest() {

    private val grid = DikcizNativeGrid(columns = 8, rows = 6, gapDP = 8, outerPaddingDP = 12)

    private fun testConfig(pages: List<HomePage>) = HomeConfiguration(
        version = 4,
        limits = DikcizLimits(
            maxConfigBytes = 1_048_576,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 196_608,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 80,
            maxPages = 24,
            maxTextCharacters = 65_536,
            maxTitleCharacters = 120,
            maxWidgetsPerPage = 128,
        ),
        logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info,
            DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
            DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
        ),
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        homePageID = pages.first().id,
        selectedPageID = pages.first().id,
        pages = pages,
    )

    private fun findTexts(view: View): List<String> {
        val out = mutableListOf<String>()
        if (view is TextView && view.visibility == View.VISIBLE) {
            view.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                out += findTexts(view.getChildAt(i))
            }
        }
        return out
    }

    // --- 6.6 Widget picker & span estimator ---

    @Test
    fun widgetSpanEstimatorComputesAskedSizeAndClampsToGrid() {
        // Target cell 2x2 on 8-col grid (app column step = 2) -> 4 x 2.
        val target = WidgetSpanEstimator.askedSpan(
            minWidthDp = 100,
            minHeightDp = 100,
            targetCellWidth = 2,
            targetCellHeight = 2,
            grid = grid,
        )
        assertEquals(DikcizGridSpan(4, 2), target)
        assertEquals("4 × 2", WidgetSpanEstimator.sizeText(target))

        // Fallback to minWidth/minHeight when targetCell is 0.
        val minBased = WidgetSpanEstimator.askedSpan(
            minWidthDp = 180,
            minHeightDp = 160,
            targetCellWidth = 0,
            targetCellHeight = 0,
            cellWidthDp = 48f,
            cellHeightDp = 80f,
            grid = grid,
        )
        assertEquals(DikcizGridSpan(4, 2), minBased)

        // Clamped cleanly to grid maximums.
        val oversized = WidgetSpanEstimator.askedSpan(
            minWidthDp = 9999,
            minHeightDp = 9999,
            grid = grid,
        )
        assertEquals(DikcizGridSpan(8, 6), oversized)
    }

    @Test
    fun widgetPickerShowsNewFolderFirstWorkSectionFrecencyAndFilters() {
        val clockInfo = AppWidgetProviderInfo().apply {
            provider = ComponentName("example.invented.clock", ".ClockWidget")
        }
        val workInfo = AppWidgetProviderInfo().apply {
            provider = ComponentName("example.invented.mail", ".InboxWidget")
        }
        val categories = listOf(
            WidgetPickerCategory(
                automationID = "apps",
                label = "App widgets",
                icon = UiFixtures.icon(0),
                entries = emptyList(),
                applications = listOf(
                    WidgetPickerApplication(
                        packageName = "example.invented.clock",
                        label = "Aurora Clock",
                        icon = UiFixtures.icon(0),
                        providers = listOf(
                            ProviderWidgetPickerEntry(
                                providerInfo = clockInfo,
                                label = "World clock",
                                preview = UiFixtures.icon(0),
                                description = "Multiple time zones",
                                askedSpan = DikcizGridSpan(4, 2),
                            ),
                        ),
                    ),
                ),
            ),
            WidgetPickerCategory(
                automationID = "work",
                label = "Work widgets",
                icon = UiFixtures.icon(1),
                entries = emptyList(),
                applications = listOf(
                    WidgetPickerApplication(
                        packageName = "example.invented.mail",
                        label = "Cobalt Mail",
                        icon = UiFixtures.icon(1),
                        isWorkProfile = true,
                        userSerialNumber = 10L,
                        providers = listOf(
                            ProviderWidgetPickerEntry(
                                providerInfo = workInfo,
                                label = "Work inbox",
                                preview = UiFixtures.icon(1),
                                description = "Unread work messages",
                                askedSpan = DikcizGridSpan(8, 2),
                                isWorkProfile = true,
                                userSerialNumber = 10L,
                            ),
                        ),
                    ),
                ),
                isWorkSection = true,
            ),
            WidgetPickerCategory(
                automationID = "dikciz",
                label = "Frecency widgets",
                icon = UiFixtures.icon(2),
                entries = listOf(
                    NativeWidgetPickerEntry(
                        type = NativeWidgetType.Suggestions,
                        label = "Frequent",
                        description = "Most-used apps",
                        askedSpan = DikcizGridSpan(8, 2),
                    ),
                ),
            ),
        )
        val selected = mutableListOf<WidgetPickerEntry>()
        val registeredEntries = mutableMapOf<String, View>()
        val picker = WidgetPickerView(
            context = context,
            categories = categories,
            grid = grid,
            isPageFull = false,
            callbacks = WidgetPickerCallbacks(
                onClose = {},
                onSelectEntry = { selected += it },
                onBeginDragEntry = { _, _, _, _ -> false },
                onRegisterEntry = { entry, view -> registeredEntries[entry.automationID] = view },
            ),
        )
        val texts = findTexts(picker)
        val newFolderIdx = texts.indexOf("New folder")
        val clockIdx = texts.indexOf("World clock")
        val workIdx = texts.indexOf("Work widgets")
        val frecencyIdx = texts.indexOf("Frecency widgets")
        assertTrue("New folder must appear first", newFolderIdx in 0 until clockIdx)
        assertTrue("Android widgets before Work widgets", clockIdx < workIdx)
        assertTrue("Work widgets before Frecency widgets", workIdx < frecencyIdx)
        assertTrue("Size in cells shown", "4 × 2" in texts)
        assertTrue("Work badge shown", "Work" in texts)

        // Tap New folder selects it.
        registeredEntries["native:new-folder"]!!.performClick()
        assertTrue(selected.single() is NewFolderWidgetPickerEntry)

        // Search filters down cleanly.
        picker.searchInput.setText("inbox")
        val filtered = findTexts(picker)
        assertTrue("Work inbox matches search", "Work inbox" in filtered)
        assertFalse("Unmatched clock hidden", "World clock" in filtered)
    }

    // --- E6 Check-2 P4: Category Add-apps 60 cap removed ---

    @Test
    fun searchableAppPickerReachesAllAppsBeyondSixtyAndFilters() {
        val eightyApps = (1..80).map { i ->
            DikcizLaunchableApp(
                label = "Invented App %02d".format(i),
                component = ComponentName("example.invented.app$i", ".Main"),
                userSerialNumber = if (i > 75) 10L else 0L,
            )
        }
        assertEquals(80, WidgetPickerFilter.filterApps(eightyApps, "").size)
        assertEquals(1, WidgetPickerFilter.filterApps(eightyApps, "App 79").size)

        val chosen = mutableListOf<DikcizLaunchableApp>()
        val picker = SearchableAppPickerView(
            context = context,
            apps = eightyApps,
            iconForApp = { UiFixtures.icon(0) },
            onSelectApp = { chosen += it },
        )
        // All 80 rows present — no silent 60-app cap!
        assertEquals(80, picker.rowsContainer.childCount)

        picker.searchInput.setText("App 80")
        assertEquals(1, picker.rowsContainer.childCount)
        picker.rowsContainer.getChildAt(0).performClick()
        assertEquals("Invented App 80", chosen.single().label)
    }

    // --- 6.7 Widget life + E6 Check-2 P2 ---

    @Test
    fun providerReconnectQueueWalksAllRestoredWidgetsInTurn() {
        val w1 = ProviderHomeWidget("w1", "Clock", "pkg/.Clock", appWidgetID = 0, enabled = true, cell = DikcizGridRectangle(0, 0, 4, 2))
        val w2 = ProviderHomeWidget("w2", "Weather", "pkg/.Weather", appWidgetID = 42, enabled = true, cell = DikcizGridRectangle(4, 0, 4, 2))
        val w3 = ProviderHomeWidget("w3", "Notes", "pkg/.Notes", appWidgetID = 0, enabled = true, cell = DikcizGridRectangle(0, 0, 4, 2))
        val w4 = ProviderHomeWidget("w4", "Calendar", "pkg/.Cal", appWidgetID = 0, enabled = true, cell = DikcizGridRectangle(4, 0, 4, 2))
        val config = testConfig(
            listOf(
                HomePage("p1", "Home", PagePosition(0, 0), listOf(w1, w2)),
                HomePage("p2", "Work", PagePosition(1, 0), listOf(w3, w4)),
            ),
        )
        assertEquals(listOf("w1", "w3", "w4"), ProviderReconnectQueue.disconnectedWidgets(config).map { it.id })

        val queue = ProviderReconnectQueue()
        // Tapping w3 puts w3 first, then walks through w1 and w4 in turn.
        val ordered = queue.enqueueAll(config, firstWidgetId = "w3")
        assertEquals(listOf("w3", "w1", "w4"), ordered.map { it.id })
        assertEquals("w3", queue.next()?.id)
        queue.markConnected()
        assertTrue(queue.hasMore())
        assertEquals("w1", queue.next()?.id)
        queue.markConnected()
        assertEquals("w4", queue.next()?.id)
        queue.markConnected()
        assertFalse(queue.hasMore())
        assertNull(queue.next())
        assertEquals(3, queue.connectedCount)
    }

    @Test
    fun reconnectCardShowsConnectAgainAndConnectAllAndMissingAppShowsTwoLines() {
        var singleClicks = 0
        val single = HomeStates.reconnectWidgetView(context, "Forecast", totalNeedingReconnect = 1) {
            singleClicks++
        }
        val singleTexts = findTexts(single)
        assertTrue(context.getString(R.string.dikciz_widget_connect_again) in singleTexts)

        var multiClicks = 0
        val multi = HomeStates.reconnectWidgetView(context, "Forecast", totalNeedingReconnect = 3) {
            multiClicks++
        }
        val multiTexts = findTexts(multi)
        assertTrue(context.getString(R.string.dikciz_widget_connect_all, 3) in multiTexts)

        // E6 Check-2 P2: two distinct lines under name ("Not installed" + "Remove").
        var removed = 0
        val missing = HomeStates.missingAppTileView(context, "Beacon") { removed++ }
        val missingTexts = findTexts(missing)
        assertEquals(
            listOf(
                "Beacon",
                context.getString(R.string.dikciz_missing_app_status),
                context.getString(R.string.dikciz_dialog_remove),
            ),
            missingTexts,
        )
        missing.performClick()
        assertEquals(1, removed)
    }

    // --- 6.8 TalkBack named actions for every drag outcome ---

    @Test
    fun talkBackDragActionKindsCoverEveryDragOutcomeAndDelegateExecutesAll() {
        val plainApp = AppHomeWidget("a1", "Notes", "example.invented.notes/.Main", enabled = true, cell = DikcizGridRectangle(0, 0, 2, 1))
        val shortcutApp = plainApp.copy(id = "s1", shortcutId = "sc-1")
        val folder = AppGroupHomeWidget("f1", "Travel", listOf("a/.M", "b/.M"), enabled = true, cell = DikcizGridRectangle(2, 0, 2, 1))
        val provider = ProviderHomeWidget("w1", "Clock", "pkg/.Clock", appWidgetID = 1, enabled = true, cell = DikcizGridRectangle(0, 1, 4, 2))
        val quarantined = QuarantinedHomeWidget(
            id = "q1",
            cell = DikcizGridRectangle(0, 3, 2, 1),
            originalManifestIndex = 0,
            widgetTypeHint = "provider",
            preservedProviderAppWidgetId = null,
            rawRelativePath = "pages/p1/q1.json",
            rawStateRelativeDir = null,
            rawContentSha256 = "0000",
            errorCode = "UNKNOWN",
            plainHeadline = "Unavailable widget",
            technicalDetail = "unknown",
        )

        assertEquals(
            listOf(
                TalkBackDragActionKind.AppActions,
                TalkBackDragActionKind.Move,
                TalkBackDragActionKind.Resize,
                TalkBackDragActionKind.MoveIntoFolder,
                TalkBackDragActionKind.MoveOntoPage,
            ),
            DikcizAccessibilityActions.widgetDragActionKinds(plainApp, includeAppActions = true),
        )
        // Shortcuts stay shortcuts — never offered MoveIntoFolder.
        assertFalse(
            TalkBackDragActionKind.MoveIntoFolder in
                DikcizAccessibilityActions.widgetDragActionKinds(shortcutApp),
        )
        assertEquals(
            listOf(TalkBackDragActionKind.Move, TalkBackDragActionKind.Resize, TalkBackDragActionKind.MoveOntoPage),
            DikcizAccessibilityActions.widgetDragActionKinds(folder),
        )
        assertEquals(
            listOf(TalkBackDragActionKind.Move, TalkBackDragActionKind.Resize, TalkBackDragActionKind.MoveOntoPage),
            DikcizAccessibilityActions.widgetDragActionKinds(provider),
        )
        assertTrue(DikcizAccessibilityActions.widgetDragActionKinds(quarantined).isEmpty())

        // Verify delegate exposes and invokes every installed action while chaining prior delegate.
        val view = View(context)
        var chainedCalled = false
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                chainedCalled = true
            }
        }
        val fired = mutableListOf<String>()
        DikcizAccessibilityActions.installActions(
            view,
            listOf(
                "Move" to { fired += "Move"; true },
                "Resize" to { fired += "Resize"; true },
                "Move into folder" to { fired += "Move into folder"; true },
                "Move onto page" to { fired += "Move onto page"; true },
            ),
        )
        val info = AccessibilityNodeInfo.obtain()
        view.onInitializeAccessibilityNodeInfo(info)
        assertTrue("Prior delegate chained", chainedCalled)
        val labels = info.actionList.mapNotNull { it.label?.toString() }
        assertTrue(labels.containsAll(listOf("Move", "Resize", "Move into folder", "Move onto page")))
        for (action in info.actionList) {
            if (action.label?.toString() in setOf("Move", "Resize", "Move into folder", "Move onto page")) {
                assertTrue(view.performAccessibilityAction(action.id, null))
            }
        }
        assertEquals(listOf("Move", "Resize", "Move into folder", "Move onto page"), fired)
        info.recycle()
    }

    @Test
    fun holdMenuRowsInvokeOnClickNotSwitchChanged() {
        val fired = mutableListOf<HoldMenuAction>()
        val registered = mutableMapOf<String, View>()
        val menu = HoldMenuView(
            context = context,
            model = HoldMenuBuilder.build(HoldMenuKind.FreeSpace, "Home"),
            register = { id, view -> if (view != null) registered[id] = view },
            onAction = { fired += it },
        )
        assertNotNull(menu)
        val addWidgetRow = registered["hold_menu:free_space:add_widget"]
        assertNotNull("Add widget row registered", addWidgetRow)
        addWidgetRow!!.performClick()
        assertEquals(listOf(HoldMenuAction.AddWidget), fired)
    }
}
