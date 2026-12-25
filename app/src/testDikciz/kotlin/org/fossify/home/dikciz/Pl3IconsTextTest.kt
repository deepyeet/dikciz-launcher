package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import java.util.concurrent.Executor
import org.fossify.home.dikciz.ui.UiLabelFit
import org.fossify.home.dikciz.ui.UiLabelStage
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.WallpaperTone
import org.fossify.home.dikciz.ui.WallpaperToneJudge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * PL-3 icons and text: invented icons only (P-11).
 * Layered/old/not-square/tiny/transparent/very dark
 * icons in every shape and size; no visible pixel lost
 * at the edge for legacy icons; visible area of legacy
 * icons at most a full circle; adaptive icons fill the
 * shape. Wallpaper contrast on six wallpapers.
 */
@RunWith(RobolectricTestRunner::class)
class Pl3IconsTextTest {

    private fun solidBitmap(
        width: Int,
        height: Int,
        color: Int,
    ): Bitmap = Bitmap.createBitmap(
        width, height, Bitmap.Config.ARGB_8888,
    ).apply { eraseColor(color) }

    private fun circleBitmap(size: Int, color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(
            size, size, Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
        }
        canvas.drawCircle(
            size / 2f, size / 2f, size / 2f, paint,
        )
        return bitmap
    }

    private fun inventedIcons(): List<BitmapDrawable> {
        val resources = RuntimeEnvironment.getApplication().resources
        val icons = mutableListOf<Bitmap>()
        // 30 invented: squares, wide, tall, tiny, dark,
        // transparent margins, circles.
        for (i in 0 until 10) {
            icons += solidBitmap(96, 96, Color.rgb(20 + i * 20, 60, 120))
        }
        for (i in 0 until 5) {
            icons += solidBitmap(160, 80, Color.rgb(180, 40 + i * 30, 40))
            icons += solidBitmap(80, 160, Color.rgb(40, 180, 40 + i * 30))
        }
        icons += solidBitmap(12, 12, Color.BLACK)
        icons += solidBitmap(24, 24, Color.rgb(5, 5, 5))
        icons += solidBitmap(200, 200, Color.TRANSPARENT)
        icons += circleBitmap(96, Color.rgb(90, 90, 200))
        icons += circleBitmap(64, Color.rgb(10, 10, 10))
        val padded = Bitmap.createBitmap(
            128, 128, Bitmap.Config.ARGB_8888,
        )
        Canvas(padded).drawBitmap(
            solidBitmap(64, 64, Color.RED), 32f, 32f, null,
        )
        icons += padded
        while (icons.size < 30) {
            icons += solidBitmap(
                48 + icons.size, 48, Color.rgb(100, 100, icons.size * 5),
            )
        }
        return icons.take(30).map { BitmapDrawable(resources, it) }
    }

    @Test
    fun legacyIconsKeepOutlineAndAreaInEveryShapeAndSize() {
        val shapes = listOf(
            IconShape.Circle,
            IconShape.RoundedSquare,
            IconShape.Square,
        )
        val sizes = listOf(40, 48, 56)
        var areaSum = 0.0
        var areaCount = 0
        for (icon in inventedIcons()) {
            for (shape in shapes) {
                for (size in sizes) {
                    val rendered = AppIconRenderer.render(
                        icon, size, shape,
                    )
                    assertEquals(size, rendered.width)
                    assertEquals(size, rendered.height)
                    val bounds = AppIconRenderer.visibleBounds(rendered)
                    if (bounds != null) {
                        // Visible part inside the square,
                        // area at most a full circle (+2%
                        // raster slack).
                        val coverage = AppIconRenderer
                            .visibleCoverage(rendered, bounds)
                        assertTrue(
                            "coverage $coverage over circle",
                            coverage <= Math.PI / 4 + 0.02,
                        )
                        areaSum += coverage
                        areaCount++
                    }
                }
            }
        }
        assertTrue(areaCount > 0)
        val average = areaSum / areaCount
        assertTrue("average area $average", average > 0.2)
    }

