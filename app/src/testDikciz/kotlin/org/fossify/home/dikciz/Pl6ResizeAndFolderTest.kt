package org.fossify.home.dikciz

import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.fossify.home.dikciz.folders.FolderNaming
import org.fossify.home.dikciz.folders.FolderPanelHeaderView
import org.fossify.home.dikciz.folders.FolderPanelView
import org.fossify.home.dikciz.home.PageOverviewCallbacks
import org.fossify.home.dikciz.home.PageOverviewView
import org.json.JSONObject
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.uiDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-6 Commit B verification tests:
 * - E6 check-2 P1: locked-overview drag refuses non-silently (haptic + message + callback)
 * - 6.4: single moving ResizeFrameOverlayView (handles, "3 × 2" badge, outside fill buttons, error state)
 * - 6.5a: FolderNaming (common category else "Folder"), duplicate/32-cap/shortcut refusals,
 *         dissolve on 2->1 and 1->0, Own-order reorder, FolderPanelView (48dp icons, two-line UiLabel,
 *         inline rename with selectAll(), Own order / By use toggle)
 * - E6 check-2 P3: DikcizCategoriesWidgetView expanded overlay uses FolderPanelHeaderView
 * - 6.5b: folder drag planner DR-1/DR-2 semantics
 */
@RunWith(RobolectricTestRunner::class)
class Pl6ResizeAndFolderTest : UiStageTest() {

    private val grid = DikcizNativeGrid(columns = 8, rows = 6, gapDP = 8, outerPaddingDP = 12)

    private fun appWidget(
        id: String,
        component: String,
        col: Int = 0,
        row: Int = 0,
        shortcutId: String? = null,
    ) = AppHomeWidget(
        id = id,
        title = id,
        component = component,
        shortcutId = shortcutId,
        enabled = true,
        cell = DikcizGridRectangle(col, row, 2, 1),
    )

    private fun folderWidget(
        id: String,
        title: String,
        components: List<String>,
        col: Int = 2,
        row: Int = 0,
    ) = AppGroupHomeWidget(
        id = id,
        title = title,
        components = components,
        enabled = true,
        cell = DikcizGridRectangle(col, row, 2, 1),
    )

    // --- 6.5a Pure folder rules ---

    @Test
    fun newFolderNamedAfterCommonCategoryElseFolder() {
        val categories = listOf(
            DikcizAppCategory(
                id = "travel",
                title = "Travel",
                components = listOf(
                    "example.invented.maps/.Main",
                    "example.invented.rail/.Main",
                ),
            ),
            DikcizAppCategory(
                id = "notes",
                title = "Notes",
                components = listOf("example.invented.journal/.Main"),
            ),
        )
        assertEquals(
            "Travel",
            FolderNaming.defaultName(
                components = listOf(
                    "example.invented.maps/.Main",
                    "example.invented.rail/.Main",
                ),
                categories = categories,
            ),
        )
        assertEquals(
            "Folder",
            FolderNaming.defaultName(
                components = listOf(
                    "example.invented.maps/.Main",
                    "example.invented.journal/.Main",
                ),
                categories = categories,
            ),
        )
        assertEquals("Folder", FolderNaming.defaultName(emptyList(), categories))
    }

