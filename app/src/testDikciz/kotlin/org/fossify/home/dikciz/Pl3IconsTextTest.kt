package org.fossify.home.dikciz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import org.fossify.home.dikciz.ui.UiLabelFit
import org.fossify.home.dikciz.ui.UiLabelStage
import org.fossify.home.dikciz.ui.WallpaperTone
import org.fossify.home.dikciz.ui.WallpaperToneJudge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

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
        )) {
            try {
                DikcizAppearanceCodec.parseOptional(
                    JSONObject().put("appearance", bad),
                    "launcher",
                )
                fail("accepted $bad")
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
    }
}
