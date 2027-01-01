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
        var capacity: Int = Int.MAX_VALUE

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

        override fun checkRestoreCapacity(
            documents: List<DikcizBackupV3.SearchDocument>,
        ) {
            val projected = (
                this.documents.map { it.collection to it.id } +
                    documents.map { it.collection to it.id }
                ).toSet().size
            if (projected > capacity) {
                DikcizNativeCommands.failure(
                    "backup_document_capacity",
                    "projected $projected over capacity $capacity",
                )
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
        // C1: state the source package; no guessing without context.
        DikcizBackupRestore.sourcePackageOverride =
            FrecencyPackages.CURRENT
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
        // Built-in derived collections never enter (B2),
        // including the scoped tool catalogue.
        documents.documents += DikcizBackupV3.SearchDocument(
            "tools@scoped", "t1", "MARKER-SCOPED", "body",
        )
        documents.documents += DikcizBackupV3.SearchDocument(
            "tools", "t2", "MARKER-TOOLS", "body",
        )
        val backup = create(environment)
        val payload = decryptedPayload(backup.getString("path"))
        for (marker in listOf(
            "MARKER-BRIDGE", "MARKER-TOKEN", "MARKER-HOST",
            "MARKER-TASKER", "MARKER-POLICY", "MARKER-LINEAGE",
            "MARKER-AUDITKEY", "MARKER-TSNET", "MARKER-SURFACE",
            "MARKER-LASTGOOD", "MARKER-CITY", "MARKER-CONFIRM",
            "MARKER-PAYLOAD", "intent://evil",
            "MARKER-SCOPED", "MARKER-TOOLS", "tools@scoped",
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

    private fun legacyArchive(
        source: HomeConfigStore,
        version: Int,
        destination: File,
    ): String {
        val files = org.json.JSONArray().put(
            DikcizBackupV3.fileRow(
                "config.json",
                File(
                    source.configurationDirectory, "config.json",
                ).readBytes(),
            ),
        )
        File(source.configurationDirectory, "pages")
            .walkTopDown().filter { it.isFile }
            .forEach { file ->
                files.put(
                    DikcizBackupV3.fileRow(
                        file.relativeTo(
                            source.configurationDirectory,
                        ).invariantSeparatorsPath,
                        file.readBytes(),
                    ),
                )
            }
        val legacy = JSONObject()
            .put("version", version)
            .put("createdAt", 1L)
            .put(
                "configuration",
                source.readConfigurationDocument(),
            )
            .put("files", files)
        destination.writeBytes(
            DikcizBackupCodec.encrypt(
                legacy.toString().toByteArray(Charsets.UTF_8),
                PASSPHRASE.toCharArray(),
            ),
        )
        return destination.absolutePath
    }

    @Test
    fun v1RollbackPreservesLegacyDirectories() {
        // Review A1: a v1 restore snapshots current roots
        // only; rollback must not delete live scripts/ or
        // automation/ it never snapshotted.
        val source = environment("v1-src")
        val sourceStore = seed(source, "newpage")
        val archive = legacyArchive(
            sourceStore, 1,
            File(source.appPrivateFilesDir, "v1.dikciz-backup"),
        )
        val target = environment("v1-dst")
        val targetStore = seed(target, "oldpage")
        for (legacyRoot in listOf("scripts", "automation")) {
            val keep = File(
                targetStore.configurationDirectory,
                "$legacyRoot/keep.txt",
            )
            keep.parentFile?.mkdirs()
            keep.writeText("keep-$legacyRoot")
        }
        val preview = preview(target, archive)
        DikcizBackupRestore.crashHook = { at ->
            if (at == "afterCheckpoint") {
                throw SimulatedCrash(at)
            }
        }
        try {
            restore(target, preview)
            fail("crash must propagate")
            // detekt: simulated crash asserted by reaching catch
        } catch (expected: SimulatedCrash) {
            // process death simulated
        } finally {
            DikcizBackupRestore.crashHook = null
        }
        DikcizBackups.recover(target)
        for (legacyRoot in listOf("scripts", "automation")) {
            assertEquals(
                "keep-$legacyRoot",
                File(
                    targetStore.configurationDirectory,
                    "$legacyRoot/keep.txt",
                ).readText(),
            )
        }
        val pages = HomeConfigStore(target).loadOrCreate()
            .pages.map { it.id }
        assertTrue("oldpage" in pages && "newpage" !in pages)

        // A genuine old-build snapshot that does carry a
        // legacy root still rolls that root back, while a
        // legacy root absent from the snapshot is untouched.
        val old = environment("v1-old")
        val oldStore = seed(old, "oldpage")
        val liveScripts = File(
            oldStore.configurationDirectory, "scripts/live.txt",
        )
        liveScripts.parentFile?.mkdirs()
        liveScripts.writeText("live")
        val liveAutomation = File(
            oldStore.configurationDirectory,
            "automation/live.txt",
        )
        liveAutomation.parentFile?.mkdirs()
        liveAutomation.writeText("live")
        val id = java.util.UUID.randomUUID().toString()
        val work = File(old.appPrivateFilesDir, "backup-work")
        val rollback = File(work, "rollback/$id")
        File(rollback, "scripts").mkdirs()
        File(rollback, "config.json").writeBytes(
            File(
                oldStore.configurationDirectory, "config.json",
            ).readBytes(),
        )
        File(rollback, "scripts/snap.txt").writeText("snap")
        File(work, "restore.json").writeText(
            JSONObject().put("id", id).toString(),
        )
        DikcizBackups.recover(old)
        assertEquals(
            "snap",
            File(
                oldStore.configurationDirectory,
                "scripts/snap.txt",
            ).readText(),
        )
        assertFalse(liveScripts.exists())
        assertEquals("live", liveAutomation.readText())
    }

    @Test
    fun documentCapacityRefusedBeforeAnyLiveChange() {
        // Review A2: capacity and store availability refuse
        // at preview and again at restore, before the
        // checkpoint/marker, with no live byte changed.
        val source = environment("cap-src")
        seed(source, "newpage")
        documents.documents += DikcizBackupV3.SearchDocument(
            "notes", "n1", "NewDoc", "body",
        )
        val backup = create(source)

        val target = environment("cap-dst")
        seed(target, "oldpage")
        val targetDocuments = FakeDocuments(
            mutableListOf(
                DikcizBackupV3.SearchDocument(
                    "notes", "keep", "KeepDoc", "body",
                ),
            ),
        )
        targetDocuments.capacity = 1
        DikcizBackupRestore.documentStoreOverride = targetDocuments
        try {
            preview(target, backup.getString("path"))
            fail("over-capacity preview must refuse")
            // detekt: expected refusal asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                "backup_document_capacity", expected.code,
            )
        }
        var pages = HomeConfigStore(target).loadOrCreate()
            .pages.map { it.id }
        assertTrue("oldpage" in pages && "newpage" !in pages)
        assertFalse(
            File(
                target.appPrivateFilesDir,
                "backup-work/restore.json",
            ).exists(),
        )
        assertEquals(
            listOf("keep"),
            targetDocuments.documents.map { it.id },
        )

        // Fits at preview, fills before restore: restore
        // refuses pre-checkpoint and the stage survives.
        targetDocuments.capacity = 2
        val preview = preview(target, backup.getString("path"))
        targetDocuments.capacity = 1
        try {
            restore(target, preview)
            fail("over-capacity restore must refuse")
            // detekt: expected refusal asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                "backup_document_capacity", expected.code,
            )
        }
        pages = HomeConfigStore(target).loadOrCreate()
            .pages.map { it.id }
        assertTrue("oldpage" in pages && "newpage" !in pages)
        assertFalse(
            File(
                target.appPrivateFilesDir,
                "backup-work/restore.json",
            ).exists(),
        )
        assertTrue(
            File(
                target.appPrivateFilesDir,
                "backup-work/previews/" +
                    preview.getString("previewId"),
            ).isDirectory,
        )

        // No document store at all: same pre-commit refusal.
        DikcizBackupRestore.documentStoreOverride = null
        try {
            preview(target, backup.getString("path"))
            fail("unavailable document store must refuse")
            // detekt: expected refusal asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                "backup_documents_unavailable", expected.code,
            )
        }
    }

    @Test
    fun backupExecuteRecoversPendingCheckpointFirst() {
        // Review A3: preview/restore/create after a crash
        // recover the pending checkpoint first; they never
        // clean up or abandon its stage.
        val source = environment("gate-src")
        seed(source, "newpage")
        documents.documents += DikcizBackupV3.SearchDocument(
            "notes", "n1", "NewDoc", "body",
        )
        val backup = create(source)

        val target = environment("gate-dst")
        seed(target, "oldpage")
        val targetDocuments = FakeDocuments(
            mutableListOf(
                DikcizBackupV3.SearchDocument(
                    "notes", "keep", "KeepDoc", "body",
                ),
            ),
        )
        DikcizBackupRestore.documentStoreOverride = targetDocuments
        val preview = preview(target, backup.getString("path"))
        DikcizBackupRestore.crashHook = { at ->
            if (at == "afterMarker") throw SimulatedCrash(at)
        }
        try {
            restore(target, preview)
            fail("crash must propagate")
            // detekt: simulated crash asserted by reaching catch
        } catch (expected: SimulatedCrash) {
            // process death simulated
        } finally {
            DikcizBackupRestore.crashHook = null
        }
        // No explicit recover(): the next backup operation
        // finishes the committed restore, then proceeds.
        val second = preview(target, backup.getString("path"))
        assertEquals(
            "ready_for_confirmation",
            second.getString("state"),
        )
        val pages = HomeConfigStore(target).loadOrCreate()
            .pages.map { it.id }
        assertTrue("newpage" in pages && "oldpage" !in pages)
        assertFalse(
            File(
                target.appPrivateFilesDir,
                "backup-work/restore.json",
            ).exists(),
        )
        assertTrue(
            targetDocuments.documents.any { it.id == "n1" },
        )

        // Corrupt commit marker: recovery fails closed and
        // the operation refuses without touching the stage.
        val target2 = environment("gate-dst2")
        seed(target2, "oldpage")
        val preview2 = preview(target2, backup.getString("path"))
        DikcizBackupRestore.crashHook = { at ->
            if (at == "afterConfig") throw SimulatedCrash(at)
        }
        try {
            restore(target2, preview2)
            fail("crash must propagate")
            // detekt: simulated crash asserted by reaching catch
        } catch (expected: SimulatedCrash) {
            // process death simulated
        } finally {
            DikcizBackupRestore.crashHook = null
        }
        File(
            target2.appPrivateFilesDir,
            "backup-work/restore-committed.json",
        ).writeText("garbage")
        try {
            preview(target2, backup.getString("path"))
            fail("damaged marker must refuse recovery")
            // detekt: expected refusal asserted by code below
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals(
                "backup_recovery_failed", expected.code,
            )
        }
        assertTrue(
            File(
                target2.appPrivateFilesDir,
                "backup-work/previews/" +
                    preview2.getString("previewId"),
            ).isDirectory,
        )
        assertTrue(
            File(
                target2.appPrivateFilesDir,
                "backup-work/restore.json",
            ).isFile,
        )
        assertTrue(DikcizBackups.blocksConfiguration(target2))
    }

    @Test
    fun emptyHistoryArchiveNeverReplacesTargetHistory() {
        // Review A4: includeHistory with zero rows is not
        // effective, at create, preview, or restore.
        val source = environment("nohist-src")
        seed(source)
        val backup = create(source)
        assertFalse(backup.getBoolean("includesHistory"))
        assertEquals(0, backup.getInt("historyFiles"))

        val target = environment("nohist-dst")
        seed(target, "other")
        writePrivate(
            target, "frecency-events.json",
            """{"events":["target"]}""",
        )
        val preview = preview(target, backup.getString("path"))
        assertFalse(preview.getBoolean("includesHistory"))
        assertEquals(0, preview.getInt("historyFiles"))
        val restored = restore(
            target, preview,
            JSONObject().put("replaceHistory", true),
        )
        assertFalse(restored.getBoolean("historyApplied"))
        assertEquals(
            """{"events":["target"]}""",
            File(
                target.appPrivateFilesDir, "frecency-events.json",
            ).readText(),
        )
    }

    private class SimulatedCrash(point: String) :
        Error("simulated crash at $point")

    private companion object {
        const val PASSPHRASE = "correct horse battery staple"
    }
}
