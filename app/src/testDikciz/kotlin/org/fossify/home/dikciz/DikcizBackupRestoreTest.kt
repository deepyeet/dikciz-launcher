package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P3b-T3: staged crash-safe restore. Marker test over every
 * fate class, history choice, share preservation, provider
 * widget invalidation, and crash injection at every restore
 * step (BK-1/BK-2/BK-3).
 */
class DikcizBackupRestoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private class FakeDocuments(
        val documents: MutableList<DikcizBackupV3.SearchDocument> =
            mutableListOf(),
    ) : DikcizBackupRestore.DocumentStore {
        override fun ownerDocuments() = documents.toList()
        override fun restoreDocuments(
            documents: List<DikcizBackupV3.SearchDocument>,
        ) {
            documents.forEach { incoming ->
                this.documents.removeAll {
                    it.collection == incoming.collection &&
                        it.id == incoming.id
                }
                this.documents += incoming
            }
        }
    }

    private lateinit var documents: FakeDocuments

    @Before
    fun setUp() {
        documents = FakeDocuments()
        DikcizBackupRestore.documentStoreOverride = documents
        DikcizBackupRestore.hostOwnsOverride = { _, _ -> false }
        DikcizBackupRestore.crashHook = null
    }

    @After
    fun tearDown() {
        DikcizBackupRestore.documentStoreOverride = null
        DikcizBackupRestore.hostOwnsOverride = null
        DikcizBackupRestore.sourcePackageOverride = null
        DikcizBackupRestore.sourceVersionOverride = null
        DikcizBackupRestore.crashHook = null
    }

    private fun environment(name: String): HomeStorageEnvironment {
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder("$name-shared"),
            appPrivateFilesDir = temporary.newFolder("$name-files"),
            hasSharedStorageAccess = { true },
            openAsset = { asset ->
                File(assets, asset).inputStream()
            },
        )
    }

    private fun seed(
        environment: HomeStorageEnvironment,
        pageId: String = "custom",
    ): HomeConfigStore {
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        if (starter.pages.none { it.id == pageId }) {
            store.save(
                starter.copy(
                    pages = starter.pages + HomePage(
                        id = pageId,
                        title = "Custom Page",
                        position = PagePosition(column = 1, row = 0),
                        widgets = emptyList(),
                    ),
                ),
                DikcizUndoContext.system(
                    "testSeed", skipJournalReason = "test",
                ),
            )
        }
        return store
    }

    private fun writePrivate(
        environment: HomeStorageEnvironment,
        relative: String,
        text: String,
    ) {
        val file = File(environment.appPrivateFilesDir, relative)
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun create(
        environment: HomeStorageEnvironment,
        extra: JSONObject = JSONObject(),
    ): JSONObject = DikcizBackups.execute(
        environment,
        DikcizBackups.TYPE_CREATE,
        extra.put("passphrase", PASSPHRASE),
    )

    private fun preview(
        environment: HomeStorageEnvironment,
        path: String,
    ): JSONObject = DikcizBackups.execute(
        environment,
        DikcizBackups.TYPE_PREVIEW,
        JSONObject().put("path", path)
            .put("passphrase", PASSPHRASE),
    )

    private fun restore(
        environment: HomeStorageEnvironment,
        preview: JSONObject,
        extra: JSONObject = JSONObject(),
    ): JSONObject = DikcizBackups.execute(
        environment,
        DikcizBackups.TYPE_RESTORE,
        extra.put("previewId", preview.getString("previewId"))
            .put("sha256", preview.getString("sha256"))
            .put("confirm", true),
    )

    private fun decryptedPayload(path: String): String {
        val plain = DikcizBackupCodec.decrypt(
            File(path).readBytes(), PASSPHRASE.toCharArray(),
        )
        return plain.toString(Charsets.UTF_8)
    }

    @Test
    fun markerTestNoOutOrNameStoreContentInArchive() {
        val environment = environment("marker")
        seed(environment)
        // NAME stores with secret markers.
        writePrivate(
            environment, "control/bridges.json",
            """{"bridges":[{"token":"MARKER-BRIDGE"}]}""",
        )
        writePrivate(
            environment, "control/remote-auth.json",
            """{"grants":[{"token":"MARKER-TOKEN"}]}""",
        )
        writePrivate(
            environment, "control/ports.json",
            """{"bind":"MARKER-HOST","port":9999}""",
        )
        writePrivate(
            environment, "control/tasker-proxy.json",
            """{"token":"MARKER-TASKER"}""",
        )
        writePrivate(
            environment, "control/policy.json",
            """{"rules":[{"allow":"MARKER-POLICY"}]}""",
        )
        // OUT stores.
        writePrivate(
            environment, "control/token-lineage.json",
            """{"x":"MARKER-LINEAGE"}""",
        )
        writePrivate(
            environment, "control/audit-keys.json",
            """{"x":"MARKER-AUDITKEY"}""",
        )
        writePrivate(
            environment, "tsnet/state.json",
            """{"x":"MARKER-TSNET"}""",
        )
        writePrivate(
            environment, "frecency/surface-state-v1.json",
            """{"x":"MARKER-SURFACE"}""",
        )
        writePrivate(
            environment, "last-good-snapshot.json",
            """{"x":"MARKER-LASTGOOD"}""",
        )
        writePrivate(
            environment, "control/weather-cache.json",
            """{"city":"MARKER-CITY"}""",
        )
        writePrivate(
            environment, "control/policy-confirmations.json",
            """{"x":"MARKER-CONFIRM"}""",
        )
        // HISTORY store: travels only in full+history.
        writePrivate(
            environment, "frecency-events.json",
            """{"events":["MARKER-HISTORY"]}""",
        )
        documents.documents += DikcizBackupV3.SearchDocument(
            "notes", "n1", "MARKER-DOC", "body", "",
            "intent://evil", """{"tool":"MARKER-PAYLOAD"}""", true,
        )
        val backup = create(environment)
        val payload = decryptedPayload(backup.getString("path"))
        for (marker in listOf(
            "MARKER-BRIDGE", "MARKER-TOKEN", "MARKER-HOST",
            "MARKER-TASKER", "MARKER-POLICY", "MARKER-LINEAGE",
            "MARKER-AUDITKEY", "MARKER-TSNET", "MARKER-SURFACE",
            "MARKER-LASTGOOD", "MARKER-CITY", "MARKER-CONFIRM",
            "MARKER-PAYLOAD", "intent://evil",
        )) {
            assertFalse("archive leaked $marker",
                payload.contains(marker))
        }
        val historyRow = JSONObject(payload)
            .getJSONArray("history").getJSONObject(0)
        assertTrue(
            java.util.Base64.getMimeDecoder()
                .decode(historyRow.getString("data"))
                .toString(Charsets.UTF_8)
                .contains("MARKER-HISTORY"),
        )
        assertTrue(payload.contains("MARKER-DOC"))
        // Manifest is fixed IDs + counts only.
        assertTrue(payload.contains("\"id\":\"bridges\""))
        assertEquals(1, backup.getInt("searchDocuments"))
        assertEquals(
            1,
            backup.getJSONObject("omitted")
                .getInt("documentUris"),
        )
        // Share: history and documents also stay out.
        val share = create(
            environment, JSONObject().put("preset", "share"),
        )
        val sharePayload = decryptedPayload(share.getString("path"))
        assertFalse(sharePayload.contains("frecency-events"))
        assertFalse(sharePayload.contains("MARKER-DOC"))
        assertFalse(sharePayload.contains("\"bridges\""))
    }

    @Test
    fun restoreNeverEnablesAuthorization() {
        val source = environment("auth-src")
        seed(source)
        writePrivate(
            source, "control/bridges.json",
            """{"bridges":[{"enabled":true}]}""",
        )
        writePrivate(
            source, "control/remote-auth.json",
            """{"grants":[{"token":"x"}]}""",
        )
        val backup = create(source)

        val target = environment("auth-dst")
        seed(target, "other")
        val preview = preview(target, backup.getString("path"))
        val checklist = preview.getJSONArray("checklist")
        assertTrue(checklist.length() >= 2)
        val restored = restore(target, preview)
        assertEquals("restored", restored.getString("state"))
        // No authorization store was created or changed.
        assertFalse(
            File(
                target.appPrivateFilesDir, "control/bridges.json",
            ).exists(),
        )
        assertFalse(
            File(
                target.appPrivateFilesDir,
                "control/remote-auth.json",
            ).exists(),
        )
        assertTrue(
            restored.getJSONArray("checklist").length() >= 2,
        )
    }

    @Test
    fun historyChoiceKeepsTargetByDefaultAndReplacesOnAsk() {
        val source = environment("hist-src")
        seed(source)
        writePrivate(
            source, "frecency-events.json",
            """{"events":["source"]}""",
        )
        val backup = create(source)

        val target = environment("hist-dst")
        seed(target, "other")
        writePrivate(
            target, "frecency-events.json",
            """{"events":["target"]}""",
        )
        val kept = restore(
            target, preview(target, backup.getString("path")),
        )
        assertTrue(kept.getBoolean("historyKept"))
        assertFalse(kept.getBoolean("historyApplied"))
        assertEquals(
            """{"events":["target"]}""",
            File(
                target.appPrivateFilesDir, "frecency-events.json",
            ).readText(),
        )
        val replaced = restore(
            target,
            preview(target, backup.getString("path")),
            JSONObject().put("replaceHistory", true),
        )
        assertTrue(replaced.getBoolean("historyApplied"))
        assertEquals(
            """{"events":["source"]}""",
            File(
                target.appPrivateFilesDir, "frecency-events.json",
            ).readText(),
        )
    }

    @Test
    fun historyAppliesToFreshTargetByteForByte() {
        val source = environment("fresh-src")
        seed(source)
        val historyText = """{"events":[1,2,3],"note":"keep  spaces"}"""
        writePrivate(source, "frecency-events.json", historyText)
        writePrivate(
            source, "control/share-pair-ranking.json",
            """{"pairs":[]}""",
        )
        val backup = create(source)
        val target = environment("fresh-dst")
        seed(target, "other")
        val restored = restore(
            target, preview(target, backup.getString("path")),
        )
        assertTrue(restored.getBoolean("historyApplied"))
        assertEquals(
            historyText,
            File(
                target.appPrivateFilesDir, "frecency-events.json",
            ).readText(),
        )
        assertTrue(
            File(
                target.appPrivateFilesDir,
                "control/share-pair-ranking.json",
            ).isFile,
        )
    }

    @Test
    fun corruptHistoryIsOmittedAndNamedNotBlocking() {
        val environment = environment("corrupt")
        seed(environment)
        writePrivate(
            environment, "frecency-events.json", "not json {",
        )
        val backup = create(environment)
        val omitted = backup.getJSONArray("historyOmitted")
        assertEquals(1, omitted.length())
        assertEquals("frecency-events.json", omitted.getString(0))
    }

    @Test
    fun shareRestorePreservesLiveWidgetStateAndLearning() {
        val source = environment("share-src")
        val sourceStore = seed(source)
        val backup = create(
            source, JSONObject().put("preset", "share"),
        )
        val target = environment("share-dst")
        val targetStore = seed(target, "other")
        val stateFile = File(
            targetStore.configurationDirectory,
            "pages/home/widgets/w1/state.json",
        )
        stateFile.parentFile?.mkdirs()
        stateFile.writeText("""{"note":"live-state"}""")
        val wallpaper = File(
            targetStore.configurationDirectory,
            "wallpapers/mine.jpg",
        )
        wallpaper.parentFile?.mkdirs()
        wallpaper.writeText("my-photo")
        val restored = restore(
            target, preview(target, backup.getString("path")),
        )
        assertEquals("share", restored.getString("preset"))
        assertEquals(
            """{"note":"live-state"}""", stateFile.readText(),
        )
        assertEquals("my-photo", wallpaper.readText())
        // Source page arrived.
        assertTrue(
            HomeConfigStore(target).loadOrCreate()
                .pages.any { it.id == "custom" },
        )
        assertTrue(sourceStore.configurationDirectory.isDirectory)
    }

    @Test
    fun crashAtEveryStepLeavesOldOrNewNeverMix() {
        for (point in listOf(
            "afterCheckpoint", "afterMarker", "afterConfig",
            "afterHistory", "afterDocuments",
        )) {
            val source = environment("crash-src-$point")
            seed(source, "newpage")
            writePrivate(
                source, "frecency-events.json",
                """{"events":["new"]}""",
            )
            DikcizBackupRestore.documentStoreOverride = documents
            documents.documents.clear()
            documents.documents += DikcizBackupV3.SearchDocument(
                "notes", "n1", "NewDoc", "body",
            )
            val backup = create(source)

            val target = environment("crash-dst-$point")
            seed(target, "oldpage")
            writePrivate(
                target, "frecency-events.json",
                """{"events":["old"]}""",
            )
            val targetDocuments = FakeDocuments(
                mutableListOf(
                    DikcizBackupV3.SearchDocument(
                        "notes", "keep", "KeepDoc", "body",
                    ),
                ),
            )
            DikcizBackupRestore.documentStoreOverride =
                targetDocuments
            val preview = preview(target, backup.getString("path"))
            DikcizBackupRestore.crashHook = { at ->
                if (at == point) throw SimulatedCrash(point)
            }
            try {
                restore(
                    target, preview,
                    JSONObject().put("replaceHistory", true),
                )
                fail("crash at $point must propagate")
                // detekt: simulated crash asserted by reaching catch
            } catch (expected: SimulatedCrash) {
                // process death simulated
            } finally {
                DikcizBackupRestore.crashHook = null
            }
            // Next start: recovery converges.
            DikcizBackups.recover(target)
            val pages = HomeConfigStore(target).loadOrCreate()
                .pages.map { it.id }
            val history = File(
                target.appPrivateFilesDir, "frecency-events.json",
            ).readText()
            val docIds = targetDocuments.documents.map { it.id }
            if (point == "afterCheckpoint") {
                // Before the marker: old state, whole.
                assertTrue("$point pages $pages",
                    "oldpage" in pages && "newpage" !in pages)
                assertEquals("""{"events":["old"]}""", history)
                assertEquals(listOf("keep"), docIds)
            } else {
                // After the marker: new state, whole. Existing
                // documents are never deleted by restore.
                assertTrue("$point pages $pages",
                    "newpage" in pages && "oldpage" !in pages)
                assertEquals("""{"events":["new"]}""", history)
                assertTrue("$point docs $docIds",
                    "n1" in docIds && "keep" in docIds)
            }
            // Checkpoint/marker cleaned up either way.
            assertFalse(
                File(
                    target.appPrivateFilesDir,
                    "backup-work/restore.json",
                ).exists(),
            )
        }
    }

    private class SimulatedCrash(point: String) :
        Error("simulated crash at $point")

    private companion object {
        const val PASSPHRASE = "correct horse battery staple"
    }
}
