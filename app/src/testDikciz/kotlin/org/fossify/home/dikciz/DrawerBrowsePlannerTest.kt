package org.fossify.home.dikciz

import android.content.ComponentName
import java.util.Locale
import org.fossify.home.dikciz.drawer.DrawerAlphabet
import org.fossify.home.dikciz.drawer.DrawerBrowsePlanner
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.drawer.DrawerCollapseStore
import org.fossify.home.dikciz.drawer.DrawerGroupedPlan
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerMarkNavigation
import org.fossify.home.dikciz.drawer.DrawerSearchInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** NS-3: the grouped browse plan, its fold store and keyboard walk. */
@RunWith(RobolectricTestRunner::class)
class DrawerBrowsePlannerTest {

    private fun app(label: String, serial: Long = AppTargetKey.PERSONAL_USER_SERIAL) =
        "example.invented.${label.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")}".let { pkg ->
            DikcizLaunchableApp(
                label = label,
                component = ComponentName(pkg, "$pkg.Main"),
                packageName = pkg,
                componentString = "$pkg/$pkg.Main",
                userSerialNumber = serial,
            )
        }

    private val atlas = app("Atlas")
    private val bistro = app("Bistro")
    private val cobalt = app("Cobalt")
    private val delta = app("Delta")
    private val ember = app("Ember")
    private val fable = app("Fable")
    private val workMail = app("Mail", serial = 10L)
    private val workNotes = app("Notes", serial = 10L)

    private val apps = listOf(fable, workNotes, delta, atlas, workMail, ember, cobalt, bistro)

    private fun category(title: String, vararg members: DikcizLaunchableApp) = DrawerCategory(
        id = title.lowercase(Locale.ROOT),
        title = title,
        memberKeys = members.mapTo(mutableSetOf()) { it.serializedTargetKey },
    )

    // Configured order is deliberately not alphabetical.
    private val categories = listOf(
        category("Travel", delta, atlas, workMail),
        category("Empty"),
        category("Media", ember, atlas),
    )

    private fun build(
        collapsed: Set<String> = emptySet(),
        isGrid: Boolean = true,
        pause: DrawerItem.WorkPauseRow? = null,
    ): DrawerGroupedPlan = DrawerBrowsePlanner.build(
        applications = apps,
        categories = categories,
        isGrid = isGrid,
        locale = Locale.US,
        inputs = DrawerSearchInputs(),
        collapsed = collapsed,
        workPauseRow = pause,
    )

    /** "# key" for headers, the label for apps, "pause" for the switch. */
    private fun rows(plan: DrawerGroupedPlan): List<String> = plan.items.map { item ->
        when (item) {
            is DrawerItem.CategorySectionHeader -> "# ${item.sectionKey}"
            is DrawerItem.AppEntry -> item.app.label
            is DrawerItem.WorkPauseRow -> "pause"
            is DrawerItem.SectionMoreRow -> "+${item.moreCount}"
            is DrawerItem.CategoryCardEntry -> "card ${item.sectionKey}"
            is DrawerItem.CategoryDetailHeader -> "< ${item.sectionKey}"
            else -> error("unexpected $item")
        }
    }

    @Test
    fun groupsOnlyWithTwoListedCategoriesNoFilterAndNoQuery() {
        fun grouped(
            mode: DrawerBrowseMode = DrawerBrowseMode.Grouped,
            of: List<DrawerCategory> = categories,
            chip: DrawerChip = DrawerChip.All,
            query: String = "",
        ) = DrawerBrowsePlanner.isGrouped(mode, apps, of, chip, query)

        assertTrue(grouped())
        assertFalse(grouped(mode = DrawerBrowseMode.Alphabetical))
        assertFalse(grouped(chip = DrawerChip.Work))
        assertFalse(grouped(query = "a"))
        // One category with apps, however many are configured.
        val uninstalled = category("Gone", app("Uninstalled"))
        assertFalse(grouped(of = listOf(categories[0], category("Empty"), uninstalled)))
        assertTrue(grouped(of = listOf(categories[0], categories[2])))
    }

    @Test
    fun sectionsFollowConfiguredOrderThenWorkThenUngrouped() {
        val plan = build()
        assertEquals(
            listOf(
                "# category.travel", "Atlas", "Delta", "Mail",
                "# category.media", "Atlas", "Ember",
                "# work", "Notes",
                "# ungrouped", "Bistro", "Cobalt", "Fable",
            ),
            rows(plan),
        )
        assertEquals(
            listOf("category.travel", "category.media", "work", "ungrouped"),
            plan.sectionPositions.keys.toList(),
        )
        plan.sectionPositions.forEach { (key, position) ->
            assertEquals(key, (plan.items[position] as DrawerItem.CategorySectionHeader).sectionKey)
        }
        assertEquals(
            plan.sectionPositions.keys,
            DrawerBrowsePlanner.sectionKeys(apps, categories, hasWorkRow = false),
        )
        val headers = plan.items.filterIsInstance<DrawerItem.CategorySectionHeader>()
        assertEquals(listOf(3, 2, 1, 3), headers.map { it.count })
        assertEquals(listOf("travel", "media", null, null), headers.map { it.categoryId })
    }

    @Test
    fun appsKeepTheAlphabeticalOrderInsideASection() {
        val order = DrawerAlphabet.buildSections(apps, Locale.US).flatMap { it.apps }
        val travel = rows(build()).drop(1).take(3)
        assertEquals(order.map { it.label }.filter { it in travel }, travel)
    }

    @Test
    fun anAppInTwoCategoriesHasTwoStableIds() {
        val plan = build()
        val ids = plan.items.map { it.stableId }
        assertEquals("ids collide: $ids", ids.size, ids.toSet().size)
        assertEquals(
            2,
            plan.items.filterIsInstance<DrawerItem.AppEntry>().count { it.app == atlas },
        )
        assertEquals("ids must not depend on the run", ids, build().items.map { it.stableId })
        // The two rows of one app do not sound alike.
        val spoken = plan.items.filterIsInstance<DrawerItem.AppEntry>()
        assertEquals(
            listOf("Atlas, Category: Travel", "Atlas, Category: Media"),
            spoken.filter { it.app == atlas }.map { it.contentDescription },
        )
        assertEquals("Delta", spoken.single { it.app == delta }.contentDescription)
    }

    @Test
    fun foldingKeepsTheHeaderAndItsCount() {
        val plan = build(collapsed = setOf("category.travel", "work"), pause = pause())
        assertEquals(
            listOf(
                "# category.travel",
                "# category.media", "Atlas", "Ember",
                "# work",
                "# ungrouped", "Bistro", "Cobalt", "Fable",
            ),
            rows(plan),
        )
        val travel = plan.items.first() as DrawerItem.CategorySectionHeader
        assertTrue(travel.collapsed)
        assertEquals(3, travel.count)
    }

    @Test
    fun theWorkSectionLeadsWithThePauseSwitch() {
        assertEquals(
            listOf("# work", "pause", "Notes"),
            rows(build(pause = pause())).dropWhile { it != "# work" }.take(3),
        )
        // Every work app filed away: the switch still has a home.
        val filed = listOf(categories[0], category("Media", ember, workNotes))
        val plan = DrawerBrowsePlanner.build(
            apps, filed, true, Locale.US, DrawerSearchInputs(), workPauseRow = pause(),
        )
        assertTrue("work" in plan.sectionPositions)
        assertTrue("work" in DrawerBrowsePlanner.sectionKeys(apps, filed, hasWorkRow = true))
        assertFalse("work" in DrawerBrowsePlanner.sectionKeys(apps, filed, hasWorkRow = false))
    }

    @Test
    fun listRowsSayWorkButNeverRepeatTheSectionName() {
        val entries = build(isGrid = false).items.filterIsInstance<DrawerItem.AppEntry>()
        assertTrue(entries.none { it.grid })
        val mail = entries.single { it.app == workMail }
        assertEquals("Work", mail.subtitle)
        assertEquals("Mail, Work", mail.contentDescription)
        assertNull(entries.first { it.app == delta }.subtitle)
    }

    @Test
    fun aPositionBelongsToTheSectionAboveIt() {
        val positions = build().sectionPositions
        assertEquals("category.travel", DrawerBrowsePlanner.sectionAt(positions, -1))
        assertEquals("category.travel", DrawerBrowsePlanner.sectionAt(positions, 3))
        assertEquals("category.media", DrawerBrowsePlanner.sectionAt(positions, 4))
        assertEquals("ungrouped", DrawerBrowsePlanner.sectionAt(positions, 99))
        assertNull(DrawerBrowsePlanner.sectionAt(emptyMap(), 0))
    }

    @Test
    fun arrowsWalkUnevenRowsAndStepOverHeaders() {
        val plan = build()
        val columns = 2
        fun label(position: Int) = (plan.items[position] as DrawerItem.AppEntry).app.label
        fun move(from: Int, move: DrawerMarkNavigation.Move) =
            DrawerMarkNavigation.target(plan.items, columns, from, move)

        // Travel is [Atlas Delta] [Mail]; Media is [Atlas Ember].
        val first = move(-1, DrawerMarkNavigation.Move.Down)
        assertEquals("Atlas", label(first))
        val second = move(first, DrawerMarkNavigation.Move.Down)
        assertEquals("Mail", label(second))
        val third = move(second, DrawerMarkNavigation.Move.Down)
        assertEquals(plan.sectionPositions.getValue("category.media") + 1, third)
        val across = move(move(first, DrawerMarkNavigation.Move.Next), DrawerMarkNavigation.Move.Next)
        assertEquals("Mail", label(across))
        assertEquals(second, move(third, DrawerMarkNavigation.Move.Up))
    }

    @Test
    fun theFoldStoreIsBoundedAndSurvivesJunk() {
        val context = RuntimeEnvironment.getApplication()
        val store = DrawerCollapseStore(context)
        assertEquals(emptySet<String>(), store.load())
        store.save(setOf("category.travel", "work"))
        assertEquals(setOf("category.travel", "work"), DrawerCollapseStore(context).load())

        val many = (0 until 100).map { "category.c$it" }.toCollection(linkedSetOf())
        store.save(many)
        val kept = store.load()
        assertEquals(DrawerCollapseStore.MAXIMUM_SECTIONS, kept.size)
        assertEquals("the oldest folds go first", many.drop(36).toSet(), kept)

        context.getSharedPreferences(DrawerCollapseStore.PREFERENCES, 0).edit()
            .putString("collapsedSections", "{not json").commit()
        // DW-12: a live store reads RAM; junk in the file
        // is what the next process (fresh store) survives.
        assertEquals(kept, store.load())
        assertEquals(emptySet<String>(), DrawerCollapseStore(context).load())
    }

    @Test
    fun fiveHundredAppsPlanQuickly() {
        val many = (0 until 500).map { app("App ${'A' + it % 26} $it") }
        val eighteen = (0 until 18).map { index ->
            category("C$index", *many.drop(index * 20).take(40).toTypedArray())
        }
        fun planOnce(): Long {
            val start = System.nanoTime()
            val plan = DrawerBrowsePlanner.build(
                many, eighteen, true, Locale.US, DrawerSearchInputs(),
            )
            assertTrue(plan.items.size > many.size)
            return System.nanoTime() - start
        }
        fun alphabeticalOnce(): Long {
            val start = System.nanoTime()
            assertTrue(DrawerAlphabet.buildSections(many, Locale.US).isNotEmpty())
            return System.nanoTime() - start
        }
        // The floor of several warmed runs: scheduling noise is not cost.
        repeat(WARMUP_RUNS) {
            planOnce()
            alphabeticalOnce()
        }
        val grouped = (0 until TIMED_RUNS).minOf { planOnce() } / NANOS_PER_MILLI
        val alphabetical = (0 until TIMED_RUNS).minOf { alphabeticalOnce() } / NANOS_PER_MILLI
        println("NS-3 plan 500 apps: grouped ${grouped}ms, A-Z collation alone ${alphabetical}ms")
        // Sections add little on top of the collation A–Z already pays.
        assertTrue("grouped ${grouped}ms", grouped < GROUPED_BUDGET_MS)
    }

    @Test
    fun collapsedModeFoldsAllButTheExpandedAndPreviewsTheHead() {
        val plan = DrawerBrowsePlanner.build(
            apps, categories, true, Locale.US, DrawerSearchInputs(),
            collapseMode = DrawerSectionCollapseMode.Collapsed,
            expanded = setOf("category.media"),
        )
        assertEquals(
            listOf(
                "# category.travel",
                "# category.media", "Atlas", "Ember",
                "# work",
                "# ungrouped",
            ),
            rows(plan),
        )
        val travel = plan.items.first() as DrawerItem.CategorySectionHeader
        assertTrue(travel.collapsed)
        // Quick-look preview: the section's sorted head, capped.
        assertEquals(
            listOf("Atlas", "Delta", "Mail"),
            travel.previewApps.map { it.label },
        )
        val media = plan.items[1] as DrawerItem.CategorySectionHeader
        assertTrue("expanded headers carry no preview", media.previewApps.isEmpty())
    }

    @Test
    fun dontLearnAppsNeverReachPreviews() {
        // B3 (I-11): excluded copies stay normal rows but
        // never preview icons or spoken card labels.
        val excluded = setOf(atlas.serializedTargetKey)
        val folded = DrawerBrowsePlanner.build(
            apps, categories, true, Locale.US,
            DrawerSearchInputs(),
            collapseMode = DrawerSectionCollapseMode.Collapsed,
            previewExcludedKeys = excluded,
        )
        val travel = folded.items.first()
            as DrawerItem.CategorySectionHeader
        assertEquals(
            listOf("Delta", "Mail"),
            travel.previewApps.map { it.label },
        )
        val grid = DrawerBrowsePlanner.buildCategoryItems(
            apps, categories, true, Locale.US,
            DrawerSearchInputs(),
            previewExcludedKeys = excluded,
        )
        val card = grid.items.first()
            as DrawerItem.CategoryCardEntry
        assertTrue(card.previewApps.none { it.label == "Atlas" })
        assertTrue("Atlas" !in card.contentDescription)
    }

    @Test
    fun oneRowModePeeksOneRowAndCountsTheRest() {
        val plan = DrawerBrowsePlanner.build(
            apps, categories, true, Locale.US, DrawerSearchInputs(),
            collapseMode = DrawerSectionCollapseMode.OneRow,
            expanded = setOf("category.media"),
            columns = 2,
        )
        assertEquals(
            listOf(
                "# category.travel", "Atlas", "Delta", "+1",
                "# category.media", "Atlas", "Ember",
                "# work", "Notes",
                "# ungrouped", "Bistro", "Cobalt", "+1",
            ),
            rows(plan),
        )
        val travel = plan.items.first() as DrawerItem.CategorySectionHeader
        assertEquals(1, travel.peekMoreCount)
        assertEquals(
            listOf("Atlas", "Delta", "Mail"),
            travel.previewApps.map { it.label },
        )
    }

    @Test
    fun categoryItemsGridThenInlineDetail() {
        val grid = DrawerBrowsePlanner.buildCategoryItems(
            apps, categories, true, Locale.US, DrawerSearchInputs(),
            workPauseRow = pause(),
        )
        assertEquals(
            listOf(
                "card category.travel", "card category.media",
                "card work", "card ungrouped",
            ),
            rows(grid),
        )
        val travel = grid.items.first() as DrawerItem.CategoryCardEntry
        assertEquals(3, travel.count)
        assertEquals("travel", travel.categoryId)
        assertEquals(
            listOf("Atlas", "Delta", "Mail"),
            travel.previewApps.map { it.label },
        )
        assertTrue(travel.contentDescription.contains("Travel"))
        assertTrue(travel.actionable)

        val detail = DrawerBrowsePlanner.buildCategoryItems(
            apps, categories, true, Locale.US, DrawerSearchInputs(),
            workPauseRow = pause(),
            openedSectionKey = "work",
        )
        assertEquals(listOf("< work", "pause", "Notes"), rows(detail))

        // A vanished opened category falls back to the grid.
        val vanished = DrawerBrowsePlanner.buildCategoryItems(
            apps, categories, true, Locale.US, DrawerSearchInputs(),
            openedSectionKey = "category.gone",
        )
        assertTrue(vanished.items.all { it is DrawerItem.CategoryCardEntry })
    }

    private fun pause() = DrawerItem.WorkPauseRow(paused = false, hasHomeRole = true)

    private companion object {
        const val WARMUP_RUNS = 20
        const val TIMED_RUNS = 15
        const val NANOS_PER_MILLI = 1_000_000.0
        const val GROUPED_BUDGET_MS = 5.0
    }
}
