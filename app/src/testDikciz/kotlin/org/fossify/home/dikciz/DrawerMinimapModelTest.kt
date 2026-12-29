package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import java.util.Locale
import java.util.concurrent.Executor
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerEffectiveLayout
import org.fossify.home.dikciz.drawer.DrawerGestureFilterModel
import org.fossify.home.dikciz.drawer.DrawerMinimap
import org.fossify.home.dikciz.drawer.DrawerMinimapBand
import org.fossify.home.dikciz.drawer.DrawerMinimapLayout
import org.fossify.home.dikciz.drawer.DrawerMinimapModel
import org.fossify.home.dikciz.drawer.DrawerPlanKey
import org.fossify.home.dikciz.drawer.DrawerPreparedPlan
import org.fossify.home.dikciz.drawer.DrawerSortInputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * D29-11: the bands of the Filter map and their sizes.
 * Invented apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
class DrawerMinimapModelTest {

    private fun app(index: Int, serial: Long = AppTargetKey.PERSONAL_USER_SERIAL): DikcizLaunchableApp {
        val pkg = "example.invented.app$index"
        return DikcizLaunchableApp(
            label = "App %03d".format(Locale.ROOT, index),
            component = ComponentName(pkg, "$pkg.Main"),
            packageName = pkg,
            componentString = "$pkg/$pkg.Main",
            userSerialNumber = serial,
        )
    }

    private fun categories(apps: List<DikcizLaunchableApp>, count: Int): List<DrawerCategory> =
        (0 until count).map { slot ->
            DrawerCategory(
                id = "c%02d".format(Locale.ROOT, slot),
                title = "Group %02d".format(Locale.ROOT, slot),
                memberKeys = apps.filterIndexed { index, _ -> index % count == slot }
                    .mapTo(mutableSetOf()) { it.serializedTargetKey },
            )
        }

    private fun plan(
        apps: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        inputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
        excluded: Set<String> = emptySet(),
    ): DrawerPreparedPlan = DrawerPreparedPlan(
        key = DrawerPlanKey(
            appCatalogueGeneration = 1,
            categories = categories,
            categoryOrganization = DikcizCategoryOrganization(),
            drawerOrganization = DikcizDrawerOrganization(),
            drawerConfig = DikcizDrawerConfiguration(),
            collapsedSections = emptySet(),
            workState = null,
            hiddenPackagesHash = 0,
            frecencyEpoch = 0L,
            newAppPackages = emptySet(),
            hasCategorySuggestions = false,
            activeFilterKey = "all",
            openedCategoryId = null,
            widthPx = 824,
            fontScale = 1f,
            layoutDirection = 0,
            locale = Locale.ROOT,
            labelLines = 1,
            iconSize = 48,
            paletteId = 0,
            previewExcludedKeys = excluded,
        ),
        items = emptyList(),
        sectionPositions = emptyMap(),
        browseSectionPositions = emptyMap(),
        letters = emptyList(),
        isGrouped = false,
        layout = DrawerEffectiveLayout(isGrid = false, columns = 1),
        spanCount = 1,
        appCount = apps.size,
        sourceApplications = apps,
        sortInputs = inputs,
    )

    private fun map(
        apps: List<DikcizLaunchableApp>,
        categories: List<DrawerCategory>,
        inputs: DrawerSortInputs = DrawerSortInputs.EMPTY,
        excluded: Set<String> = emptySet(),
    ): Pair<List<org.fossify.home.dikciz.drawer.FilterSector>, DrawerMinimap> {
        val sectors = DrawerGestureFilterModel.buildSectors(
            apps, categories, inputs, excludedKeys = excluded, locale = Locale.ROOT,
        )
        return sectors to DrawerMinimapModel.build(sectors, plan(apps, categories, inputs, excluded))
    }

    @Test
    fun bandsFollowTheSectorsForOneFiveAndFourteen() {
        val apps = (0 until 70).map { app(it) }
        listOf(1, 5, 14).forEach { count ->
            val (sectors, map) = map(apps, categories(apps, count))
            assertEquals(count, sectors.size)
            assertEquals(sectors.map { it.key }, map.bands.map { it.sectorKey })
            assertEquals(sectors.map { it.title }, map.bands.map { it.title })
            assertEquals(sectors.map { it.memberCount }, map.bands.map { it.total })
        }
    }