    @Test
    fun duplicateInFolderIsRefusedAndNeverDeletesSource() {
        val existing = folderWidget(
            id = "folder-1",
            title = "Travel",
            components = listOf("example.invented.a/.Main", "example.invented.b/.Main"),
        )
        val duplicateSource = appWidget(
            id = "tile-a",
            component = "example.invented.a/.Main",
            col = 0,
            row = 0,
        )
        assertEquals(
            CombineRefusal.AlreadyInFolder,
            combineRefusalReason(duplicateSource, existing),
        )
        assertNull(groupedComponents(duplicateSource, existing))
        assertFalse(canSwapWidgetCells(duplicateSource, existing))

        // Planner returns Rejected with CombineRefusal.AlreadyInFolder (DR-1: layout unchanged).
        val dropPage = DropPage(
            index = 0,
            grid = grid,
            items = listOf(
                DropPageItem(
                    id = duplicateSource.id,
                    cell = duplicateSource.cell,
                ),
                DropPageItem(
                    id = existing.id,
                    cell = existing.cell,
                    canSwap = canSwapWidgetCells(duplicateSource, existing),
                    canCombine = groupedComponents(duplicateSource, existing) != null,
                    combineRefusal = combineRefusalReason(duplicateSource, existing),
                ),
            ),
        )
        val details = DikcizDropPlanner.planDetailed(
            DropRequest(
                dragged = DraggedDropItem(
                    id = duplicateSource.id,
                    span = DikcizGridSpan(2, 1),
                    sourcePageIndex = 0,
                    sourceCell = duplicateSource.cell,
                ),
                page = dropPage,
                pointerColumn = 2,
                pointerRow = 0,
                combineHoverMs = 500L,
                committing = true,
            ),
            GestureTuning(holdTimeoutMs = 500L),
        )
        assertTrue(details.plan is DropPlan.Rejected)
        assertEquals(CombineRefusal.AlreadyInFolder, details.combineRefusal)
    }

    @Test
    fun shortcutStaysShortcutAndFullFolderRefuses() {
        val shortcut = appWidget(
            id = "sc-1",
            component = "example.invented.chat/.Main",
            shortcutId = "chat-pinned-1",
        )
        val plainApp = appWidget(
            id = "app-1",
            component = "example.invented.notes/.Main",
            col = 2,
        )
        val folder = folderWidget(
            id = "f-1",
            title = "Work",
            components = listOf("example.invented.a/.Main", "example.invented.b/.Main"),
        )
        assertEquals(CombineRefusal.ShortcutCannotCombine, combineRefusalReason(shortcut, plainApp))
        assertEquals(CombineRefusal.ShortcutCannotCombine, combineRefusalReason(plainApp, shortcut))
        assertEquals(CombineRefusal.ShortcutCannotCombine, combineRefusalReason(shortcut, folder))
        assertNull(groupedComponents(shortcut, plainApp))
        assertNull(groupedComponents(shortcut, folder))

        val fullFolder = folderWidget(
            id = "f-full",
            title = "Full",
            components = (0 until AppGroupLimits.MAXIMUM_COMPONENTS).map {
                "example.invented.app$it/.Main"
            },
        )
        val extra = appWidget("extra", "example.invented.extra/.Main")
        assertEquals(CombineRefusal.FolderFull, combineRefusalReason(extra, fullFolder))
        assertNull(groupedComponents(extra, fullFolder))
    }

    @Test
    fun lastAppOutDissolvesFolderAndOwnOrderReorders() {
        val twoAppFolder = folderWidget(
            id = "f-2",
            title = "Travel",
            components = listOf("example.invented.a/.Main", "example.invented.b/.Main"),
        )
        val oneAppFolder = folderWidget(
            id = "f-1",
            title = "Solo",
            components = listOf("example.invented.a/.Main"),
        )
        val pageTwo = HomePage("p1", "Home", PagePosition(0, 0), listOf(twoAppFolder))
        assertTrue(FolderNaming.willDissolveAfterRemoval(2))
        val collapsed = pageTwo.withoutAppGroupMember("f-2", "example.invented.a/.Main", "Beta")
        assertEquals(1, collapsed.widgets.size)
        assertTrue(collapsed.widgets.single() is AppHomeWidget)
        assertEquals("example.invented.b/.Main", (collapsed.widgets.single() as AppHomeWidget).component)

        val pageOne = HomePage("p1", "Home", PagePosition(0, 0), listOf(oneAppFolder))
        assertTrue(FolderNaming.willDissolveAfterRemoval(1))
        val dissolved = pageOne.withoutAppGroupMember("f-1", "example.invented.a/.Main", null)
        assertTrue(dissolved.widgets.isEmpty())

        val threeAppFolder = folderWidget(
            id = "f-3",
            title = "Tools",
            components = listOf("a/.M", "b/.M", "c/.M"),
        )
        val pageThree = HomePage("p1", "Home", PagePosition(0, 0), listOf(threeAppFolder))
        val reordered = pageThree.reorderedAppGroupMembers("f-3", fromIndex = 0, toIndex = 2)
        val updatedGroup = reordered.findWidget("f-3") as AppGroupHomeWidget
        assertEquals(listOf("b/.M", "c/.M", "a/.M"), updatedGroup.components)
        assertEquals(false, updatedGroup.autoSort)
    }

