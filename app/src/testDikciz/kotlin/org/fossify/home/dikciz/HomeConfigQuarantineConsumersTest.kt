package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P1.5-T3 consumers (spec v2.1 Decisions 5-6, RB4/RB5):
 * configGet -> configReplace round-trip authority, layoutApply
 * refusal, namespace overwrite and page-delete discard gates,
 * backup create/preview/restore, and MCP redaction.
 */
class HomeConfigQuarantineConsumersTest {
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

    private fun seed(
        environment: HomeStorageEnvironment,
    ): HomeConfigStore {
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        val custom = starter.copy(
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
                            cell = DikcizGridRectangle(0, 0, 2, 1),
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
        )
        store.save(
            custom,
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        return store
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

    private fun corruptWidget(store: HomeConfigStore) {
        // Cell stays recoverable, so this is a placed placeholder.
        val file = File(
            store.configurationDirectory,
            "pages/home/widgets/w1.json",
        )
        val corrupt = JSONObject(file.readText())
        corrupt.put("type", "bogusType")
        file.writeText(corrupt.toString(2))
    }

    private fun archiveCount(environment: HomeStorageEnvironment) =
        File(environment.appPrivateFilesDir, "quarantine-archive")
            .listFiles().orEmpty().count { it.isDirectory }

    @Test
    fun configGetPayloadRoundTripRequiresOwnerDiscard() {
        val environment = environment()
        val store = seed(environment)
        corruptWidget(store)
        val loaded = store.loadOrCreate()
        val payload = HomeConfigQuarantine.buildConfigGetPayload(
            loaded,
            store.configurationDocument(loaded),
        )
        val quarantined = payload.getJSONArray("quarantined")
        assertEquals(1, quarantined.length())
        val item = quarantined.getJSONObject(0)
        assertEquals("widget", item.getString("kind"))
        assertEquals("w1", item.getString("id"))
        assertTrue(item.has("path"))
        assertTrue(item.has("headline"))
        assertFalse(item.has("detail"))
        assertFalse(payload.toString().contains("bogusType"))
        val cleanDocument = payload.getJSONObject("configuration")
        assertFalse(cleanDocument.toString().contains("quarantined"))

        // Owner without the explicit discard signal is refused.
        try {
            store.replaceConfigurationDocument(
                cleanDocument,
                ownerUndo("configReplace"),
                discardQuarantined = false,
            )
            fail("replace without discard must be refused")
        // detekt: expected failure asserted below
        } catch (expected: DikcizUndoException) {
            assertEquals("configuration_quarantined", expected.code)
        }
        // Scoped token with discard is still denied.
        try {
            store.replaceConfigurationDocument(
                cleanDocument,
                scopedUndo("configReplace"),
                discardQuarantined = true,
            )
            fail("scoped replace must be denied")
        // detekt: expected failure asserted below
        } catch (expected: DikcizUndoException) {
            assertEquals(
                "owner_required_to_discard_quarantine",
                expected.code,
            )
        }
        // Owner + explicit discard succeeds and archives first.
        val after = store.replaceConfigurationDocument(
            cleanDocument,
            ownerUndo("configReplace"),
            discardQuarantined = true,
        )
        assertTrue(after.quarantineReport.isEmpty)
        assertEquals(1, archiveCount(environment))
        assertFalse(
            File(
                store.configurationDirectory,
                "pages/home/widgets/w1.json",
            ).exists(),
        )
    }

    @Test
    fun layoutApplyRefusesWhileQuarantined() {
        val environment = environment()
        val store = seed(environment)
        DikcizLayoutApply.requireNotQuarantined(store.loadOrCreate())
        corruptWidget(store)
        try {
            DikcizLayoutApply.requireNotQuarantined(store.loadOrCreate())
            fail("layoutApply must refuse while quarantined")
        // detekt: expected failure asserted below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("configuration_quarantined", expected.code)
            assertTrue(expected.message!!.contains("w1"))
        }
    }

    @Test
    fun namespaceOverwriteRequiresOwnerDiscard() {
        val environment = environment()
        val store = seed(environment)
        val root = JSONObject(store.configurationFile.readText())
        root.getJSONObject("launcher")
            .put("chrome", JSONObject().put("bogus", true))
        store.configurationFile.writeText(root.toString(2))
        val loaded = store.loadOrCreate()
        assertEquals(
            listOf("chrome"),
            loaded.quarantinedNamespaces.map { it.key },
        )
        val dirty = loaded.copy(
            chrome = loaded.chrome.copy(
                dockCount = loaded.chrome.dockCount + 1,
            ),
        )
        try {
            store.save(
                dirty,
                ownerUndo("chromeSet")
                    .copy(discardQuarantined = false),
                knownBefore = loaded,
            )
            fail("namespace overwrite without discard must be refused")
        // detekt: expected failure asserted below
        } catch (expected: DikcizUndoException) {
            assertEquals("namespace_quarantined", expected.code)
        }
        try {
            store.save(
                dirty,
                scopedUndo("chromeSet")
                    .copy(discardQuarantined = true),
                knownBefore = loaded,
            )
            fail("scoped namespace overwrite must be denied")
        // detekt: expected failure asserted below
        } catch (expected: DikcizUndoException) {
            assertEquals(
                "owner_required_to_discard_quarantine",
                expected.code,
            )
        }
        store.save(
            dirty,
            ownerUndo("chromeSet").copy(discardQuarantined = true),
            knownBefore = loaded,
        )
        assertEquals(1, archiveCount(environment))
        assertTrue(store.loadOrCreate().quarantineReport.isEmpty)
    }

    @Test
    fun pageDeleteWithQuarantinedWidgetRequiresOwnerDiscard() {
        val environment = environment()
        val store = seed(environment)
        corruptWidget(store)
        val loaded = store.loadOrCreate()
        val withoutHome = loaded.copy(
            homePageID = "custom",
            selectedPageID = "custom",
            pages = loaded.pages.filter { it.id != "home" },
            quarantinedSelectionState =
                loaded.quarantinedSelectionState?.copy(
                    selectionExplicitlyChanged = true,
                    homeExplicitlyChanged = true,
                ),
        )
        try {
            store.save(
                withoutHome,
                scopedUndo("pageDelete")
                    .copy(discardQuarantined = true),
                knownBefore = loaded,
            )
            fail("scoped page delete must be denied")
        // detekt: expected failure asserted below
        } catch (expected: DikcizUndoException) {
            assertEquals(
                "owner_required_to_discard_quarantine",
                expected.code,
            )
        }
        store.save(
            withoutHome,
            ownerUndo("pageDelete").copy(discardQuarantined = true),
            knownBefore = loaded,
        )
        assertEquals(1, archiveCount(environment))
        assertTrue(store.loadOrCreate().quarantineReport.isEmpty)
    }

    @Test
    fun backupCreateFailsPreviewWorksRestoreArchives() {
        val environment = environment()
        val store = seed(environment)
        val created = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_CREATE,
            JSONObject().put("passphrase", "test-passphrase-1"),
        )
        val path = created.getString("path")
        corruptWidget(store)

        try {
            DikcizBackups.execute(
                environment,
                DikcizBackups.TYPE_CREATE,
                JSONObject().put("passphrase", "test-passphrase-1"),
            )
            fail("backup create must fail closed while quarantined")
        // detekt: expected failure asserted below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                "backup_quarantined_items_present",
                expected.code,
            )
        }

        val preview = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_PREVIEW,
            JSONObject()
                .put("path", path)
                .put("passphrase", "test-passphrase-1"),
        )
        assertEquals(1, preview.optInt("liveQuarantinedCount", -1))

