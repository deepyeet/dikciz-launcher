package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** D29-8 smart-defaults matrix and revert. */
class SmartDefaultsTest {

    private fun base(
        frecency: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
        drawer: DikcizDrawerConfiguration =
            DikcizDrawerConfiguration(),
        drawerOrganization: DikcizDrawerOrganization =
            DikcizDrawerOrganization(),
        categoryOrganization: DikcizCategoryOrganization =
            DikcizCategoryOrganization(),
        categories: DikcizCategoriesConfiguration =
            DikcizCategoriesConfiguration(),
        widgets: List<HomeWidget> = emptyList(),
        knownApps: DikcizKnownAppsSettings =
            DikcizKnownAppsSettings(),
        embeddingStudent: DikcizEmbeddingStudentSettings =
            DikcizEmbeddingStudentSettings(),
    ) = HomeConfiguration(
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
            HomePage(
                "home", "Home", PagePosition(0, 0), widgets,
            ),
        ),
        homePageID = "home",
        selectedPageID = "home",
        frecency = frecency,
        drawer = drawer,
        drawerOrganization = drawerOrganization,
        categoryOrganization = categoryOrganization,
        categories = categories,
        knownApps = knownApps,
        embeddingStudent = embeddingStudent,
    )

    private fun frequent(
        ranking: DikcizSuggestionsRanking? = null,
    ) = SuggestionsHomeWidget(
        id = "frequent",
        title = "Frequent",
        enabled = true,
        cell = DikcizGridRectangle(0, 0, 4, 3),
        ranking = ranking,
    )

    private fun twoCategories() = DikcizCategoriesConfiguration(
        categories = listOf(
            DikcizAppCategory("a", "A", emptyList()),
            DikcizAppCategory("b", "B", emptyList()),
        ),
        materialized = true,
    )

    @Test
    fun existingFlipsAmbiguousOnAndLeavesOwnerChoices() {
        val result = DikcizSmartDefaults.apply(
            base(
                frecency = DikcizFrecencyConfiguration(
                    suggestionsEnabled = false,
                    catalogAliasesEnabled = false,
                    unlockPageAutoSelect = true,
                ),
                drawer = DikcizDrawerConfiguration(
                    showSuggestions = true,
                    searchHidden = true,
                ),
                widgets = listOf(frequent()),
                categories = twoCategories(),
            ),
            DikcizSmartDefaults.Audience.Existing,
        )
        val config = result.configuration
        assertTrue(config.drawer.openKeyboard)
        assertEquals(
            "drawer.openKeyboard", result.changes.first().id,
        )
        assertTrue(config.frecency.graphSearchEnabled)
        assertTrue(config.frecency.graphSurfacesEnabled)
        assertTrue(config.frecency.queryPriorEnabled)
        assertTrue(config.frecency.chargingContext)
        assertTrue(config.frecency.bluetoothContext)
        assertTrue(config.frecency.calendarChip)
        assertTrue(config.frecency.catalogAliasesEnabled)
        // Stored false on a default-on switch is the
        // owner's choice: migration leaves it.
        assertFalse(config.frecency.suggestionsEnabled)
        // Never/leave rows untouched.
        assertTrue(config.frecency.unlockPageAutoSelect)
        assertTrue(config.drawer.showSuggestions)
        assertTrue(config.drawer.searchHidden)
        assertEquals(
            DrawerAppSortMode.Smart,
            config.drawerOrganization.withinCategorySort,
        )
        assertEquals(
            true,
            config.drawerOrganization.autoCategorizeNewApps,
        )
        // Category order and grouping are offered, not done.
        assertNull(config.drawerOrganization.categoryOrder)
        assertNull(config.categoryOrganization.drawerBrowseMode)
        assertNull(config.drawerOrganization.taxonomyAxis)
        val widget = config.pages.single().widgets.single()
            as SuggestionsHomeWidget
        assertEquals(
            DikcizSuggestionsRanking.Dynamic, widget.ranking,
        )
    }

    @Test
    fun existingKeepsNonNullChoices() {
        val result = DikcizSmartDefaults.apply(
            base(
                drawerOrganization = DikcizDrawerOrganization(
                    withinCategorySort =
                        DrawerAppSortMode.Alphabetical,
                    autoCategorizeNewApps = false,
                    taxonomyAxis = DikcizTaxonomyAxis.None,
                ),
                widgets = listOf(
                    frequent(DikcizSuggestionsRanking.Dynamic),
                ),
                categories = twoCategories(),
            ),
            DikcizSmartDefaults.Audience.Existing,
        )
        assertEquals(
            DrawerAppSortMode.Alphabetical,
            result.configuration.drawerOrganization
                .withinCategorySort,
        )
        assertEquals(
            false,
            result.configuration.drawerOrganization
                .autoCategorizeNewApps,
        )
        assertEquals(
            DikcizTaxonomyAxis.None,
            result.configuration.drawerOrganization.taxonomyAxis,
        )
        assertTrue(
            result.changes.none {
                it.id.startsWith("drawerOrganization.") ||
                    it.id.startsWith("frequent.")
            },
        )
    }

    @Test
    fun knownAppsAutoFileDefaultsOnAndTurnOnAllRestoresIt() {
        // Absent is on; Existing and Fresh leave a stored
        // false (the owner's choice) alone.
        assertTrue(DikcizKnownAppsSettings().effectiveAutoFile)
        for (audience in listOf(
            DikcizSmartDefaults.Audience.Existing,
            DikcizSmartDefaults.Audience.Fresh,
        )) {
            val result = DikcizSmartDefaults.apply(
                base(
                    knownApps = DikcizKnownAppsSettings(
                        autoFile = false,
                    ),
                ),
                audience,
            )
            assertEquals(
                false,
                result.configuration.knownApps.autoFile,
            )
            assertTrue(
                result.changes.none {
                    it.id == "knownApps.autoFile"
                },
            )
        }
        val turnedOn = DikcizSmartDefaults.apply(
            base(
                knownApps = DikcizKnownAppsSettings(
                    autoFile = false,
                ),
            ),
            DikcizSmartDefaults.Audience.TurnOnAll,
        )
        assertEquals(
            true,
            turnedOn.configuration.knownApps.autoFile,
        )
        val change = turnedOn.changes.single {
            it.id == "knownApps.autoFile"
        }
        val reverted = DikcizSmartDefaults.revert(
            turnedOn.configuration, listOf(change),
        )
        assertEquals(false, reverted.knownApps.autoFile)
    }

    @Test
    fun studentSuggestionsDefaultOnAndTurnOnAllRestores() {
        assertTrue(
            DikcizEmbeddingStudentSettings()
                .effectiveSuggestions,
        )
        for (audience in listOf(
            DikcizSmartDefaults.Audience.Existing,
            DikcizSmartDefaults.Audience.Fresh,
        )) {
            val result = DikcizSmartDefaults.apply(
                base(
                    embeddingStudent =
                        DikcizEmbeddingStudentSettings(
                            suggestions = false,
                        ),
                ),
                audience,
            )
            assertEquals(
                false,
                result.configuration.embeddingStudent
                    .suggestions,
            )
            assertTrue(
                result.changes.none {
                    it.id == "embeddingStudent.suggestions"
                },
            )
        }
        val turnedOn = DikcizSmartDefaults.apply(
            base(
                embeddingStudent =
                    DikcizEmbeddingStudentSettings(
                        suggestions = false,
                    ),
            ),
            DikcizSmartDefaults.Audience.TurnOnAll,
        )
        assertEquals(
            true,
            turnedOn.configuration.embeddingStudent
                .suggestions,
        )
        val change = turnedOn.changes.single {
            it.id == "embeddingStudent.suggestions"
        }
        val reverted = DikcizSmartDefaults.revert(
            turnedOn.configuration, listOf(change),
        )
        assertEquals(
            false, reverted.embeddingStudent.suggestions,
        )
    }

    @Test
    fun autoCategorizeNeedsTwoCategoriesForExisting() {
        val result = DikcizSmartDefaults.apply(
            base(),
            DikcizSmartDefaults.Audience.Existing,
        )
        assertNull(
            result.configuration.drawerOrganization
                .autoCategorizeNewApps,
        )
    }

    @Test
    fun freshAndTurnOnAllCoverTheMatrix() {
        for (audience in listOf(
            DikcizSmartDefaults.Audience.Fresh,
            DikcizSmartDefaults.Audience.TurnOnAll,
        )) {
            val result = DikcizSmartDefaults.apply(
                base(
                    frecency = DikcizFrecencyConfiguration(
                        suggestionsEnabled = false,
                        negativeSignals = false,
                    ),
                    drawerOrganization = DikcizDrawerOrganization(
                        withinCategorySort =
                            DrawerAppSortMode.Recent,
                        categoryOrder =
                            DrawerCategoryOrderMode.Custom,
                    ),
                    categoryOrganization =
                        DikcizCategoryOrganization(
                            drawerBrowseMode =
                                DrawerBrowseMode.Alphabetical,
                        ),
                    widgets = listOf(frequent()),
                    categories = twoCategories(),
                ),
                audience,
            )
            val config = result.configuration
            assertTrue(config.frecency.suggestionsEnabled)
            assertTrue(config.frecency.negativeSignals)
            assertEquals(
                DrawerAppSortMode.Smart,
                config.drawerOrganization.withinCategorySort,
            )
            assertEquals(
                DrawerCategoryOrderMode.Smart,
                config.drawerOrganization.categoryOrder,
            )
            assertEquals(
                DrawerBrowseMode.Grouped,
                config.categoryOrganization.drawerBrowseMode,
            )
            // Taxonomy is never set by smart defaults;
            // the starter owns it for Fresh.
            assertNull(config.drawerOrganization.taxonomyAxis)
            // Idempotent: applying again changes nothing.
            val again = DikcizSmartDefaults.apply(
                config, audience,
            )
            assertTrue(again.changes.isEmpty())
            assertEquals(config, again.configuration)
        }
    }

    @Test
    fun revertRestoresPreviousAndKeepsUnrelatedEdits() {
        val original = base(
            frecency = DikcizFrecencyConfiguration(
                pins = listOf("com.example.pin/.Main"),
                exclusions = listOf("com.example.excluded"),
            ),
            widgets = listOf(frequent()),
            categories = twoCategories(),
        )
        val applied = DikcizSmartDefaults.apply(
            original,
            DikcizSmartDefaults.Audience.Existing,
        )
        // Owner edits since: an unrelated pin change and
        // turning the keyboard back off themselves.
        val edited = applied.configuration.copy(
            drawer = applied.configuration.drawer.copy(
                openKeyboard = false,
            ),
            frecency = applied.configuration.frecency.copy(
                pins = listOf("com.example.other/.Main"),
            ),
        )
        val reverted = DikcizSmartDefaults.revert(
            edited, applied.changes,
        )
        assertFalse(reverted.drawer.openKeyboard)
        assertFalse(reverted.frecency.graphSearchEnabled)
        assertFalse(reverted.frecency.queryPriorEnabled)
        assertEquals(
            listOf("com.example.other/.Main"),
            reverted.frecency.pins,
        )
        assertEquals(
            listOf("com.example.excluded"),
            reverted.frecency.exclusions,
        )
        assertNull(
            reverted.drawerOrganization.withinCategorySort,
        )
        val widget = reverted.pages.single().widgets.single()
            as SuggestionsHomeWidget
        assertNull(widget.ranking)
    }

    @Test
    fun frequentRevertTouchesOnlyChangedWidgets() {
        // One widget already Dynamic (owner choice), one
        // unset. Undo must unset only the one apply set.
        val original = base(
            widgets = listOf(
                frequent(),
                frequent(DikcizSuggestionsRanking.Dynamic)
                    .copy(id = "frequent2"),
            ),
        )
        val applied = DikcizSmartDefaults.apply(
            original,
            DikcizSmartDefaults.Audience.Existing,
        )
        val reverted = DikcizSmartDefaults.revert(
            applied.configuration, applied.changes,
        )
        val widgets = reverted.pages.single().widgets
            .filterIsInstance<SuggestionsHomeWidget>()
        assertNull(widgets[0].ranking)
        assertEquals(
            DikcizSuggestionsRanking.Dynamic,
            widgets[1].ranking,
        )
    }

    @Test
    fun revertIgnoresForgedPreviousValues() {
        val config = base(
            drawerOrganization =
                DikcizDrawerOrganization(
                    withinCategorySort =
                        DrawerAppSortMode.Smart,
                    autoCategorizeNewApps = true,
                ),
        )
        val forged = listOf(
            DikcizSmartDefaults.Change(
                "drawerOrganization.withinCategorySort",
                0, "not-a-mode",
            ),
            DikcizSmartDefaults.Change(
                "drawerOrganization.autoCategorizeNewApps",
                0, "yes",
            ),
            DikcizSmartDefaults.Change(
                "frequent.ranking", 0, "not-json",
            ),
        )
        assertEquals(
            config,
            DikcizSmartDefaults.revert(config, forged),
        )
    }
}