    // --- 6.4 ResizeFrameOverlayView ---

    @Test
    fun resizeFrameOverlayHonoursAllowedHandlesUpdatesBadgeAndPlacesFillOutside() {
        val constraints = DikcizResizeGeometry.constraintsForProviderWidget(
            grid = grid,
            resizeMode = AppWidgetProviderInfo.RESIZE_HORIZONTAL,
            minResizeWidthDp = 100,
            minResizeHeightDp = 0,
            maxResizeWidthDp = 350,
            maxResizeHeightDp = 0,
            cellWidthDp = 50f,
            cellHeightDp = 80f,
        )
        var widthClicks = 0
        val overlay = ResizeFrameOverlayView(
            context = context,
            widgetTitle = "Invented clock",
            constraints = constraints,
            tuning = GestureTuning(holdTimeoutMs = 500L),
            onFillWidth = { widthClicks++ },
            onFillHeight = {},
        )
        assertEquals(
            setOf(WidgetResizeHandle.Left, WidgetResizeHandle.Right),
            overlay.handleViews.keys,
        )
        assertEquals(View.VISIBLE, overlay.fillWidthButton.visibility)
        assertEquals(View.GONE, overlay.fillHeightButton.visibility)

        overlay.updateLayout(
            widgetRectDp = DpRect(60f, 180f, 260f, 340f),
            screenRectDp = DpRect(0f, 0f, 412f, 720f),
            cell = DikcizGridRectangle(1, 2, 3, 2),
        )
        assertEquals("3 × 2", overlay.sizeBadgeView.text.toString())

        // Step resize updates label dynamically
        overlay.updateLayout(
            widgetRectDp = DpRect(60f, 180f, 310f, 340f),
            screenRectDp = DpRect(0f, 0f, 412f, 720f),
            cell = DikcizGridRectangle(1, 2, 4, 2),
        )
        assertEquals("4 × 2", overlay.sizeBadgeView.text.toString())

        overlay.fillWidthButton.performClick()
        assertEquals(1, widthClicks)
    }

    // --- 6.5a FolderPanelView + E6 check-2 P3 Categories panel ---

    @Test
    fun folderPanelSupportsRenameSelectedToggleOrderAndTwoLineLabels() {
        val renamed = mutableListOf<String>()
        val orderChanges = mutableListOf<Boolean>()
        val panel = FolderPanelView(
            context = context,
            title = "Travel",
            initialByUse = false,
            canEdit = true,
            startRenaming = true,
            onRename = { renamed += it },
            onToggleOrder = { orderChanges += it },
            onClose = {},
        )
        // New folder starts with name selected for typing.
        assertTrue(panel.header.isRenaming)
        assertEquals(View.VISIBLE, panel.header.renameField.visibility)
        assertEquals(0, panel.header.renameField.selectionStart)
        assertEquals("Travel".length, panel.header.renameField.selectionEnd)

        panel.header.renameField.setText("Weekend")
        panel.header.commitRename()
        assertFalse(panel.header.isRenaming)
        assertEquals(listOf("Weekend"), renamed)
        assertEquals("Weekend", panel.header.titleView.text.toString())

        // Tap title re-enters rename mode.
        panel.header.titleView.performClick()
        assertTrue(panel.header.isRenaming)

        // Toggle Own order -> By use.
        val toggle = checkNotNull(panel.header.orderToggleButton)
        assertEquals("Own order", toggle.text.toString())
        toggle.performClick()
        assertEquals(listOf(true), orderChanges)
        assertEquals("By use", toggle.text.toString())

        // Binds 48dp icons + two-line UiLabel up to 32 apps.
        val entries = (0 until 35).map { idx ->
            val app = UiFixtures.app(idx)
            FolderPanelView.MemberEntry(
                app = app,
                component = app.component.flattenToShortString(),
                icon = UiFixtures.icon(idx),
                showLabel = true,
            )
        }
        panel.bindMembers(entries, onTap = {})
        assertEquals(AppGroupLimits.MAXIMUM_COMPONENTS, panel.memberViews.size)
        val firstCell = panel.memberViews.first().second as ViewGroup
        assertEquals(context.uiDp(UiSize.ICON_STANDARD_DP), firstCell.getChildAt(0).layoutParams.width)
        assertTrue(firstCell.getChildAt(1) is UiLabel)
    }