        val restoreRequest = JSONObject()
            .put("previewId", preview.getString("previewId"))
            .put("sha256", preview.getString("sha256"))
            .put("confirm", true)
        try {
            DikcizBackups.execute(
                environment,
                DikcizBackups.TYPE_RESTORE,
                restoreRequest,
                DikcizActor(DikcizActorKind.ScopedToken, "scoped1"),
            )
            fail("scoped restore must be denied")
        // detekt: expected failure asserted below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                "owner_required_to_discard_quarantine",
                expected.code,
            )
        }

        val preview2 = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_PREVIEW,
            JSONObject()
                .put("path", path)
                .put("passphrase", "test-passphrase-1"),
        )
        val restored = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_RESTORE,
            JSONObject()
                .put("previewId", preview2.getString("previewId"))
                .put("sha256", preview2.getString("sha256"))
                .put("confirm", true),
            DikcizActor.ownerUi("test"),
        )
        assertEquals(1, restored.optInt("quarantinedDiscarded", -1))
        assertEquals(1, archiveCount(environment))
        assertTrue(store.loadOrCreate().quarantineReport.isEmpty)
    }

    @Test
    fun mcpSummaryAndWidgetDocumentAreRedacted() {
        val environment = environment()
        val store = seed(environment)
        corruptWidget(store)
        val loaded = store.loadOrCreate()
        val summary = HomeConfigQuarantine.toMcpSummary(loaded)
        assertEquals(1, summary.length())
        val item = summary.getJSONObject(0)
        assertFalse(item.has("path"))
        assertFalse(item.has("detail"))
        assertEquals("quarantined", item.getString("type"))
        assertEquals("Unavailable widget", item.getString("title"))
        assertFalse(summary.toString().contains("bogusType"))

        val placeholder = loaded.pages.first { it.id == "home" }
            .widgets.filterIsInstance<QuarantinedHomeWidget>()
            .single()
        val document = DikcizWebWidgetContext.widgetDocument(
            loaded.pages.first { it.id == "home" },
            placeholder,
        )
        assertEquals("quarantined", document.getString("type"))
        assertEquals("Unavailable widget", document.getString("title"))
        assertFalse(document.has("path"))
        assertFalse(document.has("detail"))
        assertFalse(document.toString().contains("bogusType"))
    }
}
