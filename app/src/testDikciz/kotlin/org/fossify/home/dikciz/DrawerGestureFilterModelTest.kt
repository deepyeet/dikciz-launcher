package org.fossify.home.dikciz

import android.content.ComponentName
import java.util.Locale
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.drawer.DrawerChips
import org.fossify.home.dikciz.drawer.DrawerGestureFilterModel
import org.fossify.home.dikciz.drawer.DrawerGestureScrub
import org.fossify.home.dikciz.drawer.DrawerSortInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * DW-11: bottom-thumb gesture-filter sectors and scrub
 * geometry. Categories stay A-Z for muscle memory, the
 * lowest-usage tail merges into More, hidden/dont-learn
 * apps never reach a count or preview (I-11), and the
 * scrub mirrors the Frequent widget: anchor-relative,
 * hysteresis, centre-clear, plain hold, clamped ends.
 * Invented apps only.
 */
@RunWith(RobolectricTestRunner::class)
class DrawerGestureFilterModelTest {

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
    private val workApp = app("Workmail", serial = 10L)
    private val apps = listOf(atlas, bistro, cobalt, delta, ember, workApp)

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

    private val categories = listOf(
        category("Travel", atlas, delta),
        category("Finance", bistro, cobalt),
    )

    private val inputs = DrawerSortInputs(
        frecencyScores = mapOf(
            atlas.packageName to 5.0,
            bistro.packageName to 3.0,
            cobalt.packageName to 1.0,
        ),
        lastUsedMsByPackage = mapOf(
            bistro.packageName to 300L,
            atlas.packageName to 100L,
        ),
    )

    private fun sectors(
        maxSectors: Int = DrawerGestureFilterModel.DEFAULT_MAX_SECTORS,
        excluded: Set<String> = emptySet(),
        of: List<DikcizLaunchableApp> = apps,
        cats: List<DrawerCategory> = categories,
    ) = DrawerGestureFilterModel.buildSectors(
        applications = of,
        categories = cats,
        sortInputs = inputs,
        maxSectors = maxSectors,
        excludedKeys = excluded,
        locale = Locale.US,
    )

    @Test
    fun sectorsAreAlphabeticalThenWorkRecentUngrouped() {
        val built = sectors()
        assertEquals(
            listOf(
                "category.finance", "category.travel",
                "work", "recent", "ungrouped",
            ),
            built.map { it.key },
        )
        assertEquals(listOf(2, 2, 1, 2, 2), built.map { it.memberCount })
        // Preview is frecency order, capped at four.
        assertEquals(
            listOf("Bistro", "Cobalt"),
            built[0].previewApps.map { it.label },
        )
        // Recent preview is newest first.
        assertEquals(
            listOf("Bistro", "Atlas"),
            built[3].previewApps.map { it.label },
        )
    }

    @Test
    fun emptyCategoriesAndNoCategoriesEarnNoSector() {
        val withEmpty = sectors(
            cats = categories + category("Empty"),
        )
        assertFalse(withEmpty.any { it.key == "category.empty" })
        // No categories: no Ungrouped naming the whole list,
        // but Work and Recent still filter.
        val bare = sectors(cats = emptyList())
        assertEquals(listOf("work", "recent"), bare.map { it.key })
        assertTrue(sectors(of = emptyList()).isEmpty())
    }

    @Test
    fun excludedAppsNeverReachCountsOrPreviews() {
        val built = sectors(
            excluded = setOf(bistro.serializedTargetKey),
        )
        val finance = built.first { it.key == "category.finance" }
        assertEquals(1, finance.memberCount)
        assertEquals(listOf("Cobalt"), finance.previewApps.map { it.label })
        val recent = built.first { it.key == "recent" }
        assertEquals(1, recent.memberCount)
        assertEquals(listOf("Atlas"), recent.previewApps.map { it.label })
    }

    @Test
    fun lowestUsageTailMergesIntoMore() {
        val many = (1..16).map { index ->
            category("Cat%02d".format(index), app("App$index"))
        }
        val pool = many.flatMap { cat ->
            apps.filter { it.serializedTargetKey in cat.memberKeys }
        } + (1..16).map { app("App$it") }
        val built = DrawerGestureFilterModel.buildSectors(
            applications = pool.distinctBy { it.serializedTargetKey },
            categories = many,
            sortInputs = DrawerSortInputs(
                frecencyScores = (1..16).associate {
                    app("App$it").packageName to it.toDouble()
                },
            ),
            maxSectors = 14,
            locale = Locale.US,
        )
        assertEquals(14, built.size)
        val more = built.last()
        assertEquals("more", more.key)
        // The three lowest-usage categories merged.
        assertEquals(listOf("cat01", "cat02", "cat03"), more.categoryIds)
        assertEquals(3, more.memberCount)
        // Every app is reachable by some sector.
        val covered = built.flatMap { sector ->
            DrawerChips.filter(
                pool.distinctBy { it.serializedTargetKey },
                sector.toChip(many),
                many,
            )
        }.map { it.serializedTargetKey }.toSet()
        assertEquals(16, covered.size)
    }

