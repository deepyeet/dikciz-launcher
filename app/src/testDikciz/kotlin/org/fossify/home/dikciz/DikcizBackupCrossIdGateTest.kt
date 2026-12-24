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
 * P3b-T5: cross-ID gate X-1 (NEXT-QUEUE-V3 §8.1, WINDOW
 * §2.6), written as an independent gate over the public
 * backup API only: export under the old package, restore
 * under the new package, export again; S2 equals S1 except
 * the volatile allowlist (createdAt, archiveUuid, source,
 * reEnrolmentManifest, omitted, provider appWidgetID).
 * Also: same-ID, wrong passphrase, one flipped bit, v1/v2
 * archives, and every authorization still off after restore.
 */
class DikcizBackupCrossIdGateTest {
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

        override fun checkRestoreCapacity(
            documents: List<DikcizBackupV3.SearchDocument>,
        ) {
            // Fresh-target gate fixture: capacity never binds.
            val projected = (
                this.documents.map { it.collection to it.id } +
                    documents.map { it.collection to it.id }
                ).toSet().size
            check(projected <= 10000) { "capacity" }
        }
    }

    @Before
    fun setUp() {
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

    /**
     * Fixture per WINDOW §2.6: a link that is left out, a
     * provider widget with an appWidgetID, a work-profile
     * app, a tile pointing at the old launcher package, and
     * non-default audit retention.
     */
    private fun seedFixture(
        environment: HomeStorageEnvironment,
    ) {
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        val page = HomePage(
            id = "gate",
            title = "Gate",
            position = PagePosition(column = 1, row = 0),
            widgets = listOf(
                ProviderHomeWidget(
                    id = "provider-1",
                    title = "Weather",
                    provider = "com.example.weather/.Widget",
                    appWidgetID = 42,
                    enabled = true,
                    cell = DikcizGridRectangle(0, 0, 2, 2),
                ),
                AppHomeWidget(
                    id = "work-app",
                    title = "Work Mail",
                    component =
                        "com.example.mail/.Main#u10",
                    enabled = true,
                    cell = DikcizGridRectangle(2, 0, 1, 1),
                ),
                AppHomeWidget(
                    id = "old-launcher",
                    title = "Old Launcher",
                    component =
                        "eu.psyb0t.dikciz.launcher/.Main",
                    enabled = true,
                    cell = DikcizGridRectangle(3, 0, 1, 1),
                ),
            ),
        )
        store.save(
            starter.copy(pages = starter.pages + page),
            DikcizUndoContext.system(
                "gateSeed", skipJournalReason = "test",
            ),
        )
        fun write(relative: String, text: String) {
            val file = File(
                environment.appPrivateFilesDir, relative,
            )
            file.parentFile?.mkdirs()
            file.writeText(text)
        }
        write(
            "frecency-events.json",
            """{"events":[{"pkg":"com.example.mail","at":1}]}""",
        )
        write(
            "control/bridges.json",
            """{"bridges":[{"id":"b1","enabled":true}]}""",
        )
        write(
            "control/audit-retention.json",
            """{"retentionDays":30,"maximumRecords":10000}""",
        )
    }

    private fun execute(
        environment: HomeStorageEnvironment,
        type: String,
        request: JSONObject,
    ): JSONObject = DikcizBackups.execute(
        environment, type, request,
    )

    private fun create(
        environment: HomeStorageEnvironment,
        packageName: String,
        extra: JSONObject = JSONObject(),
    ): JSONObject {
        DikcizBackupRestore.sourcePackageOverride = packageName
        DikcizBackupRestore.sourceVersionOverride = "0.113.0"
        return execute(
            environment,
            DikcizBackups.TYPE_CREATE,
            extra.put("passphrase", PASSPHRASE),
        )
    }

    private fun restoreArchive(
        environment: HomeStorageEnvironment,
        path: String,
        extra: JSONObject = JSONObject(),
    ): JSONObject {
        val preview = execute(
            environment,
            DikcizBackups.TYPE_PREVIEW,
            JSONObject().put("path", path)
                .put("passphrase", PASSPHRASE),
        )
        return execute(
            environment,
            DikcizBackups.TYPE_RESTORE,
            extra.put("previewId", preview.getString("previewId"))
                .put("sha256", preview.getString("sha256"))
                .put("confirm", true),
        )
    }

    private fun payload(path: String): JSONObject {
        val plain = DikcizBackupCodec.decrypt(
            File(path).readBytes(), PASSPHRASE.toCharArray(),
        )
        return JSONObject(plain.toString(Charsets.UTF_8))
    }

    /**
     * Semantic form S: payload minus the volatile allowlist.
     * Provider appWidgetID is volatile (invalidated on
     * cross-device restore), so it is normalised wherever
     * it appears, including inside base64 file rows.
     */
    private fun semantic(path: String): String {
        val json = payload(path)
        for (key in listOf(
            "createdAt", "archiveUuid", "source",
            "reEnrolmentManifest", "omitted",
        )) {
            json.remove(key)
        }
        normalizeWidgetIds(json)
        val files = json.getJSONArray("files")
        for (index in 0 until files.length()) {
            val row = files.getJSONObject(index)
            val data = DikcizBackupV3.decodeBase64(
                row.getString("data"),
            )
            val text = data.toString(Charsets.UTF_8)
            if (text.contains("appWidgetId")) {
                val inner = JSONObject(text)
                normalizeWidgetIds(inner)
                val bytes = inner.toString()
                    .toByteArray(Charsets.UTF_8)
                row.put(
                    "data",
                    java.util.Base64.getEncoder()
                        .encodeToString(bytes),
                ).put("sha256", DikcizBackupCodec.digest(bytes))
            }
        }
        return DikcizCanonicalJson.canonicalize(json)
    }

    private fun normalizeWidgetIds(value: Any?) {
        when (value) {
            is JSONObject -> {
                if (value.has("appWidgetId")) {
                    value.put("appWidgetId", 0)
                }
                value.keys().asSequence().toList().forEach { key ->
                    normalizeWidgetIds(value.opt(key))
                }
            }
            is org.json.JSONArray ->
                for (index in 0 until value.length()) {
                    normalizeWidgetIds(value.opt(index))
                }
        }
    }

    @Test
    fun crossIdFullBackupS2EqualsS1() {
        val sourceDocuments = FakeDocuments(
            mutableListOf(
                DikcizBackupV3.SearchDocument(
                    "notes", "n1", "Note", "body", "",
                    "intent://evil", "{}", true,
                ),
            ),
        )
        DikcizBackupRestore.documentStoreOverride = sourceDocuments
        val source = environment("x1-src")
        seedFixture(source)
        val first = create(source, "eu.psyb0t.dikciz.launcher")
        val firstPayload = payload(first.getString("path"))
        // Manifest has its own assertions (WINDOW §2.6).
        val manifest = firstPayload
            .getJSONArray("reEnrolmentManifest")
        val manifestIds = (0 until manifest.length()).map {
            manifest.getJSONObject(it).getString("id")
        }
        assertTrue("bridges" in manifestIds)
        assertTrue("auditRetention" in manifestIds)
        assertEquals(
            1,
            firstPayload.getJSONObject("omitted")
                .getInt("documentUris"),
        )

        val targetDocuments = FakeDocuments()
        DikcizBackupRestore.documentStoreOverride = targetDocuments
        val target = environment("x1-dst")
        HomeConfigStore(target).loadOrCreate()
        val restored = restoreArchive(
            target, first.getString("path"),
        )
        assertEquals("restored", restored.getString("state"))
        assertEquals(1, restored.getInt("reconnectWidgets"))
        // Every authorization still off: nothing was created.
        assertFalse(
            File(
                target.appPrivateFilesDir, "control/bridges.json",
            ).exists(),
        )
        assertFalse(
            File(
                target.appPrivateFilesDir,
                "control/audit-retention.json",
            ).exists(),
        )
        // Provider widget disconnected, work profile and
        // old-package tile kept unchanged (known limits).
        val configuration = HomeConfigStore(target).loadOrCreate()
        val gate = configuration.pages.first { it.id == "gate" }
        val provider = gate.widgets
            .filterIsInstance<ProviderHomeWidget>().single()
        assertEquals(0, provider.appWidgetID)
        val components = gate.widgets
            .filterIsInstance<AppHomeWidget>()
            .map { it.component }
        assertTrue("com.example.mail/.Main#u10" in components)
        assertTrue(
            "eu.psyb0t.dikciz.launcher/.Main" in components,
        )

        val second = create(
            target, "io.github.deepyeet.frecency",
        )
        val secondPayload = payload(second.getString("path"))
        assertEquals(
            "io.github.deepyeet.frecency",
            secondPayload.getJSONObject("source")
                .getString("packageName"),
        )
        // Omitted links are already gone in S2.
        assertEquals(
            0,
            secondPayload.getJSONObject("omitted")
                .getInt("documentUris"),
        )
        assertSemanticEquals(
            semantic(first.getString("path")),
            semantic(second.getString("path")),
        )
    }

    private fun assertSemanticEquals(first: String, second: String) {
        if (first == second) return
        val index = first.indices.firstOrNull {
            it >= second.length || first[it] != second[it]
        } ?: second.length
        val from = maxOf(0, index - 120)
        fail(
            "S2 != S1 at $index\nS1: " +
                first.substring(from, minOf(first.length, index + 200)) +
                "\nS2: " +
                second.substring(
                    from, minOf(second.length, index + 200),
                ),
        )
    }

    @Test
    fun shareLayoutSecondExportEqualsFirst() {
        DikcizBackupRestore.documentStoreOverride =
            FakeDocuments()
        val source = environment("share-src")
        seedFixture(source)
        val first = create(
            source, "eu.psyb0t.dikciz.launcher",
            JSONObject().put("preset", "share"),
        )
        val target = environment("share-dst")
        HomeConfigStore(target).loadOrCreate()
        restoreArchive(target, first.getString("path"))
        val second = create(
            target, "io.github.deepyeet.frecency",
            JSONObject().put("preset", "share"),
        )
        assertSemanticEquals(
            semantic(first.getString("path")),
            semantic(second.getString("path")),
        )
    }

    @Test
    fun sameIdRestoreKeepsBoundProviderWidget() {
        DikcizBackupRestore.documentStoreOverride =
            FakeDocuments()
        val environment = environment("same-id")
        seedFixture(environment)
        val backup = create(
            environment, "eu.psyb0t.dikciz.launcher",
        )
        // Same phone: pre-restore layout has the widget and
        // the host still owns ID 42 for that provider.
        DikcizBackupRestore.hostOwnsOverride = { id, _ -> id == 42 }
        val restored = restoreArchive(
            environment, backup.getString("path"),
            JSONObject().put("replaceHistory", true),
        )
        assertEquals(0, restored.getInt("reconnectWidgets"))
        val provider = HomeConfigStore(environment)
            .loadOrCreate().pages.first { it.id == "gate" }
            .widgets.filterIsInstance<ProviderHomeWidget>()
            .single()
        assertEquals(42, provider.appWidgetID)
    }

    @Test
    fun wrongPassphraseBitFlipAndV1V2Archives() {
        DikcizBackupRestore.documentStoreOverride =
            FakeDocuments()
        val source = environment("neg-src")
        seedFixture(source)
        val backup = create(source, "eu.psyb0t.dikciz.launcher")
        val bytes = File(backup.getString("path")).readBytes()

        val target = environment("neg-dst")
        HomeConfigStore(target).loadOrCreate()
        try {
            execute(
                target,
                DikcizBackups.TYPE_PREVIEW,
                JSONObject()
                    .put("path", backup.getString("path"))
                    .put("passphrase", "wrong passphrase!!"),
            )
            fail("wrong passphrase must fail")
            // detekt: expected refusal asserted by reaching catch
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
        val flipped = bytes.copyOf()
        flipped[flipped.lastIndex] =
            (flipped[flipped.lastIndex].toInt() xor 1).toByte()
        val flippedFile = File(
            target.appPrivateFilesDir, "flipped.dikciz-backup",
        )
        flippedFile.writeBytes(flipped)
        try {
            execute(
                target,
                DikcizBackups.TYPE_PREVIEW,
                JSONObject().put("path", flippedFile.absolutePath)
                    .put("passphrase", PASSPHRASE),
            )
            fail("bit flip must fail")
            // detekt: expected refusal asserted by reaching catch
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }

        // Hand-written v1 and v2 payloads, sealed with the
        // unchanged envelope, restore through the same path.
        val store = HomeConfigStore(source)
        val configuration = store.readConfigurationDocument()
        val configFile = File(
            store.configurationDirectory, "config.json",
        )
        for (version in listOf(1, 2)) {
            val files = org.json.JSONArray().put(
                DikcizBackupV3.fileRow(
                    "config.json", configFile.readBytes(),
                ),
            )
            // Page definitions the configuration references.
            File(store.configurationDirectory, "pages")
                .walkTopDown().filter { it.isFile }
                .forEach { file ->
                    files.put(
                        DikcizBackupV3.fileRow(
                            file.relativeTo(
                                store.configurationDirectory,
                            ).invariantSeparatorsPath,
                            file.readBytes(),
                        ),
                    )
                }
            val legacy = JSONObject()
                .put("version", version)
                .put("createdAt", 1L)
                .put("configuration", configuration)
                .put("files", files)
            val sealed = DikcizBackupCodec.encrypt(
                legacy.toString().toByteArray(Charsets.UTF_8),
                PASSPHRASE.toCharArray(),
            )
            val legacyFile = File(
                target.appPrivateFilesDir,
                "legacy-v$version.dikciz-backup",
            )
            legacyFile.writeBytes(sealed)
            val restored = restoreArchive(
                target, legacyFile.absolutePath,
            )
            assertEquals("restored", restored.getString("state"))
            assertTrue(
                HomeConfigStore(target).loadOrCreate()
                    .pages.any { it.id == "gate" },
            )
        }
    }

    private companion object {
        const val PASSPHRASE = "correct horse battery staple"
    }
}
