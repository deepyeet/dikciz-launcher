package org.fossify.home.dikciz

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.time.Duration
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerAdapter
import org.fossify.home.dikciz.drawer.DrawerBackAction
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * DW-10 pictures: slim top bar, quick-look sections,
 * category items and the active filter pill. Invented
 * apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
class DrawerRedesignedPictureTest : UiStageTest() {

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

    private fun drawer(
        dark: Boolean = false,
        mode: DrawerBrowseMode = DrawerBrowseMode.Grouped,
        organization: DikcizDrawerOrganization = DikcizDrawerOrganization(),
        widthDp: Int = 412,
        heightDp: Int = 915,
    ): DikcizAppDrawerView {
        UiKitScenes.installPalette(dark = dark)
        val view = DikcizAppDrawerView(context)
        view.iconProvider = { app, _ ->
            UiFixtures.icon(app.packageName.removePrefix("example.invented.app").toInt())
        }
        view.cachedIconProvider = { wanted ->
            wanted.associate { app ->
                app.serializedTargetKey to
                    UiFixtures.icon(app.packageName.removePrefix("example.invented.app").toInt())
            }
        }
        view.applyDrawerConfiguration(
            DikcizDrawerConfiguration(openKeyboard = false, showSuggestions = false),
        )
        view.drawerOrganization = organization
        // DW-11 Recent sector has members in the pictures.
        view.lastUsedMsByPackage = mapOf(
            apps[1].packageName to 200L,
            apps[4].packageName to 100L,
        )
        view.setCategorySources(categories, hasContacts = false)
        view.workState = DrawerWorkState(paused = false, hasHomeRole = true)
        view.applyBrowseMode(mode)
        attach(view, widthDp, heightDp)
        view.open(apps)
        view.applyPalette()
        idle()
        attach(view, widthDp, heightDp)
        idle()
        return view
    }

    private fun picture(
        name: String,
        view: DikcizAppDrawerView,
        widthDp: Int = 412,
        heightDp: Int = 915,
        fontScale: Float = 1.0f,
    ) {
        capture(name, view, widthDp, heightDp, fontScale)
        val findings = UiAudit.audit(view)
            .map { it.key() }
            .filterNot { it.startsWith("r7|") && "RecyclerView" in it }
        assertEquals(name, "", findings.joinToString("\n"))
    }

    private fun items(view: DikcizAppDrawerView) =
        (view.recyclerView.adapter as DrawerAdapter).items

    @Test
    fun sectionsExpandedLight() =
        picture("235-drawer-sections-light", drawer())

    @Test
    fun sectionsExpandedDark() =
        picture("236-drawer-sections-dark", drawer(dark = true))

    @Test
    fun collapsedQuickLook() {
        val view = drawer(
            organization = DikcizDrawerOrganization(
                sectionCollapseMode = DrawerSectionCollapseMode.Collapsed,
            ),
        )
        val headers = items(view)
            .filterIsInstance<DrawerItem.CategorySectionHeader>()
        assertTrue(headers.all { it.collapsed })
        assertTrue(headers.first().previewApps.isNotEmpty())
        picture("237-drawer-collapsed-quicklook-light", view)
    }

    @Test
    fun oneRowPeek() {
        val view = drawer(
            organization = DikcizDrawerOrganization(
                sectionCollapseMode = DrawerSectionCollapseMode.OneRow,
            ),
        )
        assertTrue(items(view).any { it is DrawerItem.SectionMoreRow })
        // The Work peek still shows its apps under the pause row.
        val workAt = items(view).indexOfFirst {
            it is DrawerItem.CategorySectionHeader && it.sectionKey == "work"
        }
        assertTrue(
            items(view).drop(workAt).take(4).toString(),
            items(view).drop(workAt + 1).take(3)
                .count { it is DrawerItem.AppEntry } == 2,
        )
        picture("238-drawer-one-row-peek-light", view)
    }

    @Test
    fun categoryItemsGrid() {
        val view = drawer(
            organization = DikcizDrawerOrganization(
                categoryPresentation = DrawerCategoryPresentation.Items,
            ),
        )
        val cards = items(view).filterIsInstance<DrawerItem.CategoryCardEntry>()
        assertEquals(6, cards.size)
        picture("239-drawer-category-items-light", view)
    }

    @Test
    fun categoryItemsDetail() {
        val view = drawer(
            organization = DikcizDrawerOrganization(
                categoryPresentation = DrawerCategoryPresentation.Items,
            ),
        )
        view.openCategoryItem("category.travel")
        idle()
        attach(view, 412, 915)
        idle()
        assertTrue(
            items(view).first() is DrawerItem.CategoryDetailHeader,
        )
        picture("240-drawer-category-detail-light", view)
        // Back returns to the card grid (DW-4 hierarchy).
        assertEquals(DrawerBackAction.CloseCategoryItem, view.handleBackStep())
        assertTrue(
            items(view).all { it is DrawerItem.CategoryCardEntry },
        )
    }

