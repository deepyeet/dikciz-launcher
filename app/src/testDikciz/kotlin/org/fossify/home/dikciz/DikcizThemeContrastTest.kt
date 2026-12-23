package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P4-T5a (NEXT-QUEUE-V3 §9.5): WCAG AA contrast for every
 * text and icon token pair of every theme — 4.5:1 normal
 * text (the 10 sp reason line included), 3:1 large text
 * and icons. Theme colours for T5b are not decided yet,
 * so this pins the checker itself, every bundled theme
 * that ships today (read from the asset JSON, so a theme
 * added later is checked without editing this test), and
 * the dialog palette pairs that render today.
 */
class DikcizThemeContrastTest {

    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    private fun pair(
        name: String = "pair",
        foreground: Int = white,
        background: Int = black,
        kind: ThemePairKind = ThemePairKind.Text,
        sizeSp: Float = ThemeColorPair.DEFAULT_TEXT_SP,
        bold: Boolean = false,
        backdrop: Int? = null,
    ) = ThemeColorPair(
        name, foreground, background, kind, sizeSp, bold, backdrop,
    )

    @Test
    fun thresholdsByKindAndSize() {
        assertEquals(
            4.5,
            DikcizThemeContrast.requiredRatio(pair()),
            0.0,
        )
        // Large text: 24 sp, or 18.66 sp bold (WCAG AA).
        assertEquals(
            3.0,
            DikcizThemeContrast.requiredRatio(pair(sizeSp = 24f)),
            0.0,
        )
        assertEquals(
            4.5,
            DikcizThemeContrast.requiredRatio(pair(sizeSp = 23.9f)),
            0.0,
        )
        assertEquals(
            3.0,
            DikcizThemeContrast.requiredRatio(
                pair(sizeSp = 18.66f, bold = true),
            ),
            0.0,
        )
        assertEquals(
            4.5,
            DikcizThemeContrast.requiredRatio(
                pair(sizeSp = 18.66f, bold = false),
            ),
            0.0,
        )
        assertEquals(
            4.5,
            DikcizThemeContrast.requiredRatio(
                pair(sizeSp = 18.5f, bold = true),
            ),
            0.0,
        )
        assertEquals(
            3.0,
            DikcizThemeContrast.requiredRatio(
                pair(kind = ThemePairKind.Icon),
            ),
            0.0,
        )
        // The reason line is 10 sp: always normal text,
        // even if a caller claims a large size for it.
        assertEquals(
            4.5,
            DikcizThemeContrast.requiredRatio(
                pair(
                    kind = ThemePairKind.ReasonLine,
                    sizeSp = ThemeColorPair.REASON_LINE_SP,
                ),
            ),
            0.0,
        )
        assertEquals(
            4.5,
            DikcizThemeContrast.requiredRatio(
                pair(kind = ThemePairKind.ReasonLine, sizeSp = 30f),
            ),
            0.0,
        )
    }

    @Test
    fun boundaryGreysPassAndFailAtAa() {
        // #767676 on white is the canonical 4.54:1 AA grey;
        // one step lighter, #777777, is 4.48:1 and fails
        // normal text but passes as an icon.
        val passing = pair(
            foreground = DikcizThemeContrast.parseHexColor("#767676"),
            background = white,
        )
        assertEquals(
            null,
            DikcizThemeContrast.checkPair("t", passing),
        )
        val failing = pair(
            foreground = DikcizThemeContrast.parseHexColor("#777777"),
            background = white,
        )
        val failure = DikcizThemeContrast.checkPair("t", failing)
        assertTrue(failure != null)
        assertEquals(4.48, failure!!.ratio, 0.01)
        assertEquals(4.5, failure.requiredRatio, 0.0)
        assertEquals(
            null,
            DikcizThemeContrast.checkPair(
                "t",
                failing.copy(kind = ThemePairKind.Icon),
            ),
        )
        // Identical colours are 1:1 and fail every kind.
        for (kind in ThemePairKind.entries) {
            assertTrue(
                "$kind",
                DikcizThemeContrast.checkPair(
                    "t",
                    pair(foreground = white, background = white, kind = kind),
                ) != null,
            )
        }
    }

