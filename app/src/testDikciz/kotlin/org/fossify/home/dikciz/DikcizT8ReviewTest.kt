package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T8 review blockers B1-B3 plus the cheap fixes:
 * B1 phone-UI patch shapes (status objects in, definition-only
 * patches out) and the consent address picker;
 * B2 root-removal purge, revision-gated search, rebuild
 * recheck-before-save and the disable race;
 * B3 transactional dataSurfaceUpdate (read-check-save under one
 * lock, CAS, reset/rebuild atomicity);
 * searchCollections files metadata, observer dispatch
 * recheck, bundled
 * widget field names.
 */
class DikcizT8ReviewTest {
    @Before
    fun installDefaults() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = false
        DikcizDataSurface.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizDataSurface.resetForTest()
    }

    private fun consent(id: String) = DikcizDataSurface.WidgetConsent(
        widgetAddress = id, kind = "agenda", sourceHash = "sha256:$id",
    )

    private fun assertCode(code: String, block: () -> Unit) {
        try {
            block()
            fail("expected $code")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(code, exception.code)
        }
    }

    private fun fileIndexStatus(vararg roots: String): JSONObject =
        JSONObject().put(
            "roots",
            JSONArray().apply {
                roots.forEach { put(JSONObject().put("root", it)) }
            },
        )

    @Test
    fun uiRootsPatchCarriesPlainStringsAndApplies() {
        val documents = Files.createTempDirectory("dikciz-docs")
            .toFile().canonicalFile
        val download = Files.createTempDirectory("dikciz-dl")
            .toFile().canonicalFile
        try {
            val status = fileIndexStatus(documents.path)
            val current = DikcizDataSurface.State(
                fileIndex = DikcizDataSurface.FileIndexConfig(
                    enabled = true, roots = listOf(documents.path),
                ),
            )
            // Add: existing root survives as a string, new root
            // added (status objects never reach the handler).
            val added = DikcizDataSurfaceCommands.applyPatch(
                current,
                DikcizDataSurfaceUiPatch.rootsPatch(
                    status, " ${download.path} ", add = true,
                ),
            ) { null }
            assertEquals(
                listOf(documents.path, download.path),
                added.fileIndex.roots,
            )
            // Remove: only the named root goes.
            val removed = DikcizDataSurfaceCommands.applyPatch(
                added,
                DikcizDataSurfaceUiPatch.rootsPatch(
                    fileIndexStatus(documents.path, download.path),
                    documents.path, add = false,
                ),
            ) { null }
            assertEquals(
                listOf(download.path), removed.fileIndex.roots,
            )
            // Adding an existing root does not duplicate it.
            val duplicate = DikcizDataSurfaceCommands.applyPatch(
                current,
                DikcizDataSurfaceUiPatch.rootsPatch(
                    status, documents.path, add = true,
                ),
            ) { null }
            assertEquals(
                listOf(documents.path), duplicate.fileIndex.roots,
            )
        } finally {
            documents.deleteRecursively()
            download.deleteRecursively()
        }
    }

    @Test
    fun consentPickerListsRealHvAddresses() {
        fun widget(id: String, title: String) = HtmlHomeWidget(
            id = id, title = title, html = "<p>x</p>",
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 2, 2),
        )
        val configuration = HomeConfiguration(
            version = 1,
            limits = DikcizLimits(
                maxConfigBytes = 1_000_000,
                maxComponentCharacters = 512,
                maxHtmlWidgetDocumentBytes = 262_144,
                maxHtmlWidgetsPerPage = 8,
                maxIdentifierCharacters = 64,
                maxPages = 16, maxTextCharacters = 4096,
                maxTitleCharacters = 128, maxWidgetsPerPage = 64,
            ),
            logging = DikcizLoggingConfiguration(
                DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
            ),
            rootNamespaces = JSONObject(),
            launcherNamespaces = JSONObject(),
            homePageID = "home",
            selectedPageID = "home",
            pages = listOf(
                HomePage(
                    "home", "Home", PagePosition(0, 0),
                    listOf(widget("agenda", "Agenda")),
                ),
                HomePage(
                    "work", "Work", PagePosition(1, 0),
                    listOf(widget("clock", "Clock")),
                ),
            ),
        )
        val candidates = DikcizDataSurfaceUiPatch
            .consentCandidates(configuration)
        assertEquals(
            listOf("1H1V-agenda" to "Agenda", "2H1V-clock" to "Clock"),
            candidates,
        )
        // The picked address is exactly what the handler resolves
        // and the consent patch round-trips through applyPatch.
        assertEquals(
            "agenda",
            configuration.scriptWidgetTarget("1H1V-agenda")?.widgetID,
        )
        val next = DikcizDataSurfaceCommands.applyPatch(
            DikcizDataSurface.State(),
            DikcizDataSurfaceUiPatch.consentPatch(
                " 1H1V-agenda ", "agenda", enabled = true,
            ),
        ) { address ->
            if (address == "1H1V-agenda") "sha256:abc" else null
        }
        assertEquals(1, next.widgetConsents.size)
        assertEquals("1H1V-agenda", next.widgetConsents[0].widgetAddress)
    }

    // ---- B2: purge, revision gate, rebuild/disable races ---------

    private fun indexedState(
        roots: List<String>,
    ): DikcizDataSurface.FileIndexConfig {
        val config = DikcizDataSurface.FileIndexConfig(
            enabled = true, roots = roots,
        )
        DikcizDataSurface.resetForTest(
            DikcizDataSurface.State(fileIndex = config),
        )
        DikcizDataSurface.installIndexForTest(
            DikcizDataSurface.FileIndex(
                builtAtMilliseconds = 1,
                configRevision = DikcizDataSurface
                    .fileIndexConfigRevision(config),
                entries = roots.mapIndexed { index, root ->
                    DikcizDataSurface.IndexEntry(
                        id = "entry-$index",
                        rootId = DikcizDataSurface.rootId(root),
                        name = "report-$index.pdf",
                        relativePath = "report-$index.pdf",
                        path = "$root/report-$index.pdf",
                        sizeBytes = 10, modifiedMilliseconds = 100,
                        extension = "pdf",
                    )
                },
                roots = roots.map { root ->
                    DikcizDataSurface.RootReport(
                        DikcizDataSurface.rootId(root), root,
                        "indexed", indexed = 1,
                    )
                },
            ),
        )
        return config
    }

    @Test
    fun rootRemovalPurgesEntriesAndGatesSearch() {
        val documents = Files.createTempDirectory("dikciz-docs")
            .toFile().canonicalFile
        val download = Files.createTempDirectory("dikciz-dl")
            .toFile().canonicalFile
        try {
            indexedState(listOf(documents.path, download.path))
            assertEquals(
                2, DikcizDataSurface.searchableEntryCount(),
            )
            // Remove one root through the transactional update.
            DikcizDataSurface.transactUpdate(null) { current ->
                DikcizDataSurfaceCommands.applyPatch(
                    current,
                    JSONObject().put(
                        "fileIndex",
                        JSONObject().put(
                            "roots",
                            JSONArray(listOf(download.path)),
                        ),
                    ),
                ) { null }
            }
            // Removed root's metadata is purged from storage,
            // not merely hidden, and search is revision-gated
            // shut until a rebuild against the new configuration.
            val stored = DikcizDataSurface.index()
            assertEquals(
                listOf("entry-1"), stored.entries.map { it.id },
            )
            assertEquals(
                listOf(download.path), stored.roots.map { it.root },
            )
            assertEquals(0, DikcizDataSurface.searchableEntryCount())
            assertEquals(
                0,
                DikcizDataSurface.searchIndex("report", 10, 0).second,
            )
            assertNull(DikcizDataSurface.indexEntry("entry-1"))
            // Restoring the old configuration verbatim does not
            // reopen the gate: the purged index was invalidated.
            DikcizDataSurface.transactUpdate(null) { current ->
                current.copy(
                    fileIndex = current.fileIndex.copy(
                        roots = listOf(
                            documents.path, download.path,
                        ),
                    ),
                )
            }
            assertEquals(0, DikcizDataSurface.searchableEntryCount())
        } finally {
            documents.deleteRecursively()
            download.deleteRecursively()
        }
    }

    @Test
    fun disableDestroysIndexAndLimitsChangeGatesSearch() {
        indexedState(listOf("/sdcard/Documents"))
        // A limits-only change (owner-token authorable) closes
        // the search gate until a rebuild.
        DikcizDataSurface.transactUpdate(null) { current ->
            current.copy(
                fileIndex = current.fileIndex.copy(maximumFiles = 10),
            )
        }
        assertEquals(0, DikcizDataSurface.searchableEntryCount())
        assertEquals(1, DikcizDataSurface.index().entries.size)
        // Disable destroys the stored copy in the same transaction.
        DikcizDataSurface.transactUpdate(null) { current ->
            current.copy(
                fileIndex = current.fileIndex.copy(enabled = false),
            )
        }
        assertTrue(DikcizDataSurface.index().entries.isEmpty())
        assertTrue(DikcizDataSurface.index().roots.isEmpty())
    }

    @Test
    fun rebuildRechecksConfigBeforeSave() {
        val root = Files.createTempDirectory("dikciz-t8-root")
            .toFile()
        try {
            File(root, "report.pdf").writeText("x")
            val config = DikcizDataSurface.FileIndexConfig(
                enabled = true, roots = listOf(root.path),
            )
            DikcizDataSurface.resetForTest(
                DikcizDataSurface.State(fileIndex = config),
            )
            val built = DikcizDataSurface.rebuildIndex(1_000)
            assertEquals(1, built.entries.size)
            assertEquals(1, DikcizDataSurface.searchableEntryCount())

            // Disable lands during the walk: the rebuild result
            // is discarded and the destroyed index stays destroyed.
            DikcizDataSurface.rebuildWalkHookForTest = {
                DikcizDataSurface.transactUpdate(null) { current ->
                    current.copy(
                        fileIndex = current.fileIndex.copy(
                            enabled = false,
                        ),
                    )
                }
            }
            assertCode(DikcizDataSurface.ERROR_DISABLED) {
                DikcizDataSurface.rebuildIndex(2_000)
            }
            assertTrue(DikcizDataSurface.index().entries.isEmpty())
            assertEquals(0, DikcizDataSurface.searchableEntryCount())

            // Root removal during the walk: conflict, no write-back
            // of the removed root's metadata.
            DikcizDataSurface.resetForTest(
                DikcizDataSurface.State(fileIndex = config),
            )
            DikcizDataSurface.rebuildWalkHookForTest = {
                DikcizDataSurface.transactUpdate(null) { current ->
                    current.copy(
                        fileIndex = current.fileIndex.copy(
                            roots = emptyList(),
                        ),
                    )
                }
            }
            assertCode(DikcizDataSurface.ERROR_CONFLICT) {
                DikcizDataSurface.rebuildIndex(3_000)
            }
            assertTrue(DikcizDataSurface.index().entries.isEmpty())
        } finally {
            DikcizDataSurface.rebuildWalkHookForTest = null
            root.deleteRecursively()
        }
    }

    // ---- B3: transactional update, CAS, reset ---------------------

    @Test
    fun concurrentUpdatesSerialiseWithoutLostChanges() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            // Each transform blocks briefly inside the
            // transaction; without the lock both would read the
            // same current state and the second save would lose
            // the first consent.
            val futures = listOf("one", "two").map { id ->
                pool.submit<DikcizDataSurface.State> {
                    DikcizDataSurface.transactUpdate(null) { current ->
                        Thread.sleep(50)
                        current.copy(
                            widgetConsents =
                                current.widgetConsents + consent(id),
                        )
                    }
                }
            }
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        assertEquals(
            setOf("one", "two"),
            DikcizDataSurface.state().widgetConsents
                .map { it.widgetAddress }.toSet(),
        )
    }

    @Test
    fun expectedRevisionCasIsCheckedInsideTheTransaction() {
        val revision = DikcizDataSurface.revision()
        DikcizDataSurface.transactUpdate(revision) { current ->
            current.copy(widgetConsents = listOf(consent("a")))
        }
        // The same expectedRevision no longer matches: conflict,
        // and the losing transform's change is not saved.
        assertCode(DikcizDataSurface.ERROR_CONFLICT) {
            DikcizDataSurface.transactUpdate(revision) { current ->
                current.copy(widgetConsents = listOf(consent("b")))
            }
        }
        assertEquals(
            listOf("a"),
            DikcizDataSurface.state().widgetConsents.map { it.widgetAddress },
        )
        // A throwing transform saves nothing.
        assertCode("validation_failed") {
            DikcizDataSurface.transactUpdate(null) {
                DikcizNativeCommands.invalid("nope")
            }
        }
        assertEquals(
            listOf("a"),
            DikcizDataSurface.state().widgetConsents.map { it.widgetAddress },
        )
    }

    @Test
    fun resetIsAtomicWithIndexDestructionAndRecoversCorrupt() {
        indexedState(listOf("/sdcard/Documents"))
        DikcizDataSurface.installIndexForTest(
            DikcizDataSurface.index(),
        )
        assertTrue(DikcizDataSurface.reset())
        assertEquals(
            DikcizDataSurface.State(), DikcizDataSurface.state(),
        )
        assertTrue(DikcizDataSurface.index().entries.isEmpty())

        // Corrupt state: updates refuse, reset recovers.
        DikcizDataSurface.installCorruptForTest()
        assertTrue(DikcizDataSurface.isCorrupt())
        assertCode(DikcizDataSurface.ERROR_CORRUPT) {
            DikcizDataSurface.transactUpdate(null) { it }
        }
        assertTrue(DikcizDataSurface.reset())
        assertFalse(DikcizDataSurface.isCorrupt())
        DikcizDataSurface.transactUpdate(null) { current ->
            current.copy(widgetConsents = listOf(consent("a")))
        }
        assertEquals(1, DikcizDataSurface.state().widgetConsents.size)
    }

    // ---- cheap fixes ----------------------------------------------

    @Test
    fun searchCollectionsFilesMetadataNeedsFilesAuthority() {
        // search.read / searchOwner must not learn the files
        // collection exists or how large it is.
        assertFalse(
            DikcizSearch.filesCollectionVisible(
                trueOwner = false,
                permissions = setOf("search.read"),
                scriptGrants = setOf("commandDataRead.searchOwner"),
            ),
        )
        assertFalse(
            DikcizSearch.filesCollectionVisible(
                false, setOf("files.read"), emptySet(),
            ),
        )
        assertTrue(
            DikcizSearch.filesCollectionVisible(
                false, setOf("files.read.v2"), emptySet(),
            ),
        )
        assertTrue(
            DikcizSearch.filesCollectionVisible(
                false, emptySet(),
                setOf("commandDataRead.filesIndex"),
            ),
        )
        assertTrue(
            DikcizSearch.filesCollectionVisible(
                true, emptySet(), emptySet(),
            ),
        )
    }

    @Test
    fun observerGateRechecksEnrolmentAndPermission() {
        // Neither enrolment nor permission alone opens the gate;
        // this is the predicate dispatch rechecks, so unenrolling
        // stops observer events without waiting for re-register.
        assertFalse(
            DikcizDataSurface.observerAllowed("calendar", true),
        )
        DikcizDataSurface.resetForTest(
            DikcizDataSurface.State(
                enrolments = mapOf(
                    "calendar" to
                        DikcizDataSurface.Enrolment(read = true),
                ),
            ),
        )
        assertTrue(
            DikcizDataSurface.observerAllowed("calendar", true),
        )
        assertFalse(
            DikcizDataSurface.observerAllowed("calendar", false),
        )
        assertFalse(
            DikcizDataSurface.observerAllowed("contacts", true),
        )
    }

    @Test
    fun bundledWidgetFieldNamesMatchProjections() {
        // Device/clock projection fields are top-level with these
        // exact names; the bundled widgets must read those, not
        // items[0] or invented aliases.
        val library = File(
            "src/dikciz/assets/widget-library",
        ).takeIf { it.isDirectory }
            ?: File("app/src/dikciz/assets/widget-library")
        val device = File(library, "device-status/script.js")
            .readText()
        for (field in listOf(
            "batteryPercent", "charging", "networkAvailable",
            "wifi", "cellular", "powerSaveMode", "storageFreeBytes",
        )) {
            assertTrue(field, field in device)
        }
        assertFalse("result.items" in device)
        assertFalse("result.items" in File(library, "clock-alarm/script.js").readText())
        val clock = File(library, "clock-alarm/script.js")
            .readText()
        for (field in listOf(
            "nowMilliseconds", "timeZone",
            "nextAlarmAtMilliseconds",
        )) {
            assertTrue(field, field in clock)
        }
        assertFalse("nextAlarmMilliseconds" in clock)
    }
}
