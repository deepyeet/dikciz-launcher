package org.fossify.home.dikciz

import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * 0.99.0 tranche T-B regressions: read-only vendored Tasker proxy.
 * The vendored asset strips the AllowRemote bypass, the emulator
 * token file write and every mutating route; the Kotlin proxy is
 * loopback-hardcoded, gate-first, token-redacting, and honest
 * about the wildcard bind, the gate not closing the port, and
 * the plaintext shared-storage backup file.
 */
class DikcizTranche099Test {

    private val token = "a".repeat(64)
    private val rotated = "b".repeat(64)

    @Before
    fun setUp() {
        DikcizTaskerProxy.useTestTokenStore = true
        DikcizTaskerProxy.testToken = token
        DikcizTaskerProxy.resetProbeForTest()
    }

    @After
    fun tearDown() {
        DikcizTaskerProxy.useTestTokenStore = false
        DikcizTaskerProxy.testToken = null
        DikcizTaskerProxy.resetProbeForTest()
        DikcizBridges.resetForTest()
    }

    private fun repoFile(relative: String): File {
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("app/$relative"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from ${File(".").absolutePath}")
    }

    private fun backupXml(): String = """
        <TaskerData sr="" dvi="1" tv="6.6.20">
        <Project sr="proj0" ve="2"><name>Base</name><pids>10</pids><tids>20,21</tids></Project>
        <Profile sr="prof10" ve="2"><id>10</id><nme>Morning</nme><mid0>20</mid0></Profile>
        <Task sr="task20"><id>20</id><nme>Wake</nme><Action sr="act0" ve="7"><code>548</code></Action></Task>
        <Task sr="task21"><id>21</id><nme>Sleep</nme></Task>
        <Scene sr="scene30"><id>30</id><nme>Panel</nme></Scene>
        <Variable sr="var1"><nme>%TaskerMCP_Token</nme><val>$token</val></Variable>
        <Variable sr="var2"><nme>%Home</nme><val>secret-value</val></Variable>
        </TaskerData>
    """.trimIndent()

    private fun fakeTransport(
        handler: (String, String, String) ->
            DikcizTaskerProxy.Response,
    ): DikcizTaskerProxy.Transport =
        DikcizTaskerProxy.Transport { method, path, bearer, _, _ ->
            handler(method, path, bearer)
        }

    private fun ok(body: String) = DikcizTaskerProxy.Response(
        200, body.toByteArray(Charsets.UTF_8),
    )

    @Test
    fun catalogueGainsThreeReadOnlyProxyTools() {
        val tools = DikcizMcpControlPlane.toolCatalogue()
            .getJSONArray("tools")
        assertEquals(196, tools.length()) // PA4: +frecency_find_act (196)
        val names = (0 until tools.length())
            .map { tools.getJSONObject(it).getString("name") }
            .toSet()
        for (name in listOf(
            "frecency_tasker_list", "frecency_tasker_get",
            "frecency_tasker_export",
        )) {
            assertTrue(name, name in names)
        }
        for (type in listOf(
            "taskerList", "taskerGet", "taskerExport",
        )) {
            val cell = DikcizCommandRegistry.CELLS
                .single { it.type == type }
            assertEquals("BRIDGE.tasker", cell.bucket)
            assertTrue(cell.readOnly)
            assertFalse(cell.widgetAllowed)
        }
    }

    @Test
    fun vendoredAssetIsStrippedAndPinned() {
        val xml = repoFile(
            "app/src/dikciz/assets/tasker/TaskerMCP.prj.xml",
        ).readText()
        val vendored = repoFile(
            "third_party/tasker-mcp/TaskerMCP.prj.xml",
        ).readText()
        assertEquals(vendored, xml)
        // AllowRemote bypass and emulator token write are gone
        // (the NOTICE/header mention of the removal aside).
        assertFalse(xml.contains("allowRemote"))
        assertFalse(xml.contains("tasker-mcp-token.txt"))
        assertFalse(xml.contains("writeFile"))
        assertTrue(xml.contains("1-frecency-rw1"))
        assertTrue(xml.contains("LOOPBACK"))
        // Asset v2: /import and /config re-added for T-C;
        // every other mutating route still answers 405.
        for (route in listOf(
            "POST /import", "POST /config", "POST /run",
            "POST /stop", "POST /vars/get", "POST /vars/set",
            "POST /profile", "POST /command",
        )) {
            assertTrue(route, xml.contains("case \"$route\":"))
        }
        assertEquals(
            6,
            Regex("route disabled in the Frecency vendored asset")
                .findAll(xml).count(),
        )
        assertTrue(xml.contains("route = \"import\""))
        assertTrue(xml.contains("route = \"config\""))
        for (route in listOf(
            "GET /ping", "GET /backup", "GET /list",
            "POST /vars/list", "POST /token/rotate",
        )) {
            assertTrue(route, xml.contains("case \"$route\":"))
        }
        // Embedded JS is the vendored js verbatim minus trailing
        // newline (XML-escaped in the asset).
        for (name in listOf("dispatch", "finish", "setup", "debug")) {
            val js = repoFile("third_party/tasker-mcp/js/$name.js")
                .readText().trimEnd('\n')
            val escaped = js.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;")
            assertTrue(name, xml.contains(escaped))
            assertTrue(
                js.contains("Copyright (c) 2026 Max Hogan"),
            )
        }
        val license = repoFile("third_party/tasker-mcp/LICENSE")
            .readText()
        assertTrue(license.contains("MIT License"))
        assertTrue(license.contains("Copyright (c) 2026 Max Hogan"))
        val notice = repoFile("third_party/tasker-mcp/NOTICE")
            .readText()
        assertTrue(
            notice.contains(
                "e45e576e2392841e6f1e2101c201fb9208aa6774",
            ),
        )
        assertTrue(notice.contains("Luis Sanchez"))
    }

    /** /backup as the live phone answers it, plus a varlist reply. */
    private fun listTransport(
        varlist: () -> DikcizTaskerProxy.Response,
    ): DikcizTaskerProxy.Transport =
        fakeTransport { method, path, bearer ->
            assertEquals(token, bearer)
            if (path == "/vars/list") {
                assertEquals("POST", method)
                varlist()
            } else {
                assertEquals("GET", method)
                assertEquals("/backup", path)
                ok(backupXml())
            }
        }

    private fun globalsOf(list: JSONObject): List<String> {
        val array = list.getJSONArray("globals")
        return (0 until array.length()).map { array.getString(it) }
    }

    @Test
    fun globalsComeFromVarlistAsSortedBareNames() {
        val list = DikcizTaskerProxy.list(
            "task",
            listTransport {
                ok(
                    """{"globals":["%Zeta","%TaskerMCP_Token",""" +
                        """"Home","%Home","%Zürich",""" +
                        """"%Leak=secret-value","%","",7,""" +
                        """"%${"n".repeat(129)}","%$token"]}""",
                )
            },
        )

        assertEquals(
            listOf("Home", "TaskerMCP_Token", "Zeta", "Zürich"),
            globalsOf(list),
        )
        assertEquals("varlist", list.getString("globalsSource"))
        // value-shaped, bare "%", empty, number, over-long, token;
        // the duplicate is merged, not counted.
        assertEquals(6, list.getInt("globalsOmitted"))
        assertFalse(list.has("globalsError"))
        assertFalse(list.toString().contains("secret-value"))
        assertFalse(list.toString().contains(token))
        // The kind filter narrows entities, not globals.
        assertEquals(0, list.getJSONArray("projects").length())
        assertEquals(2, list.getJSONArray("tasks").length())
    }

    @Test
    fun globalNameCountIsBounded() {
        val names = (0..2_000).joinToString(",") {
            "\"%V${it.toString().padStart(4, '0')}\""
        }
        val list = DikcizTaskerProxy.list(
            null, listTransport { ok("""{"globals":[$names]}""") },
        )

        assertEquals(2_000, list.getJSONArray("globals").length())
        assertEquals(1, list.getInt("globalsOmitted"))
    }

    @Test
    fun failedVarlistKeepsTheListAndIsNotEmptyEvidence() {
        val failures = mapOf<
            String,
            () -> DikcizTaskerProxy.Response,
            >(
            "tasker_proxy_read_only_asset" to
                { DikcizTaskerProxy.Response(405, ByteArray(0)) },
            "tasker_proxy_error" to
                { DikcizTaskerProxy.Response(500, ByteArray(0)) },
            "tasker_proxy_down" to {
                throw DikcizTaskerProxy.ProxyException(
                    "tasker_proxy_down", "unreachable",
                )
            },
        )
        val bodies = listOf(
            "not json", "{}", """{"globals":"a"}""", """{"globals":[]}""",
        )
        val cases = failures.map { it.key to it.value } +
            bodies.map { body ->
                "tasker_proxy_error" to { ok(body) }
            }
        for ((code, reply) in cases) {
            val list = DikcizTaskerProxy.list(null, listTransport(reply))

            assertEquals("ok", list.getString("outcome"))
            assertEquals(2, list.getJSONArray("tasks").length())
            assertEquals(0, list.getJSONArray("globals").length())
            assertEquals(
                "unavailable", list.getString("globalsSource"),
            )
            assertEquals(code, list.getString("globalsError"))
            assertTrue(list.getString("globalsDetail").isNotEmpty())
        }
    }

    @Test
    fun listGetExportRedactTokenAndReportSharedFile() {
        val transport = listTransport {
            ok("""{"globals":["%Home","%TaskerMCP_Token"]}""")
        }
        val list = DikcizTaskerProxy.list(null, transport)
        assertEquals(2, list.getJSONObject("counts").getInt("tasks"))
        assertEquals(
            "Wake",
            list.getJSONArray("tasks").getJSONObject(0)
                .getString("name"),
        )
        assertEquals(
            "20",
            list.getJSONArray("tasks").getJSONObject(0)
                .getString("id"),
        )
        val globals = list.getJSONArray("globals").toString()
        assertTrue(globals.contains("Home"))
        assertFalse(list.toString().contains(token))
        assertFalse(list.toString().contains("secret-value"))

        val get = DikcizTaskerProxy.get(
            "task", "Wake", null, true, 262_144, transport,
        )
        assertTrue(get.getString("xml").contains("Wake"))
        assertFalse(get.toString().contains(token))

        val dir = Files.createTempDirectory("tasker-export")
            .toFile()
        try {
            val export = DikcizTaskerProxy.export(transport, dir)
            val file = File(export.getString("path"))
            assertTrue(file.isFile)
            val text = file.readText()
            assertFalse(text.contains(token))
            assertTrue(text.contains("[redacted]"))
            assertEquals(
                DikcizTaskerProxy.sha256Hex(
                    text.toByteArray(Charsets.UTF_8),
                ),
                export.getString("sha256"),
            )
            assertEquals(
                text.toByteArray(Charsets.UTF_8).size,
                export.getInt("bytes"),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun getMissingAndAmbiguousAreDistinct() {
        val transport = fakeTransport { _, _, _ -> ok(backupXml()) }
        try {
            DikcizTaskerProxy.get(
                "task", "Nope", null, true, 1024, transport,
            )
            fail("missing entity must throw")
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            assertEquals(
                "tasker_entity_not_found", exception.code,
            )
        }
        val duplicate = backupXml().replace(
            "<nme>Sleep</nme>", "<nme>Wake</nme>",
        )
        try {
            DikcizTaskerProxy.get(
                "task", "Wake", null, true, 1024,
                fakeTransport { _, _, _ -> ok(duplicate) },
            )
            fail("ambiguous entity must throw")
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            assertEquals(
                "tasker_entity_ambiguous", exception.code,
            )
        }
    }

    @Test
    fun strictXmlRejectsDoctypeAndWrongRoot() {
        for (bad in listOf(
            "<!DOCTYPE x [<!ENTITY e \"v\">]><TaskerData/>",
            "<NotTasker/>",
            "<TaskerData><Task></TaskerData>",
        )) {
            try {
                DikcizTaskerProxy.parseTaskerXml(bad)
                fail("bad XML must throw: $bad")
            } catch (exception: DikcizTaskerProxy.ProxyException) {
                assertEquals(
                    "tasker_proxy_bad_xml", exception.code,
                )
            }
        }
    }

    @Test
    fun probeStatesAreDistinctAndCached() {
        var calls = 0
        val up = fakeTransport { _, path, _ ->
            calls++
            assertEquals("/ping", path)
            ok(
                """{"ok":true,"project":"1-frecency-rw1",""" +
                    """"tasker":"6.6.20"}""",
            )
        }
        val probe = DikcizTaskerProxy.probe(
            transport = up, now = 1_000,
        )
        assertEquals("up", probe.state)
        assertEquals("1-frecency-rw1", probe.projectVersion)
        DikcizTaskerProxy.probe(transport = up, now = 2_000)
        assertEquals(1, calls)
        val status = DikcizTaskerProxy.statusJson(probe)
        assertTrue(
            status.getString("listenerNote")
                .contains("does not close the port"),
        )
        assertFalse(status.toString().contains(token))

        DikcizTaskerProxy.resetProbeForTest()
        val unauthorized = DikcizTaskerProxy.probe(
            transport = fakeTransport { _, _, _ ->
                DikcizTaskerProxy.Response(
                    401, ByteArray(0),
                )
            },
            now = 3_000,
        )
        assertEquals("unauthorized", unauthorized.state)

        DikcizTaskerProxy.testToken = null
        val unconfigured = DikcizTaskerProxy.probe(now = 4_000)
        assertEquals("not_configured", unconfigured.state)
    }

    @Test
    fun pairRotatesImmediatelyAndStoresOnlyRotated() {
        DikcizTaskerProxy.testToken = null
        val transport = fakeTransport { method, path, bearer ->
            assertEquals("POST", method)
            assertEquals("/token/rotate", path)
            assertEquals(token, bearer)
            ok("""{"token":"$rotated"}""")
        }
        val result = DikcizTaskerProxy.pair(token, transport)
        assertEquals(rotated, DikcizTaskerProxy.testToken)
        assertFalse(result.contains(rotated))
        assertFalse(result.contains(token))
    }

    @Test
    fun socketTransportSendsBearerAndCapsResponse() {
        val server = ServerSocket(0)
        val thread = Thread {
            server.accept().use { socket ->
                val reader = socket.getInputStream()
                    .bufferedReader()
                val request = buildString {
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        append(line).append("\n")
                    }
                }
                assertTrue(request.startsWith("GET /ping "))
                assertTrue(
                    request.contains(
                        "Authorization: Bearer $token",
                    ),
                )
                socket.getOutputStream().write(
                    (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Length: 2\r\n" +
                            "Connection: close\r\n\r\n{}"
                        ).toByteArray(Charsets.US_ASCII),
                )
            }
        }
        thread.isDaemon = true
        thread.start()
        val response = DikcizTaskerProxy.SocketTransport(
            host = "127.0.0.1", port = server.localPort,
        ).request("GET", "/ping", token, 1024, ByteArray(0))
        assertEquals(200, response.status)
        assertEquals("{}", response.text())
        thread.join(5_000)
        server.close()

        // Down listener is proxy_down, not a generic error.
        try {
            DikcizTaskerProxy.SocketTransport(
                host = "127.0.0.1", port = server.localPort,
                connectTimeoutMs = 500,
            ).request("GET", "/ping", token, 1024, ByteArray(0))
            fail("closed port must throw")
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            assertEquals("tasker_proxy_down", exception.code)
        }
        // Oversize body is capped by name.
        try {
            DikcizTaskerProxy.parseHttpResponse(
                (
                    "HTTP/1.1 200 OK\r\n\r\n" + "x".repeat(100)
                    ).toByteArray(Charsets.US_ASCII),
                maxBytes = 10,
            )
            fail("oversize must throw")
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            assertEquals(
                "tasker_proxy_too_large", exception.code,
            )
        }
    }

    @Test
    fun sharedBackupDeletionOutcomes() {
        val dir = Files.createTempDirectory("tasker-shared")
            .toFile()
        try {
            val file = File(dir, "tasker-mcp-live.xml")
            assertEquals(
                "absent",
                DikcizTaskerProxy.deleteSharedBackup(file),
            )
            file.writeText("<TaskerData/>")
            assertEquals(
                "deleted",
                DikcizTaskerProxy.deleteSharedBackup(file),
            )
            assertFalse(file.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun gateOffRefusesBeforeSocket() {
        DikcizBridges.resetForTest()
        try {
            DikcizBridges.requireBridge(
                null, DikcizBridges.BRIDGE_TASKER,
            )
            fail("gate off must refuse")
        } catch (exception: DikcizAutomationRequestException) {
            assertTrue(
                exception.message.orEmpty().contains("disabled"),
            )
        }
        // Source pin: the proxy handler checks the gate before
        // invoking the read (and therefore before any socket).
        val source = repoFile(
            "app/src/dikciz/kotlin/org/fossify/home/dikciz/" +
                "DikcizBridgeCommands.kt",
        ).readText()
        val handler = source.substringAfter(
            "private fun taskerProxyRead(",
        )
        assertTrue(
            handler.indexOf("requireBridge") <
                handler.indexOf("read()"),
        )
    }

    @Test
    fun auditProjectionCarriesEntityNameNotXml() {
        val projection = DikcizAuditProjection.projection(
            "taskerGet",
            JSONObject()
                .put("kind", "task")
                .put("entityName", "Wake")
                .put("xml", "<Task>secret</Task>"),
        ).toString()
        assertTrue(projection.contains("Wake"))
        assertFalse(projection.contains("secret"))
    }

    @Test
    fun tileDetailNamesProxyAndGateHonesty() {
        val off = DikcizToggleLogic.taskerState(
            bridgeEnabled = false, corrupt = false,
            installed = true, permissionGranted = true,
            proxyState = "up",
        )
        assertTrue(off.detail.contains("does not"))
        assertTrue(off.detail.contains("1821"))
        val ready = DikcizToggleLogic.taskerState(
            bridgeEnabled = true, corrupt = false,
            installed = true, permissionGranted = true,
            proxyState = "up",
        )
        assertTrue(ready.detail.contains("Proxy up"))
    }
}
