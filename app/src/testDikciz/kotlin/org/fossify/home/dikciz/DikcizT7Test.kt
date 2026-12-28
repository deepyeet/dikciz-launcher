package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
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
 * T7 privileged bridges after the 0.52.0 Shizuku removal:
 * private-state parsing (including legacy enrolment/caps
 * migration), dormant-holder suspension for the accessibility
 * and notification gates, notification policy/token binding,
 * registry verdicts and G1 grant non-widening. Pure-logic only;
 * live accessibility/listener behaviour needs a device.
 */
class DikcizT7Test {
    @Before
    fun installDefaults() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = false
        DikcizPrivileged.resetForTest()
        DikcizNotificationActionRegistry.clear()
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizPrivileged.resetForTest()
        DikcizNotificationActionRegistry.clear()
    }

    private fun scoped(
        permissions: Set<String>,
        createdAt: Long = 0,
        id: String = "aaaaaaaaaaaaaaaa",
    ): DikcizActor = DikcizActor.token(
        DikcizRemoteAccess(id, "scoped", permissions, createdAt = createdAt) {
            true
        },
    )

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
        val state = DikcizPrivileged.State(
            accessibility = DikcizPrivileged.GateState(
                enabled = true, epoch = 42,
                reaffirmedHolders = setOf("token:abc"),
            ),
            notificationPolicy = DikcizPrivileged.NotificationPolicy(
                apps = mapOf("com.example.app" to "full"),
                replyAllowedApps = setOf("com.example.app"),
                policyEpoch = 7,
            ),
        )
        val parsed = DikcizPrivileged.parse(
            DikcizPrivileged.toDocument(state),
        )
        assertEquals(state.accessibility, parsed.accessibility)
        assertEquals(state.notificationPolicy, parsed.notificationPolicy)
        val empty = DikcizPrivileged.parse(
            JSONObject().put("version", 1),
        )
        assertFalse(empty.accessibility.enabled)
        assertFalse(empty.notification.enabled)
        assertEquals(
            DikcizPrivileged.MODE_METADATA,
            empty.notificationPolicy.defaultMode,
        )
    }

    @Test
    fun legacyShizukuStateIsIgnoredAndCleanedOnSave() {
        // Pre-0.52.0 documents carry the removed facade's keys;
        // they parse (enrolments ignored) and the next save
        // writes a document without them.
        val legacy = JSONObject()
            .put("version", 1)
            .put(
                "shizuku",
                JSONObject().put("enabled", true).put("epoch", 9),
            )
            .put("rootServerAllowed", true)
            .put(
                "enrolments",
                JSONArray().put(
                    JSONObject()
                        .put("packageName", "com.example.app")
                        .put("operationClass", "permission")
                        .put(
                            "subKey",
                            "android.permission.CAMERA",
                        ),
                ),
            )
            .put("caps", JSONObject().put("clearDataPerDay", 3))
            .put("usage", JSONObject())
            .put("confirmations", JSONArray())
            .put("undoEntries", JSONArray())
            .put(
                "accessibility",
                JSONObject().put("enabled", true).put("epoch", 11),
            )
        val parsed = DikcizPrivileged.parse(legacy)
        assertTrue(parsed.accessibility.enabled)
        val saved = DikcizPrivileged.toDocument(parsed)
        for (key in listOf(
            "shizuku", "rootServerAllowed", "enrolments", "caps",
            "usage", "confirmations", "undoEntries",
        )) {
            assertFalse(key, saved.has(key))
        }
    }

    @Test
    fun stateParseRejectsUnknownKeysAndBadValues() {
        for (document in listOf(
            JSONObject().put("version", 1).put("surprise", true),
            JSONObject().put("version", 2),
            JSONObject().put("version", 1).put(
                "notificationPolicy",
                JSONObject().put("defaultMode", "everything"),
            ),
        )) {
            try {
                DikcizPrivileged.parse(document)
                fail("expected parse failure for $document")
            } catch (expected: Exception) {
                // Corrupt state fails closed at load time.
            }
        }
    }

    // ---- dormant suspension --------------------------------------

    @Test
    fun memberSuspendedMatrix() {
        val gate = DikcizPrivileged.GateState(
            enabled = true, epoch = 1_700_000_000_000,
            reaffirmedHolders = setOf("token:keptkeptkeptkept"),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                DikcizActor.ownerUi("privileged"),
                DikcizPrivileged.FEATURE_ACCESSIBILITY, gate,
                emptyList(),
            ),
        )
        assertTrue(
            DikcizPrivileged.memberSuspended(
                scoped(setOf("command.accessibilityGesture"), createdAt = 1_699_999_999_999),
                DikcizPrivileged.FEATURE_ACCESSIBILITY, gate,
                emptyList(),
            ),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                scoped(setOf("command.accessibilityGesture"), createdAt = 1_700_000_000_000),
                DikcizPrivileged.FEATURE_ACCESSIBILITY, gate,
                emptyList(),
            ),
        )
        // Reaffirmed pre-epoch token passes; placed content is
        // not a holder and never suspends here.
        assertFalse(
            DikcizPrivileged.memberSuspended(
                scoped(
                    setOf("command.accessibilityGesture"),
                    createdAt = 1_699_999_999_999, id = "keptkeptkeptkept",
                ),
                DikcizPrivileged.FEATURE_ACCESSIBILITY, gate,
                emptyList(),
            ),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                DikcizActor.htmlWidget("w"),
                DikcizPrivileged.FEATURE_ACCESSIBILITY, gate,
                emptyList(),
            ),
        )
    }

    @Test
    fun gatesDenyWhenDisabledAndSuspendedLineage() {
        // Direct owner-UI is the local recovery surface for the
        // accessibility/notification second gates.
        DikcizPrivileged.requireAccessibility(
            DikcizActor.ownerUi("home"),
        )
        DikcizPrivileged.requireNotification(
            DikcizActor.ownerUi("home"),
        )
        assertCode(DikcizPrivileged.ERROR_DISABLED) {
            DikcizPrivileged.requireAccessibility(
                scoped(setOf("command.accessibilityGesture")),
            )
        }
        assertCode(DikcizPrivileged.ERROR_DISABLED) {
            DikcizPrivileged.requireNotification(
                scoped(setOf("notifications.read")),
            )
        }
        // Enabled gate + suspended token wrapped in a job: the
        // lineage check must not launder the holder.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 1_700_000_000_000,
                ),
            ),
        )
        val wrapped = DikcizActor.job(
            "job1",
            scoped(
                setOf("command.accessibilityGesture"), createdAt = 0,
            ),
        )
        assertCode(DikcizPrivileged.ERROR_SUSPENDED) {
            DikcizPrivileged.requireAccessibility(wrapped)
        }
        // Post-epoch scoped token passes.
        DikcizPrivileged.requireAccessibility(
            scoped(
                setOf("command.accessibilityGesture"),
                createdAt = 1_700_000_000_000,
            ),
        )
    }

    // ---- notification policy / tokens ----------------------------

    @Test
    fun notificationPolicyModesAndValidation() {
        val policy = DikcizPrivileged.NotificationPolicy(
            apps = mapOf(
                "com.full.app" to "full",
                "com.hidden.app" to "hidden",
            ),
        )
        assertEquals("full", policy.modeFor("com.full.app"))
        assertEquals("hidden", policy.modeFor("com.hidden.app"))
        assertEquals("metadata", policy.modeFor("com.other.app"))
        assertNull(DikcizPrivileged.validateNotificationPolicy(policy))
        assertNotNull(
            DikcizPrivileged.validateNotificationPolicy(
                policy.copy(defaultMode = "full"),
            ),
        )
    }

    @Test
    fun actionTokenRedeemDenialMatrix() {
        val policy = DikcizPrivileged.NotificationPolicy(
            actionAllowedApps = setOf("com.example.app"),
            replyAllowedApps = setOf("com.example.app"),
            policyEpoch = 3,
        )
        val binding = DikcizNotificationActionRegistry.Binding(
            actorLabel = "aaaaaaaaaaaaaaaa",
            packageName = "com.example.app",
            notificationKey = "key",
            actionIndex = 0,
            titleHash = "hash",
            policyEpoch = 3,
            purposes = setOf("action"),
        )
        fun denial(
            candidate: DikcizNotificationActionRegistry.Binding = binding,
            actor: String = "aaaaaaaaaaaaaaaa",
            purpose: String = "action",
            gate: Boolean = true,
            candidatePolicy: DikcizPrivileged.NotificationPolicy = policy,
            scriptPackages: Set<String>? = null,
        ) = DikcizNotificationActionRegistry.redeemDenial(
            candidate, actor, purpose, gate, candidatePolicy,
            scriptPackages,
        )
        assertNull(denial())
        assertNotNull(denial(gate = false))
        assertNotNull(denial(actor = "bbbbbbbbbbbbbbbb"))
        assertNotNull(denial(purpose = "reply"))
        assertNotNull(
            denial(candidatePolicy = policy.copy(policyEpoch = 4)),
        )
        assertNotNull(
            denial(
                candidatePolicy = policy.copy(
                    actionAllowedApps = emptySet(),
                ),
            ),
        )
        assertNotNull(denial(scriptPackages = setOf("com.other.app")))
        assertNull(denial(scriptPackages = setOf("com.example.app")))
    }


    @Test
    fun grantsDoNotWidenExistingBundles() {
        val catalogue = DikcizRemotePolicy.catalogue()
        for (index in 0 until catalogue.length()) {
            val grant = catalogue.getJSONObject(index)
            // The Shizuku read bundle is gone with the facade.
            assertFalse(
                grant.getString("id"),
                grant.getString("id") == "privileged.read",
            )
            if (grant.getString("id") in setOf(
                    "ui.control", "notifications.read",
                    "notifications.control", "media.read",
                )
            ) {
                val tools = grant.optJSONArray("tools") ?: JSONArray()
                val names = (0 until tools.length())
                    .map { tools.optString(it) }
                for (tool in listOf(
                    "frecency_accessibility_gesture",
                    "frecency_accessibility_global_action",
                    "frecency_notifications_important",
                    "frecency_media_control",
                )) {
                    assertFalse("${grant.getString("id")} $tool",
                        tool in names)
                }
            }
        }
        // Explicit selector grant is the only path to the
        // accessibility surface; a plain bundle never implies it.
        val writer = DikcizRemoteAccess(
            "cccccccccccccccc", "writer",
            setOf("command.accessibilityGesture.gesture.tap"),
        ) { true }
        assertTrue(
            DikcizRemotePolicy.permits(
                writer, "accessibilityGesture",
                JSONObject().put("gesture", "tap"),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                writer, "accessibilityGesture",
                JSONObject().put("gesture", "swipe"),
            ),
        )
        val reader = DikcizRemoteAccess(
            "dddddddddddddddd", "reader", setOf("ui.control"),
        ) { true }
        assertFalse(
            DikcizRemotePolicy.permits(reader, "privilegedGet", null),
        )
        assertFalse(
            DikcizRemotePolicy.permits(reader, "privilegedUpdate", null),
        )
    }

    @Test
    fun toolCatalogueHas190ToolsAndDumpsDiscoveryOnRequest() {
        val catalogue = DikcizMcpControlPlane.toolCatalogue()
        val tools = catalogue.getJSONArray("tools")
        assertEquals(196, tools.length())
        val names = (0 until tools.length())
            .map { tools.getJSONObject(it).getString("name") }.toSet()
        for (tool in listOf(
            "frecency_privileged_get", "frecency_privileged_update",
            "frecency_accessibility_gesture",
            "frecency_accessibility_global_action",
            "frecency_notifications_important",
            "frecency_batch",
        )) {
            assertTrue(tool, tool in names)
        }
        // Every listed tool uses the frecency_ prefix; dikciz_ names
        // remain accepted as call aliases.
        assertTrue(names.all { it.startsWith("frecency_") })
        assertEquals(
            "frecency_home_get",
            DikcizMcpControlPlane.normalizeToolName("dikciz_home_get"),
        )
        assertEquals(
            "frecency_home_get",
            DikcizMcpControlPlane.normalizeToolName("frecency_home_get"),
        )
        // Removed with Shizuku in 0.52.0 and the 0.53.0 cleanup.
        for (tool in listOf(
            "frecency_shizuku_status", "frecency_privileged_state",
            "frecency_privileged_app_state", "frecency_privileged_permission",
            "frecency_privileged_appops", "frecency_privileged_role",
            "frecency_privileged_setting", "frecency_media_control",
        )) {
            assertFalse(tool, tool in names)
        }
        // Docs regeneration without a device: when the property
        // names a directory, dump captured-discovery equivalents
        // for scripts/generate-frecency-*-reference.py.
        val directory = System.getProperty("frecency.docsDiscoveryDir")
            ?: System.getProperty("dikciz.docsDiscoveryDir")
        if (!directory.isNullOrBlank()) {
            val root = File(directory).apply { mkdirs() }
            // T2-1 (v4 B5): named grants + base tools ride the
            // discovery dump so discovery.py no longer needs a
            // separate repo grant capture to close the gap.
            File(root, "mcp-command-discovery.json").writeText(
                JSONObject()
                    .put("tools", tools)
                    .put("namedGrants", DikcizRemotePolicy.namedGrants())
                    .put("baseTools", DikcizRemotePolicy.baseTools())
                    .toString(),
            )
            File(root, "remote-grant-discovery.json").writeText(
                JSONObject()
                    .put("permissions", DikcizRemotePolicy.catalogue())
                    .put("namedGrants", DikcizRemotePolicy.namedGrants())
                    .put("baseTools", DikcizRemotePolicy.baseTools())
                    .toString(),
            )
        }
    }
}
