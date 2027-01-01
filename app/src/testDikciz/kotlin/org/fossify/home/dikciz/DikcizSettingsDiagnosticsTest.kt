package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Settings/diagnostics tranche: derived fieldClass negative matrix,
 * phone-only pipeline predicate (incl. nested wrappers), bundle G1,
 * redaction fixtures, diagnostics projections, back-nav stack.
 */
class DikcizSettingsDiagnosticsTest {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private fun access(id: String, vararg permissions: String) =
        DikcizRemoteAccess(id, id, permissions.toSet()) { true }

    private val ownerUi = DikcizActor.ownerUi("test")
    private val ownerToken =
        DikcizActor.token(access("owner", "owner"))
    private fun scoped(vararg permissions: String) =
        DikcizActor.token(access("scopedscopedscoped", *permissions))

    private fun allows(actor: DikcizActor, type: String, request: JSONObject) =
        DikcizActorPipeline.allowsCommand(actor, type, request)

    private fun patch(vararg pairs: Pair<String, Any>): JSONObject {
        val document = JSONObject()
        pairs.forEach { (key, value) -> document.put(key, value) }
        return JSONObject().put("patch", document)
    }

    @Test
    fun fieldClassClaimAbsentAdminOnlyAndMismatchDenies() {
        val admin = patch("notificationPolicy" to JSONObject().put("defaultMode", "important"))
        // Absent claim: admin accepted through pipeline for owner token.
        assertTrue(allows(ownerToken, "privilegedUpdate", admin))
        // Mismatched claim denies even owner UI.
        val lying = patch("notificationPolicy" to JSONObject().put("defaultMode", "important"))
            .put("fieldClass", "enrolment")
        assertFalse(allows(ownerUi, "privilegedUpdate", lying))
        // Enrolment with absent claim: owner token denied, phone ok.
        val enrol = patch(
            "accessibility" to JSONObject().put("enabled", true),
        )
        assertFalse(allows(ownerToken, "privilegedUpdate", enrol))
        assertTrue(allows(ownerUi, "privilegedUpdate", enrol))
        // Unknown patch denies everyone.
        assertFalse(allows(ownerUi, "privilegedUpdate", patch("x" to 1)))
    }

    @Test
    fun phoneOnlyPredicateCoversNestedWrappers() {
        val enrol = patch(
            "accessibility" to JSONObject().put("enabled", true),
        )
        val jobOfOwnerUi = DikcizActor.job("job1", ownerUi)
        val jobOfOwnerToken = DikcizActor.job("job2", ownerToken)
        assertFalse(allows(jobOfOwnerUi, "privilegedUpdate", enrol))
        assertFalse(allows(jobOfOwnerToken, "privilegedUpdate", enrol))
        // Policy confirmation likewise.
        val confirm = JSONObject().put("confirmationId", "c1")
            .put("decision", "approve")
        assertFalse(allows(jobOfOwnerUi, "policyConfirm", confirm))
        assertFalse(allows(ownerToken, "policyConfirm", confirm))
        // Admin rows still pass for owner token, not scoped/widget.
        val admin = patch("notificationPolicy" to JSONObject().put("defaultMode", "important"))
        assertTrue(allows(ownerToken, "privilegedUpdate", admin))
        assertFalse(
            allows(
                scoped("command.privilegedUpdate"),
                "privilegedUpdate", admin,
            ),
        )
        assertFalse(
            allows(
                DikcizActor.htmlWidget("w"),
                "privilegedUpdate", admin,
            ),
        )
    }

    @Test
    fun sensitiveSettingsOwnerOnlyAndExplicitGrantsInert() {
        for ((type, request) in listOf(
            "limitsSet" to JSONObject().put(
                "fields", JSONObject().put("maxPages", 10),
            ),
            "controlPortsSet" to JSONObject()
                .put("websocketPort", 19001).put("mcpPort", 19002),
            "tsnetSet" to JSONObject().put("enabled", false),
        )) {
            assertTrue("$type owner token", allows(ownerToken, type, request))
            assertFalse(
                "$type scoped explicit",
                allows(scoped("command.$type"), type, request),
            )
            assertFalse(
                "$type widget",
                allows(DikcizActor.htmlWidget("w"), type, request),
            )
        }
    }