    @Test
    fun activeFilterPill() {
        val view = drawer(mode = DrawerBrowseMode.Alphabetical)
        view.selectFilter(DrawerChip.Category(categories[2]))
        idle()
        attach(view, 412, 915)
        idle()
        assertEquals(setOf("category.finance"), view.filterPillViews.keys)
        picture("241-drawer-filter-pill-light", view)
    }

    @Test
    fun flatAlphabetical() = picture(
        "242-drawer-flat-az-light",
        drawer(mode = DrawerBrowseMode.Alphabetical),
    )

    @Test
    fun largeFont() {
        applyFontScale(1.3f)
        picture(
            "243-drawer-sections-font13-light", drawer(), fontScale = 1.3f,
        )
    }

    @Test
    fun doubleFont() {
        applyFontScale(2.0f)
        picture(
            "244-drawer-items-font20-light",
            drawer(
                organization = DikcizDrawerOrganization(
                    categoryPresentation = DrawerCategoryPresentation.Items,
                ),
            ),
            fontScale = 2.0f,
        )
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun landscapeItems() {
        val view = drawer(
            organization = DikcizDrawerOrganization(
                categoryPresentation = DrawerCategoryPresentation.Items,
            ),
            widthDp = 640,
            heightDp = 320,
        )
        picture(
            "245-drawer-items-landscape-light", view,
            widthDp = 640, heightDp = 320,
        )
    }

    @Test
    fun rightToLeftItems() {
        RuntimeEnvironment.setQualifiers("+ar-ldrtl")
        val view = drawer(
            organization = DikcizDrawerOrganization(
                categoryPresentation = DrawerCategoryPresentation.Items,
            ),
        )
        view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        idle()
        attach(view, 412, 915)
        idle()
        picture("246-drawer-items-rtl-light", view)
    }

    @Test
    fun overflowAndCloseAreTouchTargets() {
        val view = drawer()
        val density = view.resources.displayMetrics.density
        assertTrue(view.overflowButton.width >= 48 * density)
        assertTrue(view.closeButton.width >= 48 * density)
        assertEquals(View.VISIBLE, view.overflowButton.visibility)
        // DW-11 Filter handle: 48dp pill in the thumb zone.
        assertEquals(View.VISIBLE, view.filterHandle.visibility)
        assertTrue(view.filterHandle.height >= 48 * density)
        assertTrue(view.filterHandle.width >= 48 * density)
    }

    // ---- DW-11 gesture filter ----

    private fun touch(
        view: DikcizAppDrawerView,
        action: Int,
        upDp: Float,
        atMs: Long,
    ) {
        val handle = view.filterHandle
        val density = view.resources.displayMetrics.density
        val event = MotionEvent.obtain(
            atMs, atMs, action,
            handle.width / 2f,
            handle.height / 2f - upDp * density,
            0,
        )
        handle.dispatchTouchEvent(event)
        event.recycle()
        idle()
    }

    private fun scrubTo(view: DikcizAppDrawerView, upDp: Float) {
        val now = SystemClock.uptimeMillis()
        touch(view, MotionEvent.ACTION_DOWN, 0f, now)
        touch(view, MotionEvent.ACTION_MOVE, upDp, now + 100)
    }

    @Test
    fun gestureOverlayLight() {
        val view = drawer()
        // Sectors: Finance, Media, Productivity, Travel,
        // Work, Recent, Ungrouped. 60dp selects Media.
        scrubTo(view, 60f)
        assertEquals("category.media", view.activeFilter.key)
        assertEquals(View.VISIBLE, view.gestureOverlay.visibility)
        picture("247-drawer-gesture-overlay-light", view)
        touch(
            view, MotionEvent.ACTION_UP, 60f,
            SystemClock.uptimeMillis() + 500,
        )
    }

    @Test
    fun gestureOverlayDark() {
        val view = drawer(dark = true)
        scrubTo(view, 60f)
        picture("248-drawer-gesture-overlay-dark", view)
        touch(
            view, MotionEvent.ACTION_UP, 60f,
            SystemClock.uptimeMillis() + 500,
        )
    }

    @Test
    fun gestureOverlayRightToLeft() {
        RuntimeEnvironment.setQualifiers("+ar-ldrtl")
        val view = drawer()
        view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        idle()
        attach(view, 412, 915)
        idle()
        scrubTo(view, 60f)
        picture("249-drawer-gesture-overlay-rtl-light", view)
        touch(
            view, MotionEvent.ACTION_UP, 60f,
            SystemClock.uptimeMillis() + 500,
        )
    }

    @Test
    fun gestureOverlayDoubleFont() {
        applyFontScale(2.0f)
        val view = drawer()
        scrubTo(view, 60f)
        picture(
            "250-drawer-gesture-overlay-font20-light", view,
            fontScale = 2.0f,
        )
        touch(
            view, MotionEvent.ACTION_UP, 60f,
            SystemClock.uptimeMillis() + 500,
        )
    }

    @Test
    fun scrubReleaseKeepsFilterAndBackClearsIt() {
        val view = drawer()
        scrubTo(view, 60f)
        assertEquals("category.media", view.activeFilter.key)
        assertEquals(setOf("category.media"), view.filterPillViews.keys)
        touch(
            view, MotionEvent.ACTION_UP, 60f,
            SystemClock.uptimeMillis() + 500,
        )
        assertEquals(View.GONE, view.gestureOverlay.visibility)
        assertEquals("category.media", view.activeFilter.key)
        assertEquals(DrawerBackAction.ClearFilter, view.handleBackStep())
        assertEquals(DrawerChip.All, view.activeFilter)
    }

    @Test
    fun scrubCancelAndBackRestorePriorFilter() {
        val view = drawer()
        view.selectFilter(DrawerChip.Category(categories[2]))
        idle()
        // Anchor is Finance; scrub to Media, then cancel.
        scrubTo(view, 30f)
        assertEquals("category.media", view.activeFilter.key)
        touch(
            view, MotionEvent.ACTION_CANCEL, 30f,
            SystemClock.uptimeMillis() + 500,
        )
        assertEquals("category.finance", view.activeFilter.key)
        // Back mid-scrub restores the same way.
        scrubTo(view, 30f)
        assertEquals(
            DrawerBackAction.DismissGestureFilter, view.handleBackStep(),
        )
        assertEquals("category.finance", view.activeFilter.key)
        assertEquals(View.GONE, view.gestureOverlay.visibility)
    }

    @Test
    fun tapOpensSheetAndHoldDoesNothing() {
        val view = drawer()
        var sheetSectors: List<org.fossify.home.dikciz.drawer.FilterSector>? =
            null
        view.onGestureFilterSheetRequested = { sheetSectors = it }
        val now = SystemClock.uptimeMillis()
        touch(view, MotionEvent.ACTION_DOWN, 0f, now)
        touch(view, MotionEvent.ACTION_UP, 0f, now + 100)
        assertEquals(
            listOf(
                "category.finance", "category.media",
                "category.productivity", "category.travel",
                "work", "recent", "ungrouped",
            ),
            sheetSectors?.map { it.key },
        )
        assertEquals(DrawerChip.All, view.activeFilter)
        sheetSectors = null
        touch(view, MotionEvent.ACTION_DOWN, 0f, now + 1000)
        touch(view, MotionEvent.ACTION_UP, 0f, now + 2000)
        assertEquals(null, sheetSectors)
        assertEquals(DrawerChip.All, view.activeFilter)
    }

    @Test
    fun sheetChoiceAppliesRecentFilter() {
        val view = drawer(mode = DrawerBrowseMode.Alphabetical)
        val recent = view.buildGestureSectors()
            .first { it.key == "recent" }
        view.applyGestureSectorChoice(recent)
        idle()
        assertEquals(DrawerChip.Recent, view.activeFilter)
        val shown = items(view)
            .filterIsInstance<DrawerItem.AppEntry>()
            .map { it.app.label }
        assertEquals(
            listOf(apps[1].label, apps[4].label), shown,
        )
    }

    @Test
    fun jumpModeScrollsWithoutFiltering() {
        val view = drawer(
            organization = DikcizDrawerOrganization(
                gestureFilterMode = DrawerGestureFilterMode.Jump,
            ),
        )
        // Ungrouped is the last sector, past 202dp.
        scrubTo(view, 210f)
        assertEquals(DrawerChip.All, view.activeFilter)
        attach(view, 412, 915)
        idle()
        val layoutManager = view.recyclerView.layoutManager
            as androidx.recyclerview.widget.GridLayoutManager
        // The list nearly fits the stage, so the jump
        // clamps: Ungrouped is on screen, the top is not.
        assertTrue(layoutManager.findFirstVisibleItemPosition() > 0)
        assertTrue(
            layoutManager.findLastVisibleItemPosition() >=
                view.groupedSectionPositions.getValue("ungrouped"),
        )
        touch(
            view, MotionEvent.ACTION_UP, 210f,
            SystemClock.uptimeMillis() + 500,
        )
        assertEquals(DrawerChip.All, view.activeFilter)
    }
}