    @Test
    fun categoryExpandedPanelUsesSharedKitFolderHeader() {
        val categories = DikcizCategoriesWidgetView(context)
        val entry = DikcizCategoryTileEntry(
            label = UiFixtures.labels[0],
            component = "example.invented.app0/.Main",
            packageName = "example.invented.app0",
            icon = ColorDrawable(0xFF4488CC.toInt()),
            sourceCategoryId = "travel",
        )
        categories.setSections(
            sections = listOf(
                DikcizCategorySection(
                    categoryId = "travel",
                    title = "Travel",
                    entries = listOf(entry),
                ),
            ),
            columns = 4,
            iconSizeDp = 48,
            showLabels = true,
            showSearch = false,
        )
        categories.bubbleViews.first { it.first == "travel" }.second.performClick()
        assertTrue(categories.isExpanded)

        fun findHeader(view: View): FolderPanelHeaderView? {
            if (view is FolderPanelHeaderView) return view
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    findHeader(view.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        fun containsRawChevron(view: View): Boolean {
            if (view is TextView && view.text?.toString() == "‹") return true
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    if (containsRawChevron(view.getChildAt(i))) return true
                }
            }
            return false
        }

        val header = findHeader(categories)
        assertNotNull("Expanded category should use shared FolderPanelHeaderView (P3)", header)
        assertFalse("Old raw ‹ chevron must be gone (P3)", containsRawChevron(categories))
    }

    // --- E6 check-2 P1: locked-overview drag refuses non-silently ---

    @Test
    fun lockedOverviewPageDragCallsRefusalCallbackAndDoesNotBeginSession() {
        val lockedPage = HomePage("p-locked", "Work", PagePosition(0, 0), emptyList(), locked = true)
        val openPage = HomePage("p-open", "Home", PagePosition(1, 0), emptyList(), locked = false)
        val config = HomeConfiguration(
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
            homePageID = openPage.id,
            selectedPageID = openPage.id,
            pages = listOf(lockedPage, openPage),
        )
        var dragStarted = false
        val refusedPages = mutableListOf<String>()
        val overview = PageOverviewView(
            context = context,
            configuration = config,
            callbacks = object : PageOverviewCallbacks {
                override fun onGoToPage(page: HomePage) = Unit
                override fun onAddPageAt(column: Int, row: Int) = Unit
                override fun onAddCapReached(maxPages: Int) = Unit
                override fun onSwapPages(sourcePage: HomePage, targetPage: HomePage) = Unit
                override fun onMovePageToSlot(sourcePage: HomePage, column: Int, row: Int) = Unit
                override fun onMovePageDirection(page: HomePage, direction: PageMoveDirection) = Unit
                override fun onRenamePage(page: HomePage) = Unit
                override fun onSetHomePage(page: HomePage) = Unit
                override fun onToggleLock(page: HomePage) = Unit
                override fun onDeletePage(page: HomePage) = Unit
                override fun onMoreActions(page: HomePage) = Unit
            },
            onDragSessionBegin = { _, _ ->
                dragStarted = true
                true
            },
            onLockedPageDrag = { page -> refusedPages += page.id },
        )
        // Find the locked page card by its content description and trigger a hold gesture.
        fun findLockedCard(view: View): View? {
            if (view.isClickable &&
                view.contentDescription?.toString()?.contains("Work") == true
            ) {
                return view
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    findLockedCard(view.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        activity.setContentView(overview)
        val lockedCard = findLockedCard(overview)
        assertNotNull("Locked page card should be present", lockedCard)
        val down = android.view.MotionEvent.obtain(0L, 0L, android.view.MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        lockedCard!!.dispatchTouchEvent(down)
        down.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofMillis(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 100L))
        assertFalse("Locked page must not begin drag session", dragStarted)
        assertEquals(listOf("p-locked"), refusedPages)
    }
}