    @Test
    fun adaptiveIconsFillTheChosenShape() {
        val adaptive = AdaptiveIconDrawable(
            ColorDrawable(Color.BLUE),
            ColorDrawable(Color.WHITE),
        )
        for (shape in IconShape.entries) {
            val rendered = AppIconRenderer.render(
                adaptive, 96, shape,
            )
            val bounds = AppIconRenderer.visibleBounds(rendered)
                ?: fail("adaptive icon invisible")
            val coverage = AppIconRenderer.visibleCoverage(
                rendered, bounds as android.graphics.Rect,
            )
            val expected = shape.areaFraction()
            assertTrue(
                "$shape coverage $coverage vs $expected",
                kotlin.math.abs(coverage - expected) < 0.08,
            )
            // Centre is the foreground colour.
            assertEquals(Color.WHITE, rendered.getPixel(48, 48))
        }
    }

    @Test
    fun placeholderHasTheRightShape() {
        val circle = AppIconRenderer.placeholder(
            48, IconShape.Circle, Color.GRAY,
        )
        assertEquals(0, Color.alpha(circle.getPixel(0, 0)))
        assertEquals(255, Color.alpha(circle.getPixel(24, 24)))
    }

    @Test
    fun appearanceDefaultsSerializeByteIdentical() {
        val document = with(DikcizAppearanceCodec) {
            DikcizAppearanceConfiguration().toJson()
        }
        assertEquals(0, document.length())
        val changed = DikcizAppearanceConfiguration(
            iconSize = IconSize.Large,
            iconShape = IconShape.Circle,
            themedIcons = true,
            labelLines = 1,
        )
        val json = with(DikcizAppearanceCodec) { changed.toJson() }
        assertEquals("large", json.getString("iconSize"))
        assertEquals("circle", json.getString("iconShape"))
        assertEquals(true, json.getBoolean("themedIcons"))
        assertEquals(1, json.getInt("labelLines"))
        val parsed = DikcizAppearanceCodec.parseOptional(
            JSONObject().put("appearance", json),
            "launcher",
        )
        assertEquals(changed, parsed)
    }