    @Test
    fun bundlesAreNewEpochsAndAppearanceScopeGuarded() {
        val readV4 = access("aaaaaaaaaaaaaaaa", "launcher.read.v4")
        val readV5 = access("bbbbbbbbbbbbbbbb", "launcher.read.v5")
        val editV5 = access("cccccccccccccccc", "launcher.edit.v5")
        val editV6 = access("dddddddddddddddd", "launcher.edit.v6")
        for (type in listOf(
            "loggingGet", "limitsGet", "appearanceGet", "controlPortsGet",
        )) {
            val request = if (type == "appearanceGet") {
                JSONObject().put("scope", "background")
            } else {
                JSONObject()
            }
            assertFalse(type, DikcizRemotePolicy.permits(readV4, type, request))
            assertTrue(type, DikcizRemotePolicy.permits(readV5, type, request))
            assertTrue(type, DikcizRemotePolicy.permits(editV6, type, request))
        }
        val loggingSet = JSONObject().put(
            "fields", JSONObject().put("level", "debug"),
        )
        assertFalse(DikcizRemotePolicy.permits(editV5, "loggingSet", loggingSet))
        assertTrue(DikcizRemotePolicy.permits(editV6, "loggingSet", loggingSet))
        // themeFile never bundle authority, get or set.
        val themeGet = JSONObject().put("scope", "themeFile")
            .put("themeId", "t1")
        assertFalse(DikcizRemotePolicy.permits(readV5, "appearanceGet", themeGet))
        assertFalse(DikcizRemotePolicy.permits(editV6, "appearanceGet", themeGet))
        val explicit = access(
            "eeeeeeeeeeeeeeee", "command.appearanceGet.scope.themeFile",
        )
        assertTrue(DikcizRemotePolicy.permits(explicit, "appearanceGet", themeGet))
        // Diagnostics bundle is its own epoch.
        val logsRead = access("ffffffffffffffff", "logs.read")
        val diagnostics = access("1111111111111111", "diagnostics.read")
        for (type in DikcizDiagnosticsCommands.TYPES) {
            assertFalse(type, DikcizRemotePolicy.permits(logsRead, type, JSONObject()))
            assertTrue(type, DikcizRemotePolicy.permits(diagnostics, type, JSONObject()))
        }
        // Bundle safe-mode classification.
        val cells = DikcizCommandRegistry.CELLS
            .filter { it.type in DikcizDiagnosticsCommands.TYPES }
            .associateBy { it.type }
        assertTrue(cells.getValue("tsnetStatus").safeModeAllowed)
        assertTrue(cells.getValue("listenerStatus").safeModeAllowed)
        assertFalse(cells.getValue("diagnosticsBundle").safeModeAllowed)
        assertFalse(cells.getValue("launcherLogsTail").safeModeAllowed)
        assertFalse(cells.getValue("crashLogs").safeModeAllowed)
    }