    @Test
    fun alphaIsCompositedNotIgnored() {
        // Half-transparent white over black renders as
        // #808080 (~5.32:1), not as white (21:1).
        assertEquals(
            0xFF808080.toInt(),
            DikcizThemeContrast.compositeOver(0x80FFFFFF.toInt(), black),
        )
        assertEquals(
            black,
            DikcizThemeContrast.compositeOver(0x00FFFFFF, black),
        )
        assertEquals(
            white,
            DikcizThemeContrast.compositeOver(white, black),
        )
        // Faint white text that would pass if alpha were
        // ignored fails once composited.
        val faint = pair(foreground = 0x40FFFFFF, background = black)
        assertTrue(DikcizThemeContrast.checkPair("t", faint) != null)
        // A translucent background is unprovable without
        // its backdrop, and provable with one.
        val translucentSurface = pair(
            foreground = white,
            background = 0x80000000.toInt(),
        )
        val unprovable = DikcizThemeContrast.checkPair(
            "t",
            translucentSurface,
        )
        assertTrue(unprovable != null)
        assertTrue(unprovable!!.problem.contains("unprovable"))
        assertEquals(
            null,
            DikcizThemeContrast.checkPair(
                "t",
                translucentSurface.copy(backdropArgb = black),
            ),
        )
        // A translucent backdrop proves nothing either.
        assertTrue(
            DikcizThemeContrast.checkPair(
                "t",
                translucentSurface.copy(
                    backdropArgb = 0x80000000.toInt(),
                ),
            ) != null,
        )
    }

    @Test
    fun structuralProblemsAreFailures() {
        assertTrue(
            DikcizThemeContrast.checkTheme("t", emptyList())
                .any { it.problem.contains("no colour pairs") },
        )
        val complete = listOf(
            pair(name = "text"),
            pair(name = "icon", kind = ThemePairKind.Icon),
            pair(name = "reason", kind = ThemePairKind.ReasonLine),
        )
        assertEquals(
            emptyList<ThemeContrastFailure>(),
            DikcizThemeContrast.checkTheme("t", complete),
        )
        // Missing a kind cannot prove §9.5.
        for (missing in ThemePairKind.entries) {
            val failures = DikcizThemeContrast.checkTheme(
                "t",
                complete.filter { it.kind != missing },
            )
            assertTrue(
                "$missing: $failures",
                failures.any { it.problem.contains("no $missing pair") },
            )
        }
        val duplicated = complete + pair(name = "text")
        assertTrue(
            DikcizThemeContrast.checkTheme("t", duplicated)
                .any { it.problem.contains("duplicate pair name 'text'") },
        )
    }

    @Test
    fun parseHexColorAcceptsThemeSpellingsOnly() {
        assertEquals(
            0xFF101318.toInt(),
            DikcizThemeContrast.parseHexColor("#101318"),
        )
        assertEquals(
            0x80101318.toInt(),
            DikcizThemeContrast.parseHexColor("#80101318"),
        )
        for (bad in listOf("101318", "#10131", "#1013180", "#GGGGGG", "")) {
            try {
                DikcizThemeContrast.parseHexColor(bad)
                fail("accepted '$bad'")
            // detekt: the throw is the assertion under test;
            // a loud failure, never a default colour.
            } catch (expected: IllegalArgumentException) {
            }
        }
    }

