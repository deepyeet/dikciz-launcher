package org.fossify.home.dikciz

import android.content.ComponentName
import java.util.Locale
import org.fossify.home.dikciz.drawer.DrawerBrowsePlanner
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerSearchInputs
import org.fossify.home.dikciz.drawer.DrawerSort
import org.fossify.home.dikciz.drawer.DrawerSortInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * DW-9: within-category sorting and category ordering.
 * Existing installs (absent organisation) keep A-Z inside
 * sections and the configured category order; fresh
 * installs opt into smart + smart explicitly. Invented
 * apps only.
 */
@RunWith(RobolectricTestRunner::class)
class DrawerSortTest {

    private fun app(
        label: String,
        serial: Long = AppTargetKey.PERSONAL_USER_SERIAL,
    ): DikcizLaunchableApp {
        val pkg = "example.invented." +
            label.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        return DikcizLaunchableApp(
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
    private val apps = listOf(delta, atlas, ember, bistro, cobalt)

    private fun labels(sorted: List<DikcizLaunchableApp>) =
        sorted.map { it.label }

    private fun sort(
        mode: DrawerAppSortMode,
        inputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
        of: List<DikcizLaunchableApp> = apps,
    ) = labels(DrawerSort.sortApps(of, mode, inputs, Locale.US))

    @Test
    fun alphabeticalIsTheExistingOrder() {
        assertEquals(
            listOf("Atlas", "Bistro", "Cobalt", "Delta", "Ember"),
            sort(DrawerAppSortMode.Alphabetical),
        )
        // Symbols first, as the letter sections already did.
        val numbered = app("3D Viewer")
        assertEquals(
            listOf("3D Viewer", "Atlas"),
            sort(
                DrawerAppSortMode.Alphabetical,
                of = listOf(atlas, numbered),
            ),
        )
    }

    @Test
    fun smartColdStartFallsBackToAlphabetical() {
        assertEquals(
            sort(DrawerAppSortMode.Alphabetical),
            sort(DrawerAppSortMode.Smart),
        )
    }

    @Test
    fun smartIsPinsThenFrecencyWithPredictiveLift() {
        val inputs = DrawerSortInputs(
            frecencyScores = mapOf(
                atlas.packageName to 10.0,
                bistro.packageName to 10.0,
                cobalt.packageName to 4.0,
                delta.packageName to 1.0,
                ember.packageName to 0.0,
            ),
            frecencyPins = mapOf(delta.packageName to 0),
            // Bistro's context doubles it: 10*(1+0.35) beats
            // Atlas's plain 10. Cobalt's graph lift:
            // 4*(1+0.40*0.5)=4.8. Ember is new: 0.25*2=0.5.
            contextByPackage = mapOf(bistro.packageName to 2.0),
            graphByKey = mapOf(cobalt.serializedTargetKey to 0.5),
            newInstallDecayByPackage = mapOf(ember.packageName to 2.0),
        )
        assertEquals(
            listOf("Delta", "Bistro", "Atlas", "Cobalt", "Ember"),
            sort(DrawerAppSortMode.Smart, inputs),
        )
        assertEquals(
            13.5, DrawerSort.smartScore(bistro, inputs), 0.001,
        )
        assertEquals(
            3.5, DrawerSort.predictiveLift(bistro, inputs), 0.001,
        )
    }

    @Test
    fun recentAndInstalledPutUnknownLast() {
        val recent = DrawerSortInputs(
            lastUsedMsByPackage = mapOf(
                cobalt.packageName to 300L,
                atlas.packageName to 100L,
            ),
        )
        assertEquals(
            listOf("Cobalt", "Atlas", "Bistro", "Delta", "Ember"),
            sort(DrawerAppSortMode.Recent, recent),
        )
        val installed = DrawerSortInputs(
            firstInstallMsByPackage = mapOf(
                ember.packageName to 900L,
                bistro.packageName to 500L,
                atlas.packageName to 500L,
            ),
        )
        // Equal install times tie-break A-Z.
        assertEquals(
            listOf("Ember", "Atlas", "Bistro", "Cobalt", "Delta"),
            sort(DrawerAppSortMode.Installed, installed),
        )
    }

    @Test
    fun workCopyStaysDistinctWithItsOwnGraphLift() {
        val workAtlas = app("Atlas", serial = 10L)
        val inputs = DrawerSortInputs(
            frecencyScores = mapOf(
                atlas.packageName to 5.0,
                bistro.packageName to 6.0,
            ),
            graphByKey = mapOf(
                workAtlas.serializedTargetKey to 1.0,
            ),
        )
        val sorted = DrawerSort.sortApps(
            listOf(atlas, bistro, workAtlas),
            DrawerAppSortMode.Smart,
            inputs,
            Locale.US,
        )
        // Work Atlas: 5*1.4=7, Bistro 6, personal Atlas 5.
        assertEquals(
            listOf(
                workAtlas.serializedTargetKey,
                bistro.serializedTargetKey,
                atlas.serializedTargetKey,
            ),
            sorted.map { it.serializedTargetKey },
        )
    }

    private fun category(
        title: String,
        vararg members: DikcizLaunchableApp,
    ) = DrawerCategory(
        id = title.lowercase(Locale.ROOT),
        title = title,
        memberKeys = members.mapTo(mutableSetOf()) {
            it.serializedTargetKey
        },
    )

    private val travel = category("Travel", delta, atlas)
    private val media = category("Media", ember, bistro, cobalt)
    private val finance = category("Finance", atlas)
    private val categories = listOf(travel, media, finance)
    private val members = mapOf(
        travel.id to listOf(delta, atlas),
        media.id to listOf(ember, bistro, cobalt),
        finance.id to listOf(atlas),
    )

    private fun order(
        mode: DrawerCategoryOrderMode,
        inputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
    ) = DrawerSort.sortCategories(
        categories, members, mode, inputs, Locale.US,
    ).map { it.title }

    @Test
    fun categoryOrders() {
        assertEquals(
            listOf("Travel", "Media", "Finance"),
            order(DrawerCategoryOrderMode.Custom),
        )
        assertEquals(
            listOf("Finance", "Media", "Travel"),
            order(DrawerCategoryOrderMode.Alphabetical),
        )
        assertEquals(
            listOf("Media", "Travel", "Finance"),
            order(DrawerCategoryOrderMode.Count),
        )
        // Cold smart: no scores, title tiebreak.
        assertEquals(
            listOf("Finance", "Media", "Travel"),
            order(DrawerCategoryOrderMode.Smart),
        )
    }

    @Test
    fun smartCategoryOrderIsTopThreePlusHalfLift() {
        val inputs = DrawerSortInputs(
            frecencyScores = mapOf(
                atlas.packageName to 8.0,
                delta.packageName to 1.0,
                ember.packageName to 3.0,
                bistro.packageName to 3.0,
                cobalt.packageName to 3.0,
            ),
            // Delta lift: 1*0.35*(3-1)=0.7, half is 0.35.
            // Travel: 8+1+0.35=9.35, Media: 3+3+3=9,
            // Finance: 8. The lift is what puts Travel first.
            contextByPackage = mapOf(delta.packageName to 3.0),
        )
        assertEquals(
            listOf("Travel", "Media", "Finance"),
            order(DrawerCategoryOrderMode.Smart, inputs),
        )
    }

    @Test
    fun absentOrganisationKeepsExistingInstallOrder() {
        // The I-5 defaults, end to end through the planner.
        val organization = DikcizDrawerOrganization()
        assertEquals(
            DrawerAppSortMode.Alphabetical,
            organization.effectiveWithinCategorySort,
        )
        assertEquals(
            DrawerCategoryOrderMode.Custom,
            organization.effectiveCategoryOrder,
        )
        val plan = DrawerBrowsePlanner.build(
            applications = apps,
            categories = categories,
            isGrid = true,
            locale = Locale.US,
            inputs = DrawerSearchInputs(),
            appSort = organization.effectiveWithinCategorySort,
            categoryOrder = organization.effectiveCategoryOrder,
            sortInputs = DrawerSortInputs(
                frecencyScores = mapOf(ember.packageName to 99.0),
            ),
        )
        val headers = plan.items
            .filterIsInstance<DrawerItem.CategorySectionHeader>()
        assertEquals(
            listOf("Travel", "Media", "Finance"),
            headers.map { it.title },
        )
        val mediaApps = plan.items
            .filterIsInstance<DrawerItem.AppEntry>()
            .map { it.app.label }
        assertEquals(
            listOf("Atlas", "Delta", "Bistro", "Cobalt", "Ember", "Atlas"),
            mediaApps,
        )
    }

    @Test
    fun freshSmartSmartOrdersSectionsAndAnchorsUngrouped() {
        val loose = app("Fable")
        val inputs = DrawerSortInputs(
            frecencyScores = mapOf(
                ember.packageName to 20.0,
                loose.packageName to 100.0,
                atlas.packageName to 8.0,
            ),
        )
        val plan = DrawerBrowsePlanner.build(
            applications = apps + loose,
            categories = categories,
            isGrid = true,
            locale = Locale.US,
            inputs = DrawerSearchInputs(),
            appSort = DrawerAppSortMode.Smart,
            categoryOrder = DrawerCategoryOrderMode.Smart,
            sortInputs = inputs,
        )
        val headers = plan.items
            .filterIsInstance<DrawerItem.CategorySectionHeader>()
        // Media (20) before Finance/Travel (8 each, title
        // order); Ungrouped last however hot its app is.
        assertEquals(
            listOf("Media", "Finance", "Travel", "Ungrouped"),
            headers.map { it.title },
        )
        val firstSectionApps = plan.items
            .drop(1)
            .takeWhile { it is DrawerItem.AppEntry }
            .map { (it as DrawerItem.AppEntry).app.label }
        assertEquals(
            listOf("Ember", "Bistro", "Cobalt"),
            firstSectionApps,
        )
    }

    @Test
    fun frozenInputsGiveTheSamePlanTwice() {
        val inputs = DrawerSortInputs(
            frecencyScores = mapOf(
                ember.packageName to 20.0,
                atlas.packageName to 8.0,
            ),
        )
        fun plan() = DrawerBrowsePlanner.build(
            applications = apps,
            categories = categories,
            isGrid = true,
            locale = Locale.US,
            inputs = DrawerSearchInputs(),
            appSort = DrawerAppSortMode.Smart,
            categoryOrder = DrawerCategoryOrderMode.Smart,
            sortInputs = inputs,
        ).items.map { it.stableId }
        assertEquals(plan(), plan())
        assertTrue(plan().isNotEmpty())
    }
}