    @Test
    fun appearanceModeDrawerExplicitGrantOnlyO1B() {
        // O1=B (D3): the four broad grants whose descriptions
        // promise only widgetDefault/background must not reach
        // scope=mode or scope=drawer, get or set.
        val bundles = listOf(
            "launcher.read.v5", "launcher.read.v6",
            "launcher.edit.v6", "launcher.edit.v7",
        )
        for ((index, grant) in bundles.withIndex()) {
            val holder = access("bundleholder000$index", grant)
            for (type in listOf("appearanceGet", "appearanceSet")) {
                for (scope in listOf("mode", "drawer")) {
                    assertFalse(
                        "$grant $type scope=$scope",
                        DikcizRemotePolicy.permits(
                            holder, type,
                            JSONObject().put("scope", scope),
                        ),
                    )
                }
            }
        }
        // The promised scopes still work through the bundles.
        val readV5 = access("readv5holder0000", "launcher.read.v5")
        val editV6 = access("editv6holder0000", "launcher.edit.v6")
        for (scope in listOf("widgetDefault", "background")) {
            assertTrue(
                "read.v5 get $scope",
                DikcizRemotePolicy.permits(
                    readV5, "appearanceGet",
                    JSONObject().put("scope", scope),
                ),
            )
            assertTrue(
                "edit.v6 set $scope",
                DikcizRemotePolicy.permits(
                    editV6, "appearanceSet",
                    JSONObject().put("scope", scope),
                ),
            )
        }
        // Full-owner tokens are unaffected.
        val owner = access("owner", "owner")
        for (type in listOf("appearanceGet", "appearanceSet")) {
            for (scope in listOf("mode", "drawer")) {
                assertTrue(
                    "owner $type scope=$scope",
                    DikcizRemotePolicy.permits(
                        owner, type, JSONObject().put("scope", scope),
                    ),
                )
            }
        }
        // An explicit scoped grant passes, and only for its
        // own type and scope.
        val explicit = access(
            "explicit00000000",
            "command.appearanceGet.scope.mode",
            "command.appearanceSet.scope.drawer",
        )
        assertTrue(
            DikcizRemotePolicy.permits(
                explicit, "appearanceGet",
                JSONObject().put("scope", "mode"),
            ),
        )
        assertTrue(
            DikcizRemotePolicy.permits(
                explicit, "appearanceSet",
                JSONObject().put("scope", "drawer"),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                explicit, "appearanceSet",
                JSONObject().put("scope", "mode"),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                explicit, "appearanceGet",
                JSONObject().put("scope", "drawer"),
            ),
        )
        // The all-operations explicit grant passes too.
        val allOps = access("allops0000000000", "command.appearanceSet")
        assertTrue(
            DikcizRemotePolicy.permits(
                allOps, "appearanceSet",
                JSONObject().put("scope", "mode"),
            ),
        )
    }

    @Test
    fun portsAndTsnetSchemasHaveNoPhoneOnlyFields() {
        val definitions = DikcizSettingsCommands.DEFINITIONS
            .associateBy { it.type }
        assertFalse(
            definitions.getValue("controlPortsSet").fields
                .containsKey("listenAddress"),
        )
        assertFalse(
            definitions.getValue("tsnetSet").fields.containsKey("authKey"),
        )
        // No duplicate tsnet/ports sensitive reads.
        val tools = DikcizNativeCommands.DEFINITIONS.values
            .map { it.tool }.toSet()
        assertFalse("frecency_tsnet_get" in tools)
        assertTrue("frecency_tsnet_status" in tools)
        assertTrue("frecency_control_ports_get" in tools)
    }

    // ---- parsers ----------------------------------------------------