    /**
     * Every bundled theme asset, enumerated from disk:
     * text and the 10 sp reason line on the widget surface
     * and on the launcher background, the border as the
     * non-text/icon token on both. A theme file added by
     * T5b is picked up here; new token fields in the JSON
     * must add their pairs here in the same change.
     */
    @Test
    fun everyBundledThemePassesAa() {
        val directory = listOf(
            "src/dikciz/assets/themes",
            "app/src/dikciz/assets/themes",
        ).map(::File).firstOrNull { it.isDirectory }
        assertTrue("bundled themes directory not found", directory != null)
        val files = directory!!.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension == "json" }
            .sortedBy { it.name }
        assertTrue(
            "expected at least the two shipped themes, " +
                "found ${files.map { it.name }}",
            files.size >= 2,
        )
        for (file in files) {
            val themeID = file.nameWithoutExtension
            val document = JSONObject(file.readText())
            val launcherBackground = DikcizThemeContrast.parseHexColor(
                document.getJSONObject("background").getString("color"),
            )
            val widgetStyle = document.getJSONObject("widgetStyle")
            val widgetBackgroundJson =
                widgetStyle.getJSONObject("background")
            var widgetBackground = DikcizThemeContrast.parseHexColor(
                widgetBackgroundJson.getString("color"),
            )
            // Opacity below 1 makes the surface translucent
            // over the launcher background (the backdrop).
            val opacity = widgetBackgroundJson.optDouble("opacity", 1.0)
            if (opacity < 1.0) {
                val alpha = (opacity * 255).toInt()
                    .coerceIn(0, 255)
                widgetBackground =
                    (alpha shl 24) or (widgetBackground and 0x00FFFFFF)
            }
            val border = DikcizThemeContrast.parseHexColor(
                widgetStyle.getJSONObject("border").getString("color"),
            )
            val textJson = widgetStyle.getJSONObject("text")
            val text = DikcizThemeContrast.parseHexColor(
                textJson.getString("color"),
            )
            val textSizeSp = textJson.optDouble(
                "sizeSp",
                ThemeColorPair.DEFAULT_TEXT_SP.toDouble(),
            ).toFloat()
            val pairs = listOf(
                pair(
                    name = "textOnWidget",
                    foreground = text,
                    background = widgetBackground,
                    sizeSp = textSizeSp,
                    backdrop = launcherBackground,
                ),
                pair(
                    name = "textOnLauncherBackground",
                    foreground = text,
                    background = launcherBackground,
                    sizeSp = textSizeSp,
                ),
                pair(
                    name = "reasonLineOnWidget",
                    foreground = text,
                    background = widgetBackground,
                    kind = ThemePairKind.ReasonLine,
                    sizeSp = ThemeColorPair.REASON_LINE_SP,
                    backdrop = launcherBackground,
                ),
                pair(
                    name = "reasonLineOnLauncherBackground",
                    foreground = text,
                    background = launcherBackground,
                    kind = ThemePairKind.ReasonLine,
                    sizeSp = ThemeColorPair.REASON_LINE_SP,
                ),
                pair(
                    name = "borderOnWidget",
                    foreground = border,
                    background = widgetBackground,
                    kind = ThemePairKind.Icon,
                    backdrop = launcherBackground,
                ),
                pair(
                    name = "borderOnLauncherBackground",
                    foreground = border,
                    background = launcherBackground,
                    kind = ThemePairKind.Icon,
                ),
            )
            val failures = DikcizThemeContrast.checkTheme(themeID, pairs)
            assertTrue(
                "$themeID contrast failures:\n" +
                    failures.joinToString("\n"),
                failures.isEmpty(),
            )
            println(
                "theme $themeID: ${pairs.size} pairs pass AA " +
                    "(text %.2f:1 on widget)".format(
                        LauncherDesignTokens.contrastRatio(
                            text,
                            DikcizThemeContrast.compositeOver(
                                widgetBackground,
                                launcherBackground,
                            ),
                        ),
                    ),
            )
        }
    }

    /**
     * The dialog palette that renders today: every label
     * colour on both dialog surfaces, the primary button
     * label on its accent fill, and the reason line in the
     * muted colour. This is the pair list T5b themes must
     * keep passing when the palette becomes theme-driven.
     */
    @Test
    fun dialogPalettePairsPassAa() {
        val surfaces = listOf(
            "background" to DikcizDialogPalette.BACKGROUND,
            "surface" to DikcizDialogPalette.SURFACE,
        )
        val labelColours = listOf(
            "foreground" to DikcizDialogPalette.FOREGROUND,
            "muted" to DikcizDialogPalette.MUTED,
            "accent" to DikcizDialogPalette.ACCENT,
            "destructive" to DikcizDialogPalette.DESTRUCTIVE,
            "error" to DikcizDialogPalette.ERROR,
        )
        val pairs = mutableListOf<ThemeColorPair>()
        for ((surfaceName, surface) in surfaces) {
            for ((labelName, label) in labelColours) {
                pairs += pair(
                    name = "$labelName" + "On" +
                        surfaceName.replaceFirstChar { it.uppercase() },
                    foreground = label,
                    background = surface,
                )
            }
            pairs += pair(
                name = "reasonLineOn" +
                    surfaceName.replaceFirstChar { it.uppercase() },
                foreground = DikcizDialogPalette.MUTED,
                background = surface,
                kind = ThemePairKind.ReasonLine,
                sizeSp = ThemeColorPair.REASON_LINE_SP,
            )
            pairs += pair(
                name = "iconOn" +
                    surfaceName.replaceFirstChar { it.uppercase() },
                foreground = DikcizDialogPalette.FOREGROUND,
                background = surface,
                kind = ThemePairKind.Icon,
            )
        }
        pairs += pair(
            name = "primaryLabelOnAccent",
            foreground = DikcizDialogPalette.textColor(
                DikcizButtonRole.Primary,
            ),
            background = DikcizDialogPalette.fillColor(
                DikcizButtonRole.Primary,
            ),
        )
        val failures = DikcizThemeContrast.checkTheme(
            "dialog-palette",
            pairs,
        )
        assertTrue(
            "dialog palette contrast failures:\n" +
                failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }
}