    @Test
    fun sectorChipsFilterLikeTheirParts() {
        val built = sectors()
        val byKey = built.associateBy { it.key }
        assertEquals(
            DrawerChip.Work, byKey.getValue("work").toChip(categories),
        )
        assertEquals(
            DrawerChip.Recent, byKey.getValue("recent").toChip(categories),
        )
        assertEquals(
            DrawerChip.Ungrouped,
            byKey.getValue("ungrouped").toChip(categories),
        )
        assertEquals(
            listOf("Bistro", "Atlas"),
            DrawerChips.filter(
                apps, DrawerChip.Recent, categories,
                inputs.lastUsedMsByPackage,
            ).map { it.label },
        )
        val more = DrawerChip.More(
            categories = listOf(categories[0]),
            includeUngrouped = true,
        )
        assertEquals(
            setOf("Atlas", "Delta", "Ember", "Workmail"),
            DrawerChips.filter(apps, more, categories)
                .map { it.label }.toSet(),
        )
    }

    @Test
    fun stepCompressesToFitOneSweep() {
        assertEquals(
            30f, DrawerGestureFilterModel.stepDp(4, 800f), 0.01f,
        )
        // 14 rows in 400dp of travel: compressed under 30.
        val compressed = DrawerGestureFilterModel.stepDp(14, 400f)
        assertTrue(compressed < 30f)
        assertTrue(
            DrawerGestureFilterModel.DEAD_ZONE_DP + 14 * compressed <= 400f,
        )
        assertEquals(
            DrawerGestureFilterModel.STEP_MIN_DP,
            DrawerGestureFilterModel.stepDp(14, 100f), 0.01f,
        )
    }

    private fun scrub(
        count: Int = 5,
        anchor: Int = -1,
        prior: Boolean = false,
        step: Float = 30f,
    ) = DrawerGestureScrub(count, step, anchor, prior)

    @Test
    fun plainHoldAndDeadZoneChangeNothing() {
        val gesture = scrub()
        assertEquals(-1, gesture.update(0f))
        assertEquals(-1, gesture.update(10f))
        assertFalse(gesture.moved)
        // First sector past dead zone + hysteresis.
        assertEquals(0, gesture.update(23f))
        assertTrue(gesture.moved)
    }

    @Test
    fun hysteresisStopsBoundaryJitter() {
        val gesture = scrub()
        assertEquals(0, gesture.update(23f))
        // Boundary to sector 1 is 46; 50 is inside slack.
        assertEquals(0, gesture.update(50f))
        assertEquals(1, gesture.update(53f))
        // Crossing back takes boundary minus hysteresis.
        assertEquals(1, gesture.update(42f))
        assertEquals(0, gesture.update(39f))
    }

    @Test
    fun centreClearsAndReanchors() {
        val gesture = scrub()
        assertEquals(2, gesture.update(90f))
        assertEquals(-1, gesture.update(5f))
        // Sliding up again starts from the first row.
        assertEquals(0, gesture.update(23f))
        assertEquals(1, gesture.update(53f))
    }

    @Test
    fun endsClampNeverWrap() {
        val gesture = scrub(count = 3)
        assertEquals(2, gesture.update(500f))
        assertEquals(2, gesture.update(900f))
        val down = scrub(count = 3, anchor = 0, prior = true)
        assertEquals(-1, down.update(-100f))
    }

    @Test
    fun anchorRelativeReentry() {
        // Filter already on sector 2: small moves keep it,
        // up steps later, down steps earlier.
        val gesture = scrub(anchor = 2, prior = true)
        assertEquals(2, gesture.update(0f))
        assertEquals(2, gesture.update(10f))
        assertEquals(3, gesture.update(23f))
        // Back near the centre after an excursion clears.
        assertEquals(-1, gesture.update(-5f))
        // Sliding down from an anchor steps earlier.
        val down = scrub(anchor = 2, prior = true)
        assertEquals(1, down.update(-23f))
    }

    @Test
    fun vanishedAnchorSurvivesWobble() {
        // Prior filter whose sector vanished: wobble keeps
        // it (moved stays false), a real excursion replaces.
        val gesture = scrub(anchor = -1, prior = true)
        assertEquals(-1, gesture.update(8f))
        assertFalse(gesture.moved)
        assertEquals(0, gesture.update(23f))
        assertTrue(gesture.moved)
    }
}
