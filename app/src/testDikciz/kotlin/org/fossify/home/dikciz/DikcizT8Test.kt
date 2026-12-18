package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T8 data surface: private-state parsing, enrolment second gate,
 * per-widget consent identity, registry verdicts, G1 grant
 * non-widening, file-root validation, metadata search ranking and
 * sensor-trigger hysteresis. Pure-logic only; provider queries,
 * sensor registration and widget rendering need a device.
 */
class DikcizT8Test {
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

    private fun scoped(permissions: Set<String>): DikcizActor =
        DikcizActor.token(
            DikcizRemoteAccess(
                "aaaaaaaaaaaaaaaa", "scoped", permissions,
                createdAt = 0,
            ) { true },
        )

    private fun assertParseFails(block: () -> Unit) {
        try {
            block()
            fail("expected parse failure")
        } catch (exception: IllegalStateException) {
            // Corrupt private state fails closed at load.
        }
    }

    private fun assertCode(code: String, block: () -> Unit) {
        try {
            block()
            fail("expected $code")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(code, exception.code)
        }
    }

    // ---- state parsing -------------------------------------------

    @Test
    fun stateRoundTripsAndDefaultsFailClosed() {
        val state = DikcizDataSurface.State(
            enrolments = mapOf(
                "calendar" to DikcizDataSurface.Enrolment(read = true),
            ),
            widgetConsents = listOf(
                DikcizDataSurface.WidgetConsent(
                    "1H1V-widget0", "agenda", "a".repeat(64),
                ),
            ),
            fileIndex = DikcizDataSurface.FileIndexConfig(
                enabled = true,
                roots = listOf("/sdcard/Documents"),
                maximumFiles = 100,
                extensions = listOf("pdf"),
            ),
            sensorTriggers = listOf(
                DikcizDataSurface.SensorTrigger(
                    id = "dark", kind = "light", enabled = true,
                    mode = "below", enterThreshold = 10.0,
                    exitThreshold = 50.0,
                ),
            ),
        )
        val parsed = DikcizDataSurface.parse(
            DikcizDataSurface.toDocument(state),
        )
        assertEquals(state, parsed)
        val empty = DikcizDataSurface.State()
        for (domain in DikcizDataSurface.DOMAINS) {
            assertFalse(empty.enrolment(domain).read)
            assertFalse(empty.enrolment(domain).write)
        }
        assertFalse(empty.fileIndex.enabled)
        assertTrue(empty.widgetConsents.isEmpty())
        assertTrue(empty.sensorTriggers.isEmpty())
    }

    @Test
    fun parseRejectsUnknownKeysDuplicatesAndBadShapes() {
        val good = DikcizDataSurface.toDocument(
            DikcizDataSurface.State(),
        )
        assertParseFails {
            DikcizDataSurface.parse(
                JSONObject(good.toString()).put("surprise", true),
            )
        }
        // Duplicate consent for one address+kind is ambiguous.
        val duplicate = DikcizDataSurface.State(
            widgetConsents = listOf(
                DikcizDataSurface.WidgetConsent(
                    "1H1V-widget0", "agenda", "a".repeat(64),
                ),
                DikcizDataSurface.WidgetConsent(
                    "1H1V-widget0", "agenda", "b".repeat(64),
                ),
            ),
        )
        assertParseFails {
            DikcizDataSurface.parse(
                DikcizDataSurface.toDocument(duplicate),
            )
        }
        // Unknown domain / kind / trigger kind.
        assertParseFails {
            DikcizDataSurface.parse(
                JSONObject(good.toString()).put(
                    "enrolments",
                    JSONObject().put(
                        "location",
                        JSONObject().put("read", true)
                            .put("write", false),
                    ),
                ),
            )
        }
        assertParseFails {
            DikcizDataSurface.parse(
                DikcizDataSurface.toDocument(
                    DikcizDataSurface.State(
                        widgetConsents = listOf(
                            DikcizDataSurface.WidgetConsent(
                                "1H1V-widget0", "sms",
                                "a".repeat(64),
                            ),
                        ),
                    ),
                ),
            )
        }
    }

    // ---- enrolment second gate -----------------------------------

