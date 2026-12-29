package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P4 remaining (NEXT-QUEUE-V3 section 9): T1b Shape A
 * grid, T2 top search bar, T3 fresh starter + first
 * day, T5b dynamic themes. T4b/T6 screens are wiring
 * over the T4a machine; source pins below hold their
 * contract points.
 */
class DikcizP4FullTest {

    @Test
    fun gridCapacityIsFourByThreeAndLegacyUnchanged() {
        val grid = DikcizSuggestionsLayoutMode.Grid
        assertEquals(
            12,
            dikcizSuggestionWidgetCapacity(8, 3, 4, grid),
        )
        assertEquals(
            12,
            dikcizSuggestionWidgetCapacity(8, 6, 4, grid),
        )
        assertEquals(
            8,
            dikcizSuggestionWidgetCapacity(8, 3, 4, null),
        )
        assertEquals(
            4,
            dikcizSuggestionWidgetCapacity(8, 1, 4, grid),
        )
        assertEquals(48, GRID_ICON_DP)
        assertEquals(12f, GRID_LABEL_SP)
    }

    @Test
    fun layoutModeAbsentDefaultNeverWrittenGridRoundTrips() {
        assertNull(
            DikcizSuggestionsWidgetCodec.parseLayoutMode(
                JSONObject(), "widget w1",
            ),
        )
        assertNull(
            DikcizSuggestionsWidgetCodec.parseLayoutMode(
                JSONObject("""{"layoutMode":null}"""),
                "widget w1",
            ),
        )
        assertEquals(
            DikcizSuggestionsLayoutMode.Grid,
            DikcizSuggestionsWidgetCodec.parseLayoutMode(
                JSONObject("""{"layoutMode":"grid"}"""),
                "widget w1",
            ),
        )
        val plain = JSONObject()
        DikcizSuggestionsWidgetCodec.write(
            plain, widget(layoutMode = null),
        )
        assertFalse(plain.has("layoutMode"))
        val gridJson = JSONObject()
        DikcizSuggestionsWidgetCodec.write(
            gridJson,
            widget(
                layoutMode = DikcizSuggestionsLayoutMode.Grid,
            ),
        )
        assertEquals("grid", gridJson.getString("layoutMode"))
        assertRejected {
            DikcizSuggestionsWidgetCodec.parseLayoutMode(
                JSONObject("""{"layoutMode":"strip"}"""),
                "widget w1",
            )
        }
        assertRejected {
            DikcizSuggestionsWidgetCodec.parseLayoutMode(
                JSONObject("""{"layoutMode":true}"""),
                "widget w1",
            )
        }
    }

    @Test
    fun maxCountTwelveNeedsGrid() {
        val grid = DikcizSuggestionsLayoutMode.Grid
        assertEquals(
            12,
            DikcizSuggestionsWidgetCodec.parseMaxCount(
                JSONObject("""{"maxCount":12}"""),
                "widget w1", grid,
            ),
        )
        assertRejected {
            DikcizSuggestionsWidgetCodec.parseMaxCount(
                JSONObject("""{"maxCount":12}"""),
                "widget w1", null,
            )
        }
        assertRejected {
            DikcizSuggestionsWidgetCodec.parseMaxCount(
                JSONObject("""{"maxCount":13}"""),
                "widget w1", grid,
            )
        }
        DikcizSuggestionsWidgetCodec.validate(
            widget(layoutMode = grid, maxCount = 12), "w1",
        )
        assertRejected {
            DikcizSuggestionsWidgetCodec.validate(
                widget(layoutMode = null, maxCount = 9), "w1",
            )
        }
    }

