package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * 0.100.0 tranche: T-C Tasker config writes (warn-only persist)
 * plus P-2/P-3 server work (gzip responses, session
 * eviction/hygiene, field projection).
 *
 * Write invariants pinned here: separate phone-only write gate
 * default off, MCP_ prefix (empty disables), snapshot before
 * every write, diff refuses changes outside the target,
 * whole-config import requires snapshot-sha confirmation,
 * persisted=false in every write result, token restored into
 * proposed configs (never the redacted placeholder), audit
 * carries names/sha but never XML.
 */
class DikcizTranche0100Test {

    private val token = "a".repeat(64)
    private lateinit var exportDir: File

    @Before
    fun setUp() {
        DikcizTaskerProxy.useTestTokenStore = true
        DikcizTaskerProxy.testToken = token
        DikcizTaskerProxy.testLastWrite = null
        DikcizTaskerProxy.resetProbeForTest()
        DikcizBridges.resetForTest()
        exportDir = Files.createTempDirectory(
            "tasker-write-test",
        ).toFile()
    }

    @After
    fun tearDown() {
        DikcizTaskerProxy.useTestTokenStore = false
        DikcizTaskerProxy.testToken = null
        DikcizTaskerProxy.testLastWrite = null
        DikcizBridges.resetForTest()
        exportDir.deleteRecursively()
    }

    private fun backupXml(): String = """
        <TaskerData sr="" dvi="1" tv="6.6.20">
        <Project sr="proj0" ve="2"><name>Base</name><pids>10</pids><tids>20,21</tids></Project>
        <Profile sr="prof10" ve="2"><id>10</id><nme>Morning</nme><mid0>20</mid0></Profile>
        <Task sr="task20"><id>20</id><nme>Wake</nme><Action sr="act0" ve="7"><code>548</code></Action></Task>
        <Task sr="task21"><id>21</id><nme>MCP_Old</nme></Task>
        <Scene sr="scene30"><id>30</id><nme>Panel</nme></Scene>
        <Variable sr="var1"><nme>%TaskerMCP_Token</nme><val>$token</val></Variable>
        <Variable sr="var2"><nme>%Home</nme><val>secret-value</val></Variable>
        </TaskerData>
    """.trimIndent()

    /**
     * Stateful fake Tasker: /config replaces the backup;
     * /import replaces/adds one task by name (Import Data
     * type Task semantics).
     */
    private class FakeTasker(initial: String) {
        var current: String = initial
        var configBodies = mutableListOf<String>()
        var importBodies = mutableListOf<String>()
        var configStatus = 202
        var importStatus = 200
        val transport = DikcizTaskerProxy.Transport {
                method, path, _, _, body ->
            when {
                method == "GET" && path == "/backup" ->
                    DikcizTaskerProxy.Response(
                        200,
                        current.toByteArray(Charsets.UTF_8),
                    )
                method == "POST" && path == "/config" -> {
                    val text = body.toString(Charsets.UTF_8)
                    configBodies += text
                    if (configStatus in listOf(200, 202)) {
                        current = text
                    }
                    DikcizTaskerProxy.Response(
                        configStatus,
                        """{"ok":true}"""
                            .toByteArray(Charsets.UTF_8),
                    )
                }
                method == "POST" && path == "/import" -> {
                    val text = body.toString(Charsets.UTF_8)
                    importBodies += text
                    if (importStatus == 200) {
                        val name = Regex(
                            "<nme>([^<]+)</nme>",
                        ).find(text)?.groupValues?.get(1)
                        val task = Regex(
                            "<Task[ >].*?</Task>",
                            RegexOption.DOT_MATCHES_ALL,
                        ).find(text)?.value
                        if (name != null && task != null) {
                            val existing = Regex(
                                "<Task[ >].*?<nme>" +
                                    Regex.escape(name) +
                                    "</nme>.*?</Task>",
                                RegexOption.DOT_MATCHES_ALL,
                            )
                            current = if (
                                existing.containsMatchIn(current)
                            ) {
                                existing.replace(current, task)
                            } else {
                                current.replace(
                                    "</TaskerData>",
                                    task + "</TaskerData>",
                                )
                            }
                        }
                    }
                    DikcizTaskerProxy.Response(
                        importStatus,
                        if (importStatus == 200) {
                            """{"ok":true,"imported":true}"""
                        } else {
                            """{"error":"Import Data failed: bad"}"""
                        }.toByteArray(Charsets.UTF_8),
                    )
                }
                else -> DikcizTaskerProxy.Response(
                    404, ByteArray(0),
                )
            }
        }
    }

