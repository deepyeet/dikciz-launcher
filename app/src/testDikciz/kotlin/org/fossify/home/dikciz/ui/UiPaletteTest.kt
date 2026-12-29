package org.fossify.home.dikciz.ui

import org.fossify.home.dikciz.DikcizAppearanceCodec
import org.fossify.home.dikciz.DikcizAppearanceConfiguration
import org.fossify.home.dikciz.HomeConfigException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** PL-1.1: role table, contrast over themes, appearance codec. */
class UiPaletteTest {

    private fun assertPaletteContrast(palette: UiPalette, label: String) {
        val textPairs = listOf(
            "onSurface/background" to (palette.onSurface to palette.background),
            "onSurface/surface" to (palette.onSurface to palette.surface),
            "onSurface/surfaceRaised" to
                (palette.onSurface to palette.surfaceRaised),
            "onSurface/surfaceStrong" to
                (palette.onSurface to palette.surfaceStrong),
            "muted/background" to
                (palette.onSurfaceMuted to palette.background),
            "muted/surface" to (palette.onSurfaceMuted to palette.surface),
            "muted/surfaceRaised" to
                (palette.onSurfaceMuted to palette.surfaceRaised),
            "onAccent/accent" to (palette.onAccent to palette.accent),
            "onAccentContainer/accentContainer" to
                (palette.onAccentContainer to palette.accentContainer),
            "onError/error" to (palette.onError to palette.error),
            "onErrorContainer/errorContainer" to
                (palette.onErrorContainer to palette.errorContainer),
            "accent/background" to (palette.accent to palette.background),
            "error/background" to (palette.error to palette.background),
        )
        for ((name, pair) in textPairs) {
            val ratio = UiColorMath.contrastRatio(pair.first, pair.second)
            assertTrue(
                "$label $name contrast $ratio below 4.5",
                ratio >= 4.5,
            )
        }
        val outlineRatio = UiColorMath.contrastRatio(
            palette.outline,
            palette.surface,
        )
        assertTrue(
            "$label outline/surface contrast $outlineRatio below 3",
            outlineRatio >= 3.0,
        )
    }

    @Test
    fun defaultPaletteMatchesPlanTable() {
        val dark = UiPalette.default(dark = true)
        assertEquals(0xFF121317.toInt(), dark.background)
        assertEquals(0xFFF8BD3C.toInt(), dark.accent)
        assertEquals(0xFF402D01.toInt(), dark.onAccent)
        val light = UiPalette.default(dark = false)
        assertEquals(0xFFF8F9FF.toInt(), light.background)
        assertEquals(0xFF7A5900.toInt(), light.accent)
        assertEquals(0xFFFFFFFF.toInt(), light.onAccent)
    }

    @Test
    fun cssVariablesKeepTransparency() {
        val css = UiPalette.default(dark = true).copy(
            surface = 0x80112233.toInt(),
            divider = 0x00445566,
        ).cssVariables()
        assertTrue(css, "--fr-surface:#11223380;" in css)
        assertTrue(css, "--fr-divider:#44556600;" in css)
        // Opaque colours keep the six digit form.
        assertTrue(css, "--fr-background:#121317;" in css)
    }

    @Test
    fun shippedThemesPassContrast() {
        val palettes = listOf(
            "default-dark" to UiPalette.default(true),
            "default-light" to UiPalette.default(false),
            "warm-dark" to UiPalette.warmPaper(true),
            "warm-light" to UiPalette.warmPaper(false),
            "slate-dark" to UiPalette.slate(true),
            "slate-light" to UiPalette.slate(false),
            "oled" to UiPalette.oled(),
            "hc-dark" to UiPalette.highContrast(true),
            "hc-light" to UiPalette.highContrast(false),
        )
        for ((label, palette) in palettes) {
            assertPaletteContrast(palette, label)
        }
        assertEquals(0xFF000000.toInt(), UiPalette.oled().background)
    }