    @Test
    fun appearanceRejectsBadIconValues() {
        for (bad in listOf(
            JSONObject().put("iconSize", "huge"),
            JSONObject().put("iconShape", "hexagon"),
            JSONObject().put("labelLines", 3),
            JSONObject().put("labelLines", 0),
            JSONObject().put("labelLines", 1.5),
            JSONObject().put("labelLines", 2.5),
            JSONObject().put("labelLines", "1"),
        )) {
            try {
                DikcizAppearanceCodec.parseOptional(
                    JSONObject().put("appearance", bad),
                    "launcher",
                )
                fail("accepted $bad")
                // detekt: test expects HomeConfigException for invalid appearance input
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
    }

    @Test
    fun labelFitStagesInOrder() {
        assertEquals(
            UiLabelStage.Normal,
            UiLabelFit.stage(90f, 87f, 100, true, true),
        )
        assertEquals(
            UiLabelStage.TightLetters,
            UiLabelFit.stage(102f, 99f, 100, true, true),
        )
        assertEquals(
            UiLabelStage.SecondLine,
            UiLabelFit.stage(150f, 145f, 100, true, true),
        )
        assertEquals(
            UiLabelStage.Ellipsis,
            UiLabelFit.stage(150f, 145f, 100, false, true),
        )
        assertEquals(11f, UiLabelFit.clampLabelSizeSp(8f))
        assertEquals(16f, UiLabelFit.clampLabelSizeSp(20f))
    }

    @Test
    fun wallpaperContrastOnSixWallpapers() {
        val wallpapers = listOf(
            Color.WHITE to WallpaperTone.Bright,
            Color.BLACK to WallpaperTone.Dark,
            Color.rgb(240, 240, 235) to WallpaperTone.Bright,
            Color.rgb(20, 24, 40) to WallpaperTone.Dark,
            Color.rgb(200, 210, 220) to WallpaperTone.Bright,
            Color.rgb(60, 20, 20) to WallpaperTone.Dark,
        )
        for ((color, expected) in wallpapers) {
            val tone = WallpaperToneJudge.toneForColor(color)
            assertEquals(expected, tone)
            val ratio = WallpaperToneJudge.contrastRatio(
                tone.textColor, color,
            )
            assertTrue(
                "contrast $ratio on $color",
                ratio >= 4.5,
            )
        }
        // Mid-grey solid where neither white nor dark text reaches 4.5:1
        // must resolve to Mixed (gradient).
        val midGreyColor = Color.rgb(128, 128, 128)
        assertEquals(
            WallpaperTone.Mixed,
            WallpaperToneJudge.toneForColor(midGreyColor),
        )
        // Every solid grey 0..255 must either request the Mixed gradient
        // or achieve WCAG >= 4.5 contrast directly.
        for (channel in 0..255) {
            val color = Color.rgb(channel, channel, channel)
            val tone = WallpaperToneJudge.toneForColor(color)
            if (tone != WallpaperTone.Mixed) {
                val ratio = WallpaperToneJudge.contrastRatio(
                    tone.textColor, color,
                )
                assertTrue(
                    "gray($channel) -> $tone has contrast $ratio < 4.5",
                    ratio >= 4.5,
                )
            }
        }
        // Mixed picture: half white, half black.
        val mixed = Bitmap.createBitmap(
            100, 100, Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(mixed)
        canvas.drawColor(Color.WHITE)
        canvas.drawRect(
            0f, 50f, 100f, 100f,
            Paint().apply { color = Color.BLACK },
        )
        assertEquals(
            WallpaperTone.Mixed,
            WallpaperToneJudge.bitmapTone(mixed),
        )
        assertTrue(WallpaperTone.Mixed.needsGradient)

        // Mid-grey bitmap (both brightShare and darkShare ~ 0) must be Mixed.
        val midGreyBitmap = solidBitmap(100, 100, midGreyColor)
        assertEquals(
            WallpaperTone.Mixed,
            WallpaperToneJudge.bitmapTone(midGreyBitmap),
        )
        // Half bright + half mid-grey bitmap must also be Mixed.
        val halfMidBright = solidBitmap(100, 100, Color.WHITE)
        Canvas(halfMidBright).drawRect(
            0f, 50f, 100f, 100f,
            Paint().apply { color = midGreyColor },
        )
        assertEquals(
            WallpaperTone.Mixed,
            WallpaperToneJudge.bitmapTone(halfMidBright),
        )
        // Solid bright / dark bitmaps keep Bright / Dark with contrast >= 4.5.
        val brightBitmap = solidBitmap(100, 100, Color.rgb(240, 240, 240))
        val darkBitmap = solidBitmap(100, 100, Color.rgb(20, 20, 20))
        assertEquals(
            WallpaperTone.Bright,
            WallpaperToneJudge.bitmapTone(brightBitmap),
        )
        assertEquals(
            WallpaperTone.Dark,
            WallpaperToneJudge.bitmapTone(darkBitmap),
        )
    }

    private class ManualQueueExecutor : Executor {
        val queued = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            queued.addLast(command)
        }

        fun drainAll() {
            while (queued.isNotEmpty()) {
                queued.removeFirst().run()
            }
        }
    }

    private fun testCache(
        iconSource: IconSource,
        executor: ManualQueueExecutor = ManualQueueExecutor(),
        mainQueue: ArrayDeque<Runnable> = ArrayDeque(),
        maxCacheBytes: Int = 2 * 1024 * 1024,
    ): DikcizAppIconCache = DikcizAppIconCache(
        context = RuntimeEnvironment.getApplication(),
        iconSource = iconSource,
        executor = executor,
        mainPoster = { mainQueue.addLast(it) },
        maxCacheBytes = maxCacheBytes,
    )

    private fun drain(
        executor: ManualQueueExecutor,
        mainQueue: ArrayDeque<Runnable>,
    ) {
        while (executor.queued.isNotEmpty() || mainQueue.isNotEmpty()) {
            executor.drainAll()
            while (mainQueue.isNotEmpty()) {
                mainQueue.removeFirst().run()
            }
        }
    }

    @Test
    fun iconCacheEvictedWhileInFlightStillFillsPlaceholder() {
        val executor = ManualQueueExecutor()
        val mainQueue = ArrayDeque<Runnable>()
        val targetA = AppTargetKey("com.alpha/.Main", "com.alpha")
        val targetB = AppTargetKey("com.beta/.Main", "com.beta")
        val loadCounts = mutableMapOf<String, Int>()
        val source = object : IconSource {
            override fun load(context: Context, target: AppTargetKey): Drawable {
                loadCounts[target.packageName] =
                    (loadCounts[target.packageName] ?: 0) + 1
                val color = if (target == targetA) Color.GREEN else Color.BLUE
                return ColorDrawable(color)
            }

            override fun loadPackage(context: Context, packageName: String): Drawable? =
                null
        }
        // Capacity for exactly one 48x48 ARGB_8888 bitmap (9216 bytes),
        // so requesting B deterministically LRU-evicts A while A is in flight.
        val oneIconBytes = 48 * 48 * 4
        val cache = testCache(source, executor, mainQueue, maxCacheBytes = oneIconBytes)
        val placeholderColor = UiTheme.current.surfaceStrong

        val firstA = cache.icon(targetA, 48) as BitmapDrawable
        assertEquals(placeholderColor, firstA.bitmap.getPixel(24, 24))
        assertEquals(1, executor.queued.size)

        // Evicts A from LRU while A's load is still pending on executor.
        cache.icon(targetB, 48)
        assertTrue(cache.stats().getInt("evictions") >= 1)
        assertEquals(2, executor.queued.size)

        // Re-request A while its load is still in flight: must attach to the
        // in-flight entry (no orphan placeholder, no duplicate load).
        val secondA = cache.icon(targetA, 48) as BitmapDrawable
        assertSame(firstA.bitmap, secondA.bitmap)
        assertEquals(2, executor.queued.size)

        drain(executor, mainQueue)

        assertEquals(1, loadCounts["com.alpha"])
        assertEquals(Color.GREEN, firstA.bitmap.getPixel(24, 24))
        assertEquals(Color.GREEN, secondA.bitmap.getPixel(24, 24))
        assertNotEquals(placeholderColor, secondA.bitmap.getPixel(24, 24))
    }

    @Test
    @Config(sdk = [35])
    fun themedIconsRefreshOnLightDarkModeSwitch() {
        val previousPalette = UiTheme.current
        val previousMode = UiTheme.mode
        val previousReduceMotion = UiTheme.reduceMotion
        val previousHaptics = UiTheme.hapticsEnabled
        try {
            val light = UiPalette.default(dark = false)
            val dark = UiPalette.default(dark = true)
            assertNotEquals(light.accentContainer, dark.accentContainer)
            assertNotEquals(light.onAccentContainer, dark.onAccentContainer)

            val executor = ManualQueueExecutor()
            val mainQueue = ArrayDeque<Runnable>()
            val target = AppTargetKey("com.theme/.Main", "com.theme")
            val source = object : IconSource {
                override fun load(context: Context, target: AppTargetKey): Drawable =
                    AdaptiveIconDrawable(
                        ColorDrawable(Color.BLUE),
                        ColorDrawable(Color.RED),
                        // Centred monochrome square so outer area shows
                        // accentContainer and centre shows onAccentContainer.
                        InsetDrawable(ColorDrawable(Color.WHITE), 0.35f),
                    )

                override fun loadPackage(context: Context, packageName: String): Drawable? =
                    null
            }
            val cache = testCache(source, executor, mainQueue)

            UiTheme.install(light, UiMode.Light, false, true)
            cache.applyAppearance(IconShape.Square, themedIcons = true)
            val lightIcon = cache.icon(target, 48) as BitmapDrawable
            drain(executor, mainQueue)
            assertEquals(light.accentContainer, lightIcon.bitmap.getPixel(6, 24))
            assertEquals(light.onAccentContainer, lightIcon.bitmap.getPixel(24, 24))

            // Switch to dark mode (mirroring DikcizHomeActivity.installUiTheme).
            UiTheme.install(dark, UiMode.Dark, false, true)
            cache.applyAppearance(IconShape.Square, themedIcons = true)
            assertEquals(0, cache.stats().getInt("entries"))
            val darkIcon = cache.icon(target, 48) as BitmapDrawable
            drain(executor, mainQueue)
            assertEquals(dark.accentContainer, darkIcon.bitmap.getPixel(6, 24))
            assertEquals(dark.onAccentContainer, darkIcon.bitmap.getPixel(24, 24))

            // Even if UiTheme switches without calling applyAppearance,
            // themed key includes palette colours and never serves stale colours.
            UiTheme.install(light, UiMode.Light, false, true)
            val lightAgain = cache.icon(target, 48) as BitmapDrawable
            drain(executor, mainQueue)
            assertEquals(light.accentContainer, lightAgain.bitmap.getPixel(6, 24))
            assertEquals(light.onAccentContainer, lightAgain.bitmap.getPixel(24, 24))
        } finally {
            UiTheme.install(
                previousPalette,
                previousMode,
                previousReduceMotion,
                previousHaptics,
            )
        }
    }

    @Test
    fun failedIconLoadIsNotCachedAndRetriesOnNextRequest() {
        val executor = ManualQueueExecutor()
        val mainQueue = ArrayDeque<Runnable>()
        val target = AppTargetKey("com.flaky/.Main", "com.flaky")
        var attempts = 0
        val source = object : IconSource {
            override fun load(context: Context, target: AppTargetKey): Drawable? {
                attempts++
                return if (attempts == 1) null else ColorDrawable(Color.MAGENTA)
            }

            override fun loadPackage(context: Context, packageName: String): Drawable? =
                null
        }
        val cache = testCache(source, executor, mainQueue)
        val placeholderColor = UiTheme.current.surfaceStrong

        val first = cache.icon(target, 48) as BitmapDrawable
        assertEquals(1, executor.queued.size)
        drain(executor, mainQueue)

        // Failed load did not loop, did not stay cached, and left placeholder.
        assertEquals(1, attempts)
        assertEquals(0, cache.stats().getInt("entries"))
        assertEquals(placeholderColor, first.bitmap.getPixel(24, 24))

        // Next request retries once and succeeds.
        val second = cache.icon(target, 48) as BitmapDrawable
        assertEquals(1, executor.queued.size)
        drain(executor, mainQueue)

        assertEquals(2, attempts)
        assertEquals(1, cache.stats().getInt("entries"))
        assertEquals(Color.MAGENTA, second.bitmap.getPixel(24, 24))

        // Subsequent request is a cache hit without another load.
        val third = cache.icon(target, 48) as BitmapDrawable
        assertEquals(0, executor.queued.size)
        assertSame(second.bitmap, third.bitmap)
        assertEquals(2, attempts)
    }

    @Test
    fun iconCacheKeyIsStableWithoutVersionRekeyOrDuplicateTasks() {
        val executor = ManualQueueExecutor()
        val mainQueue = ArrayDeque<Runnable>()
        val target = AppTargetKey("com.stable/.Main", "com.stable")
        var loads = 0
        val source = object : IconSource {
            override fun load(context: Context, target: AppTargetKey): Drawable {
                loads++
                return ColorDrawable(Color.CYAN)
            }

            override fun loadPackage(context: Context, packageName: String): Drawable? =
                null
        }
        val cache = testCache(source, executor, mainQueue)

        // Repeated calls before executor runs spawn only one task total
        // (no background packageVersion probe per call).
        val d1 = cache.icon(target, 48) as BitmapDrawable
        val d2 = cache.icon(target, 48) as BitmapDrawable
        assertEquals(1, executor.queued.size)
        assertSame(d1.bitmap, d2.bitmap)

        drain(executor, mainQueue)
        assertEquals(1, loads)
        assertEquals(1, cache.stats().getInt("entries"))
        assertEquals(Color.CYAN, d1.bitmap.getPixel(24, 24))

        // Follow-up calls keep hitting the same entry (no v0 -> v<time> rekey
        // or second placeholder flash).
        val d3 = cache.icon(target, 48) as BitmapDrawable
        assertEquals(0, executor.queued.size)
        assertSame(d1.bitmap, d3.bitmap)
        assertEquals(1, cache.stats().getInt("entries"))
        assertEquals(1, loads)

        // Package-event eviction still refreshes the icon on next request.
        cache.evictPackage("com.stable")
        cache.icon(target, 48)
        assertEquals(1, executor.queued.size)
        drain(executor, mainQueue)
        assertEquals(2, loads)
    }

    @Test
    fun evictPackageEvictsShortcutsAndMarksWithoutTouchingSiblingPackages() {
        val executor = ManualQueueExecutor()
        val mainQueue = ArrayDeque<Runnable>()
        var fooColor = Color.RED
        val loadsByPackage = mutableMapOf<String, Int>()
        val source = object : IconSource {
            override fun load(context: Context, target: AppTargetKey): Drawable {
                loadsByPackage[target.packageName] =
                    (loadsByPackage[target.packageName] ?: 0) + 1
                val color = if (target.packageName == "com.foo") {
                    fooColor
                } else {
                    Color.BLUE
                }
                return ColorDrawable(color)
            }

            override fun loadPackage(context: Context, packageName: String): Drawable {
                loadsByPackage[packageName] =
                    (loadsByPackage[packageName] ?: 0) + 1
                val color = if (packageName == "com.foo") fooColor else Color.BLUE
                return ColorDrawable(color)
            }
        }
        val cache = testCache(source, executor, mainQueue)

        val fooPersonal = AppTargetKey("com.foo/.Main", "com.foo")
        val fooWork = AppTargetKey("com.foo/.Main", "com.foo", userSerialNumber = 10L)
        val foobar = AppTargetKey("com.foobar/com.foobar.Main", "com.foobar")
        val otherWithFooClass = AppTargetKey("com.other/com.foo.Main", "com.other")

        cache.icon(fooPersonal, 48)
        cache.icon(fooWork, 48)
        cache.shortcutIcon(fooPersonal, "sc:id@1", 48)
        cache.shortcutIcon(fooWork, "sc-work", 48)
        cache.packageIcon("com.foo", 48)
        cache.icon(foobar, 48)
        cache.shortcutIcon(foobar, "sc-bar", 48)
        cache.packageIcon("com.foobar", 48)
        cache.icon(otherWithFooClass, 48)
        drain(executor, mainQueue)

        val foobarLoadsBefore = loadsByPackage["com.foobar"] ?: 0
        val otherLoadsBefore = loadsByPackage["com.other"] ?: 0
        val fooLoadsBefore = loadsByPackage["com.foo"] ?: 0
        assertTrue(foobarLoadsBefore > 0)
        assertTrue(otherLoadsBefore > 0)
        assertTrue(fooLoadsBefore > 0)

        fooColor = Color.YELLOW
        cache.evictPackage("com.foo")

        // Sibling package com.foobar and com.other/com.foo.Main remain cached.
        cache.icon(foobar, 48)
        cache.shortcutIcon(foobar, "sc-bar", 48)
        cache.packageIcon("com.foobar", 48)
        cache.icon(otherWithFooClass, 48)
        assertEquals(0, executor.queued.size)
        assertEquals(foobarLoadsBefore, loadsByPackage["com.foobar"])
        assertEquals(otherLoadsBefore, loadsByPackage["com.other"])

        // Every com.foo entry (app, work, shortcut, mark, package) was evicted.
        cache.icon(fooPersonal, 48)
        cache.icon(fooWork, 48)
        val reloadedShortcut = cache.shortcutIcon(fooPersonal, "sc:id@1", 48)
        cache.shortcutIcon(fooWork, "sc-work", 48)
        cache.packageIcon("com.foo", 48)
        // Personal app + work app + (shortcut + mark) * 2 + package = 7 loads.
        assertEquals(7, executor.queued.size)
        drain(executor, mainQueue)
        assertEquals(fooLoadsBefore + 7, loadsByPackage["com.foo"])

        // Rendered shortcut bitmap and its bottom-right app mark both
        // reflect the post-eviction colour.
        val renderedShortcut = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        reloadedShortcut.setBounds(0, 0, 48, 48)
        reloadedShortcut.draw(Canvas(renderedShortcut))
        assertEquals(Color.YELLOW, renderedShortcut.getPixel(12, 12))
        assertEquals(Color.YELLOW, renderedShortcut.getPixel(38, 38))
    }
}