    @Test
    fun enrolmentGateIsSeparateForReadAndWrite() {
        assertCode(DikcizDataSurface.ERROR_NOT_ENROLLED) {
            DikcizDataSurface.requireEnrolled("calendar", write = false)
        }
        DikcizDataSurface.resetForTest(
            DikcizDataSurface.State(
                enrolments = mapOf(
                    "calendar" to
                        DikcizDataSurface.Enrolment(read = true),
                ),
            ),
        )
        DikcizDataSurface.requireEnrolled("calendar", write = false)
        // Read enrolment never implies write enrolment.
        assertCode(DikcizDataSurface.ERROR_NOT_ENROLLED) {
            DikcizDataSurface.requireEnrolled("calendar", write = true)
        }
        assertFalse(DikcizDataSurface.enrolled("contacts", false))
    }

    @Test
    fun consentIsKeyedByAddressAndKind() {
        val state = DikcizDataSurface.State(
            widgetConsents = listOf(
                DikcizDataSurface.WidgetConsent(
                    "1H1V-widget0", "agenda", "a".repeat(64),
                ),
            ),
        )
        assertNotNull(state.consent("1H1V-widget0", "agenda"))
        // A copied/moved widget has a new address: no consent.
        assertNull(state.consent("1H1V-widget1", "agenda"))
        // Consent for one kind never covers another.
        assertNull(state.consent("1H1V-widget0", "contacts"))
    }

    // ---- registry verdicts ---------------------------------------

    @Test
    fun registryCellsForDataSurface() {
        val cells = DikcizCommandRegistry.CELLS
            .filter { it.type in DikcizDataSurface.TYPES }
        assertEquals(12, cells.size)
        val admin = cells.filter {
            it.type in DikcizDataSurface.OWNER_ONLY_TYPES
        }
        assertEquals(2, admin.size)
        for (cell in admin) {
            assertEquals("DATA_SURFACE.admin", cell.bucket)
            assertEquals("commandDataSurfaceAdmin", cell.scriptGrant)
            assertFalse(cell.widgetAllowed)
            assertFalse(cell.customAppAllowed)
        }
        val projections = cells.filter { it.type == "dataProjection" }
        assertEquals(7, projections.size)
        for (cell in projections) {
            // Widget verdict true only under handler-enforced
            // per-widget consent; custom apps never.
            assertTrue(cell.widgetAllowed)
            assertFalse(cell.customAppAllowed)
            assertTrue(cell.readOnly)
        }
        // Safe mode: device/clock projections, status reads.
        val safe = cells.filter { it.safeModeAllowed }
            .map { it.id }.toSet()
        assertEquals(
            setOf(
                "dataSurfaceGet",
                "dataProjection[kind=device]",
                "dataProjection[kind=clock]",
                "dataProjection[kind=weather]",
                "fileIndexStatus",
                "sensorTriggerStatus",
            ),
            safe,
        )
        // Files search collection is its own bucket.
        val files = DikcizCommandRegistry.CELLS.filter {
            it.predicate == mapOf("collection" to "files")
        }
        assertEquals(2, files.size)
        for (cell in files) {
            assertEquals("DATA_READ.filesIndex", cell.bucket)
            assertEquals(
                "commandDataRead.filesIndex", cell.scriptGrant,
            )
            assertFalse(cell.widgetAllowed)
            assertFalse(cell.customAppAllowed)
        }
    }