    @Test
    fun noAppsOneAppAndFiveHundredAndTwelve() {
        val (noSectors, none) = map(emptyList(), emptyList())
        assertTrue(noSectors.isEmpty() && none.bands.isEmpty())
        assertNull(DrawerMinimapModel.layout(none, 412f, 915f, 1f))

        val one = listOf(app(0))
        val (_, single) = map(one, categories(one, 1))
        assertEquals(listOf(one[0].serializedTargetKey), single.bands.single().appKeys)
        assertEquals(1, single.bands.single().total)

        val many = (0 until 512).map { app(it) }
        val (sectors, full) = map(many, categories(many, 1))
        assertEquals(1, sectors.size)
        assertEquals(24, full.bands.single().appKeys.size)
        assertEquals(512, full.bands.single().total)
        val (fourteen, wide) = map(many, categories(many, 14))
        assertEquals(14, fourteen.size)
        assertEquals(512, wide.bands.sumOf { it.total })
        assertTrue(wide.bands.all { it.appKeys.size == 24 })
    }

    @Test
    fun iconsAreTheMostUsedAndRecentIsNewestFirst() {
        val apps = (0 until 6).map { app(it) }
        val inputs = DrawerSortInputs(
            frecencyScores = mapOf(apps[4].packageName to 9.0, apps[2].packageName to 3.0),
            lastUsedMsByPackage = mapOf(apps[1].packageName to 10L, apps[5].packageName to 30L),
        )
        val (_, map) = map(apps, categories(apps, 1), inputs)
        assertEquals(
            listOf(apps[4], apps[2], apps[0]).map { it.serializedTargetKey },
            map.bands.first().appKeys.take(3),
        )
        assertEquals(
            listOf(apps[5], apps[1]).map { it.serializedTargetKey },
            map.bands.single { it.sectorKey == "recent" }.appKeys,
        )
    }

    /** I-8: an excluded app is in no icon and in no "+n". */
    @Test
    fun hiddenArchivedAndDontLearnAppsReachNeitherIconsNorCounts() {
        val apps = (0 until 40).map { app(it) } + app(40, serial = 10L)
        val hidden = apps[0].serializedTargetKey
        val archived = apps[1].serializedTargetKey
        val dontLearn = apps[40].serializedTargetKey
        val excluded = setOf(hidden, archived, dontLearn)
        val inputs = DrawerSortInputs(
            frecencyScores = mapOf(apps[0].packageName to 50.0, apps[1].packageName to 40.0),
            lastUsedMsByPackage = mapOf(apps[0].packageName to 5L, apps[1].packageName to 6L),
        )
        val (_, map) = map(apps, categories(apps, 1), inputs, excluded)
        assertTrue(map.bands.flatMap { it.appKeys }.none { it in excluded })
        // The only category: 38 visible apps, whatever else is installed.
        assertEquals(38, map.bands.single().total)
        // The only work app was excluded, and nothing else was used.
        assertEquals(listOf("category.c00"), map.bands.map { it.sectorKey })
    }

    @Test
    fun mergedMoreBandCountsEveryAppOnce() {
        val apps = (0 until 60).map { app(it) }
        val (sectors, map) = map(apps, categories(apps, 20))
        assertEquals(14, sectors.size)
        assertEquals(sectors.map { it.memberCount }, map.bands.map { it.total })
        assertEquals("more", sectors.last().key)
        assertEquals(60, map.bands.sumOf { it.total })
    }

    private fun bands(count: Int) = DrawerMinimap(
        (0 until count).map { DrawerMinimapBand("s$it", "Sector $it", emptyList(), 1) },
    )

    private fun layout(count: Int, width: Float = 412f, height: Float = 915f, font: Float = 1f): DrawerMinimapLayout? =
        DrawerMinimapModel.layout(bands(count), width, height, font)

    @Test
    fun sizesFollowTheHeightPerBand() {
        // 915 - 112 - 72 - 12 = 719dp of bands.
        assertEquals(DrawerMinimapLayout(72f, 24, 2, 7), layout(7))
        val fourteen = checkNotNull(layout(14))
        assertEquals(719f / 14, fourteen.bandHeightDp, 0.01f)
        assertEquals(24, fourteen.iconDp)
        assertEquals(1, fourteen.iconRows)
        // 36dp bands take the small icon.
        val small = checkNotNull(layout(14, height = 700f))
        assertEquals(20, small.iconDp)
        assertEquals(1, small.iconRows)
        // 60dp is where the second row starts: 196 + 5 x 60.
        assertEquals(2, checkNotNull(layout(5, height = 496f, width = 360f)).iconRows)
        assertEquals(1, checkNotNull(layout(5, height = 495f, width = 360f)).iconRows)
    }

