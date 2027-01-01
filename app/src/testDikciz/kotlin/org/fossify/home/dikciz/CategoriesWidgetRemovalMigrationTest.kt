package org.fossify.home.dikciz

import java.io.File
import java.util.UUID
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
 * DW-1/DW-2 (drawer overhaul): pure categories-widget
 * migration, and (DW-2) source excision of the widget.
 * The placed legacy widget is seeded as raw JSON only: the
 * model class no longer exists to construct.
 *
 * A placed legacy `"type": "categories"` widget drops on every
 * surface (expanded document, directory tree STRICT and
 * QUARANTINE, backup v1/v2/v3 preview and restore,
 * configReplace), its raw JSON is archived to private storage
 * before pruning, `launcher.categories` survives verbatim, and
 * grouped drawer browsing turns on only when an enabled widget
 * migrated and no browse mode was chosen. Automation can no
 * longer place one (registry 355 -> 354 cells).
 */
class CategoriesWidgetRemovalMigrationTest {

    @get:Rule
    val temporary = TemporaryFolder()

    // C1: a context-free backup states its source package
    // explicitly; production fails rather than guessing one.
    @org.junit.Before
    fun stateSourcePackage() {
        DikcizBackupRestore.sourcePackageOverride =
            FrecencyPackages.CURRENT
    }

    @org.junit.After
    fun clearSourcePackage() {
        DikcizBackupRestore.sourcePackageOverride = null
    }

    private var environmentCount = 0

    @Test
    fun expandedDocumentParseIsPureAndCountsMigration() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        val placed = placedConfiguration(store, DrawerBrowseMode.Alphabetical)
        val document = legacyDocument(store, placed)
        val categoriesBefore = categoriesSubtree(document)

        val parsed = store.validateConfigurationDocumentWithMigration(document)

