package org.fossify.home.dikciz

import java.io.File
import java.nio.charset.StandardCharsets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P1-T3 tree-complete last-good snapshot: written only from a
 * clean rendered load (provenance), never by a background write;
 * corrupt root/page falls back to the full document; corrupt
 * snapshot fails safely to a two-layer error.
 */
class HomeConfigLastGoodFallbackTest {
    @get:Rule
    val temporary = TemporaryFolder()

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
        try {
            store.loadOrCreate()
            fail("corrupt page must fail the live load")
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
                expected,
                "Frecency could not load its config",
            )
            assertFalse(message.headline.contains("/"))
            assertTrue(message.nextStep.contains("Safe Mode"))
            assertTrue(message.technicalDetail.contains("last-good"))
        }
    }
}