    @Test
    fun topSearchBarKeyToleratedNeverWritten() {
        // D29-6: the top search bar is retired. A config
        // written by an older build (true or false) still
        // loads, the key is never written back, and the
        // chrome result no longer carries it. A document
        // without the key loads in 0.117 (its codec knows
        // the key as optional).
        for (value in listOf(true, false)) {
            val parsed = DikcizChromeCodec.parseOptional(
                JSONObject(
                    "{\"chrome\":{\"topSearchBar\":" + value + "}}",
                ),
                "launcher",
            )
            val json = with(DikcizChromeCodec) { parsed.toJson() }
            assertFalse(json.has("topSearchBar"))
            val result = with(DikcizChromeCodec) {
                parsed.toResultJson(usageAccessAvailable = false)
            }
            assertFalse(result.has("topSearchBar"))
        }
        // Even a malformed legacy value is ignored, not a
        // quarantine: the bar is gone, its old setting
        // cannot break the home.
        DikcizChromeCodec.parseOptional(
            JSONObject(
                "{\"chrome\":{\"topSearchBar\":\"yes\"}}",
            ),
            "launcher",
        )
    }

    @Test
    fun freshStarterMatchesSectionNineOne() {
        val starter = DikcizStarter.applyFreshStarter(
            configuration(),
        )
        // Dock defaults untouched, reasons shown.
        assertEquals(
            DikcizDockMode.Recents, starter.chrome.dockMode,
        )
        assertEquals(8, starter.chrome.dockCount)
        assertTrue(starter.chrome.dockShowReasons)
        // D29-8 Fresh: smart features start on.
        assertTrue(starter.frecency.catalogAliasesEnabled)
        assertTrue(starter.frecency.newInstallBoostEnabled)
        // No Shizuku/Termux tiles.
        assertTrue(
            starter.chrome.chromeShortcuts.none {
                it.toggle == DikcizDockToggle.Shizuku ||
                    it.toggle == DikcizDockToggle.Termux
            },
        )
        val widgets = starter.pages.single().widgets
        assertEquals(1, widgets.size)
        val frequent = widgets.single()
            as SuggestionsHomeWidget
        assertEquals(
            DikcizSuggestionsLayoutMode.Grid,
            frequent.layoutMode,
        )
        assertEquals(4, frequent.columns)
        assertEquals(
            DikcizSuggestionsRanking.Dynamic,
            frequent.ranking,
        )
        assertTrue(frequent.showWhyLabels)
        assertEquals(3, frequent.cell.rowSpan)
    }

    @Test
    fun firstDayPicksInstalledOnlyDedupedBlockedOut() {
        val candidates = listOf(
            candidate("com.example.phone"),
            candidate("com.example.phone"),
            candidate("com.example.hidden"),
            candidate("com.example.browser"),
            candidate("com.example.camera"),
        )
        val picks = DikcizFirstDay.picks(
            candidates,
            blocked = setOf("com.example.hidden"),
            limit = 2,
        )
        assertEquals(
            listOf(
                "com.example.phone",
                "com.example.browser",
            ),
            picks.map { it.packageName },
        )
        assertTrue(
            DikcizFirstDay.picks(candidates, emptySet(), 0)
                .isEmpty(),
        )
    }

    @Test
    fun dynamicThemePalettesPassContrast() {
        assertTrue(
            DikcizDynamicThemes.passesContrast(
                DikcizDynamicThemes.SYSTEM_DARK,
            ),
        )
        assertTrue(
            DikcizDynamicThemes.passesContrast(
                DikcizDynamicThemes.SYSTEM_LIGHT,
            ),
        )
        // Pre-API-31 / unavailable colours fall back.
        assertEquals(
            DikcizDynamicThemes.SYSTEM_DARK,
            DikcizDynamicThemes.materialYouPalette(
                night = true, null, null, null, null,
            ),
        )
        // A failing derived palette falls back to System.
        assertEquals(
            DikcizDynamicThemes.SYSTEM_LIGHT,
            DikcizDynamicThemes.materialYouPalette(
                night = false,
                background = "#FFFFFF",
                surface = "#FFFFFF",
                border = "#EEEEEE",
                text = "#DDDDDD",
            ),
        )
        // A passing derived palette is kept.
        val derived = DikcizDynamicThemes.Palette(
            "#101318", "#1C2532", "#6E8BAD", "#F5F7FA",
        )
        assertEquals(
            derived,
            DikcizDynamicThemes.materialYouPalette(
                night = true,
                background = derived.background,
                surface = derived.surface,
                border = derived.border,
                text = derived.text,
            ),
        )
    }