        assertEquals(1, parsed.migration.migratedCategoriesWidgets)
        val dropped = parsed.migration.droppedCategories.single()
        assertEquals("categories", dropped.type)
        assertEquals("categories", dropped.widgetId)
        assertEquals("categories-page", dropped.pageId)
        assertTrue(dropped.enabled)
        assertTrue(dropped.rawJson.contains("\"topCount\":3"))
        assertTrue(
            parsed.configuration.pages.flatMap { it.widgets }
                .none { it.id == "categories" },
        )
        // Host page kept, categories verbatim, chosen mode kept.
        assertTrue(
            parsed.configuration.pages.any { it.id == "categories-page" },
        )
        assertEquals(categories(), parsed.configuration.categories)
        assertEquals(
            DrawerBrowseMode.Alphabetical,
            parsed.configuration.categoryOrganization.drawerBrowseMode,
        )
        val applied = DikcizCategoriesWidgetMigration.applyMigration(
            parsed.configuration,
            parsed.migration,
        )
        assertEquals(
            categoriesBefore,
            categoriesSubtree(store.configurationDocument(applied)),
        )
        // Pure parse: no archive, no save.
        assertTrue(archiveFiles(environment).isEmpty())
        assertFalse(
            File(environment.appPrivateFilesDir, "migrations").exists(),
        )
    }

    @Test
    fun directoryTreeLoadArchivesPrunesAndEnablesGrouped() {
        val environment = environment()
        val (store, _) = seedPlaced(environment, mode = null)
        val categoriesBefore = categoriesSubtree(
            JSONObject(store.configurationFile.readText()),
        )
        val widgetFile = File(
            store.configurationDirectory,
            "pages/categories-page/widgets/categories.json",
        )
        assertTrue(widgetFile.isFile)

        val loaded = HomeConfigStore(environment)
            .loadOrCreateWithMigration(ConfigParseMode.STRICT)

        assertEquals(1, loaded.migration.migratedCategoriesWidgets)
        assertTrue(
            loaded.configuration.pages.flatMap { it.widgets }
                .none { it.id == "categories" },
        )
        assertTrue(
            loaded.configuration.pages.any { it.id == "categories-page" },
        )
        assertEquals(categories(), loaded.configuration.categories)
        assertEquals(
            DrawerBrowseMode.Grouped,
            loaded.configuration.categoryOrganization.drawerBrowseMode,
        )
        // Pruned on disk, categories subtree byte-identical.
        assertFalse(widgetFile.exists())
        assertEquals(
            categoriesBefore,
            categoriesSubtree(
                JSONObject(store.configurationFile.readText()),
            ),
        )
        // Raw widget archived before pruning, reversibly.
        val archived = archiveFiles(environment)
        assertEquals(1, archived.size)
        val raw = JSONObject(archived.single().readText())
        assertEquals("categories", raw.getString("type"))
        assertEquals(3, raw.getInt("topCount"))
        assertFalse(raw.getBoolean("showSearch"))

        // Second load is a no-op: no new archive, mode stays.
        val again = HomeConfigStore(environment)
            .loadOrCreateWithMigration(ConfigParseMode.STRICT)
        assertEquals(0, again.migration.migratedCategoriesWidgets)
        assertEquals(
            DrawerBrowseMode.Grouped,
            again.configuration.categoryOrganization.drawerBrowseMode,
        )
        assertEquals(1, archiveFiles(environment).size)
    }

    @Test
    fun browseModeRuleOnlyFiresForEnabledWidgetAndUnsetMode() {
        // Disabled widget, unset mode: stays unset (A-Z).
        val disabledEnv = environment()
        seedPlaced(disabledEnv, mode = null, enabled = false)
        val disabled = HomeConfigStore(disabledEnv).loadOrCreate()
        assertEquals(
            null,
            disabled.categoryOrganization.drawerBrowseMode,
        )
        assertEquals(1, archiveFiles(disabledEnv).size)

        // Enabled widget, chosen alphabetical: choice kept.
        val chosenEnv = environment()
        seedPlaced(chosenEnv, mode = DrawerBrowseMode.Alphabetical)
        val chosen = HomeConfigStore(chosenEnv).loadOrCreate()
        assertEquals(
            DrawerBrowseMode.Alphabetical,
            chosen.categoryOrganization.drawerBrowseMode,
        )
    }

    @Test
    fun quarantineLoadDropsInMemoryWithoutAutoSaveOrArchive() {
        val environment = environment()
        val (store, placed) = seedPlaced(environment, mode = null)
        // Corrupt a starter widget so the load quarantines.
        // (No load first: a clean load would migrate already.)
        val starterPage = placed.pages
            .first { it.id != "categories-page" }
        val victim = starterPage.widgets.first()
        val victimFile = File(
            store.configurationDirectory,
            "pages/${starterPage.id}/widgets/${victim.id}.json",
        )
        val corrupt = JSONObject(victimFile.readText())
        corrupt.put("type", "bogusType")
        victimFile.writeText(corrupt.toString(2))
        val configBytes = store.configurationFile.readBytes()
        val widgetFile = File(
            store.configurationDirectory,
            "pages/categories-page/widgets/categories.json",
        )
        val widgetBytes = widgetFile.readBytes()

        val loaded = HomeConfigStore(environment)
            .loadOrCreateWithMigration(ConfigParseMode.QUARANTINE)

        assertFalse(loaded.configuration.quarantineReport.isEmpty)
        assertEquals(1, loaded.migration.migratedCategoriesWidgets)
        assertTrue(
            loaded.configuration.pages.flatMap { it.widgets }
                .none { it.id == "categories" },
        )
        assertEquals(
            DrawerBrowseMode.Grouped,
            loaded.configuration.categoryOrganization.drawerBrowseMode,
        )
        // Auto-save suppressed while quarantined: disk and the
        // raw widget file are byte-identical, nothing archived.
        assertTrue(configBytes.contentEquals(store.configurationFile.readBytes()))
        assertTrue(widgetBytes.contentEquals(widgetFile.readBytes()))
        assertTrue(archiveFiles(environment).isEmpty())
    }

    @Test
    fun quarantineLoadThenSaveArchivesBeforePrune() {
        // Review B1: the quarantined load drops the widget in
        // memory without auto-saving; the owner's next save
        // prunes the raw file, so the save/prune choke point
        // must archive it first.
        val environment = environment()
        val (store, placed) = seedPlaced(environment, mode = null)
        val starterPage = placed.pages
            .first { it.id != "categories-page" }
        val victim = starterPage.widgets.first()
        val victimFile = File(
            store.configurationDirectory,
            "pages/${starterPage.id}/widgets/${victim.id}.json",
        )
        val corrupt = JSONObject(victimFile.readText())
        corrupt.put("type", "bogusType")
        victimFile.writeText(corrupt.toString(2))
        val widgetFile = File(
            store.configurationDirectory,
            "pages/categories-page/widgets/categories.json",
        )

        val loaded = HomeConfigStore(environment)
            .loadOrCreateWithMigration(ConfigParseMode.QUARANTINE)
        assertFalse(loaded.configuration.quarantineReport.isEmpty)
        assertTrue(widgetFile.isFile)
        assertTrue(archiveFiles(environment).isEmpty())

        store.save(
            loaded.configuration,
            DikcizUndoContext.system(
                "testQuarantineSave",
                skipJournalReason = "test",
            ),
        )

        assertFalse(widgetFile.exists())
        val archived = archiveFiles(environment)
        assertEquals(1, archived.size)
        val raw = JSONObject(archived.single().readText())
        assertEquals("categories", raw.getString("type"))
        assertEquals(3, raw.getInt("topCount"))
        // The quarantined raw file is still kept, not pruned.
        assertTrue(victimFile.isFile)

        // A repeat save archives nothing new (content dedupe).
        store.save(
            loaded.configuration,
            DikcizUndoContext.system(
                "testQuarantineSaveAgain",
                skipJournalReason = "test",
            ),
        )
        assertEquals(1, archiveFiles(environment).size)
    }

    @Test
    fun previewWithHtmlStateMigrationStillRestoresArchive() {
        // Review B1: a staged preview load whose HTML widgets
        // need state migration must not save (and prune the
        // staged categories widget) before restore archives
        // it. Bundled-refresh load saves are suppressed on
        // the staged root the same way.
        val sourceEnv = environment()
        val (sourceStore, seeded) = seedPlaced(sourceEnv, mode = null)
        val htmlWidget = HtmlHomeWidget(
            id = "html-widget",
            title = "HTML",
            html = "<p>hi</p>",
            enabled = true,
            cell = DikcizGridRectangle(
                column = 0,
                row = 0,
                columnSpan = seeded.nativeGrid.columns,
                rowSpan = seeded.nativeGrid.rows,
            ),
        )
        val placed = seeded.copy(
            pages = seeded.pages + HomePage(
                id = "html-page",
                title = "HTML",
                position = PagePosition(column = 6, row = 0),
                widgets = listOf(htmlWidget),
            ),
        )
        sourceStore.save(
            placed,
            DikcizUndoContext.system(
                "testSeedHtml",
                skipJournalReason = "test",
            ),
        )
        val stateDirectory = File(
            sourceStore.configurationDirectory,
            "pages/html-page/widgets/${htmlWidget.id}",
        )
        assertTrue(File(stateDirectory, "state.json").delete())
        assertTrue(File(stateDirectory, ".dikciz-widget").delete())
        // The save above pruned (and archived, in the source
        // environment) the raw legacy widget; put it back so
        // the backup tree carries it into the staged root.
        writeLegacyWidgetFile(sourceStore, placed, enabled = true)
        val archiveBytes = legacyBackup(3, sourceStore, placed)

        val targetEnv = environment()
        val targetStore = HomeConfigStore(targetEnv)
        targetStore.loadOrCreate()
        val archiveFile = File(
            targetStore.configurationDirectory,
            "backups/${UUID.randomUUID()}.dikciz-backup",
        )
        archiveFile.parentFile?.mkdirs()
        archiveFile.writeBytes(archiveBytes)

        val preview = DikcizBackups.execute(
            targetEnv,
            DikcizBackups.TYPE_PREVIEW,
            JSONObject()
                .put("path", archiveFile.absolutePath)
                .put("passphrase", PASSPHRASE),
        )
        assertEquals(1, preview.getInt("migratedCategoriesWidgets"))
        assertTrue(archiveFiles(targetEnv).isEmpty())

        val restored = DikcizBackups.execute(
            targetEnv,
            DikcizBackups.TYPE_RESTORE,
            JSONObject()
                .put("previewId", preview.getString("previewId"))
                .put("sha256", preview.getString("sha256"))
                .put("confirm", true),
        )
        assertEquals("restored", restored.getString("state"))
        assertEquals(1, restored.getInt("migratedCategoriesWidgets"))
        val archived = archiveFiles(targetEnv)
        assertEquals(1, archived.size)
        assertEquals(
            3,
            JSONObject(archived.single().readText()).getInt("topCount"),
        )
        val loaded = HomeConfigStore(targetEnv)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(
            loaded.pages.flatMap { it.widgets }
                .none { it.id == "categories" },
        )
        assertEquals(1, archiveFiles(targetEnv).size)
    }

    @Test
    fun backupPreviewCountsWithoutWritingAndRestoreMigrates() {
        for (version in listOf(1, 2, 3)) {
            val sourceEnv = environment()
            val (sourceStore, placed) = seedPlaced(sourceEnv, mode = null)
            val archiveBytes = legacyBackup(
                version,
                sourceStore,
                placed,
            )

            val targetEnv = environment()
            val targetStore = HomeConfigStore(targetEnv)
            targetStore.loadOrCreate()
            val liveConfigBytes = targetStore.configurationFile.readBytes()
            val archiveFile = File(
                targetStore.configurationDirectory,
                "backups/${UUID.randomUUID()}.dikciz-backup",
            )
            archiveFile.parentFile?.mkdirs()
            archiveFile.writeBytes(archiveBytes)

            val preview = DikcizBackups.execute(
                targetEnv,
                DikcizBackups.TYPE_PREVIEW,
                JSONObject()
                    .put("path", archiveFile.absolutePath)
                    .put("passphrase", PASSPHRASE),
            )
            assertEquals(
                "v$version preview count",
                1,
                preview.getInt("migratedCategoriesWidgets"),
            )
            // Preview writes no migration archive and leaves
            // the live home byte-identical.
            assertTrue(
                "v$version preview archive",
                archiveFiles(targetEnv).isEmpty(),
            )
            assertTrue(
                liveConfigBytes.contentEquals(
                    targetStore.configurationFile.readBytes(),
                ),
            )

            val restored = DikcizBackups.execute(
                targetEnv,
                DikcizBackups.TYPE_RESTORE,
                JSONObject()
                    .put("previewId", preview.getString("previewId"))
                    .put("sha256", preview.getString("sha256"))
                    .put("confirm", true),
            )
            assertEquals("restored", restored.getString("state"))
            assertEquals(
                "v$version restore count",
                1,
                restored.getInt("migratedCategoriesWidgets"),
            )
            val loaded = HomeConfigStore(targetEnv)
                .loadOrCreate(ConfigParseMode.STRICT)
            assertTrue(
                loaded.pages.flatMap { it.widgets }
                    .none { it.id == "categories" },
            )
            assertTrue(loaded.pages.any { it.id == "categories-page" })
            assertEquals(categories(), loaded.categories)
            assertEquals(
                DrawerBrowseMode.Grouped,
                loaded.categoryOrganization.drawerBrowseMode,
            )
            val archived = archiveFiles(targetEnv)
            assertEquals("v$version archive", 1, archived.size)
            assertEquals(
                3,
                JSONObject(archived.single().readText()).getInt("topCount"),
            )
        }
    }

    @Test
    fun configReplaceMigratesArchivesAndReports() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.loadOrCreate()
        val placed = placedConfiguration(store, mode = null)
        val document = legacyDocument(store, placed)

        val result = store.replaceConfigurationDocumentWithMigration(
            document,
            DikcizUndoContext.system(
                "testConfigReplace",
                skipJournalReason = "test",
            ),
        )

        assertEquals(1, result.migration.migratedCategoriesWidgets)
        assertTrue(
            result.configuration.pages.flatMap { it.widgets }
                .none { it.id == "categories" },
        )
        assertEquals(categories(), result.configuration.categories)
        assertEquals(
            DrawerBrowseMode.Grouped,
            result.configuration.categoryOrganization.drawerBrowseMode,
        )
        assertEquals(1, archiveFiles(environment).size)
        val loaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertEquals(categories(), loaded.categories)
    }

    @Test
    fun automationCanNoLongerPlaceCategoriesWidget() {
        assertEquals(356, DikcizCommandRegistry.CELLS.size)
        assertTrue(
            DikcizCommandRegistry.CELLS.none {
                it.type == "addWidget" &&
                    it.predicate["widgetType"] == "categories"
            },
        )

        try {
            DikcizLayoutApply.validate(
                JSONObject()
                    .put("expectedConfigRevision", "rev")
                    .put(
                        "operations",
                        JSONArray().put(
                            JSONObject()
                                .put("op", "widgetAdd")
                                .put("widgetType", "categories"),
                        ),
                    ),
            )
            fail("expected validation_failed")
        } catch (failure: DikcizAutomationRequestException) {
            assertEquals("validation_failed", failure.code)
            assertTrue(failure.message.orEmpty().contains("app drawer"))
        }

        val tools = DikcizMcpControlPlane.toolCatalogue()
            .getJSONArray("tools")
        val byName = (0 until tools.length())
            .map(tools::getJSONObject)
            .associateBy { it.getString("name") }
        val widgetType = byName.getValue("frecency_add_widget")
            .getJSONObject("inputSchema")
            .getJSONObject("properties")
            .getJSONObject("widgetType")
        val enum = widgetType.getJSONArray("enum")
        assertEquals(
            listOf("html", "appGroup", "suggestions"),
            (0 until enum.length()).map(enum::getString),
        )
        val manageProperties = byName.getValue("frecency_widget_manage")
            .getJSONObject("inputSchema")
            .getJSONObject("properties")
        assertFalse(manageProperties.has("topCount"))
        assertFalse(manageProperties.has("showSearch"))
    }

    @Test
    fun categoriesWidgetSourceIsExcised() {
        val sourceRoot = listOf(
            File("src/dikciz"),
            File("app/src/dikciz"),
        ).first { it.isDirectory }
        assertFalse(
            File(
                sourceRoot,
                "kotlin/org/fossify/home/dikciz/" +
                    "DikcizCategoriesWidgetView.kt",
            ).exists(),
        )
        val offenders = sourceRoot.walkTopDown()
            .filter { it.isFile }
            .filter { file ->
                val text = runCatching { file.readText() }
                    .getOrDefault("")
                "CategoriesHomeWidget" in text ||
                    "DikcizCategoriesWidgetView" in text
            }
            .map { it.path }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    // ---- fixtures -------------------------------------------------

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

    private fun categories() = DikcizCategoriesConfiguration(
        categories = listOf(
            DikcizAppCategory(
                id = "travel",
                title = "Travel",
                components = listOf("com.example.maps/.MainActivity"),
            ),
        ),
        materialized = true,
    )

    private fun placedConfiguration(
        store: HomeConfigStore,
        mode: DrawerBrowseMode?,
    ): HomeConfiguration {
        val starter = store.loadOrCreate()
        return starter.copy(
            pages = starter.pages + HomePage(
                id = "categories-page",
                title = "Categories",
                position = PagePosition(column = 5, row = 0),
                widgets = emptyList(),
            ),
            categories = categories(),
            categoryOrganization = DikcizCategoryOrganization(
                drawerBrowseMode = mode,
            ),
        )
    }

    private fun seedPlaced(
        environment: HomeStorageEnvironment,
        mode: DrawerBrowseMode?,
        enabled: Boolean = true,
    ): Pair<HomeConfigStore, HomeConfiguration> {
        val store = HomeConfigStore(environment)
        val placed = placedConfiguration(store, mode)
        store.save(
            placed,
            DikcizUndoContext.system(
                "testSeedPlaced",
                skipJournalReason = "test",
            ),
        )
        writeLegacyWidgetFile(store, placed, enabled)
        return store to placed
    }

    /** The legacy widget exactly as a pre-removal build wrote it. */
    private fun legacyWidgetJson(
        placed: HomeConfiguration,
        enabled: Boolean,
    ): JSONObject = JSONObject()
        .put("id", "categories")
        .put("title", "Categories")
        .put("enabled", enabled)
        .put("locked", false)
        .put(
            "cell",
            JSONObject()
                .put("column", 0)
                .put("row", 0)
                .put("columnSpan", placed.nativeGrid.columns)
                .put("rowSpan", placed.nativeGrid.rows),
        )
        .put("type", "categories")
        .put("topCount", 3)
        .put("showSearch", false)

    private fun writeLegacyWidgetFile(
        store: HomeConfigStore,
        placed: HomeConfiguration,
        enabled: Boolean,
    ) {
        val file = File(
            store.configurationDirectory,
            "pages/categories-page/widgets/categories.json",
        )
        file.parentFile?.mkdirs()
        file.writeText(
            legacyWidgetJson(placed, enabled).toString(2),
        )
        // The page manifest names the widget, exactly as a
        // pre-removal save left it; without the entry the
        // loader never opens the raw file.
        val pageFile = File(
            store.configurationDirectory,
            "pages/categories-page/page.json",
        )
        val page = JSONObject(pageFile.readText())
        val widgetIds = page.getJSONArray("widgets")
        if ((0 until widgetIds.length())
                .none { widgetIds.getString(it) == "categories" }
        ) {
            widgetIds.put("categories")
            pageFile.writeText(page.toString(2))
        }
    }

    /** Expanded document carrying the legacy widget on its page. */
    private fun legacyDocument(
        store: HomeConfigStore,
        placed: HomeConfiguration,
        enabled: Boolean = true,
    ): JSONObject {
        val document = store.configurationDocument(placed)
        val pages = document.getJSONObject("launcher")
            .getJSONObject("home")
            .getJSONArray("pages")
        val page = (0 until pages.length())
            .map(pages::getJSONObject)
            .single { it.getString("id") == "categories-page" }
        page.getJSONArray("widgets")
            .put(legacyWidgetJson(placed, enabled))
        return document
    }

    private fun legacyBackup(
        version: Int,
        sourceStore: HomeConfigStore,
        placed: HomeConfiguration,
    ): ByteArray {
        val root = sourceStore.configurationDirectory
        val files = JSONArray()
        root.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath to it }
            .filter { (path, _) ->
                path in DikcizBackupV3.ROOT_FILES ||
                    path.substringBefore('/') in DikcizBackupV3.ROOTS
            }
            .sortedBy { it.first }
            .forEach { (path, file) ->
                files.put(DikcizBackupV3.fileRow(path, file.readBytes()))
            }
        val configuration = legacyDocument(sourceStore, placed)
        val payload = if (version == 3) {
            DikcizBackupV3.buildPayload(
                DikcizBackupV3.PayloadInput(
                    preset = DikcizBackupV3.Preset.FULL,
                    includesHistory = false,
                    createdAt = 5L,
                    archiveUuid = UUID.randomUUID().toString(),
                    sourcePackage = "eu.psyb0t.dikciz.launcher",
                    sourceVersion = "0.116.0",
                    configuration = configuration,
                    files = files,
                    history = JSONArray(),
                    documents = emptyList(),
                    manifest = emptyList(),
                    omitted = DikcizBackupV3.Omitted(0, 0),
                ),
            )
        } else {
            JSONObject()
                .put("version", version)
                .put("createdAt", 5L)
                .put("configuration", configuration)
                .put("files", files)
                .put("chat", JSONObject())
                .put("includesApiKeys", false)
        }
        return DikcizBackupCodec.encrypt(
            payload.toString().toByteArray(Charsets.UTF_8),
            PASSPHRASE.toCharArray(),
        )
    }

    private fun archiveFiles(
        environment: HomeStorageEnvironment,
    ): List<File> = File(
        environment.appPrivateFilesDir,
        "migrations/removed-categories-widgets",
    ).listFiles().orEmpty().filter { it.isFile }

    private fun categoriesSubtree(document: JSONObject): String =
        document.getJSONObject("launcher")
            .getJSONObject("categories")
            .toString()

    private companion object {
        const val PASSPHRASE = "example-passphrase-123"
    }
}
