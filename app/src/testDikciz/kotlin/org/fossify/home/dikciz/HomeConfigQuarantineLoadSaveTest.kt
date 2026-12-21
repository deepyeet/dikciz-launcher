package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P1.5-T2 load/save quarantine (spec v2.1 Decisions 1-5, RB1-RB6,
 * RNB2): three tiers, non-clobbering saves, freshness guard,
 * profiles, frecency privacy, journal gates and removal archive.
 */
class HomeConfigQuarantineLoadSaveTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private var environmentCount = 0

    private fun environment(): HomeStorageEnvironment {
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        environmentCount += 1
        return HomeStorageEnvironment(
            sharedStorageRoot =
                temporary.newFolder("shared$environmentCount"),
            appPrivateFilesDir =
                temporary.newFolder("files$environmentCount"),
            hasSharedStorageAccess = { true },
            openAsset = { name -> File(assets, name).inputStream() },
        )
    }

    private fun cell(column: Int, row: Int, columnSpan: Int = 2, rowSpan: Int = 1) =
        DikcizGridRectangle(column, row, columnSpan, rowSpan)

    private fun seed(
        environment: HomeStorageEnvironment,
        transform: (HomeConfiguration) -> HomeConfiguration = { it },
    ): Pair<HomeConfigStore, HomeConfiguration> {
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        val custom = transform(
            starter.copy(
                homePageID = "home",
                selectedPageID = "home",
                pages = listOf(
                    HomePage(
                        id = "home",
                        title = "Home",
                        position = PagePosition(0, 0),
                        widgets = listOf(
                            SuggestionsHomeWidget(
                                id = "w1",
                                title = "Suggestions",
                                enabled = true,
                                cell = cell(0, 0),
                            ),
                            HtmlHomeWidget(
                                id = "h1",
                                title = "Html",
                                html = "<p>hi</p>",
                                enabled = true,
                                cell = cell(0, 1, columnSpan = 4, rowSpan = 2),
                            ),
                        ),
                    ),
                    HomePage(
                        id = "custom",
                        title = "Custom",
                        position = PagePosition(1, 0),
                        widgets = emptyList(),
                    ),
                ),
            ),
        )
        store.save(
            custom,
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        return store to store.loadOrCreate()
    }

    private fun ownerUndo(command: String = "testEdit") =
        DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), command)

    private fun scopedUndo(command: String = "testEdit") =
        DikcizUndoContext(
            actorLabel = "token:scoped",
            actorKind = "scopedToken",
            commandType = command,
            owner = false,
        )

    private fun widgetFile(store: HomeConfigStore, page: String, id: String) =
        File(store.configurationDirectory, "pages/$page/widgets/$id.json")

    private fun pageFile(store: HomeConfigStore, page: String) =
        File(store.configurationDirectory, "pages/$page/page.json")

    private fun manifest(store: HomeConfigStore): JSONObject =
        JSONObject(store.configurationFile.readText())

    private fun writeManifest(store: HomeConfigStore, root: JSONObject) {
        store.configurationFile.writeText(root.toString(2))
    }

    private fun launcher(root: JSONObject): JSONObject =
        root.getJSONObject("launcher")

    private fun home(root: JSONObject): JSONObject =
        launcher(root).getJSONObject("home")

    private fun archiveSnapshots(
        environment: HomeStorageEnvironment,
    ): List<File> =
        File(environment.appPrivateFilesDir, "quarantine-archive")
            .listFiles().orEmpty().filter { it.isDirectory }

    @Test
    fun corruptWidgetBecomesPlaceholderAndUnrelatedSavePreservesRaw() {
        val environment = environment()
        val (store, clean) = seed(environment)
        assertTrue(store.recordRenderedLastGood(clean))
        val lastGoodBytes = store.lastGoodSnapshotFile.readBytes()
        val file = widgetFile(store, "home", "w1")
        val corrupt = JSONObject(file.readText())
        corrupt.put("type", "bogusType")
        file.writeText(corrupt.toString(2))
        val rawBytes = file.readBytes()

        val loaded = store.loadOrCreate()
        val placeholder = loaded.pages.first { it.id == "home" }
            .widgets.filterIsInstance<QuarantinedHomeWidget>()
            .single()
        assertEquals("w1", placeholder.id)
        assertEquals("", placeholder.title)
        assertEquals(cell(0, 0), placeholder.cell)
        // Clean document omits the placeholder entirely.
        val document = store.configurationDocument(loaded)
        assertFalse(document.toString().contains("\"w1\""))
        assertTrue(loaded.quarantineDigest().isNotEmpty())

        // Unrelated edit: raw file, manifest order and last-good
        // all stay byte-identical.
        val renamed = loaded.copy(
            pages = loaded.pages.map { page ->
                if (page.id == "custom") page.copy(title = "Renamed") else page
            },
        )
        store.save(renamed, ownerUndo(), knownBefore = loaded)
        assertTrue(rawBytes.contentEquals(file.readBytes()))
        assertTrue(lastGoodBytes.contentEquals(store.lastGoodSnapshotFile.readBytes()))
        val pageJson = JSONObject(pageFile(store, "home").readText())
        assertEquals(
            listOf("w1", "h1"),
            (0 until pageJson.getJSONArray("widgets").length()).map {
                pageJson.getJSONArray("widgets").getString(it)
            },
        )
        val reloaded = store.loadOrCreate()
        assertEquals(1, reloaded.quarantineReport.count)
        assertEquals(
            "Renamed",
            reloaded.pages.first { it.id == "custom" }.title,
        )
    }

    @Test
    fun missingWidgetIsUnplacedAndRemovalArchives() {
        val environment = environment()
        val (store, _) = seed(environment)
        widgetFile(store, "home", "w1").delete()
        val loaded = store.loadOrCreate()
        val unplaced = loaded.pages.first { it.id == "home" }
            .quarantinedUnplacedWidgets.single()
        assertEquals("w1", unplaced.id)
        assertFalse(unplaced.isDuplicateTwin)

        val after = store.removeQuarantinedUnplacedWidget(
            "home",
            "w1",
            ownerUndo("remove"),
        )
        assertTrue(after.quarantineReport.isEmpty)
        assertEquals(1, archiveSnapshots(environment).size)
        assertTrue(
            File(
                archiveSnapshots(environment).single(),
                "manifest.json",
            ).isFile,
        )
        val pageJson = JSONObject(pageFile(store, "home").readText())
        assertEquals(
            listOf("h1"),
            (0 until pageJson.getJSONArray("widgets").length()).map {
                pageJson.getJSONArray("widgets").getString(it)
            },
        )
    }

    @Test
    fun badCellAndOverlapBecomeUnplaced() {
        val environment = environment()
        val (store, _) = seed(environment)
        val w1 = JSONObject(widgetFile(store, "home", "w1").readText())
        w1.getJSONObject("cell").put("column", 99)
        widgetFile(store, "home", "w1").writeText(w1.toString(2))
        var loaded = store.loadOrCreate()
        assertEquals(
            listOf("w1"),
            loaded.pages.first { it.id == "home" }
                .quarantinedUnplacedWidgets.map { it.id },
        )

        val environment2 = environment()
        val (store2, _) = seed(environment2)
        val h1 = JSONObject(widgetFile(store2, "home", "h1").readText())
        h1.put(
            "cell",
            JSONObject().put("column", 0).put("row", 0)
                .put("columnSpan", 2).put("rowSpan", 1),
        )
        widgetFile(store2, "home", "h1").writeText(h1.toString(2))
        loaded = store2.loadOrCreate()
        val homePage = loaded.pages.first { it.id == "home" }
        assertEquals(listOf("w1"), homePage.widgets.map { it.id })
        assertEquals(
            listOf("h1"),
            homePage.quarantinedUnplacedWidgets.map { it.id },
        )
    }

    @Test
    fun duplicateWidgetTwinRemovalLeavesHealthyTwin() {
        val environment = environment()
        val (store, _) = seed(environment)
        val pageJson = JSONObject(pageFile(store, "home").readText())
        pageJson.put("widgets", JSONArray(listOf("w1", "h1", "w1")))
        pageFile(store, "home").writeText(pageJson.toString(2))
        val healthyBytes = widgetFile(store, "home", "w1").readBytes()

        val loaded = store.loadOrCreate()
        val twin = loaded.pages.first { it.id == "home" }
            .quarantinedUnplacedWidgets.single()
        assertTrue(twin.isDuplicateTwin)
        val after = store.removeQuarantinedUnplacedWidget(
            "home",
            "w1",
            ownerUndo("removeTwin"),
        )
        assertTrue(after.quarantineReport.isEmpty)
        assertTrue(
            healthyBytes.contentEquals(
                widgetFile(store, "home", "w1").readBytes(),
            ),
        )
        assertEquals(
            listOf("w1", "h1"),
            after.pages.first { it.id == "home" }.widgets.map { it.id },
        )
    }

    @Test
    fun corruptHtmlStateQuarantinesAndHealFlipsDigest() {
        val environment = environment()
        val (store, _) = seed(environment)
        val stateFile = File(
            store.configurationDirectory,
            "pages/home/widgets/h1/state.json",
        )
        assertTrue(stateFile.isFile)
        val originalState = stateFile.readText()
        stateFile.writeText("{broken state")
        val loaded = store.loadOrCreate()
        assertEquals(
            listOf("h1"),
            loaded.pages.first { it.id == "home" }.widgets
                .filterIsInstance<QuarantinedHomeWidget>().map { it.id },
        )
        val brokenDigest = loaded.quarantineDigest()
        // State-only external heal: digest flips / quarantine clears.
        stateFile.writeText(originalState)
        val healed = store.loadOrCreate()
        assertTrue(healed.quarantineReport.isEmpty)
        assertEquals("", healed.quarantineDigest())
        assertTrue(brokenDigest.isNotEmpty())
    }

    @Test
    fun corruptPageSelectionFallbackAndExplicitStick() {
        val environment = environment()
        val (store, _) = seed(environment) {
            it.copy(homePageID = "custom", selectedPageID = "custom")
        }
        pageFile(store, "custom").writeText("{broken page")
        val loaded = store.loadOrCreate()
        assertEquals(listOf("home"), loaded.pages.map { it.id })
        assertEquals(listOf("custom"), loaded.quarantinedPages.map { it.pageId })
        assertEquals("home", loaded.selectedPageID)
        assertEquals("home", loaded.homePageID)

        // Unrelated save keeps original selection in the manifest.
        store.save(
            loaded.copy(
                pages = loaded.pages.map { it.copy(title = "Home2") },
            ),
            ownerUndo(),
            knownBefore = loaded,
        )
        var root = manifest(store)
        assertEquals("custom", home(root).getString("selectedPageId"))
        assertEquals("custom", home(root).getString("homePageId"))
        assertEquals(
            listOf("home", "custom"),
            (0 until home(root).getJSONArray("pages").length()).map {
                home(root).getJSONArray("pages").getString(it)
            },
        )

        // Explicit select/set-home of the fallback sticks.
        val current = store.loadOrCreate()
        val explicit = current.copy(
            quarantinedSelectionState =
                current.quarantinedSelectionState?.copy(
                    selectionExplicitlyChanged = true,
                    homeExplicitlyChanged = true,
                ),
        )
        store.save(explicit, ownerUndo(), knownBefore = current)
        root = manifest(store)
        assertEquals("home", home(root).getString("selectedPageId"))
        assertEquals("home", home(root).getString("homePageId"))
    }

    @Test
    fun duplicatePageTwinAndDuplicatePosition() {
        val environment = environment()
        val (store, _) = seed(environment)
        val root = manifest(store)
        home(root).put("pages", JSONArray(listOf("home", "custom", "custom")))
        writeManifest(store, root)
        var loaded = store.loadOrCreate()
        assertEquals(1, loaded.quarantinedPages.size)
        assertTrue(loaded.quarantinedPages.single().isDuplicateTwin)
        val after = store.removeQuarantinedPage("custom", ownerUndo("rm"))
        assertTrue(after.quarantineReport.isEmpty)
        assertEquals(
            listOf("home", "custom"),
            after.pages.map { it.id },
        )

        val environment2 = environment()
        val (store2, _) = seed(environment2)
        val customPage = JSONObject(pageFile(store2, "custom").readText())
        customPage.put(
            "position",
            JSONObject().put("column", 0).put("row", 0),
        )
        pageFile(store2, "custom").writeText(customPage.toString(2))
        loaded = store2.loadOrCreate()
        assertEquals(listOf("home"), loaded.pages.map { it.id })
        assertEquals(
            listOf("custom"),
            loaded.quarantinedPages.map { it.pageId },
        )
        assertFalse(loaded.quarantinedPages.single().isDuplicateTwin)
    }

    @Test
    fun profilesRoundTripPreservesQuarantinedRefs() {
        val environment = environment()
        val (store, _) = seed(environment) {
            it.copy(
                profiles = DikcizProfilesConfiguration(
                    activeProfileId = "default",
                    profiles = listOf(
                        DikcizLayoutProfile(
                            id = "default",
                            title = "Default",
                            pageIds = listOf("home", "custom"),
                            homePageId = "home",
                            selectedPageId = "home",
                        ),
                    ),
                ),
            )
        }
        pageFile(store, "custom").writeText("{broken")
        val loaded = store.loadOrCreate()
        assertEquals(
            listOf("home", "custom"),
            loaded.profiles.profiles.single().pageIds,
        )
        // Clean document filters the quarantined ref only there.
        val cleanProfiles = store.configurationDocument(loaded)
            .getJSONObject("launcher").getJSONObject("profiles")
            .getJSONArray("profiles").getJSONObject(0)
            .getJSONArray("pageIds")
        assertEquals(
            listOf("home"),
            (0 until cleanProfiles.length()).map {
                cleanProfiles.getString(it)
            },
        )
        // Helpers preserve the quarantined ref.
        val added = DikcizProfiles.withPageAddedToActiveProfile(
            loaded,
            "extra",
        )
        assertTrue(
            "custom" in added.profiles.profiles.single().pageIds,
        )
        val removed = DikcizProfiles.withPageRemoved(loaded, "home")
        assertTrue(
            "custom" in removed.profiles.profiles.single().pageIds,
        )
        // Unrelated save re-emits unfiltered profiles in manifest.
        store.save(
            loaded.copy(
                pages = loaded.pages.map { it.copy(title = "Home2") },
            ),
            ownerUndo(),
            knownBefore = loaded,
        )
        val manifestProfiles = launcher(manifest(store))
            .getJSONObject("profiles").getJSONArray("profiles")
            .getJSONObject(0).getJSONArray("pageIds")
        assertEquals(
            listOf("home", "custom"),
            (0 until manifestProfiles.length()).map {
                manifestProfiles.getString(it)
            },
        )
    }

    @Test
    fun excessPagesAndHtmlWidgetsQuarantineTrailing() {
        val environment = environment()
        val (store, _) = seed(environment)
        var root = manifest(store)
        root.getJSONObject("limits").put("maxPages", 1)
        writeManifest(store, root)
        var loaded = store.loadOrCreate()
        assertEquals(listOf("home"), loaded.pages.map { it.id })
        assertEquals(
            listOf("custom"),
            loaded.quarantinedPages.map { it.pageId },
        )

        val environment2 = environment()
        val (store2, _) = seed(environment2) { configuration ->
            configuration.copy(
                pages = configuration.pages.map { page ->
                    if (page.id != "home") {
                        page
                    } else {
                        page.copy(
                            widgets = page.widgets + HtmlHomeWidget(
                                id = "h2",
                                title = "Html2",
                                html = "<p>two</p>",
                                enabled = true,
                                cell = cell(4, 1, columnSpan = 4, rowSpan = 2),
                            ),
                        )
                    }
                },
            )
        }
        root = manifest(store2)
        root.getJSONObject("limits").put("maxHtmlWidgetsPerPage", 1)
        writeManifest(store2, root)
        loaded = store2.loadOrCreate()
        val homePage = loaded.pages.first { it.id == "home" }
        assertEquals(
            listOf("h2"),
            homePage.quarantinedUnplacedWidgets.map { it.id },
        )
    }

    @Test
    fun zeroHealthyPagesStillThrows() {
        val environment = environment()
        val (store, _) = seed(environment)
        pageFile(store, "home").writeText("{broken")
        pageFile(store, "custom").writeText("{broken")
        try {
            store.loadOrCreate()
            fail("zero healthy pages must fail closed to last-good")
        // detekt: expected failure asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }

    @Test
    fun allNamespacesQuarantineAndRawPreserved() {
        val launcherKeys = listOf(
            "chrome", "gestures", "searchProviders", "profiles",
            "categories",
        )
        for (key in launcherKeys) {
            val environment = environment()
            val (store, _) = seed(environment)
            val root = manifest(store)
            launcher(root).put(key, JSONObject().put("bogus", true))
            writeManifest(store, root)
            val loaded = store.loadOrCreate()
            assertEquals(
                key,
                listOf(key),
                loaded.quarantinedNamespaces.map { it.key },
            )
            store.save(
                loaded.copy(
                    pages = loaded.pages.map {
                        if (it.id == "custom") {
                            it.copy(title = "Renamed")
                        } else {
                            it
                        }
                    },
                ),
                ownerUndo(),
                knownBefore = loaded,
            )
            assertTrue(
                key,
                launcher(manifest(store)).getJSONObject(key)
                    .optBoolean("bogus"),
            )
        }
        for (key in listOf("background", "styleDefaults")) {
            val environment = environment()
            val (store, _) = seed(environment)
            val root = manifest(store)
            home(root).put(key, JSONObject().put("bogus", true))
            writeManifest(store, root)
            val loaded = store.loadOrCreate()
            assertEquals(
                key,
                listOf(key),
                loaded.quarantinedNamespaces.map { it.key },
            )
            store.save(
                loaded.copy(
                    pages = loaded.pages.map {
                        if (it.id == "custom") {
                            it.copy(title = "Renamed")
                        } else {
                            it
                        }
                    },
                ),
                ownerUndo(),
                knownBefore = loaded,
            )
            assertTrue(
                key,
                home(manifest(store)).getJSONObject(key)
                    .optBoolean("bogus"),
            )
        }
    }

    @Test
    fun frecencyPrivacyFallbackPreservesHiddenAndArchived() {
        val environment = environment()
        val (store, _) = seed(environment)
        val root = manifest(store)
        launcher(root).put(
            "frecency",
            JSONObject()
                .put("version", 1)
                .put("weights", "corrupt")
                .put(
                    "hidden",
                    JSONArray(
                        listOf(
                            "com.example.hidden",
                            "com.example.hidden",
                            "com.example.other",
                        ),
                    ),
                )
                .put(
                    "archived",
                    JSONArray(
                        listOf(
                            JSONObject()
                                .put("packageName", "com.example.archived")
                                .put("archivedAtEpochMilliseconds", 1234),
                        ),
                    ),
                ),
        )
        writeManifest(store, root)
        val loaded = store.loadOrCreate()
        assertEquals(
            listOf("frecency"),
            loaded.quarantinedNamespaces.map { it.key },
        )
        assertEquals(
            listOf("com.example.hidden", "com.example.other"),
            loaded.frecency.hidden,
        )
        assertEquals(
            listOf("com.example.archived"),
            loaded.frecency.archived.map { it.packageName },
        )
        // Clean document carries the privacy fallback, never raw.
        val cleanFrecency = store.configurationDocument(loaded)
            .getJSONObject("launcher").getJSONObject("frecency")
        assertTrue(cleanFrecency.toString().contains("com.example.hidden"))
        assertFalse(cleanFrecency.toString().contains("corrupt"))
    }

    @Test
    fun frecencyCorruptPrivacyFailsClosedExclusionsFailOpen() {
        // Corrupt archived: fail closed.
        var environment = environment()
        var seeded = seed(environment)
        var root = manifest(seeded.first)
        launcher(root).put(
            "frecency",
            JSONObject().put("version", 1).put("weights", "corrupt")
                .put(
                    "hidden",
                    JSONArray(listOf("com.example.hidden")),
                )
                .put(
                    "archived",
                    JSONArray(
                        listOf(
                            JSONObject().put("packageName", 123)
                                .put("archivedAtEpochMilliseconds", 1),
                        ),
                    ),
                ),
        )
        writeManifest(seeded.first, root)
        try {
            seeded.first.loadOrCreate()
            fail("corrupt archived must fail closed")
        // detekt: expected failure asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.isNotBlank())
        }

        // Hidden over the 512 cap: fail closed.
        environment = environment()
        seeded = seed(environment)
        root = manifest(seeded.first)
        launcher(root).put(
            "frecency",
            JSONObject().put("version", 1).put("weights", "corrupt")
                .put(
                    "hidden",
                    JSONArray(
                        (0..512).map { "com.example.app$it" },
                    ),
                ),
        )
        writeManifest(seeded.first, root)
        try {
            seeded.first.loadOrCreate()
            fail("hidden over cap must fail closed")
        // detekt: expected failure asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.isNotBlank())
        }

        // Corrupt exclusions/dontLearn: fail open, namespace still
        // quarantined for the corrupt weights.
        environment = environment()
        seeded = seed(environment)
        root = manifest(seeded.first)
        launcher(root).put(
            "frecency",
            JSONObject().put("version", 1).put("weights", "corrupt")
                .put("exclusions", "not-an-array")
                .put("dontLearn", 42)
                .put(
                    "hidden",
                    JSONArray(listOf("com.example.hidden")),
                ),
        )
        writeManifest(seeded.first, root)
        val loaded = seeded.first.loadOrCreate()
        assertEquals(
            listOf("com.example.hidden"),
            loaded.frecency.hidden,
        )
        assertTrue(loaded.frecency.exclusions.isEmpty())
        assertTrue(loaded.frecency.dontLearn.isEmpty())
    }

    @Test
    fun externalFixBetweenLoadAndSaveAborts() {
        val environment = environment()
        val (store, _) = seed(environment)
        val file = widgetFile(store, "home", "w1")
        val original = file.readText()
        val corrupt = JSONObject(original)
        corrupt.put("type", "bogusType")
        file.writeText(corrupt.toString(2))
        val loaded = store.loadOrCreate()
        assertEquals(1, loaded.quarantineReport.count)
        // External fix lands before the save.
        file.writeText(original)
        try {
            store.save(
                loaded.copy(
                    pages = loaded.pages.map {
                        if (it.id == "custom") {
                            it.copy(title = "Renamed")
                        } else {
                            it
                        }
                    },
                ),
                ownerUndo(),
                knownBefore = loaded,
            )
            fail("external fix must abort the quarantined save")
        // detekt: expected failure asserted below
        } catch (expected: DikcizUndoException) {
            assertEquals("external_config_changed", expected.code)
        }
        // The external fix survives and now loads clean.
        assertTrue(store.loadOrCreate().quarantineReport.isEmpty)
    }

    @Test
    fun journalBarrierInvalidatesPreQuarantineEntries() {
        val environment = environment()
        val (store, clean) = seed(environment)
        store.save(
            clean.copy(
                pages = clean.pages.map {
                    if (it.id == "custom") it.copy(title = "Before") else it
                },
            ),
            ownerUndo("beforeQuarantine"),
            knownBefore = clean,
        )
        val journal = DikcizUndo.attach(environment.appPrivateFilesDir)
        val preQuarantine = journal.entries()
            .filter { it.commandType == "beforeQuarantine" }
        assertEquals(1, preQuarantine.size)

        // A recovered pre-quarantine entry must also be
        // invalidated by the barrier (review B4).
        journal.mark(
            preQuarantine.single(),
            DikcizUndoJournal.STATE_RECOVERED,
        )
        widgetFile(store, "home", "w1").apply {
            val corrupt = JSONObject(readText())
            corrupt.put("type", "bogusType")
            writeText(corrupt.toString(2))
        }
        val loaded = store.loadOrCreate()
        store.save(
            loaded.copy(
                pages = loaded.pages.map {
                    if (it.id == "custom") it.copy(title = "During") else it
                },
            ),
            ownerUndo("duringQuarantine"),
            knownBefore = loaded,
        )
        val entries = DikcizUndo.attach(environment.appPrivateFilesDir)
            .entries()
        assertTrue(
            entries.any {
                it.commandType ==
                    DikcizUndoJournal.COMMAND_QUARANTINE_BARRIER
            },
        )
        val invalidated = entries.first {
            it.undoId == preQuarantine.single().undoId
        }
        assertEquals(
            DikcizUndoJournal.STATE_INVALIDATED,
            invalidated.state,
        )
        val barrier = entries.first {
            it.commandType ==
                DikcizUndoJournal.COMMAND_QUARANTINE_BARRIER
        }
        assertEquals(
            DikcizUndoJournal.STATE_INVALIDATED,
            barrier.state,
        )
        val reattached = DikcizUndo.attach(environment.appPrivateFilesDir)
        assertTrue(reattached.isBarrierInvalidated(invalidated))
        assertTrue(reattached.isBarrierInvalidated(barrier))
    }

    @Test
    fun idCollisionAndMoveOntoPlaceholderRejected() {
        val environment = environment()
        val (store, _) = seed(environment)
        widgetFile(store, "home", "w1").apply {
            val corrupt = JSONObject(readText())
            corrupt.put("type", "bogusType")
            writeText(corrupt.toString(2))
        }
        val loaded = store.loadOrCreate()
        assertTrue("w1" in loaded.quarantinedIds())

        val colliding = loaded.copy(
            pages = loaded.pages.map { page ->
                if (page.id != "custom") {
                    page
                } else {
                    page.copy(
                        widgets = listOf(
                            SuggestionsHomeWidget(
                                id = "w1",
                                title = "Collision",
                                enabled = true,
                                cell = cell(0, 0),
                            ),
                        ),
                    )
                }
            },
        )
        try {
            store.save(colliding, ownerUndo(), knownBefore = loaded)
            fail("ID collision with quarantined widget must fail")
        // detekt: expected failure asserted below
        } catch (expected: Exception) {
            assertTrue(expected.message!!.isNotBlank())
        }

        val movedOnto = loaded.copy(
            pages = loaded.pages.map { page ->
                if (page.id != "home") {
                    page
                } else {
                    page.copy(
                        widgets = page.widgets.map { widget ->
                            if (widget.id == "h1") {
                                (widget as HtmlHomeWidget)
                                    .copy(cell = cell(0, 0))
                            } else {
                                widget
                            }
                        },
                    )
                }
            },
        )
        try {
            store.save(movedOnto, ownerUndo(), knownBefore = loaded)
            fail("move onto placeholder cell must fail validation")
        // detekt: expected failure asserted below
        } catch (expected: Exception) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }

    @Test
    fun removeQuarantinedPageArchivesAndStripsProfiles() {
        val environment = environment()
        val (store, _) = seed(environment) {
            it.copy(
                profiles = DikcizProfilesConfiguration(
                    activeProfileId = "default",
                    profiles = listOf(
                        DikcizLayoutProfile(
                            id = "default",
                            title = "Default",
                            pageIds = listOf("home", "custom"),
                            homePageId = "home",
                            selectedPageId = "home",
                        ),
                    ),
                ),
            )
        }
        pageFile(store, "custom").writeText("{broken page")
        val loaded = store.loadOrCreate()
        assertEquals(1, loaded.quarantinedPages.size)
        // Scoped removal is denied; owner removal archives.
        try {
            store.removeQuarantinedPage("custom", scopedUndo("rm"))
            fail("scoped removal must be denied")
        // detekt: expected failure asserted below
        } catch (expected: DikcizUndoException) {
            assertEquals(
                "owner_required_to_discard_quarantine",
                expected.code,
            )
        }
        val after = store.removeQuarantinedPage(
            "custom",
            ownerUndo("rm"),
        )
        assertTrue(after.quarantineReport.isEmpty)
        assertEquals(
            listOf("home"),
            after.profiles.profiles.single().pageIds,
        )
        assertEquals(1, archiveSnapshots(environment).size)
        assertFalse(pageFile(store, "custom").exists())
    }

    @Test
    fun replaceRepairingQuarantinedIdKeepsHealthyFile() {
        // Review B1: configReplace with a repaired healthy w1 /
        // custom must not delete the newly written healthy files.
        val environment = environment()
        val (store, clean) = seed(environment)
        val cleanDocument = store.configurationDocument(clean)
        val w1 = JSONObject(widgetFile(store, "home", "w1").readText())
        w1.put("type", "bogusType")
        widgetFile(store, "home", "w1").writeText(w1.toString(2))
        pageFile(store, "custom").writeText("{broken page")
        assertEquals(2, store.loadOrCreate().quarantineReport.count)
        val after = store.replaceConfigurationDocument(
            cleanDocument,
            ownerUndo("configReplace"),
            discardQuarantined = true,
        )
        assertTrue(after.quarantineReport.isEmpty)
        assertTrue(widgetFile(store, "home", "w1").isFile)
        assertTrue(pageFile(store, "custom").isFile)
        val reloaded = store.loadOrCreate()
        assertTrue(reloaded.quarantineReport.isEmpty)
        assertEquals(
            listOf("home", "custom"),
            reloaded.pages.map { it.id },
        )
        assertTrue(
            reloaded.pages.first { it.id == "home" }.widgets
                .any { it.id == "w1" && it !is QuarantinedHomeWidget },
        )
    }

    @Test
    fun stringTypedRawNamespaceSurvivesUnrelatedSave() {
        // Review B2: string/number/boolean/null raw namespaces
        // round-trip exactly, never re-parsed unquoted.
        val values = listOf<Any>("bad,value", 123, true, JSONObject.NULL)
        for (value in values) {
            val environment = environment()
            val (store, _) = seed(environment)
            val root = manifest(store)
            launcher(root).put("chrome", value)
            writeManifest(store, root)
            val loaded = store.loadOrCreate()
            assertEquals(
                listOf("chrome"),
                loaded.quarantinedNamespaces.map { it.key },
            )
            store.save(
                loaded.copy(
                    pages = loaded.pages.map {
                        if (it.id == "custom") {
                            it.copy(title = "Renamed")
                        } else {
                            it
                        }
                    },
                ),
                ownerUndo(),
                knownBefore = loaded,
            )
            val roundTripped = launcher(manifest(store)).opt("chrome")
            assertEquals(
                value.toString(),
                roundTripped.toString(),
            )
            // Freshness still holds on the next save.
            val reloaded = store.loadOrCreate()
            store.save(
                reloaded.copy(
                    pages = reloaded.pages.map {
                        if (it.id == "custom") {
                            it.copy(title = "Again")
                        } else {
                            it
                        }
                    },
                ),
                ownerUndo(),
                knownBefore = reloaded,
            )
        }
    }

    @Test
    fun twinPageRemovalKeepsProfileMembership() {
        // Review B3.
        val environment = environment()
        val (store, _) = seed(environment) {
            it.copy(
                profiles = DikcizProfilesConfiguration(
                    activeProfileId = "default",
                    profiles = listOf(
                        DikcizLayoutProfile(
                            id = "default",
                            title = "Default",
                            pageIds = listOf("home", "custom"),
                            homePageId = "home",
                            selectedPageId = "home",
                        ),
                    ),
                ),
            )
        }
        val root = manifest(store)
        home(root).put("pages", JSONArray(listOf("home", "custom", "custom")))
        writeManifest(store, root)
        val after = store.removeQuarantinedPage(
            "custom",
            ownerUndo("rmTwin"),
        )
        assertTrue(after.quarantineReport.isEmpty)
        assertEquals(
            listOf("home", "custom"),
            after.profiles.profiles.single().pageIds,
        )
        assertEquals(
            listOf("home", "custom"),
            after.pages.map { it.id },
        )
    }

    @Test
    fun invalidWidgetReferenceQuarantinesOnlyThatPage() {
        // Review B7.
        val environment = environment()
        val (store, _) = seed(environment)
        val pageJson = JSONObject(pageFile(store, "custom").readText())
        pageJson.put("widgets", JSONArray(listOf("bad id!")))
        pageFile(store, "custom").writeText(pageJson.toString(2))
        val loaded = store.loadOrCreate()
        assertEquals(listOf("home"), loaded.pages.map { it.id })
        assertEquals(
            listOf("custom"),
            loaded.quarantinedPages.map { it.pageId },
        )
    }

    @Test
    fun frecencyQuarantinedUnrelatedSavePreservesRaw() {
        // Review NB3: fallback equality must hold so unrelated
        // saves do not falsely require discard.
        val environment = environment()
        val (store, _) = seed(environment)
        val root = manifest(store)
        launcher(root).put(
            "frecency",
            JSONObject()
                .put("version", 1)
                .put("weights", "corrupt")
                .put(
                    "hidden",
                    JSONArray(listOf("com.example.hidden")),
                ),
        )
        writeManifest(store, root)
        val loaded = store.loadOrCreate()
        store.save(
            loaded.copy(
                pages = loaded.pages.map {
                    if (it.id == "custom") {
                        it.copy(title = "Renamed")
                    } else {
                        it
                    }
                },
            ),
            ownerUndo(),
            knownBefore = loaded,
        )
        val raw = launcher(manifest(store)).getJSONObject("frecency")
        assertEquals("corrupt", raw.getString("weights"))
        assertEquals(
            listOf("com.example.hidden"),
            store.loadOrCreate().frecency.hidden,
        )
    }
}