    @Test
    fun renderedTextColourFollowsThemeTokens() {
        // B1: surfaces draw the token the checker proves.
        val light = DikcizDynamicThemes.SYSTEM_LIGHT
        val rendered = DikcizRenderedText.argb(
            light.text, DikcizRenderedText.WHITE_ARGB,
        )
        assertEquals(
            DikcizThemeContrast.parseHexColor(light.text),
            rendered,
        )
        assertTrue(rendered != DikcizRenderedText.WHITE_ARGB)
        assertTrue(
            LauncherDesignTokens.contrastRatio(
                rendered,
                DikcizThemeContrast.parseHexColor(
                    light.surface,
                ),
            ) >= DikcizThemeContrast.NORMAL_TEXT_RATIO,
        )
        // Hint softened over its surface still passes AA.
        val surface = DikcizThemeContrast.parseHexColor(
            light.surface,
        )
        assertTrue(
            LauncherDesignTokens.contrastRatio(
                DikcizRenderedText.hintArgb(rendered, surface),
                surface,
            ) >= DikcizThemeContrast.NORMAL_TEXT_RATIO,
        )
        // Shadow separates both polarities.
        assertEquals(
            DikcizRenderedText.BLACK_ARGB,
            DikcizRenderedText.shadowArgb(
                DikcizRenderedText.WHITE_ARGB,
            ),
        )
        assertEquals(
            DikcizRenderedText.WHITE_ARGB,
            DikcizRenderedText.shadowArgb(rendered),
        )
        // Taskbar: wallpaper backdrop keeps white; a known
        // light backdrop adopts the dark theme text; white
        // theme text on that backdrop falls back to black.
        assertEquals(
            DikcizRenderedText.WHITE_ARGB,
            DikcizRenderedText.dockArgb(light.text, null),
        )
        assertEquals(
            rendered,
            DikcizRenderedText.dockArgb(
                light.text, light.background,
            ),
        )
        assertEquals(
            DikcizRenderedText.BLACK_ARGB,
            DikcizRenderedText.dockArgb(
                "#FFFFFF", light.background,
            ),
        )
        // No hardcoded white text left on themed surfaces.
        for (name in listOf(
            "DikcizSuggestionStripView.kt",
            "DikcizDockView.kt",
        )) {
            assertFalse(source(name).contains("Color.WHITE"))
            assertTrue(source(name).contains("textColorArgb"))
        }
        // D29-6: no top search bar file remains.
        assertFalse(
            java.io.File(
                "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizTopSearchBar.kt",
            ).exists() || java.io.File(
                "app/src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizTopSearchBar.kt",
            ).exists(),
        )
    }

    @Test
    fun restoreGateQueuesExitUntilQuiescence() {
        // B2: Skip/Cancel mid-flight queue, never apply;
        // a second Restore tap cannot queue a flight.
        val gate = DikcizWalkthroughRestoreGate()
        assertTrue(
            gate.requestExit(WalkthroughRestoreExit.Skip),
        )
        assertTrue(gate.tryStart())
        assertFalse(gate.tryStart())
        assertFalse(
            gate.requestExit(WalkthroughRestoreExit.Skip),
        )
        assertEquals(
            WalkthroughRestoreExit.Skip, gate.complete(),
        )
        assertFalse(gate.inFlight)
        // Next flight starts clean; no queued exit leaks.
        assertTrue(gate.tryStart())
        assertNull(gate.complete())
        // Cancel queues the same way.
        assertTrue(gate.tryStart())
        assertFalse(
            gate.requestExit(WalkthroughRestoreExit.Cancel),
        )
        assertEquals(
            WalkthroughRestoreExit.Cancel, gate.complete(),
        )
        val ui = source("DikcizWalkthroughUi.kt")
        assertTrue(ui.contains("gate.requestExit"))
        assertTrue(ui.contains("gate.tryStart"))
        assertTrue(ui.contains("gate.complete"))
        assertFalse(ui.contains("generation"))
    }

