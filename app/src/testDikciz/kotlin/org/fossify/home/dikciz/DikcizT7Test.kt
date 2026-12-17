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
 * T7 privileged bridges: private-state parsing, dormant-holder
 * suspension, dimensional enrolment, allowlists, caps,
 * confirmations, notification policy/token binding, registry
 * verdicts and G1 grant non-widening. Pure-logic only; live
 * Shizuku/accessibility/listener behaviour needs a device.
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
            shizuku = DikcizPrivileged.GateState(
                enabled = true, epoch = 42,
                reaffirmedHolders = setOf("script:abc"),
            ),
            enrolments = listOf(
                DikcizPrivileged.Enrolment(
                    "com.example.app", "permission",
                    "android.permission.CAMERA",
                ),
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
        assertEquals(state.shizuku, parsed.shizuku)
        assertEquals(state.enrolments, parsed.enrolments)
        assertEquals(state.notificationPolicy, parsed.notificationPolicy)
        val empty = DikcizPrivileged.parse(
            JSONObject().put("version", 1),
        )
        assertFalse(empty.shizuku.enabled)
        assertFalse(empty.accessibility.enabled)
        assertFalse(empty.notification.enabled)
        assertFalse(empty.rootServerAllowed)
        assertTrue(empty.enrolments.isEmpty())
        assertEquals(
            DikcizPrivileged.MODE_METADATA,
            empty.notificationPolicy.defaultMode,
        )
    }

    @Test
    fun stateParseRejectsUnknownKeysAndBadValues() {
        for (document in listOf(
            JSONObject().put("version", 1).put("surprise", true),
            JSONObject().put("version", 2),
            JSONObject().put("version", 1).put(
                "caps", JSONObject().put("clearDataPerDay", 9999),
            ),
            JSONObject().put("version", 1).put(
                "enrolments",
                JSONArray().put(
                    JSONObject()
                        .put("packageName", "com.example.app")
                        .put("operationClass", "shell"),
                ),
            ),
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
                scoped(setOf("privileged.read"), createdAt = 999), gate,
            ),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                scoped(setOf("privileged.read"), createdAt = 1_000), gate,
            ),
        )
        assertTrue(
            DikcizPrivileged.memberSuspended(
                DikcizActor.script("old", setOf("commandPrivileged")),
                gate,
            ),
        )
        assertFalse(
            DikcizPrivileged.memberSuspended(
                DikcizActor.script("kept", setOf("commandPrivileged")),
                gate,
            ),
        )
        assertTrue(
            DikcizPrivileged.memberSuspended(
                DikcizActor.rule("r1", setOf("commandPrivileged")), gate,
            ),
        )
    }

    @Test
    fun gatesDenyWhenDisabledAndSuspendedLineage() {
        assertCode(DikcizPrivileged.ERROR_DISABLED) {
            DikcizPrivileged.requireShizuku(
                DikcizActor.ownerUi("privileged"),
            )
        }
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
                shizuku = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                ),
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                ),
            ),
        )
        val wrapped = DikcizActor.job(
            "job1",
            DikcizActor.script("old", setOf("commandPrivileged")),
        )
        assertCode(DikcizPrivileged.ERROR_SUSPENDED) {
            DikcizPrivileged.requireShizuku(wrapped)
        }
        assertCode(DikcizPrivileged.ERROR_SUSPENDED) {
            DikcizPrivileged.requireAccessibility(wrapped)
        }
        // Post-epoch scoped token passes.
        DikcizPrivileged.requireShizuku(
            scoped(setOf("privileged.read"), createdAt = 5_000),
        )
    }

    // ---- enrolment / allowlists ----------------------------------

    @Test
    fun enrolmentIsDimensional() {
        assertNull(
            DikcizPrivileged.validateEnrolment(
                DikcizPrivileged.Enrolment("com.example.app", "read"),
            ),
        )
        assertNotNull(
            DikcizPrivileged.validateEnrolment(
                DikcizPrivileged.Enrolment(
                    "com.example.app", "read", "extra",
                ),
            ),
        )
        assertNotNull(
            DikcizPrivileged.validateEnrolment(
                DikcizPrivileged.Enrolment(
                    "com.example.app", "permission",
                ),
            ),
        )
        assertNull(
            DikcizPrivileged.validateEnrolment(
                DikcizPrivileged.Enrolment(
                    "com.example.app", "appops", "wakeLock",
                ),
            ),
        )
        assertNotNull(
            DikcizPrivileged.validateEnrolment(
                DikcizPrivileged.Enrolment(
                    "com.example.app", "appops", "camera",
                ),
            ),
        )
        assertNotNull(
            DikcizPrivileged.validateEnrolment(
                DikcizPrivileged.Enrolment(
                    "com.example.app", "role", "wallet",
                ),
            ),
        )
        val state = DikcizPrivileged.State(
            enrolments = listOf(
                DikcizPrivileged.Enrolment(
                    "com.example.app", "permission",
                    "android.permission.CAMERA",
                ),
            ),
        )
        assertTrue(
            state.enrolled(
                "com.example.app", "permission",
                "android.permission.CAMERA",
            ),
        )
        assertFalse(
            state.enrolled(
                "com.example.app", "permission",
                "android.permission.RECORD_AUDIO",
            ),
        )
        assertFalse(state.enrolled("com.example.app", "appState"))
        assertFalse(state.enrolled("com.other.app", "permission",
            "android.permission.CAMERA"))
    }

    @Test
    fun criticalAndOwnPackagesAreFloored() {
        assertTrue(
            DikcizPrivilegedAllowlist.isCriticalPackage(
                "com.android.systemui",
            ),
        )
        assertTrue(
            DikcizPrivilegedAllowlist.isCriticalPackage(
                "moe.shizuku.privileged.api",
            ),
        )
        assertFalse(
            DikcizPrivilegedAllowlist.isCriticalPackage(
                "com.example.app",
            ),
        )
        for (own in DikcizPrivilegedAllowlist.OWN_PACKAGES) {
            assertTrue(DikcizPrivilegedAllowlist.isOwnPackage(own))
            assertTrue(DikcizPrivilegedAllowlist.isCriticalPackage(own))
        }
    }

    @Test
    fun settingAllowlistExcludesDangerousKeys() {
        val keys = DikcizPrivilegedAllowlist.SETTINGS.values
            .map { it.key }.toSet()
        for (excluded in listOf(
            "enabled_accessibility_services",
            "enabled_notification_listeners",
            "package_verifier_enable",
            "location_mode",
            "screen_brightness",
        )) {
            assertFalse(excluded, excluded in keys)
        }
        assertNull(
            DikcizPrivilegedAllowlist.validateSettingValue(
                "windowAnimationScale", 0.5,
            ),
        )
        assertNotNull(
            DikcizPrivilegedAllowlist.validateSettingValue(
                "windowAnimationScale", 0.7,
            ),
        )
        assertNotNull(
            DikcizPrivilegedAllowlist.validateSettingValue(
                "headsUpNotificationsEnabled", 1,
            ),
        )
        assertNotNull(
            DikcizPrivilegedAllowlist.validateSettingValue(
                "stayOnWhilePluggedIn", 8,
            ),
        )
        assertEquals(
            "1",
            DikcizPrivilegedAllowlist.settingStoredValue(
                "wifiScanAlwaysEnabled", true,
            ),
        )
        assertEquals(
            0.5,
            DikcizPrivilegedAllowlist.settingValueFromStored(
                "windowAnimationScale", "0.5",
            ),
        )
    }

    // ---- caps / confirmations ------------------------------------

    @Test
    fun capsValidateAndSpend() {
        assertNull(DikcizPrivileged.validateCaps(DikcizPrivileged.Caps()))
        assertNotNull(
            DikcizPrivileged.validateCaps(
                DikcizPrivileged.Caps(
                    clearDataPerDay =
                        DikcizPrivileged.HARD_CLEAR_DATA_PER_DAY + 1,
                ),
            ),
        )
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                caps = DikcizPrivileged.Caps(
                    clearDataPerDay = 1, writesPerHour = 2,
                ),
            ),
        )
        val now = 1_700_000_000_000L
        DikcizPrivileged.spendWrite("clearData", now)
        assertCode(DikcizPrivileged.ERROR_CAP) {
            DikcizPrivileged.spendWrite("clearData", now)
        }
        // Failed spend still consumed the hourly slot check order:
        // one more plain write fits, the next exceeds writesPerHour
        // only if failures spent; assert the documented behaviour
        // that successful spends are what count toward the cap
        // after the daily denial.
        DikcizPrivileged.spendWrite(null, now)
        assertCode(DikcizPrivileged.ERROR_CAP) {
            DikcizPrivileged.spendWrite(null, now)
        }
    }

    @Test
    fun confirmationIsDigestActorBoundAndSingleUse() {
        val actor = scoped(setOf("command.privilegedAppState"))
        val now = 1_700_000_000_000L
        assertCode(DikcizPrivileged.ERROR_CONFIRMATION) {
            DikcizPrivileged.requireConfirmation(
                actor, "digest-a", "clearData com.example.app", now,
            )
        }
        val pending = DikcizPrivileged.state().confirmations.single()
        assertEquals("pending", pending.status)
        // A different actor cannot ride the pending record.
        assertCode(DikcizPrivileged.ERROR_CONFIRMATION) {
            DikcizPrivileged.requireConfirmation(
                scoped(
                    setOf("command.privilegedAppState"),
                    id = "bbbbbbbbbbbbbbbb",
                ),
                "digest-a", "clearData com.example.app", now,
            )
        }
        // Approve, then the identical retry claims exactly once.
        DikcizPrivileged.update { current ->
            current.copy(
                confirmations = current.confirmations.map {
                    if (it.id == pending.id) {
                        it.copy(status = "approved")
                    } else {
                        it
                    }
                },
            )
        }
        DikcizPrivileged.requireConfirmation(
            actor, "digest-a", "clearData com.example.app", now,
        )
        assertCode(DikcizPrivileged.ERROR_CONFIRMATION) {
            DikcizPrivileged.requireConfirmation(
                actor, "digest-a", "clearData com.example.app", now,
            )
        }
        // Expired approvals do not claim.
        val later = now + DikcizPrivileged.CONFIRMATION_TTL_MILLISECONDS + 1
        assertCode(DikcizPrivileged.ERROR_CONFIRMATION) {
            DikcizPrivileged.requireConfirmation(
                actor, "digest-b", "clearData com.other.app", later,
            )
        }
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
            DikcizCommandRegistry.cells("privilegedAppState")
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
        var privilegedRead: JSONObject? = null
        for (index in 0 until catalogue.length()) {
            val grant = catalogue.getJSONObject(index)
            if (grant.getString("id") == "privileged.read") {
                privilegedRead = grant
            }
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
                    "dikciz_privileged_app_state",
                )) {
                    assertFalse("${grant.getString("id")} $tool",
                        tool in names)
                }
            }
        }
        assertNotNull(privilegedRead)
        val readTools = privilegedRead!!.getJSONArray("tools")
        val readNames = (0 until readTools.length())
            .map { readTools.optString(it) }.toSet()
        assertEquals(
            setOf("dikciz_shizuku_status", "dikciz_privileged_state"),
            readNames,
        )
        // Explicit selector grant is the only write path.
        val writer = DikcizRemoteAccess(
            "cccccccccccccccc", "writer",
            setOf("command.privilegedAppState.action.clearData"),
        ) { true }
        assertTrue(
            DikcizRemotePolicy.permits(
                writer, "privilegedAppState",
                JSONObject().put("action", "clearData"),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                writer, "privilegedAppState",
                JSONObject().put("action", "disable"),
            ),
        )
        val reader = DikcizRemoteAccess(
            "dddddddddddddddd", "reader", setOf("privileged.read"),
        ) { true }
        assertFalse(
            DikcizRemotePolicy.permits(
                reader, "privilegedAppState",
                JSONObject().put("action", "enable"),
            ),
        )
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
    fun undoRevisionBindsState() {
        val entry = DikcizPrivileged.UndoEntry(
            undoId = "u1", at = 1, actorLabel = "ownerUi:privileged",
            operation = "privilegedAppState", summary = "disable",
            target = JSONObject().put("packageName", "com.example.app"),
            before = JSONObject().put("enabled", true),
            after = JSONObject().put("enabled", false),
        )
        assertEquals(
            entry.revisionOf(entry.after),
            entry.revisionOf(JSONObject().put("enabled", false)),
        )
        assertFalse(
            entry.revisionOf(entry.after) ==
                entry.revisionOf(JSONObject().put("enabled", true)),
        )
    }

    @Test
    fun toolCatalogueHas336ToolsAndDumpsDiscoveryOnRequest() {
        val catalogue = DikcizMcpControlPlane.toolCatalogue()
        val tools = catalogue.getJSONArray("tools")
        assertEquals(336, tools.length())
        val names = (0 until tools.length())
            .map { tools.getJSONObject(it).getString("name") }.toSet()
        for (tool in listOf(
            "dikciz_privileged_get", "dikciz_privileged_update",
            "dikciz_shizuku_status", "dikciz_privileged_state",
            "dikciz_privileged_app_state", "dikciz_privileged_permission",
            "dikciz_privileged_appops", "dikciz_privileged_role",
            "dikciz_privileged_setting", "dikciz_accessibility_gesture",
            "dikciz_accessibility_global_action",
            "dikciz_notifications_important", "dikciz_media_control",
        )) {
            assertTrue(tool, tool in names)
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