    @Test
    fun limitsAndLoggingHardCaps() {
        val limits = DikcizLimits(1_000_000, 100, 1000, 4, 64, 10, 1000, 100, 10)
        assertEquals(
            20,
            DikcizSettingsCommands.mergeLimits(
                limits, JSONObject().put("maxPages", 20),
            ).maxPages,
        )
        assertInvalid {
            DikcizSettingsCommands.mergeLimits(
                limits, JSONObject().put("maxPages", 9999),
            )
        }
        assertInvalid {
            DikcizSettingsCommands.mergeLimits(
                limits, JSONObject().put("surprise", 1),
            )
        }
        val logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info, 7, 1_000_000,
        )
        assertEquals(
            DikcizLogLevel.Debug,
            DikcizSettingsCommands.mergeLogging(
                logging, JSONObject().put("level", "debug"),
            ).level,
        )
        assertInvalid {
            DikcizSettingsCommands.mergeLogging(
                logging, JSONObject().put("retentionDays", 365),
            )
        }
        assertInvalid {
            DikcizSettingsCommands.mergeLogging(
                logging, JSONObject().put("maxTotalBytes", 10),
            )
        }
    }

    private fun assertInvalid(block: () -> Unit) {
        try {
            block()
            fail("expected invalid")
        } catch (_: Exception) {
            // DikcizNativeCommands.invalid throws request exception.
        }
    }

    // ---- redaction fixtures ------------------------------------------

    @Test
    fun redactionFixtures() {
        val cases = listOf(
            "login https://login.tailscale.com/a/AbCdEf123456 now",
            "https://example.com/x?X-Amz-Signature=deadbeef&ok=1",
            "mail me at yiyang.chen@example.com please",
            "call +1 (206) 555-0134 today",
            "key tskey-api-1234567890abcdef",
            "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.signaturepart",
            "Authorization: Bearer abcdef1234567890",
            "password=hunter2secret",
            "path /data/user/0/org.fossify.home/files/control/ports.json end",
            "path /sdcard/Dikciz/logs/2026-12-18.log end",
        )
        val forbidden = listOf(
            "AbCdEf123456", "deadbeef", "yiyang.chen@example.com",
            "555-0134", "tskey-api", "eyJhbGciOiJIUzI1NiJ9",
            "abcdef1234567890", "hunter2secret",
            "/data/user/0", "/sdcard/Dikciz",
        )
        for ((index, input) in cases.withIndex()) {
            val output = DikcizRedaction.redactText(input)
            assertFalse(
                "case $index leaked: $output",
                forbidden[index] in output,
            )
        }
        val fields = DikcizRedaction.redactFields(
            JSONObject()
                .put("authURL", "https://login.tailscale.com/a/secret")
                .put("event", "started")
                .put("nested", JSONObject().put("token", "abc123")),
        )
        assertFalse(fields.toString().contains("secret"))
        assertFalse(fields.toString().contains("abc123"))
        assertEquals("started", fields.optString("event"))
    }

    // ---- diagnostics projections --------------------------------------

    @Test
    fun tsnetProjectionNeverReturnsAuthUrlAndGatesHealthyOnCert() {
        val go = JSONObject()
            .put("running", true)
            .put("certReady", false)
            .put("certError", "acme: 429 for https://login.tailscale.com/a/x")
            .put("authURL", "https://login.tailscale.com/a/secret")
            .put("fqdn", "frecency.tail1234.ts.net")
            .put("certDomains", JSONArray().put("frecency.tail1234.ts.net"))
            .put("logs", JSONArray().put("line tskey-auth-123456"))
        val projection = DikcizDiagnosticsCommands.tsnetProjection(
            enabled = true, hostname = "frecency", tags = "tag:frecency",
            enrolled = true, compiledIn = true, supportedAbi = true,
            goStatus = go, lastStartError = null, lastStartErrorAt = null,
            includeLogs = true,
        )
        assertFalse(projection.has("authURL"))
        assertFalse(projection.toString().contains("secret"))
        assertFalse(projection.toString().contains("tskey-auth"))
        // Running but no cert: not healthy.
        assertFalse(projection.optBoolean("healthy"))
        go.put("certReady", true)
        assertTrue(
            DikcizDiagnosticsCommands.tsnetProjection(
                true, "frecency", "tag:frecency", true, true, true,
                go, null, null, includeLogs = false,
            ).optBoolean("healthy"),
        )
    }

    @Test
    fun tsnetProjectionCarriesSupervisorDiagnostics() {
        // FT-5 additive fields: runtime state, start-failure
        // count, retry deadline, non-transient block latch.
        val projection = DikcizDiagnosticsCommands.tsnetProjection(
            enabled = true, hostname = "frecency", tags = "tag:frecency",
            enrolled = true, compiledIn = true, supportedAbi = true,
            goStatus = JSONObject().put("running", false),
            lastStartError = "not_enrolled", lastStartErrorAt = 1L,
            includeLogs = false,
            runtimeState = "FAILED",
            consecutiveStartFailures = 2,
            nextRetryAtElapsedMs = null,
            retryBlocked = true,
        )
        assertEquals("FAILED", projection.optString("runtimeState"))
        assertEquals(2, projection.optInt("consecutiveStartFailures"))
        assertTrue(projection.isNull("nextRetryAtElapsedMs"))
        assertTrue(projection.optBoolean("retryBlocked"))
        val definitions = DikcizDiagnosticsCommands.DEFINITIONS
            .associateBy { it.type }
        assertTrue(
            "runtimeState" in definitions
                .getValue(DikcizDiagnosticsCommands.TYPE_TSNET_STATUS)
                .description,
        )
        assertTrue(
            "tsnetSplitBrain" in definitions
                .getValue(DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS)
                .description,
        )
    }

    @Test
    fun tsnetProjectionSurfacesStageAndBoundedLogs() {
        val go = JSONObject()
            .put("running", false)
            .put("certReady", false)
            .put("authURL", "https://login.tailscale.com/a/secret")
            .put("startupStage", "cert_tls")
            .put("failedStage", "cert_tls")
            .put("stageElapsedMs", 1234L)
            .put("startAttempts", 7L)
            .put("logsTruncated", true)
            .put("logs", JSONArray().put("status tail line"))
        val goLogs = JSONObject()
            .put(
                "lines",
                JSONArray()
                    .put("one tskey-auth-123456")
                    .put("two https://login.tailscale.com/a/secret")
                    .put("three"),
            )
            .put("truncated", true)
            .put("totalBytes", 4096)
        val projection = DikcizDiagnosticsCommands.tsnetProjection(
            enabled = true, hostname = "frecency", tags = "tag:frecency",
            enrolled = true, compiledIn = true, supportedAbi = true,
            goStatus = go, lastStartError = null, lastStartErrorAt = null,
            includeLogs = true, maxLogLines = 2, goLogs = goLogs,
        )
        assertEquals("cert_tls", projection.optString("startupStage"))
        assertEquals("cert_tls", projection.optString("failedStage"))
        assertEquals(1234L, projection.optLong("stageElapsedMs"))
        assertEquals(7L, projection.optLong("startAttempts"))
        assertTrue(projection.optBoolean("logsTruncated"))
        // Logs() ring preferred over Status tail, capped to
        // maxLogLines, re-redacted, auth URL never present.
        val logs = projection.getJSONArray("logs")
        assertEquals(2, logs.length())
        assertFalse(projection.toString().contains("secret"))
        assertFalse(projection.toString().contains("tskey-auth"))
        assertFalse(projection.has("authURL"))

        // includeLogs=false: no lines, stage fields still present.
        val noLogs = DikcizDiagnosticsCommands.tsnetProjection(
            enabled = true, hostname = "frecency", tags = "tag:frecency",
            enrolled = true, compiledIn = true, supportedAbi = true,
            goStatus = go, lastStartError = null, lastStartErrorAt = null,
            includeLogs = false, goLogs = goLogs,
        )
        assertEquals(0, noLogs.getJSONArray("logs").length())
        assertEquals("cert_tls", noLogs.optString("startupStage"))

        // N-3 logsAvailable honesty: empty-ring stub (bridge
        // never loaded) with no Status tail is NOT available;
        // a genuinely empty real ring (available=true) is.
        val stubLogs = JSONObject()
            .put("lines", JSONArray())
            .put("truncated", false)
            .put("totalBytes", 0)
            .put("available", false)
        val noTail = JSONObject().put("running", false)
        assertFalse(
            DikcizDiagnosticsCommands.tsnetProjection(
                enabled = true, hostname = "frecency", tags = "tag:frecency",
                enrolled = true, compiledIn = true, supportedAbi = true,
                goStatus = noTail, lastStartError = null,
                lastStartErrorAt = null, includeLogs = true,
                goLogs = stubLogs,
            ).optBoolean("logsAvailable"),
        )
        assertTrue(
            DikcizDiagnosticsCommands.tsnetProjection(
                enabled = true, hostname = "frecency", tags = "tag:frecency",
                enrolled = true, compiledIn = true, supportedAbi = true,
                goStatus = noTail, lastStartError = null,
                lastStartErrorAt = null, includeLogs = true,
                goLogs = JSONObject(stubLogs.toString())
                    .put("available", true),
            ).optBoolean("logsAvailable"),
        )
        // Older AAR: stub Logs() but Status tail present.
        assertTrue(
            DikcizDiagnosticsCommands.tsnetProjection(
                enabled = true, hostname = "frecency", tags = "tag:frecency",
                enrolled = true, compiledIn = true, supportedAbi = true,
                goStatus = JSONObject().put("logs", JSONArray()),
                lastStartError = null, lastStartErrorAt = null,
                includeLogs = true, goLogs = stubLogs,
            ).optBoolean("logsAvailable"),
        )

        // Schema: plain bool/int args, no string-enum selector
        // (an enum would explode the derived grant surface).
        val definition = DikcizDiagnosticsCommands.DEFINITIONS
            .associateBy { it.type }
            .getValue(DikcizDiagnosticsCommands.TYPE_TSNET_STATUS)
        val includeLogsField = definition.fields.getValue("includeLogs")
        assertEquals("boolean", includeLogsField.optString("type"))
        assertFalse(includeLogsField.optBoolean("default"))
        val maxLogLinesField = definition.fields.getValue("maxLogLines")
        assertEquals("integer", maxLogLinesField.optString("type"))
        assertEquals(1, maxLogLinesField.optInt("minimum"))
        assertEquals(200, maxLogLinesField.optInt("maximum"))
        assertEquals(50, maxLogLinesField.optInt("default"))
        for (field in definition.fields.values) {
            assertFalse(field.has("enum"))
        }
        assertTrue("startupStage" in definition.description)
        assertTrue("startAttempts" in definition.description)
    }

    @Test
    fun logTailAndCrashReadersRedactAndBound() {
        val directory = Files.createTempDirectory("diag-test").toFile()
        try {
            File(directory, "2026-12-18.log").writeText(
                """
                {"timestamp":"2026-12-18T00:00:00Z","level":"info","component":"home","event":"started"}
                {"timestamp":"2026-12-18T00:01:00Z","level":"error","component":"home","event":"failed","detail":"mail a@b.example.com"}
                not json
                """.trimIndent(),
            )
            val tail = DikcizDiagnosticsCommands.logTail(
                directory,
                DikcizDiagnosticsCommands.LogTailRequest(
                    maxLines = 10, minLevel = "warn",
                ),
            )
            val records = tail.optJSONArray("records")
            assertEquals(1, records.length())
            assertFalse(records.toString().contains("a@b.example.com"))

            File(directory, "crash-123-456.log")
                .writeText("boom tskey-api-abcdef\nstack")
            val list = DikcizDiagnosticsCommands.crashLogs(
                directory, directory, null, 4096,
            )
            assertTrue(list.optJSONArray("crashes").length() >= 1)
            val read = DikcizDiagnosticsCommands.crashLogs(
                directory, directory, "crash-123-456.log", 4096,
            )
            assertFalse(read.optString("text").contains("tskey-api"))
            assertInvalid {
                DikcizDiagnosticsCommands.crashLogs(
                    directory, directory, "../crash-123-456.log", 4096,
                )
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun bundleCapDropsInOrder() {
        val bundle = JSONObject()
            .put("crash", JSONObject().put("text", "x".repeat(200_000)))
            .put(
                "logs",
                JSONObject().put(
                    "records",
                    JSONArray().apply {
                        repeat(50) { put(JSONObject().put("event", "y".repeat(2000))) }
                    },
                ),
            )
        val capped = DikcizDiagnosticsCommands.enforceBundleCap(bundle)
        assertTrue(capped.optBoolean("truncated"))
        assertTrue(
            capped.toString().toByteArray(Charsets.UTF_8).size <=
                DikcizDiagnosticsCommands.BUNDLE_MAX_BYTES,
        )
        assertFalse(capped.optJSONObject("crash").has("text"))
    }

    // ---- back-nav stack ------------------------------------------------

    @Test
    fun settingsBackStackTransitions() {
        val stack = DikcizSettingsBackStack()
        val visited = mutableListOf<String>()
        // Root -> child -> grandchild, Back twice.
        stack.apply(SettingsBack.Clear)
        stack.apply(SettingsBack.To { visited += "settings" })
        stack.apply(SettingsBack.To { visited += "automation" })
        assertEquals(2, stack.depth)
        stack.pop()?.invoke()
        stack.pop()?.invoke()
        assertEquals(listOf("automation", "settings"), visited)
        assertEquals(null, stack.pop())
        // Keep does not grow; Clear resets.
        stack.apply(SettingsBack.To { visited += "settings" })
        stack.apply(SettingsBack.Keep)
        assertEquals(1, stack.depth)
        stack.apply(SettingsBack.Clear)
        assertEquals(0, stack.depth)
        // Snapshot/restore around render.
        stack.apply(SettingsBack.To { visited += "settings" })
        val snapshot = stack.snapshot()
        stack.clear()
        stack.restore(snapshot)
        assertEquals(1, stack.depth)
    }

    @Test
    fun settingsReopenIsKeepBoundAndPreservesAncestors() {
        // Pages modeled exactly as the activity declares them:
        // opener defaults to Clear, showing applies the given
        // SettingsBack. A bare reopen reference therefore wiped
        // every ancestor below the parent (Back worked one level);
        // settingsReopen must bind Keep instead.
        val stack = DikcizSettingsBackStack()
        val visited = mutableListOf<String>()
        fun settings(back: SettingsBack = SettingsBack.Clear) {
            stack.apply(back); visited += "settings"
        }
        fun automation(back: SettingsBack = SettingsBack.Clear) {
            stack.apply(back); visited += "automation"
        }
        fun tsnet(back: SettingsBack = SettingsBack.Clear) {
            stack.apply(back); visited += "tsnet"
        }
        settings() // root: Clear
        automation(SettingsBack.To(settingsReopen(::settings)))
        tsnet(SettingsBack.To(settingsReopen(::automation)))
        assertEquals(2, stack.depth)
        // Back to Automation: Settings ancestor must survive.
        stack.pop()?.invoke()
        assertEquals(1, stack.depth)
        // Back to Settings root.
        stack.pop()?.invoke()
        assertEquals(0, stack.depth)
        assertEquals(
            listOf("settings", "automation", "tsnet", "automation", "settings"),
            visited,
        )
        assertEquals(null, stack.pop())
    }

    @Test
    fun settingsCallSitesNeverUseBareReopenReferences() {
        // Structural guard over the real call sites (the activity
        // needs Android): no bare To(::page) anywhere, the
        // Settings root takes a SettingsBack (Keep variant), the
        // import confirmation does not double-push the manager,
        // A null bundle actor denies.
        // T3-2: settings dialogs / command handlers moved to
        // extension files; guard the union of the three.
        val relative = "src/dikciz/kotlin/org/fossify/home/dikciz/" +
            "DikcizHomeActivity.kt"
        var dir: File? = File(System.getProperty("user.dir"))
        var source: File? = null
        while (dir != null && source == null) {
            source = listOf(
                File(dir, relative),
                File(dir, "app/$relative"),
            ).firstOrNull { it.isFile }
            dir = dir.parentFile
        }
        assertTrue("DikcizHomeActivity.kt not found", source != null)
        val dir2 = source!!.parentFile
        val text = source!!.readText() +
            File(dir2, "DikcizSettingsDialogs.kt").readText() +
            File(dir2, "DikcizHomeCommandHandlers.kt").readText()
        assertFalse(text.contains("SettingsBack.To(::"))
        assertTrue(
            text.contains(
                "fun DikcizHomeActivity.showSettingsDialog(" +
                    "settingsBack: SettingsBack = SettingsBack.Clear)",
            ),
        )
        assertTrue(text.contains("actor != null &&"))
        assertFalse(text.contains("actor == null ||"))
    }

    @Test
    fun opaqueRedactionStartsAt24AndTsnetErrorsCapAt512() {
        val token24 = "abcdefghijklmnopqrstuvwx"
        assertEquals(24, token24.length)
        assertFalse(
            DikcizRedaction.redactText("value $token24 end")
                .contains(token24),
        )
        val token23 = token24.dropLast(1)
        assertTrue(
            DikcizRedaction.redactText("value $token23 end")
                .contains(token23),
        )
        val longError = "word ".repeat(300)
        val projection = DikcizDiagnosticsCommands.tsnetProjection(
            enabled = true, hostname = "frecency", tags = "tag:frecency",
            enrolled = true, compiledIn = true, supportedAbi = true,
            goStatus = JSONObject()
                .put("certError", longError)
                .put("lastHandshakeError", longError)
                .put("lastError", longError),
            lastStartError = longError, lastStartErrorAt = 1L,
            includeLogs = false,
        )
        for (key in listOf(
            "certError", "lastHandshakeError", "lastError",
            "lastStartError",
        )) {
            assertTrue(
                "$key not capped: ${projection.optString(key).length}",
                projection.optString(key).length <= 512,
            )
        }
    }

    @Test
    fun logTailMaxBytesCountsUtf8Bytes() {
        val directory = Files.createTempDirectory("diag-utf8").toFile()
        try {
            File(directory, "2026-12-18.log").writeText(
                "{\"timestamp\":\"2026-12-18T00:00:00Z\"," +
                    "\"level\":\"info\",\"event\":\"started\"," +
                    "\"detail\":\"" + "\u00e9".repeat(100) + "\"}\n",
            )
            val wide = DikcizDiagnosticsCommands.logTail(
                directory,
                DikcizDiagnosticsCommands.LogTailRequest(
                    maxLines = 10, maxBytes = 65_536,
                ),
            )
            val record = wide.optJSONArray("records").optJSONObject(0)
            val chars = record.toString().length
            val bytes = record.toString().toByteArray(Charsets.UTF_8).size
            assertTrue(bytes > chars)
            // A budget between char count and byte count fits the
            // record only if bytes are miscounted as chars.
            val narrow = DikcizDiagnosticsCommands.logTail(
                directory,
                DikcizDiagnosticsCommands.LogTailRequest(
                    maxLines = 10, maxBytes = (chars + bytes) / 2,
                ),
            )
            assertEquals(0, narrow.optJSONArray("records").length())
            assertTrue(narrow.optBoolean("truncated"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun auditProjectionIsFieldNamesOnlyForSettings() {
        val projection = DikcizAuditProjection.projection(
            "bridgesUpdate",
            JSONObject()
                .put("fieldClass", "admin")
                .put(
                    "patch",
                    JSONObject().put(
                        "share",
                        JSONObject().put(
                            "destinations",
                            JSONArray().put("secret-destination"),
                        ),
                    ),
                ),
        )
        assertFalse(projection.toString().contains("secret-destination"))
        assertEquals("admin", projection.optJSONObject("values")?.optString("fieldClass"))
        val script = DikcizAuditProjection.projection(
            "scriptManage",
            JSONObject().put("action", "setSource").put("id", "s1")
                .put("source", "secret source body"),
        )
        assertFalse(script.toString().contains("secret source body"))
    }
}