    @Test
    fun dynamicThemeIDsWinOverSameNamedFiles() {
        fun theme(id: String) = DikcizTheme(
            id = id,
            title = id,
            launcherBackground =
                DikcizLauncherBackground(color = "#000000"),
            widgetStyle = DikcizStyle(),
        )
        val merged = dikcizThemeCatalogThemes(
            listOf(
                theme("system"), theme("custom"),
                theme("material-you"),
            ),
            listOf(theme("system"), theme("material-you")),
        )
        assertEquals(
            listOf("custom", "system", "material-you"),
            merged.map { it.id },
        )
    }

    @Test
    fun walkthroughAndRestrictedHelpWiringPins() {
        val ui = source("DikcizWalkthroughUi.kt")
        // Progress in private prefs, never the config.
        assertTrue(ui.contains("getSharedPreferences"))
        assertTrue(ui.contains("writeFreshStarterIfAbsent"))
        assertTrue(ui.contains("hasExistingConfiguration"))
        // No Muse branding in starter/introduction (ST-F4).
        assertFalse(ui.contains("Muse"))
        assertFalse(source("DikcizStarter.kt").contains("Muse"))
        // B3: every way out of the theme list returns to the
        // Look step (a page of the introduction since PL-8).
        assertTrue(ui.contains("onBack = returnToStyle"))
        assertTrue(ui.contains("onCancel = returnToStyle"))
        assertTrue(
            source("DikcizSettingsDialogs.kt")
                .contains("onDismiss: () -> Unit"),
        )
        // Restricted-settings help path (T6).
        assertTrue(
            ui.contains(
                "ACTION_APPLICATION_DETAILS_SETTINGS",
            ),
        )
        val strings = resource("strings_p4.xml")
        assertTrue(strings.contains("Allow restricted settings"))
        assertFalse(strings.contains("Muse"))
        // Fresh-only seeding: reconcile keeps old starter.
        val store = source("HomeConfigStore.kt")
        assertTrue(store.contains("saveFreshStarter()"))
        assertTrue(store.contains("reconcileBundledStarter"))
        // N6: fresh shape is not a pristine bundled starter.
        assertTrue(store.contains("isPristine = false"))
        // N1: intent/progress durable via commit().
        assertTrue(ui.contains(".commit()"))
        assertFalse(ui.contains(".apply()"))
        // N4: restore copy matches the path form.
        assertFalse(strings.contains("Choose backup file"))
        assertTrue(strings.contains("Restore from this file"))
    }

    private fun candidate(packageName: String) =
        DikcizFirstDay.Candidate(
            component = "$packageName/.Main",
            packageName = packageName,
            label = packageName,
        )

    private fun widget(
        layoutMode: DikcizSuggestionsLayoutMode?,
        maxCount: Int? = null,
    ) = SuggestionsHomeWidget(
        id = "w1",
        title = "Frequent",
        enabled = true,
        cell = DikcizGridRectangle(0, 0, 8, 3),
        maxCount = maxCount,
        columns = 4,
        layoutMode = layoutMode,
    )

    private fun configuration() = HomeConfiguration(
        version = 1,
        limits = DikcizLimits(
            maxConfigBytes = 1_000_000,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 262_144,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 64,
            maxPages = 16,
            maxTextCharacters = 4096,
            maxTitleCharacters = 128,
            maxWidgetsPerPage = 64,
        ),
        logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
        ),
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        pages = listOf(
            HomePage("home", "Home", PagePosition(0, 0), emptyList()),
        ),
        homePageID = "home",
        selectedPageID = "home",
    )

    private fun source(name: String): String {
        val direct = File(
            "src/dikciz/kotlin/org/fossify/home/dikciz/$name",
        )
        val fromRoot = File(
            "app/src/dikciz/kotlin/org/fossify/home/dikciz/$name",
        )
        return (direct.takeIf { it.exists() } ?: fromRoot)
            .readText()
    }

    private fun resource(name: String): String {
        val direct = File("src/dikciz/res/values/$name")
        val fromRoot = File("app/src/dikciz/res/values/$name")
        return (direct.takeIf { it.exists() } ?: fromRoot)
            .readText()
    }

    private fun assertRejected(block: () -> Unit) {
        try {
            block()
            fail("expected HomeConfigException")
        // detekt: rejection is the assertion
        } catch (expected: HomeConfigException) {
            // Strict boundary held.
        }
    }
}
