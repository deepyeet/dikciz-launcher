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
                reaffirmedHolders = setOf("script:abc"),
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
            enabled = true, epoch = 1_000,
            reaffirmedHolders = setOf("script:kept"),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                DikcizActor.ownerUi("privileged"), gate,
            ),
        )
        assertTrue(
            DikcizPrivileged.memberSuspended(
                scoped(setOf("command.accessibilityGesture"), createdAt = 999), gate,
            ),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                scoped(setOf("command.accessibilityGesture"), createdAt = 1_000), gate,
            ),
        )
        assertTrue(
            DikcizPrivileged.memberSuspended(
                DikcizActor.script("old", setOf("commandAccessibilityGesture")),
                gate,
            ),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                DikcizActor.script("kept", setOf("commandAccessibilityGesture")),
                gate,
            ),
        )
        assertTrue(
            DikcizPrivileged.memberSuspended(
                DikcizActor.rule("r1", setOf("commandAccessibilityGesture")), gate,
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
        // Enabled gate + suspended script wrapped in a job: the
        // lineage check must not launder the holder.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                ),
            ),
        )
        val wrapped = DikcizActor.job(
            "job1",
            DikcizActor.script(
                "old", setOf("commandAccessibilityGesture"),
            ),
        )
        assertCode(DikcizPrivileged.ERROR_SUSPENDED) {
            DikcizPrivileged.requireAccessibility(wrapped)
        }
        // Post-epoch scoped token passes.
        DikcizPrivileged.requireAccessibility(
            scoped(
                setOf("command.accessibilityGesture"),
                createdAt = 5_000,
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

    // ---- registry / grants (G1) ----------------------------------

    @Test
    fun registryCellsDenyWidgetsAndCustomApps() {
        for (type in DikcizPrivileged.TYPES) {
            val cells = DikcizCommandRegistry.cells(type)
            assertTrue(type, cells.isNotEmpty())
            for (cell in cells) {
                assertFalse(cell.id, cell.customAppAllowed)
                if (type == DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT) {
                    // Placed-widget projection only; the handler
                    // additionally requires an enrolled address.
                    assertTrue(cell.id, cell.widgetAllowed)
                } else {
                    assertFalse(cell.id, cell.widgetAllowed)
                }
            }
        }
        // Writes are not safe-mode; admin/read are.
        assertTrue(
            DikcizCommandRegistry.cells("privilegedGet")
                .all { it.safeModeAllowed && it.readOnly },
        )
        assertTrue(
            DikcizCommandRegistry.cells("accessibilityGesture")
                .all { !it.safeModeAllowed && !it.readOnly },
        )
        assertTrue(
            DikcizCommandRegistry.cells("accessibilityGesture")
                .all { it.scriptGrant == "commandAccessibilityGesture" },
        )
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
                    "dikciz_accessibility_gesture",
                    "dikciz_accessibility_global_action",
                    "dikciz_notifications_important",
                    "dikciz_media_control",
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
    fun triageRuleVocabularyAndGrants() {
        assertEquals(
            setOf("notificationPosted", "notificationRemoved"),
            DikcizAutomationRules.T7_EVENTS,
        )
        assertEquals(
            setOf("notificationManage"),
            DikcizAutomationRules.T7_COMMANDS,
        )
        assertFalse(
            "notificationManage" in DikcizAutomationRules.T4_COMMANDS,
        )
        val rule = JSONObject().put(
            "commands",
            JSONArray().put(
                JSONObject()
                    .put("type", "notificationManage")
                    .put("action", "dismiss"),
            ),
        )
        val grants = DikcizAutomationRules.policyGrants(rule)
        assertTrue(
            DikcizAutomationActionCapability
                .CommandDataWriteNotifications in grants,
        )
        assertTrue(
            DikcizAutomationActionCapability.NotificationControl in grants,
        )
    }

    @Test
    fun toolCatalogueHas345ToolsAndDumpsDiscoveryOnRequest() {
        val catalogue = DikcizMcpControlPlane.toolCatalogue()
        val tools = catalogue.getJSONArray("tools")
        assertEquals(345, tools.length())
        val names = (0 until tools.length())
            .map { tools.getJSONObject(it).getString("name") }.toSet()
        for (tool in listOf(
            "dikciz_privileged_get", "dikciz_privileged_update",
            "dikciz_accessibility_gesture",
            "dikciz_accessibility_global_action",
            "dikciz_notifications_important", "dikciz_media_control",
        )) {
            assertTrue(tool, tool in names)
        }
        // Removed with Shizuku in 0.52.0.
        for (tool in listOf(
            "dikciz_shizuku_status", "dikciz_privileged_state",
            "dikciz_privileged_app_state", "dikciz_privileged_permission",
            "dikciz_privileged_appops", "dikciz_privileged_role",
            "dikciz_privileged_setting",
        )) {
            assertFalse(tool, tool in names)
        }
        // Docs regeneration without a device: when the property
        // names a directory, dump captured-discovery equivalents
        // for scripts/generate-dikciz-*-reference.py.
        val directory = System.getProperty("dikciz.docsDiscoveryDir")
        if (!directory.isNullOrBlank()) {
            val root = File(directory).apply { mkdirs() }
            File(root, "mcp-command-discovery.json").writeText(
                JSONObject().put("tools", tools).toString(),
            )
            File(root, "remote-grant-discovery.json").writeText(
                JSONObject()
                    .put("permissions", DikcizRemotePolicy.catalogue())
                    .toString(),
            )
        }
    }
}