    @Test
    fun tooManyBandsLandscapeAndLargeTextFallBackToTheListbox() {
        assertNotNull(layout(14, height = 616f))
        assertNull("bands under 30dp", layout(14, height = 615f))
        assertNull("landscape", layout(1, width = 800f, height = 360f))
        assertNull("landscape", layout(5, width = 840f, height = 500f))
        assertNotNull(layout(14, height = 700f, font = 1.0f))
        assertNull("large text needs taller bands", layout(14, height = 700f, font = 2.0f))
    }

    @Test
    fun topReserveScalesWithFont() {
        // D30-4: 259 at font 1.3 overlapped the filter pill.
        assertEquals(112f, DrawerMinimapModel.topReserveDp(1f), 0.01f)
        assertEquals(122.8f, DrawerMinimapModel.topReserveDp(1.3f), 0.01f)
        assertEquals(130f, DrawerMinimapModel.topReserveDp(1.5f), 0.01f)
        assertEquals(112f, DrawerMinimapModel.topReserveDp(0.85f), 0.01f)
    }

    @Test
    fun everyWidthAndFontScaleStaysInsideItsBounds() {
        var drawn = 0
        var width = 320f
        while (width <= 840f) {
            listOf(1.0f, 1.3f, 1.5f, 2.0f).forEach { font ->
                listOf(1, 5, 14).forEach { count ->
                    listOf(568f, 915f, 1280f).forEach { height ->
                        val layout = layout(count, width, height, font) ?: return@forEach
                        drawn += 1
                        assertTrue(layout.bandHeightDp in 30f..72f)
                        assertEquals(if (layout.bandHeightDp < 40f) 20 else 24, layout.iconDp)
                        assertEquals(if (layout.bandHeightDp >= 60f) 2 else 1, layout.iconRows)
                        val icons = layout.iconsPerRow * (layout.iconDp + 4) - 4
                        val used = icons + DrawerMinimapModel.nameColumnDp(width, font) +
                            DrawerMinimapModel.countColumnDp(font) + 44
                        assertTrue("$width $font $count $height $used", used <= width)
                        assertTrue(
                            layout.bandHeightDp * count <= height -
                                DrawerMinimapModel.topReserveDp(font) - 84,
                        )
                    }
                }
            }
            width += 20f
        }
        assertTrue(drawn > 500)
    }

    /** 4.3: the gesture reads the cache; it never loads and never copies. */
    @Test
    fun peekingForIconsLoadsNothingAndSharesTheCachedBitmap() {
        var loads = 0
        val source = object : IconSource {
            override fun load(context: Context, target: AppTargetKey): Drawable {
                loads += 1
                return ColorDrawable(0x336699)
            }

            override fun loadPackage(context: Context, packageName: String): Drawable? = null
        }
        val queued = ArrayDeque<Runnable>()
        val cache = DikcizAppIconCache(
            context = RuntimeEnvironment.getApplication(),
            iconSource = source,
            executor = Executor { queued.addLast(it) },
            mainPoster = { it.run() },
            maxCacheBytes = 4 * 1024 * 1024,
        )
        val loaded = app(1).targetKey()
        val pending = app(2).targetKey()
        val unknown = app(3).targetKey()
        val small = cache.icon(loaded, 48) as BitmapDrawable
        val large = cache.icon(loaded, 96) as BitmapDrawable
        while (queued.isNotEmpty()) queued.removeFirst().run()
        cache.icon(pending, 48)
        val loadsBefore = loads
        val queuedBefore = queued.size

        val found = cache.peek(listOf(loaded, pending, unknown))

        assertEquals(setOf(loaded.serializedKey()), found.keys)
        val peeked = found.getValue(loaded.serializedKey()) as BitmapDrawable
        assertSame("the largest cached size, not a copy", large.bitmap, peeked.bitmap)
        assertTrue(peeked.bitmap !== small.bitmap)
        assertEquals(loadsBefore, loads)
        assertEquals(queuedBefore, queued.size)
    }
}
