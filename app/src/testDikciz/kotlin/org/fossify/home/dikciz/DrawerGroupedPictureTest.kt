package org.fossify.home.dikciz

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import java.time.Duration
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerAdapter
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerLetterBar
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiHomeWallpaper
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

/**
 * NS-3 pictures and on-screen behaviour of the grouped app list.
 * Invented apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
class DrawerGroupedPictureTest : UiStageTest() {

    private val requestedModes = mutableListOf<DrawerBrowseMode>()
    private val foldSaves = mutableListOf<Set<String>>()

    @After
    fun restore() {
        UiHomeScenes.reset()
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

    // Aurora Notes (0) is in two categories.
    private val categories = listOf(
        category("Travel", 1, 13, 18, 0),
        category("Media", 4, 21 - 2, 17),
        category("Finance", 7, 8),
        category("Productivity", 2, 14, 16, 0, 6),
    )

    private fun drawer(
        dark: Boolean = false,
        mode: DrawerBrowseMode = DrawerBrowseMode.Grouped,
        of: List<DrawerCategory> = categories,
        collapsed: Set<String> = emptySet(),
        query: String = "",
        widthDp: Int = 412,
        heightDp: Int = 915,
        suggestions: Boolean = true,
    ): DikcizAppDrawerView {
        UiKitScenes.installPalette(dark = dark)
        val view = DikcizAppDrawerView(context)
        view.iconProvider = { app, _ ->
            UiFixtures.icon(app.packageName.removePrefix("example.invented.app").toInt())
        }
        view.onBrowseModeRequested = { requestedModes += it }
        view.onCollapsedSectionsChanged = { foldSaves += it }
        view.applyDrawerConfiguration(
            DikcizDrawerConfiguration(openKeyboard = false, showSuggestions = suggestions),
        )
        view.primeSuggestionsBeforeOpen(
            (0 until 4).map { index ->
                DikcizSuggestionStripView.Entry(
                    key = "example.invented.app$index/.Main",
                    label = UiFixtures.labels[index],
                    why = "Often",
                    icon = UiFixtures.icon(index),
                    semanticID = "launcher:drawerSuggestion:$index",
                    onSelected = {},
                    onLongPressed = {},
                )
            },
        )
        view.setChipSources(of, hasContacts = false)
        view.workState = DrawerWorkState(paused = false, hasHomeRole = true)
        view.applyBrowseMode(mode)
        view.collapsedSections = collapsed
        attach(view, widthDp, heightDp)
        view.open(apps, initialQuery = query)
        view.applyPalette()
        settle(view, widthDp, heightDp)
        return view
    }

    private fun settle(view: View, widthDp: Int = 412, heightDp: Int = 915) {
        idle()
        attach(view, widthDp, heightDp)
        idle()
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
            // A scrolling list cuts its last row.
            .filterNot { it.startsWith("r7|") && "RecyclerView" in it }
        assertEquals(name, "", findings.joinToString("\n"))
    }

    private fun items(view: DikcizAppDrawerView) =
        (view.recyclerView.adapter as DrawerAdapter).items

    private fun headers(view: DikcizAppDrawerView) =
        items(view).filterIsInstance<DrawerItem.CategorySectionHeader>()

    private fun chip(view: DikcizAppDrawerView, key: String) =
        checkNotNull(view.chipViews[key]) { "no chip $key in ${view.chipViews.keys}" }

    private fun selectedChips(view: DikcizAppDrawerView) =
        view.chipViews.filterValues { it.isSelected }.keys

    private fun chipKeys(view: DikcizAppDrawerView) = view.chipViews
        .filterValues { it.visibility == View.VISIBLE }.keys.toList()

    private fun <T : View> find(root: View, type: Class<T>): T? {
        if (type.isInstance(root)) return type.cast(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                find(root.getChildAt(index), type)?.let { return it }
            }
        }
        return null
    }

    private fun letterBarShown(view: DikcizAppDrawerView) =
        find(view, DrawerLetterBar::class.java)!!.visibility == View.VISIBLE

    private fun header(view: DikcizAppDrawerView, sectionKey: String): View {
        val position = view.groupedSectionPositions.getValue(sectionKey)
        return checkNotNull(view.recyclerView.findViewHolderForAdapterPosition(position)) {
            "header $sectionKey is not on screen"
        }.itemView
    }

    // ---- behaviour -------------------------------------------------

    @Test
    fun groupedShowsSectionsJumpChipsAndNoLetters() {
        val view = drawer()
        assertEquals(
            listOf("Travel", "Media", "Finance", "Productivity", "Work", "Ungrouped"),
            headers(view).map { it.title },
        )
        assertFalse(letterBarShown(view))
        assertEquals(
            listOf(
                "grouped", "work", "category.travel", "category.media", "category.finance",
                "category.productivity", "ungrouped", "scopes", "new",
            ),
            chipKeys(view),
        )
        assertEquals(setOf("grouped", "category.travel"), selectedChips(view))
        assertEquals(4, (view.recyclerView.layoutManager as GridLayoutManager).spanCount)
    }

    @Test
    fun aSectionChipJumpsAndStaysLitUntilTheListMoves() {
        val view = drawer()
        chip(view, "ungrouped").performClick()
        settle(view)
        assertEquals("ungrouped", view.activeSection)
        assertEquals(setOf("grouped", "ungrouped"), selectedChips(view))
        assertTrue("jumping never filters", view.selectedChip == DrawerChip.All)
        header(view, "ungrouped")

        // The finger takes over: the light follows the top of the list.
        view.recyclerView.scrollBy(0, -100_000)
        settle(view)
        chip(view, "category.media").performClick()
        settle(view)
        assertEquals(setOf("grouped", "category.media"), selectedChips(view))
    }

    @Test
    fun aHeaderFoldsItsSectionAndSaysSo() {
        val view = drawer()
        val travel = header(view, "category.travel")
        assertTrue(ViewCompat.isAccessibilityHeading(travel))
        assertEquals("Travel", travel.contentDescription)
        assertEquals("Expanded, 4 apps", ViewCompat.getStateDescription(travel))
        assertTrue(travel.isLongClickable)
        assertTrue(travel.height >= travel.resources.displayMetrics.density * 48)
        val before = items(view).size

        travel.performClick()
        settle(view)
        assertEquals(before - 4, items(view).size)
        assertEquals(listOf(setOf("category.travel")), foldSaves)
        assertEquals(
            "Collapsed, 4 apps",
            ViewCompat.getStateDescription(header(view, "category.travel")),
        )

        header(view, "category.travel").performClick()
        settle(view)
        assertEquals(before, items(view).size)
        assertEquals(emptySet<String>(), foldSaves.last())
    }

    @Test
    fun workAndUngroupedHeadersHaveNoCategoryMenu() {
        val view = drawer(collapsed = categories.mapTo(mutableSetOf()) { "category.${it.id}" })
        var held: DrawerCategory? = null
        view.onCategoryHold = { category, _ -> held = category }
        assertFalse(header(view, "work").isLongClickable)
        assertFalse(header(view, "ungrouped").isLongClickable)
        header(view, "category.media").performLongClick()
        assertEquals("media", held?.id)
    }

    @Test
    fun typingSearchesFlatAndClearingReturnsToSections() {
        val view = drawer()
        view.searchInput.setText("a")
        settle(view)
        assertTrue(headers(view).isEmpty())
        assertTrue(view.groupedSectionPositions.isEmpty())
        // While searching a category chip filters, as it does in A–Z.
        chip(view, "category.travel").performClick()
        settle(view)
        assertEquals("category.travel", view.selectedChip.key)

        view.clearSearch()
        settle(view)
        assertTrue("a filter chip stays a filter", headers(view).isEmpty())
        assertEquals(View.VISIBLE, chip(view, "all").visibility)
        chip(view, "category.media").performClick()
        settle(view)
        assertEquals(DrawerChip.All, view.selectedChip)
        assertEquals("category.media", view.activeSection)
        assertEquals(6, headers(view).size)
        assertEquals(View.GONE, chip(view, "all").visibility)
    }

    @Test
    fun theGroupedChipAsksForTheOtherModeAndAlphabeticalIsUnchanged() {
        val view = drawer(mode = DrawerBrowseMode.Alphabetical)
        assertTrue(headers(view).isEmpty())
        assertTrue(letterBarShown(view))
        assertEquals(listOf("grouped", "all", "scopes", "work"), chipKeys(view).take(4))
        assertEquals(setOf("all"), selectedChips(view))

        chip(view, "grouped").performClick()
        assertEquals(listOf(DrawerBrowseMode.Grouped), requestedModes)
        view.selectChip(DrawerChip.Category(categories[0]))
        view.applyBrowseMode(DrawerBrowseMode.Grouped)
        settle(view)
        assertEquals("grouping leaves the filter", DrawerChip.All, view.selectedChip)
        assertEquals(6, headers(view).size)

        chip(view, "grouped").performClick()
        assertEquals(DrawerBrowseMode.Alphabetical, requestedModes.last())
        view.applyBrowseMode(DrawerBrowseMode.Alphabetical)
        settle(view)
        assertTrue(headers(view).isEmpty())
        assertTrue(letterBarShown(view))
    }

    @Test
    fun belowTwoCategoriesTheListStaysAlphabeticalWithoutASwitch() {
        val view = drawer(of = categories.take(1))
        assertTrue(headers(view).isEmpty())
        assertTrue(letterBarShown(view))
        assertFalse("grouped" in view.chipViews)

        // A second category appears while the list is open, then goes again.
        view.setChipSources(categories.take(2), hasContacts = false)
        settle(view)
        assertEquals(4, headers(view).size)
        view.setChipSources(categories.take(1), hasContacts = false)
        settle(view)
        assertTrue(headers(view).isEmpty())
        assertTrue(letterBarShown(view))
    }

    @Test
    fun aMembershipChangeRedrawsTheOpenSections() {
        val view = drawer()
        view.setChipSources(categories.take(2) + category("Finance", 7, 8, 9, 10), false)
        settle(view)
        assertEquals(
            4,
            headers(view).single { it.title == "Finance" }.count,
        )
    }

    // ---- the real Home ---------------------------------------------

    @Test
    fun theChipSavesTheChoiceAndAnOldConfigOpensAlphabetical() {
        ShadowEnvironment.addExternalDir("shared")
        lateinit var activity: DikcizHomeActivity
        UiHomeScenes.build(context, UiHomeScene(after = { activity = it }))
        // Saved to disk the way 0.115.0 left it: categories, no organisation.
        assertTrue(
            activity.updateConfiguration { configuration ->
                configuration.copy(
                    categoryOrganization = DikcizCategoryOrganization(),
                    categories = DikcizCategoriesConfiguration(
                        categories = listOf(
                            DikcizAppCategory("travel", "Travel", (0 until 4).map(::full)),
                            DikcizAppCategory("media", "Media", (4 until 8).map(::full)),
                        ),
                        materialized = true,
                    ),
                )
            },
        )
        idle()
        activity.openAppDrawer("test")
        idle()
        val drawer = activity.appDrawer
        assertEquals(DrawerBrowseMode.Alphabetical, drawer.browseMode)
        assertTrue(headers(drawer).isEmpty())
        val order = items(drawer).filterIsInstance<DrawerItem.AppEntry>().map { it.app.label }

        chip(drawer, "grouped").performClick()
        idle()
        assertEquals(
            DrawerBrowseMode.Grouped,
            activity.homeConfiguration?.categoryOrganization?.drawerBrowseMode,
        )
        assertEquals(DrawerBrowseMode.Grouped, drawer.browseMode)
        assertEquals(listOf("Travel", "Media"), headers(drawer).map { it.title }.take(2))

        chip(drawer, "grouped").performClick()
        idle()
        assertEquals(
            DrawerBrowseMode.Alphabetical,
            activity.homeConfiguration?.categoryOrganization?.drawerBrowseMode,
        )
        assertEquals(
            order,
            items(drawer).filterIsInstance<DrawerItem.AppEntry>().map { it.app.label },
        )
    }

    private fun full(index: Int) = UiHomeScenes.component(index)

    // ---- pictures --------------------------------------------------

    @Test
    fun defaultOffHasNoSuggestedRow() {
        // DW-3 explicit default-OFF golden: entries exist, config OFF.
        val view = drawer(suggestions = false)
        assertTrue(
            items(view).none { it is DrawerItem.SuggestionsStripRow },
        )
        assertFalse(view.suggestionsVisible)
        picture("226-drawer-default-off-light", view)
    }

    @Test
    fun optedInSuggestedIsTheScrollableFirstRow() {
        val view = drawer()
        assertTrue(items(view).first() is DrawerItem.SuggestionsStripRow)
        assertTrue(view.suggestionsVisible)
        // Grouped headers shift by the one row, never collide with it.
        assertEquals(1, view.groupedSectionPositions.values.min())
    }

    @Test
    fun light() = picture("212-drawer-grouped-light", drawer())

    @Test
    fun dark() = picture("213-drawer-grouped-dark", drawer(dark = true))

    @Test
    fun oneSectionFolded() {
        val view = drawer(collapsed = setOf("category.media"))
        picture("214-drawer-grouped-folded-light", view)
    }

    @Test
    fun jumpedToWorkAndUngrouped() {
        val view = drawer()
        chip(view, "work").performClick()
        settle(view)
        picture("215-drawer-grouped-work-ungrouped-light", view)
    }

    @Test
    fun largeFont() {
        applyFontScale(1.3f)
        picture("216-drawer-grouped-font13-light", drawer(), fontScale = 1.3f)
    }

    @Test
    fun doubleFontIsAListUnderTheSameHeaders() {
        applyFontScale(2.0f)
        val view = drawer()
        assertTrue(items(view).filterIsInstance<DrawerItem.AppEntry>().none { it.grid })
        assertEquals("Travel", headers(view).first().title)
        picture("217-drawer-grouped-font20-light", view, fontScale = 2.0f)
    }

    @Test
    fun rightToLeft() {
        // The real Home: only a whole window resolves the direction.
        RuntimeEnvironment.setQualifiers("+ar-ldrtl")
        ShadowEnvironment.addExternalDir("shared")
        lateinit var activity: DikcizHomeActivity
        val home = UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = UiMode.Light,
                wallpaper = UiHomeWallpaper.Pale,
                configure = { configuration ->
                    configuration.copy(
                        categories = DikcizCategoriesConfiguration(
                            categories = listOf(
                                DikcizAppCategory("travel", "Travel", (0 until 4).map(::full)),
                                DikcizAppCategory("media", "Media", (4 until 9).map(::full)),
                            ),
                            materialized = true,
                        ),
                    )
                },
                after = {
                    activity = it
                    idle()
                    it.openAppDrawer("test")
                    idle()
                },
            ),
        )
        // Read before the capture: it moves the view to another window.
        val drawer = activity.appDrawer
        assertEquals(listOf("Travel", "Media"), headers(drawer).map { it.title }.take(2))
        val travel = header(drawer, "category.travel") as ViewGroup
        assertEquals(View.LAYOUT_DIRECTION_RTL, travel.layoutDirection)
        val words = travel.getChildAt(0) as ViewGroup
        val chevron = travel.getChildAt(travel.childCount - 1)
        assertTrue("chevron leads", chevron.right <= words.left)
        val title = words.getChildAt(0)
        val count = words.getChildAt(1)
        assertTrue("count after the title", count.width > 0 && count.right <= title.left)
        val findings = UiAudit.audit(home)
            .map { it.key() }
            .filterNot { it.startsWith("r7|") && "RecyclerView" in it }
        assertEquals("", findings.joinToString("\n"))
        capture("218-drawer-grouped-rtl-light", home)
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun landscape() {
        // Without the Suggested band, which fills this height in either mode.
        val view = drawer(widthDp = 640, heightDp = 320, suggestions = false)
        assertTrue(view.recyclerView.height > 0)
        assertEquals("Travel", headers(view).first().title)
        picture("219-drawer-grouped-landscape-light", view, widthDp = 640, heightDp = 320)
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-xhdpi")
    fun landscapeWithSuggestionsLeavesNoListInEitherMode() {
        val grouped = drawer(widthDp = 640, heightDp = 320)
        val alphabetical = drawer(
            mode = DrawerBrowseMode.Alphabetical,
            widthDp = 640,
            heightDp = 320,
        )
        println(
            "NS-3 landscape list px with Suggested: grouped ${grouped.recyclerView.height}, " +
                "A-Z ${alphabetical.recyclerView.height}",
        )
        assertEquals(alphabetical.recyclerView.height, grouped.recyclerView.height)
    }

    @Test
    fun searchStaysFlat() {
        val view = drawer(query = "no")
        assertTrue(headers(view).isEmpty())
        picture("220-drawer-grouped-search-light", view)
    }

    @Test
    fun everyLabelOnScreenIsWhole() {
        applyFontScale(1.3f)
        val view = drawer()
        for (index in 0 until view.recyclerView.childCount) {
            val row = view.recyclerView.getChildAt(index)
            textViews(row).forEach { text ->
                val layout = text.layout ?: return@forEach
                assertTrue(
                    "${text.text} is clipped",
                    layout.height <= text.height - text.compoundPaddingTop -
                        text.compoundPaddingBottom,
                )
            }
        }
    }

    private fun textViews(root: View): List<TextView> = when {
        root is TextView -> listOf(root)
        root is ViewGroup -> (0 until root.childCount).flatMap { textViews(root.getChildAt(it)) }
        else -> emptyList()
    }
}