    @Test
    fun catalogueGainsThreeWriteToolsExplicitGrantOnly() {
        val tools = DikcizMcpControlPlane.toolCatalogue()
            .getJSONArray("tools")
        assertEquals(195, tools.length()) // 0.105.0: +frecency_tasker_persist
        val names = (0 until tools.length())
            .map { tools.getJSONObject(it).getString("name") }
            .toSet()
        for (name in listOf(
            "frecency_tasker_put", "frecency_tasker_delete",
            "frecency_tasker_import",
        )) {
            assertTrue(name, name in names)
        }
        for (type in listOf(
            "taskerPut", "taskerDelete", "taskerImport",
        )) {
            val cell = DikcizCommandRegistry.CELLS
                .single { it.type == type }
            assertEquals("BRIDGE.tasker", cell.bucket)
            assertFalse(cell.readOnly)
            assertFalse(cell.safeModeAllowed)
            assertFalse(cell.widgetAllowed)
        }
        // Explicit per-tool grants; no bundle carries them.
        val catalogue = DikcizRemotePolicy.catalogue()
        for (grant in listOf(
            "command.taskerPut", "command.taskerDelete",
            "command.taskerImport",
        )) {
            val holders = (0 until catalogue.length())
                .map { catalogue.getJSONObject(it) }
                .filter { entry ->
                    val entryTools =
                        entry.optJSONArray("tools")
                    entryTools != null &&
                        (0 until entryTools.length()).any {
                            entryTools.optString(it)
                                .contains("tasker_put") ||
                                entryTools.optString(it)
                                    .contains("tasker_delete") ||
                                entryTools.optString(it)
                                    .contains("tasker_import")
                        }
                }
                .map { it.optString("id") }
            assertTrue(
                "$grant holders=$holders",
                holders.all {
                    it == grant || it == "owner" ||
                        it.startsWith("command.tasker")
                },
            )
        }
        val grantIds = DikcizRemoteCapabilities.entries
            .map { it.id }.toSet()
        assertTrue("command.taskerPut" in grantIds)
        assertTrue("command.taskerDelete" in grantIds)
        assertTrue("command.taskerImport" in grantIds)
    }

