package org.fossify.home.dikciz

import java.io.File
import java.nio.charset.StandardCharsets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * P1-T3 tree-complete last-good snapshot: written only from a
 * clean rendered load (provenance), never by a background write;
 * corrupt root/page falls back to the full document; corrupt
 * snapshot fails safely to a two-layer error.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeConfigLastGoodFallbackTest {
    private val resources get() = RuntimeEnvironment.getApplication().resources

    @get:Rule
    val temporary = TemporaryFolder()

    @After
    fun clearGuard() {
        DikcizLastGoodGuard.setActive(false)
    }

    private fun environment(): HomeStorageEnvironment {
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder("shared"),
            appPrivateFilesDir = temporary.newFolder("files"),
            hasSharedStorageAccess = { true },
            openAsset = { name -> File(assets, name).inputStream() },
        )
    }

    private fun seedCustomHome(
        environment: HomeStorageEnvironment,
    ): Pair<HomeConfigStore, HomeConfiguration> {
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        val custom = starter.copy(
            pages = starter.pages + HomePage(
                id = "custom",
                title = "Custom Page",
                position = PagePosition(column = 1, row = 0),
                widgets = emptyList(),
            ),
        )
        store.save(
            custom,
            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
        )
        return store to store.loadOrCreate()
    }

    @Test
    fun cleanRenderedLoadWritesTreeCompleteSnapshotWithChecksum() {
        val environment = environment()
        val (store, configuration) = seedCustomHome(environment)
        assertTrue(store.recordRenderedLastGood(configuration))
        assertTrue(store.lastGoodSnapshotFile.isFile)
        val wrapper = JSONObject(store.lastGoodSnapshotFile.readText())
        val document = wrapper.getJSONObject("document")
        assertEquals(
            DikcizCanonicalJson.sha256Hex(
                DikcizCanonicalJson.canonicalize(document)
                    .toByteArray(StandardCharsets.UTF_8),
            ),
            wrapper.getString("sha256"),
        )
        // Tree-complete: expanded pages, not a manifest of refs.
        val pages = document.getJSONObject("launcher")
            .getJSONObject("home").getJSONArray("pages")
        assertEquals(2, pages.length())
        assertEquals(
            listOf("home", "custom"),
            store.readLastGoodConfiguration()!!.pages.map { it.id },
        )
    }

    @Test
    fun unverifiedBackgroundWriteDoesNotOverwriteLastGood() {
        val environment = environment()
        val (store, configuration) = seedCustomHome(environment)
        assertTrue(store.recordRenderedLastGood(configuration))
        val diverged = configuration.copy(
            pages = configuration.pages.filter { it.id != "custom" },
        )
        store.save(
            diverged,
            DikcizUndoContext.system("backgroundWrite", skipJournalReason = "test"),
        )
        assertEquals(
            listOf("home", "custom"),
            store.readLastGoodConfiguration()!!.pages.map { it.id },
        )
    }

    @Test
    fun corruptRootAndCorruptPageFallBackToLastGood() {
        val environment = environment()
        val (store, configuration) = seedCustomHome(environment)
        assertTrue(store.recordRenderedLastGood(configuration))

        val pageFile = File(
            store.configurationDirectory,
            "pages/custom/page.json",
        )
        val pageBytes = pageFile.readBytes()
        pageFile.writeText("{broken")
        // P1.5: a corrupt page with a healthy page remaining
        // quarantines instead of failing the live load; last-good
        // is untouched and STRICT still fails.
        val quarantined = store.loadOrCreate()
        assertEquals(listOf("home"), quarantined.pages.map { it.id })
        assertEquals(
            listOf("custom"),
            quarantined.quarantinedPages.map { it.pageId },
        )
        try {
            store.loadOrCreate(ConfigParseMode.STRICT)
            fail("corrupt page must fail a strict load")
        // detekt: expected failure asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.isNotBlank())
        }
        assertEquals(
            listOf("home", "custom"),
            store.readLastGoodConfiguration()!!.pages.map { it.id },
        )
        pageFile.writeBytes(pageBytes)

        store.configurationFile.writeText("{broken")
        try {
            store.loadOrCreate()
            fail("corrupt root must fail the live load")
        // detekt: expected failure asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.isNotBlank())
        }
        assertEquals(
            listOf("home", "custom"),
            store.requireLastGoodConfiguration().pages.map { it.id },
        )
    }

    @Test
    fun corruptSnapshotChecksumFailsSafelyToTwoLayerError() {
        val environment = environment()
        val (store, configuration) = seedCustomHome(environment)
        assertTrue(store.recordRenderedLastGood(configuration))
        val wrapper = JSONObject(store.lastGoodSnapshotFile.readText())
        wrapper.put("sha256", "0".repeat(64))
        store.lastGoodSnapshotFile.writeText(wrapper.toString())

        assertNull(store.readLastGoodConfiguration())
        try {
            store.requireLastGoodConfiguration()
            fail("corrupt snapshot must not produce a configuration")
        // detekt: expected failure asserted below
        } catch (expected: HomeConfigException) {
            val message = DikcizUserErrors.twoLayer(
                resources,
                expected,
                "Frecency could not load its config",
            )
            assertFalse(message.headline.contains("/"))
            assertTrue(message.nextStep.contains("Safe Mode"))
            assertTrue(message.technicalDetail.contains("last-good"))
        }
    }

    /**
     * Review B1: while the fallback is active every live-tree
     * mutation through the store is refused and the corrupt tree
     * stays byte-identical; only the explicit Keep write lands,
     * undo-journaled. Load-time system migrations and staged
     * (override-root) trees stay exempt by construction.
     */
    @Test
    fun readOnlyGuardBlocksMutationsUntilExplicitKeep() {
        val environment = environment()
        val (store, configuration) = seedCustomHome(environment)
        assertTrue(store.recordRenderedLastGood(configuration))
        val corrupt = "{broken-live-tree"
        store.configurationFile.writeText(corrupt)
        DikcizLastGoodGuard.setActive(true)

        val edited = configuration.copy(
            pages = configuration.pages.filter { it.id != "custom" },
        )
        try {
            store.save(
                edited,
                DikcizUndoContext.fromActor(
                    DikcizActor.ownerUi("test"), "uiEdit",
                ),
            )
            fail("save must be refused while last-good is active")
        // detekt: expected refusal asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.contains("read-only"))
        }
        try {
            store.saveSelectedPage(configuration)
            fail("selected-page save must be refused")
        // detekt: expected refusal asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.contains("read-only"))
        }
        try {
            store.replaceConfigurationDocument(
                store.configurationDocument(edited),
                DikcizUndoContext.fromActor(
                    DikcizActor.ownerUi("test"), "configReplace",
                ),
            )
            fail("config replace must be refused")
        // detekt: expected refusal asserted below
        } catch (expected: HomeConfigException) {
            assertTrue(expected.message!!.contains("read-only"))
        }
        assertFalse(store.recordRenderedLastGood(edited))
        assertEquals(corrupt, store.configurationFile.readText())
        assertEquals(
            listOf("home", "custom"),
            store.readLastGoodConfiguration()!!.pages.map { it.id },
        )

        // Explicit Keep: the one admitted write, restoring the
        // snapshot over the corrupt tree.
        val kept = store.keepLastGoodPermanently(
            DikcizUndoContext.fromActor(
                DikcizActor.ownerUi("lastGoodRecovery"),
                "lastGoodRestore",
                summary = "Keep last working home permanently",
                allowWithoutUndo = true,
            ),
        )
        assertEquals(listOf("home", "custom"), kept.pages.map { it.id })
        assertEquals(
            listOf("home", "custom"),
            store.loadOrCreate().pages.map { it.id },
        )
    }

    @Test
    fun keepJournalsUndoWhenPreImageReadable() {
        val environment = environment()
        val (store, configuration) = seedCustomHome(environment)
        assertTrue(store.recordRenderedLastGood(configuration))
        // Diverge the live tree from the snapshot, then arm the
        // guard as the activity would after a failed reload.
        val diverged = configuration.copy(
            pages = configuration.pages.filter { it.id != "custom" },
        )
        store.save(
            diverged,
            DikcizUndoContext.system("testDiverge", skipJournalReason = "test"),
        )
        DikcizLastGoodGuard.setActive(true)
        store.keepLastGoodPermanently(
            DikcizUndoContext.fromActor(
                DikcizActor.ownerUi("lastGoodRecovery"),
                "lastGoodRestore",
                summary = "Keep last working home permanently",
                allowWithoutUndo = true,
            ),
        )
        assertEquals(
            listOf("home", "custom"),
            store.loadOrCreate().pages.map { it.id },
        )
        assertTrue(
            DikcizUndo.attach(environment.appPrivateFilesDir)
                .entries()
                .any { it.commandType == "lastGoodRestore" },
        )
    }

    @Test
    fun migrationAndStagedSavesStayExemptUnderGuard() {
        val environment = environment()
        val (store, configuration) = seedCustomHome(environment)
        DikcizLastGoodGuard.setActive(true)
        // Load-time migration over a cleanly parsed live tree.
        store.save(
            configuration,
            DikcizUndoContext.system(
                "htmlWidgetStateMigration",
                skipJournalReason = "migration",
            ),
        )
        // Staged/override trees are not the live home.
        val staged = HomeConfigStore(
            environment.withSharedStorageRoot(
                temporary.newFolder("stage"),
            ),
        )
        staged.loadOrCreate()
    }
}
