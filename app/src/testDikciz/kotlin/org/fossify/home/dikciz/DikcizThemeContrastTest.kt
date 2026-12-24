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
        // Production spelling is #RRGGBBAA, alpha last
        // (DikcizStyleCodec / style renderer): #10131880
        // is rgb 101318 at alpha 80, never AARRGGBB.
        assertEquals(
            0x80101318.toInt(),
            DikcizThemeContrast.parseHexColor("#10131880"),
        )
        // Asymmetric digits pin the byte order: reading
        // this as #AARRGGBB would give 0x11223344.
        assertEquals(
            0x44112233.toInt(),
            DikcizThemeContrast.parseHexColor("#11223344"),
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
     * Every bundled theme asset, enumerated from disk and
     * read through the production codecs
     * ([DikcizThemeContrast.themePairs]): text and the
     * 10 sp reason line on the widget surface and on the
     * launcher background, the border as the non-text/icon
     * token on both. A theme file added by T5b is picked
     * up here; a new token field in the JSON fails as an
     * unknown field until its pairs are enumerated.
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
            val pairs = DikcizThemeContrast.themePairs(
                themeID,
                JSONObject(file.readText()),
            )
            assertEquals(
                "$themeID pair names",
                listOf(
                    "textOnWidget",
                    "textOnLauncherBackground",
                    "reasonLineOnWidget",
                    "reasonLineOnLauncherBackground",
                    "borderOnWidget",
                    "borderOnLauncherBackground",
                ),
                pairs.map { it.name },
            )
            val failures = DikcizThemeContrast.checkTheme(themeID, pairs)
            assertTrue(
                "$themeID contrast failures:\n" +
                    failures.joinToString("\n"),
                failures.isEmpty(),
            )
            println(
                "theme $themeID: ${pairs.size} pairs pass AA",
            )
        }
    }

    private fun themeDocument(
        widgetBackgroundColor: String = "#1C2532",
        widgetOpacity: Double = 1.0,
    ) = JSONObject(
        """
        {
          "version": 1,
          "title": "Synthetic",
          "background": { "color": "#101318" },
          "widgetStyle": {
            "background": {
              "color": "$widgetBackgroundColor",
              "opacity": $widgetOpacity
            },
            "border": {
              "color": "#6E8BAD", "radius": 16,
              "widths": { "all": 2 }
            },
            "margin": { "all": 4 },
            "padding": { "all": 8 },
            "text": {
              "color": "#F5F7FA",
              "font": { "source": "bundled", "id": "comic-neue" },
              "sizeSp": 16
            }
          }
        }
        """.trimIndent(),
    )

    private fun assertThemeRejected(
        label: String,
        document: JSONObject,
    ) {
        try {
            DikcizThemeContrast.themePairs("synthetic", document)
            fail("accepted $label")
        // detekt: the throw is the assertion under test;
        // an unchecked theme field must fail loudly.
        } catch (expected: HomeConfigException) {
            assertTrue(
                "$label: ${expected.message}",
                expected.message.orEmpty().isNotBlank(),
            )
        }
    }

    /**
     * Unknown fields fail at every level (M2): a token
     * T5b adds cannot slip past the checker unenumerated,
     * and required fields are required through the
     * production codec — no invented defaults (M1).
     */
    @Test
    fun themePairsRejectUnknownAndMissingFields() {
        // Baseline synthetic theme is accepted.
        assertEquals(
            6,
            DikcizThemeContrast.themePairs(
                "synthetic",
                themeDocument(),
            ).size,
        )
        assertThemeRejected(
            "unknown top-level field",
            themeDocument().put(
                "dialog",
                JSONObject().put("color", "#000000"),
            ),
        )
        assertThemeRejected(
            "unknown widgetStyle field",
            themeDocument().also {
                it.getJSONObject("widgetStyle")
                    .put("shadow", "#000000")
            },
        )
        assertThemeRejected(
            "unknown background field",
            themeDocument().also {
                it.getJSONObject("background")
                    .put("gradient", "#000000")
            },
        )
        assertThemeRejected(
            "unknown text field",
            themeDocument().also {
                it.getJSONObject("widgetStyle")
                    .getJSONObject("text")
                    .put("weight", 700)
            },
        )
        for (missing in listOf(
            "version", "title", "background", "widgetStyle",
        )) {
            assertThemeRejected(
                "missing $missing",
                themeDocument().also { it.remove(missing) },
            )
        }
        assertThemeRejected(
            "missing widget opacity",
            themeDocument().also {
                it.getJSONObject("widgetStyle")
                    .getJSONObject("background")
                    .remove("opacity")
            },
        )
        assertThemeRejected(
            "missing text sizeSp",
            themeDocument().also {
                it.getJSONObject("widgetStyle")
                    .getJSONObject("text")
                    .remove("sizeSp")
            },
        )
        assertThemeRejected(
            "wallpaper backdrop",
            themeDocument().also {
                it.getJSONObject("background")
                    .put("wallpaper", "wall.jpg")
            },
        )
    }

    /**
     * Opacity multiplies the colour's own alpha (M1),
     * matching the style renderer: a #RRGGBBAA surface
     * at opacity 0.5 renders at half its stated alpha,
     * not at alpha 0.5.
     */
    @Test
    fun opacityMultipliesColourAlpha() {
        assertEquals(
            0x40101318.toInt(),
            DikcizThemeContrast.applyOpacity(
                0x80101318.toInt(),
                0.5,
            ),
        )
        assertEquals(
            0xFF101318.toInt(),
            DikcizThemeContrast.applyOpacity(
                0xFF101318.toInt(),
                1.0,
            ),
        )
        assertEquals(
            0x00101318.toInt(),
            DikcizThemeContrast.applyOpacity(
                0xFF101318.toInt(),
                0.0,
            ),
        )
        // Through themePairs: widget colour alpha 0x80 at
        // opacity 0.5 gives surface alpha 0x40 over the
        // launcher backdrop, not 0x7F/0x80.
        val pairs = DikcizThemeContrast.themePairs(
            "synthetic",
            themeDocument(
                widgetBackgroundColor = "#1C253280",
                widgetOpacity = 0.5,
            ),
        )
        val textOnWidget = pairs.first { it.name == "textOnWidget" }
        assertEquals(
            0x401C2532.toInt(),
            textOnWidget.backgroundArgb,
        )
        assertEquals(
            0xFF101318.toInt(),
            textOnWidget.backdropArgb,
        )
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