    @Test
    fun writeGateDefaultsOffAndPrefixRules() {
        val state = DikcizBridges.State()
        assertFalse(state.taskerWriteEnabled)
        assertEquals("MCP_", state.taskerWritePrefix)
        try {
            DikcizBridges.requireTaskerWriteGate()
            fail("write gate must default off")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                "tasker_write_disabled", exception.code,
            )
        }
        assertEquals(
            null, DikcizBridges.taskerWritePrefixError("MCP_"),
        )
        assertEquals(
            null, DikcizBridges.taskerWritePrefixError(""),
        )
        assertTrue(
            DikcizBridges.taskerWritePrefixError("MCP") != null,
        )
        assertTrue(
            DikcizBridges.taskerWritePrefixError("M P_") != null,
        )
        // Round-trip through the stored document.
        val enabled = state.copy(
            taskerWriteEnabled = true,
            taskerWritePrefix = "AUTO.",
        )
        val parsed = DikcizBridges.parse(
            DikcizBridges.toDocument(enabled),
        )
        assertTrue(parsed.taskerWriteEnabled)
        assertEquals("AUTO.", parsed.taskerWritePrefix)
        // Phone-only classification on presence.
        val patch = JSONObject().put(
            "tasker",
            JSONObject().put("writeEnabled", true),
        )
        assertTrue(
            DikcizBridgeCommands.phoneOnlyTransitions(
                patch, state,
            ).isNotEmpty(),
        )
        assertEquals(
            DikcizSettingsPolicy.FieldClass.Enrolment,
            DikcizSettingsPolicy.classify(
                DikcizBridges.TYPE_UPDATE,
                JSONObject().put("patch", patch),
            ),
        )
    }

    @Test
    fun putDryRunDiffsAndApplyVerifiesWithSnapshot() {
        val fake = FakeTasker(backupXml())
        val xml = "<Task sr=\"task99\"><id>99</id>" +
            "<nme>MCP_New</nme>" +
            "<Action sr=\"act0\" ve=\"7\"><code>548</code>" +
            "</Action></Task>"
        val dry = DikcizTaskerProxy.put(
            "task", xml, "MCP_", dryRun = true,
            transport = fake.transport,
            exportDir = exportDir,
            verifyAttempts = 1, verifySleepMs = 0,
        )
        assertEquals("dry_run", dry.getString("outcome"))
        assertFalse(dry.getBoolean("persisted"))
        assertTrue(
            dry.getJSONObject("diff")
                .getJSONObject("added")
                .getJSONArray("names").toString()
                .contains("task:MCP_New"),
        )
        assertTrue(fake.configBodies.isEmpty())
        assertTrue(
            exportDir.listFiles().isNullOrEmpty(),
        )

        val applied = DikcizTaskerProxy.put(
            "task", xml, "MCP_", dryRun = false,
            transport = fake.transport,
            exportDir = exportDir,
            verifyAttempts = 2, verifySleepMs = 0,
        )
        assertEquals("ok", applied.getString("outcome"))
        assertTrue(applied.getBoolean("verified"))
        assertFalse(applied.getBoolean("persisted"))
        assertTrue(
            applied.getString("persistWarning")
                .contains("persisted=false"),
        )
        val snapshot = applied.getJSONObject("snapshot")
        assertTrue(File(snapshot.getString("path")).isFile)
        assertEquals(64, snapshot.getString("sha256").length)
        // Task puts apply via /import (single entity wrapped
        // in TaskerData), never whole-config /config, and the
        // body carries no token at all.
        assertTrue(fake.configBodies.isEmpty())
        val sent = fake.importBodies.single()
        assertFalse(sent.contains(token))
        assertFalse(sent.contains("[redacted]"))
        assertTrue(sent.contains("<TaskerData"))
        assertTrue(sent.contains("MCP_New"))
        assertTrue(sent.contains("sr=\"task99\""))
        assertTrue(
            applied.getString("verifyDetail")
                .contains("verified on readback"),
        )
        val lastWrite = DikcizTaskerProxy.lastWriteJson()
            as JSONObject
        assertEquals("MCP_New", lastWrite.getString("name"))
        assertFalse(lastWrite.getBoolean("persisted"))
    }

    @Test
    fun putRefusesOutsidePrefixAndEmptyPrefix() {
        val fake = FakeTasker(backupXml())
        for ((xml, prefix, code) in listOf(
            Triple(
                "<Task><nme>Wake</nme></Task>", "MCP_",
                "tasker_write_prefix_refused",
            ),
            Triple(
                "<Task><nme>MCPX_Evil</nme></Task>", "MCP_",
                "tasker_write_prefix_refused",
            ),
            Triple(
                "<Task><nme>MCP_New</nme></Task>", "",
                "tasker_write_disabled",
            ),
            Triple(
                "<Task><nme> MCP_New</nme></Task>", "MCP_",
                "tasker_proxy_bad_xml",
            ),
            Triple(
                "<Task><nme>MCP_</nme></Task>", "MCP_",
                "tasker_write_prefix_refused",
            ),
        )) {
            try {
                DikcizTaskerProxy.put(
                    "task", xml, prefix, dryRun = true,
                    transport = fake.transport,
                    exportDir = exportDir,
                    verifyAttempts = 1, verifySleepMs = 0,
                )
                fail("put must refuse: $xml prefix=$prefix")
            } catch (
                exception: DikcizTaskerProxy.ProxyException
            ) {
                assertEquals(code, exception.code)
            }
        }
        assertTrue(fake.configBodies.isEmpty())
    }

    @Test
    fun deleteReferencedRefusesAndDeleteApplies() {
        val fake = FakeTasker(backupXml())
        // Wake is Morning's entry task; also outside prefix.
        // MCP_Old deletes cleanly.
        val applied = DikcizTaskerProxy.delete(
            "task", "MCP_Old", "MCP_", dryRun = false,
            transport = fake.transport,
            exportDir = exportDir,
            verifyAttempts = 2, verifySleepMs = 0,
        )
        assertEquals("ok", applied.getString("outcome"))
        assertFalse(applied.getBoolean("persisted"))
        assertFalse(fake.current.contains("MCP_Old"))

        val withRef = FakeTasker(
            backupXml().replace(
                "<nme>Wake</nme>", "<nme>MCP_Wake</nme>",
            ),
        )
        try {
            DikcizTaskerProxy.delete(
                "task", "MCP_Wake", "MCP_", dryRun = false,
                transport = withRef.transport,
                exportDir = exportDir,
                verifyAttempts = 1, verifySleepMs = 0,
            )
            fail("referenced delete must refuse")
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            assertEquals(
                "tasker_write_refused_referenced",
                exception.code,
            )
        }
        assertTrue(withRef.configBodies.isEmpty())
    }

    @Test
    fun importRequiresSnapshotShaConfirm() {
        val fake = FakeTasker(backupXml())
        val imported = backupXml()
            .replace("<nme>Sleep</nme>", "<nme>Rest</nme>")
            .replace("MCP_Old", "MCP_Renamed")
        val dry = DikcizTaskerProxy.import(
            imported, confirmSnapshotSha256 = null,
            dryRun = true,
            transport = fake.transport,
            exportDir = exportDir,
            verifyAttempts = 1, verifySleepMs = 0,
        )
        assertEquals("dry_run", dry.getString("outcome"))
        assertFalse(dry.getBoolean("persisted"))
        val sha = dry.getString("confirmSnapshotSha256")
        assertEquals(
            sha,
            dry.getJSONObject("snapshot").getString("sha256"),
        )
        assertTrue(fake.configBodies.isEmpty())

        try {
            DikcizTaskerProxy.import(
                imported,
                confirmSnapshotSha256 = "0".repeat(64),
                dryRun = false,
                transport = fake.transport,
                exportDir = exportDir,
                verifyAttempts = 1, verifySleepMs = 0,
            )
            fail("mismatched confirm must refuse")
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            assertEquals(
                "tasker_import_confirm_mismatch",
                exception.code,
            )
            // The fresh sha is not leaked in the error.
            assertFalse(
                exception.message.orEmpty().contains(sha),
            )
        }
        assertTrue(fake.configBodies.isEmpty())

        val applied = DikcizTaskerProxy.import(
            imported, confirmSnapshotSha256 = sha,
            dryRun = false,
            transport = fake.transport,
            exportDir = exportDir,
            verifyAttempts = 2, verifySleepMs = 0,
        )
        assertEquals("ok", applied.getString("outcome"))
        assertTrue(applied.getBoolean("verified"))
        assertFalse(applied.getBoolean("persisted"))
        assertTrue(fake.current.contains("MCP_Renamed"))
        assertTrue(fake.current.contains(token))
    }

    @Test
    fun importRefusesAnonymousAndDuplicates() {
        val fake = FakeTasker(backupXml())
        val anonymous = backupXml().replace(
            "<Profile sr=\"prof10\" ve=\"2\"><id>10</id>" +
                "<nme>Morning</nme>",
            "<Profile sr=\"prof10\" ve=\"2\"><id>10</id>",
        )
        val duplicate = backupXml().replace(
            "<nme>MCP_Old</nme>", "<nme>Wake</nme>",
        )
        for (bad in listOf(anonymous, duplicate)) {
            try {
                DikcizTaskerProxy.import(
                    bad, confirmSnapshotSha256 = null,
                    dryRun = true,
                    transport = fake.transport,
                    exportDir = exportDir,
                    verifyAttempts = 1, verifySleepMs = 0,
                )
                fail("import must refuse anonymous/duplicate")
            } catch (
                exception: DikcizTaskerProxy.ProxyException
            ) {
                assertEquals(
                    "tasker_proxy_bad_xml", exception.code,
                )
            }
        }
    }

    @Test
    fun readOnlyAsset405IsDistinct() {
        val fake = FakeTasker(backupXml())
        fake.importStatus = 405
        try {
            DikcizTaskerProxy.put(
                "task", "<Task><nme>MCP_New</nme></Task>",
                "MCP_", dryRun = false,
                transport = fake.transport,
                exportDir = exportDir,
                verifyAttempts = 1, verifySleepMs = 0,
            )
            fail("405 must surface")
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            assertEquals(
                "tasker_proxy_read_only_asset", exception.code,
            )
            assertTrue(
                exception.message.orEmpty()
                    .contains("re-import"),
            )
        }
    }

    @Test
    fun auditProjectionNeverCarriesXml() {
        val projection = DikcizAuditProjection.projection(
            "taskerImport",
            JSONObject()
                .put("xml", "<TaskerData>secret</TaskerData>")
                .put(
                    "confirmSnapshotSha256", "b".repeat(64),
                )
                .put("dryRun", true),
        )
        val text = projection.toString()
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("TaskerData"))
        assertTrue(text.contains("b".repeat(64)))
    }

    @Test
    fun gzipAcceptanceAndRoundTrip() {
        assertTrue(
            DikcizMcpControlPlane.acceptsGzip("gzip"),
        )
        assertTrue(
            DikcizMcpControlPlane.acceptsGzip(
                "deflate, gzip;q=0.5",
            ),
        )
        assertFalse(
            DikcizMcpControlPlane.acceptsGzip("gzip;q=0"),
        )
        assertFalse(DikcizMcpControlPlane.acceptsGzip("*"))
        assertFalse(DikcizMcpControlPlane.acceptsGzip(null))
        assertFalse(
            DikcizMcpControlPlane.acceptsGzip("deflate"),
        )
        val body = "{\"tools\":[]}".repeat(200)
            .toByteArray(Charsets.UTF_8)
        val compressed = DikcizMcpControlPlane.gzipBytes(body)
        assertTrue(compressed.size < body.size)
        val restored = GZIPInputStream(
            compressed.inputStream(),
        ).readBytes()
        assertTrue(body.contentEquals(restored))
    }

    @Test
    fun sessionExpiryAndEviction() {
        val now = 10_000_000L
        // Uninitialized leaks expire in 60s.
        assertTrue(
            DikcizMcpControlPlane.sessionExpired(
                initialized = false,
                lastTouched = now - 61_000, now = now,
            ),
        )
        assertFalse(
            DikcizMcpControlPlane.sessionExpired(
                initialized = true,
                lastTouched = now - 61_000, now = now,
            ),
        )
        assertTrue(
            DikcizMcpControlPlane.sessionExpired(
                initialized = true,
                lastTouched = now - 601_000, now = now,
            ),
        )
        fun snap(id: String, init: Boolean, idleMs: Long) =
            DikcizMcpControlPlane.Companion.SessionSnapshot(
                id, init, now - idleMs,
            )
        // Recently active sessions are never evicted.
        assertEquals(
            null,
            DikcizMcpControlPlane.evictionCandidate(
                listOf(snap("a", true, 30_000)), now,
            ),
        )
        // Oldest eligible wins.
        assertEquals(
            "old",
            DikcizMcpControlPlane.evictionCandidate(
                listOf(
                    snap("newer", true, 180_000),
                    snap("old", true, 400_000),
                    snap("active", true, 1_000),
                ),
                now,
            ),
        )
        assertEquals(
            "leak",
            DikcizMcpControlPlane.evictionCandidate(
                listOf(snap("leak", false, 61_000)), now,
            ),
        )
        val stats = DikcizMcpControlPlane.sessionStatsJson()
        assertTrue(stats.has("active"))
        assertTrue(stats.getBoolean("gzipResponses"))
    }

    @Test
    fun fieldProjectionKeepsOutcomeAndReportsMissing() {
        val result = JSONObject()
            .put("outcome", "ok")
            .put("state", "ready")
            .put(
                "proxy",
                JSONObject().put("state", "up")
                    .put("port", 1821)
                    .put("detail", "long text"),
            )
            .put(
                "tasks",
                JSONArray().put(
                    JSONObject().put("name", "Wake"),
                ),
            )
            .put("secret", "must-not-cross")
        val fields = DikcizFieldProjection.parse(
            JSONArray(
                listOf("proxy.state", "tasks.0.name", "nope"),
            ),
        )!!
        val projected = DikcizFieldProjection.project(
            result, fields,
        )
        assertEquals("ok", projected.getString("outcome"))
        assertEquals("ready", projected.getString("state"))
        assertEquals(
            "up",
            projected.getJSONObject("proxy")
                .getString("state"),
        )
        assertFalse(
            projected.getJSONObject("proxy").has("detail"),
        )
        assertFalse(projected.has("secret"))
        assertTrue(
            projected.getJSONArray("_fieldsMissing")
                .toString().contains("nope"),
        )
        // Invalid projections refuse.
        for (bad in listOf(
            JSONArray(listOf("a..b")),
            JSONArray(listOf("a b")),
            JSONArray(),
            "proxy",
        )) {
            try {
                DikcizFieldProjection.parse(bad)
                fail("bad _fields must refuse: $bad")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        assertEquals(null, DikcizFieldProjection.parse(null))
    }

    @Test
    fun statusReportsWritePosture() {
        val status = DikcizBridgeCommands.taskerStatusJson(
            installedPackage = "net.dinglisch.android.tasker",
            versionName = "6.6.20",
            permissionGranted = true,
            gateEnabled = true,
            corrupt = false,
            lastRun = JSONObject.NULL,
            writeEnabled = false,
            writePrefix = "MCP_",
        )
        val write = status.getJSONObject("write")
        assertFalse(write.getBoolean("enabled"))
        assertFalse(write.getBoolean("gateEnabled"))
        assertEquals("MCP_", write.getString("prefix"))
        assertTrue(
            write.getString("detail")
                .contains("persisted=false"),
        )
    }

    @Test
    fun configWriteNeverSynthesizesVariableElement() {
        // Live shape 2026-12-20: /backup carries no Variable
        // elements (globals live outside the config). The old
        // restoreToken appended an invented <Variable> (no sr)
        // and Tasker silently rejected the whole /config
        // import: applied_unverified, config unchanged.
        val noGlobals = backupXml()
            .replace(
                Regex("<Variable.*?</Variable>"), "",
            )
        val fake = FakeTasker(noGlobals)
        val applied = DikcizTaskerProxy.delete(
            "task", "MCP_Old", "MCP_", dryRun = false,
            transport = fake.transport,
            exportDir = exportDir,
            verifyAttempts = 2, verifySleepMs = 0,
        )
        assertEquals("ok", applied.getString("outcome"))
        val sent = fake.configBodies.single()
        assertFalse(sent.contains("<Variable"))
        assertFalse(sent.contains("TaskerMCP_Token"))
        assertFalse(sent.contains(token))
    }

    @Test
    fun putSyncsSrWithAssignedId() {
        // Cloned entity XML carries the source sr; the put
        // must rewrite it to the assigned id.
        val fake = FakeTasker(backupXml())
        val xml = "<Task sr=\"task20\"><id>20</id>" +
            "<nme>MCP_Clone</nme></Task>"
        val applied = DikcizTaskerProxy.put(
            "task", xml, "MCP_", dryRun = false,
            transport = fake.transport,
            exportDir = exportDir,
            verifyAttempts = 2, verifySleepMs = 0,
        )
        assertEquals("ok", applied.getString("outcome"))
        val sent = fake.importBodies.single()
        assertTrue(sent.contains("sr=\"task22\""))
        assertTrue(sent.contains("<id>22</id>"))
        assertFalse(sent.contains("sr=\"task20\""))
    }

    @Test
    fun importRefusalSurfacesAsPlainFailure() {
        val fake = FakeTasker(backupXml())
        fake.importStatus = 500
        try {
            DikcizTaskerProxy.put(
                "task",
                "<Task><nme>MCP_New</nme></Task>",
                "MCP_", dryRun = false,
                transport = fake.transport,
                exportDir = exportDir,
                verifyAttempts = 1, verifySleepMs = 0,
            )
            fail("refused import must throw")
        } catch (
            exception: DikcizTaskerProxy.ProxyException
        ) {
            assertEquals(
                "tasker_import_failed", exception.code,
            )
            assertTrue(
                exception.message.orEmpty()
                    .contains("Import Data failed"),
            )
        }
    }

    @Test
    fun unverifiedDetailNamesReadbackShape() {
        // /config accepted but readback never shows the
        // change: detail must say rejected/reverted, not
        // leave a bare applied_unverified.
        val fake = FakeTasker(backupXml())
        fake.configStatus = 202
        val still = FakeTasker(backupXml())
        val transport = DikcizTaskerProxy.Transport {
                method, path, token, max, body ->
            if (method == "POST" && path == "/config") {
                DikcizTaskerProxy.Response(
                    202,
                    """{"ok":true}"""
                        .toByteArray(Charsets.UTF_8),
                )
            } else {
                still.transport.request(
                    method, path, token, max, body,
                )
            }
        }
        val applied = DikcizTaskerProxy.delete(
            "task", "MCP_Old", "MCP_", dryRun = false,
            transport = transport,
            exportDir = exportDir,
            verifyAttempts = 2, verifySleepMs = 0,
        )
        assertEquals(
            "applied_unverified",
            applied.getString("outcome"),
        )
        assertTrue(
            applied.getString("verifyDetail")
                .contains("rejected or reverted"),
        )
        assertTrue(fake.configBodies.isEmpty())
    }
}