    @Test
    fun placedContentAndScriptsGetNoAdminOrIndex() {
        val widget = DikcizActor.htmlWidget("1H1V-widget0")
        val custom = DikcizActor.customApp("app-1")
        for (actor in listOf(widget, custom)) {
            for (type in DikcizDataSurface.TYPES) {
                if (type == "dataProjection") continue
                assertFalse(
                    "$actor $type",
                    DikcizActorPipeline.allowsCommand(
                        actor, type, JSONObject(),
                    ),
                )
            }
            assertFalse(
                DikcizActorPipeline.allowsCommand(
                    actor, "searchQuery",
                    JSONObject().put("collection", "files")
                        .put("query", "x"),
                ),
            )
        }
        // The inert admin bucket grants a script nothing.
        val adminScript = DikcizActor.script(
            "s", setOf("commandDataSurfaceAdmin"),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                adminScript, "dataSurfaceGet", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                adminScript, "dataSurfaceUpdate",
                JSONObject().put("patch", JSONObject()),
            ),
        )
        // Per-kind script buckets are exact.
        val agendaScript = DikcizActor.script(
            "s", setOf("commandDataRead.projectionAgenda"),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                agendaScript, "dataProjection",
                JSONObject().put("kind", "agenda"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                agendaScript, "dataProjection",
                JSONObject().put("kind", "contacts"),
            ),
        )
        // searchOwner does not gain the files collection.
        val searchScript = DikcizActor.script(
            "s", setOf("commandDataRead.searchOwner"),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                searchScript, "searchQuery",
                JSONObject().put("collection", "files")
                    .put("query", "x"),
            ),
        )
        val filesScript = DikcizActor.script(
            "s", setOf("commandDataRead.filesIndex"),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                filesScript, "searchQuery",
                JSONObject().put("collection", "files")
                    .put("query", "x"),
            ),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                filesScript, "fileIndexStatus", JSONObject(),
            ),
        )
        // Status read does not imply rebuild.
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                filesScript, "fileIndexRebuild", JSONObject(),
            ),
        )
    }

    // ---- G1 grant non-widening -----------------------------------

    @Test
    fun existingGrantsGainNothingFromT8() {
        fun permits(
            permissions: Set<String>, type: String,
            request: JSONObject? = null,
        ): Boolean {
            val actor = scoped(permissions)
            return DikcizRemotePolicy.permits(
                actor.effective.access!!, type, request,
            )
        }
        val filesQuery = JSONObject()
            .put("collection", "files").put("query", "x")
        // search.read, files.read and explicit search grants do
        // not include the indexed-files collection.
        for (permissions in listOf(
            setOf("search.read"),
            setOf("files.read"),
            setOf("command.searchQuery"),
            setOf("command.searchRead"),
            setOf("sensors.read"),
            setOf("data.read"),
            emptySet(),
        )) {
            assertFalse(
                "$permissions",
                permits(permissions, "searchQuery", filesQuery),
            )
            assertFalse(
                "$permissions",
                permits(permissions, "fileIndexStatus"),
            )
            assertFalse(
                "$permissions",
                permits(permissions, "sensorTriggerStatus"),
            )
            for (kind in DikcizDataSurface.PROJECTION_KINDS) {
                assertFalse(
                    "$permissions $kind",
                    permits(
                        permissions, "dataProjection",
                        JSONObject().put("kind", kind),
                    ),
                )
            }
        }
        // Explicit admin grants are inert for scoped tokens.
        for (permissions in listOf(
            setOf("command.dataSurfaceGet"),
            setOf("command.dataSurfaceUpdate"),
        )) {
            assertFalse(permits(permissions, "dataSurfaceGet"))
            assertFalse(
                permits(
                    permissions, "dataSurfaceUpdate",
                    JSONObject().put("patch", JSONObject()),
                ),
            )
        }
        // New bundles are exact.
        assertTrue(
            permits(setOf("files.read.v2"), "searchQuery", filesQuery),
        )
        assertTrue(permits(setOf("files.read.v2"), "fileIndexStatus"))
        assertFalse(
            permits(setOf("files.read.v2"), "fileIndexRebuild"),
        )
        assertFalse(
            permits(
                setOf("files.read.v2"), "searchQuery",
                JSONObject().put("collection", "notes")
                    .put("query", "x"),
            ),
        )
        assertTrue(
            permits(setOf("sensors.read.v2"), "sensorTriggerStatus"),
        )
        assertTrue(
            permits(setOf("sensors.read.v2"), "sensorReadings"),
        )
        assertFalse(
            permits(setOf("sensors.read"), "sensorTriggerStatus"),
        )
        // Explicit per-kind projection grant is exact.
        assertTrue(
            permits(
                setOf("command.dataProjection.kind.agenda"),
                "dataProjection",
                JSONObject().put("kind", "agenda"),
            ),
        )
        assertFalse(
            permits(
                setOf("command.dataProjection.kind.agenda"),
                "dataProjection",
                JSONObject().put("kind", "contacts"),
            ),
        )
        // Sensor-trigger rules need sensors.read.v2 on top of the
        // rule-authoring grant.
        val rule = JSONObject().put(
            "rule",
            JSONObject().put("event", "sensorTrigger"),
        )
        assertFalse(
            permits(
                setOf("command.automationRuleSave"),
                "automationRuleSave", rule,
            ),
        )
        assertTrue(
            permits(
                setOf(
                    "command.automationRuleSave", "sensors.read.v2",
                ),
                "automationRuleSave", rule,
            ),
        )
    }

    // ---- file roots + search -------------------------------------

    @Test
    fun rootValidationRefusesWholeStorageAndConfigTree() {
        for (root in listOf(
            "/", "/sdcard", "/storage", "/storage/emulated",
            "/storage/emulated/0", "/sdcard/Dikciz",
            "/sdcard/Dikciz/scripts",
            "/storage/emulated/0/Dikciz/config",
            "relative/path", "",
        )) {
            assertNotNull(root, DikcizDataSurface.validateRootPath(root))
        }
        for (root in listOf(
            "/sdcard/Documents", "/storage/emulated/0/Download",
            "/sdcard/DCIM/Camera",
        )) {
            assertNull(root, DikcizDataSurface.validateRootPath(root))
        }
        assertEquals(
            "/sdcard/Documents",
            DikcizDataSurface.normalizePath(
                "/sdcard/./Download/../Documents/",
            ),
        )
    }

    @Test
    fun metadataSearchRanksExactThenPrefixThenPath() {
        fun entry(
            id: String, name: String, relative: String, modified: Long,
        ) = DikcizDataSurface.IndexEntry(
            id, DikcizDataSurface.rootId("/sdcard/docs"),
            name, relative, "/sdcard/$relative",
            10, modified, "pdf",
        )
        val config = DikcizDataSurface.FileIndexConfig(
            enabled = true,
            roots = listOf("/sdcard/docs"),
        )
        DikcizDataSurface.resetForTest(
            DikcizDataSurface.State(fileIndex = config),
        )
        DikcizDataSurface.installIndexForTest(
            DikcizDataSurface.FileIndex(
                configRevision = DikcizDataSurface
                    .fileIndexConfigRevision(config),
                entries = listOf(
                    entry("1", "report.pdf", "docs/report.pdf", 100),
                    entry("2", "report-final.pdf", "docs/report-final.pdf", 300),
                    entry("3", "annual-report.pdf", "docs/annual-report.pdf", 200),
                    entry("4", "notes.txt", "report/notes.txt", 400),
                ),
            ),
        )
        val (results, total) =
            DikcizDataSurface.searchIndex("report.pdf", 10, 0)
        assertEquals(2, total)
        assertEquals("1", results[0].id)
        val (all, allTotal) =
            DikcizDataSurface.searchIndex("report", 10, 0)
        assertEquals(4, allTotal)
        assertEquals(
            listOf("2", "1", "3", "4"), all.map { it.id },
        )
        // Token-AND: every token must match name or path.
        val (none, noneTotal) =
            DikcizDataSurface.searchIndex("report missing", 10, 0)
        assertEquals(0, noneTotal)
        assertTrue(none.isEmpty())
        assertNotNull(DikcizDataSurface.indexEntry("2"))
        assertNull(DikcizDataSurface.indexEntry("nope"))
    }

    // ---- sensor triggers -----------------------------------------

    @Test
    fun triggerValidationEnforcesHysteresisAndRanges() {
        fun trigger(
            kind: String = "light", mode: String = "above",
            enter: Double = 100.0, exit: Double = 50.0,
        ) = DikcizDataSurface.SensorTrigger(
            id = "t", kind = kind, enabled = true, mode = mode,
            enterThreshold = enter, exitThreshold = exit,
        )
        assertNull(DikcizDataSurface.validateTrigger(trigger()))
        assertNotNull(
            DikcizDataSurface.validateTrigger(
                trigger(enter = 50.0, exit = 100.0),
            ),
        )
        assertNotNull(
            DikcizDataSurface.validateTrigger(
                trigger(mode = "below", enter = 100.0, exit = 50.0),
            ),
        )
        assertNull(
            DikcizDataSurface.validateTrigger(
                trigger(mode = "below", enter = 10.0, exit = 50.0),
            ),
        )
        // Motion/step are above-only; ranges are bounded.
        assertNotNull(
            DikcizDataSurface.validateTrigger(
                trigger(kind = "motion", mode = "below",
                    enter = 1.0, exit = 2.0),
            ),
        )
        assertNotNull(
            DikcizDataSurface.validateTrigger(
                trigger(enter = 999_999.0, exit = 1.0),
            ),
        )
        assertNotNull(
            DikcizDataSurface.validateTrigger(
                trigger(kind = "gps"),
            ),
        )
    }

    @Test
    fun hysteresisBaselineCooldownAndBands() {
        val evaluator = DikcizSensorTriggerEvaluator(
            DikcizDataSurface.SensorTrigger(
                id = "dark", kind = "light", enabled = true,
                mode = "below", enterThreshold = 10.0,
                exitThreshold = 50.0,
                minimumIntervalMilliseconds = 60_000,
            ),
        )
        // Baseline: no event even inside the entered region.
        assertNull(evaluator.onValue(5.0, 1_000))
        assertEquals(true, evaluator.entered)
        // Inside hysteresis band: nothing.
        assertNull(evaluator.onValue(30.0, 2_000))
        // Exit fires once.
        assertEquals("exited", evaluator.onValue(80.0, 3_000))
        assertNull(evaluator.onValue(90.0, 4_000))
        // Re-enter inside cooldown: state updates, no event.
        assertNull(evaluator.onValue(5.0, 5_000))
        assertEquals(true, evaluator.entered)
        // After cooldown the next transition fires.
        assertEquals("exited", evaluator.onValue(80.0, 70_000))
        assertEquals("dim", evaluator.lastValueBand)
        assertEquals(
            "dark", DikcizSensorTriggerEvaluator.band("light", 1.0),
        )
        assertEquals(
            "near",
            DikcizSensorTriggerEvaluator.band("proximity", 0.0),
        )
        assertEquals(
            "still",
            DikcizSensorTriggerEvaluator.band("motion", 0.1),
        )
        // Resting device: deviation near zero.
        assertTrue(
            DikcizSensorTriggerEvaluator
                .motionDeviation(0f, 0f, 9.80665f) < 0.01,
        )
        assertTrue(
            DikcizSensorTriggerEvaluator
                .motionDeviation(0f, 0f, 20f) > 10.0,
        )
    }

    @Test
    fun stepTriggerNeverArmsAndKindsArePermissionFree() {
        // ACTIVITY_RECOGNITION is not declared, so step triggers
        // are definable but never armable.
        // Step maps to TYPE_STEP_COUNTER but is never armable
        // (asserted below): ACTIVITY_RECOGNITION is undeclared.
        assertNotNull(DikcizSensorTriggerEngine.sensorType("light"))
        assertNotNull(
            DikcizSensorTriggerEngine.sensorType("proximity"),
        )
        assertNotNull(DikcizSensorTriggerEngine.sensorType("motion"))
        DikcizDataSurface.resetForTest(
            DikcizDataSurface.State(
                sensorTriggers = listOf(
                    DikcizDataSurface.SensorTrigger(
                        id = "steps", kind = "step", enabled = true,
                        mode = "above", enterThreshold = 100.0,
                        exitThreshold = 50.0,
                    ),
                    DikcizDataSurface.SensorTrigger(
                        id = "dark", kind = "light", enabled = true,
                        mode = "below", enterThreshold = 10.0,
                        exitThreshold = 50.0,
                    ),
                    DikcizDataSurface.SensorTrigger(
                        id = "off", kind = "light", enabled = false,
                        mode = "below", enterThreshold = 10.0,
                        exitThreshold = 50.0,
                    ),
                ),
            ),
        )
        assertEquals(
            listOf("dark"),
            DikcizSensorTriggerEngine.armableTriggers().map { it.id },
        )
    }
}