    @Test
    fun generatedPalettesPassContrastAcrossHues() {
        // Seed hues around the wheel at several strengths:
        // tone-fixed roles must hold contrast for all of them
        // (plan 1.2 checked 13,824 palettes in simulation).
        var checked = 0
        for (hueStep in 0 until 24) {
            val hue = hueStep * 15.0
            for (chroma in listOf(0.25, 0.6, 1.0)) {
                val neutralSeed = hslSeed(hue, chroma * 0.3)
                val accentSeed = hslSeed((hue + 40.0) % 360.0, chroma)
                for (dark in listOf(true, false)) {
                    assertPaletteContrast(
                        UiPalette.fromSeeds(neutralSeed, accentSeed, dark),
                        "hue=$hue chroma=$chroma dark=$dark",
                    )
                    checked++
                }
            }
        }
        assertEquals(144, checked)
    }

    private fun hslSeed(hue: Double, saturation: Double): Int {
        val lightness = 0.5
        val chroma = (1.0 - kotlin.math.abs(2.0 * lightness - 1.0)) *
            saturation
        val x = chroma * (1.0 - kotlin.math.abs((hue / 60.0) % 2.0 - 1.0))
        val (r, g, b) = when {
            hue < 60.0 -> Triple(chroma, x, 0.0)
            hue < 120.0 -> Triple(x, chroma, 0.0)
            hue < 180.0 -> Triple(0.0, chroma, x)
            hue < 240.0 -> Triple(0.0, x, chroma)
            hue < 300.0 -> Triple(x, 0.0, chroma)
            else -> Triple(chroma, 0.0, x)
        }
        val m = lightness - chroma / 2.0
        fun byte(value: Double): Int =
            ((value + m) * 255.0).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (byte(r) shl 16) or
            (byte(g) shl 8) or byte(b)
    }

    @Test
    fun resolveDarkKeepsExistingThemeAndDefaultsNewToSystem() {
        assertEquals(true, UiTheme.resolveDark(null, false, 0xFF101318.toInt()))
        assertEquals(false, UiTheme.resolveDark(null, true, 0xFFEEF1F6.toInt()))
        assertEquals(true, UiTheme.resolveDark(null, true, null))
        assertEquals(false, UiTheme.resolveDark(null, false, null))
        assertEquals(
            false,
            UiTheme.resolveDark(UiMode.Light, true, 0xFF101318.toInt()),
        )
        assertEquals(
            true,
            UiTheme.resolveDark(UiMode.System, true, 0xFFEEF1F6.toInt()),
        )
    }

    @Test
    fun appearanceCodecWritesOnlyChangedKeys() {
        with(DikcizAppearanceCodec) {
            assertEquals(
                0,
                DikcizAppearanceConfiguration().toJson().length(),
            )
            val changed = DikcizAppearanceConfiguration(
                mode = UiMode.Light,
                haptics = false,
            ).toJson()
            assertEquals("light", changed.getString("mode"))
            assertEquals(false, changed.getBoolean("haptics"))
            assertTrue(!changed.has("reduceMotion"))
        }
        val launcher = JSONObject().put(
            "appearance",
            JSONObject().put("mode", "system")
                .put("reduceMotion", true),
        )
        val parsed = DikcizAppearanceCodec.parseOptional(
            launcher,
            "launcher",
        )
        assertEquals(UiMode.System, parsed.mode)
        assertTrue(parsed.reduceMotion)
        assertTrue(parsed.haptics)
        assertEquals(
            DikcizAppearanceConfiguration(),
            DikcizAppearanceCodec.parseOptional(JSONObject(), "launcher"),
        )
    }

    @Test
    fun appearanceCodecRejectsUnknownAndMistypedKeys() {
        for (document in listOf(
            JSONObject().put("bogus", true),
            JSONObject().put("mode", "sepia"),
            JSONObject().put("mode", 3),
            JSONObject().put("haptics", "yes"),
        )) {
            try {
                DikcizAppearanceCodec.parseOptional(
                    JSONObject().put("appearance", document),
                    "launcher",
                )
                fail("expected HomeConfigException for $document")
            } catch (expected: HomeConfigException) {
                // strict boundary
            }
        }
    }
}
