package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before

/**
 * T1a registry completeness, denial matrix, attenuation and cascade.
 * Pure-logic only; org.json test dependency serves request JSON.
 */
class DikcizSecurityRegistryTest {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    @Test
    fun registryCovers336CommandTypesPlusLocalCells() {
        val types = DikcizCommandRegistry.CELLS.map { it.type }.toSet()
        assertEquals(347, types.size) // 345 documented + 2 local
        assertEquals(
            setOf("customAppMotion", "customAppLog"),
            types.intersect(DikcizCommandRegistry.LOCAL_TYPES),
        )
        assertTrue(DikcizCommandRegistry.CELLS.size >= 550)
    }

    @Test
    fun chromeCellsHaveOwnBucketSoCommandLauncherScriptsDoNotGainChrome() {
        val get = DikcizCommandRegistry.CELLS.single { it.type == "chromeGet" }
        val set = DikcizCommandRegistry.CELLS.single { it.type == "chromeSet" }
        for (cell in listOf(get, set)) {
            assertEquals("LAUNCHER.chrome", cell.bucket)
            assertEquals("commandLauncherChrome", cell.scriptGrant)
            assertFalse(cell.widgetAllowed)
            assertFalse(cell.customAppAllowed)
        }
        assertTrue(get.safeModeAllowed)
        assertTrue(get.readOnly)
        assertFalse(set.safeModeAllowed)
        assertFalse(set.readOnly)
        // The pre-existing commandLauncher grant must not widen into
        // chrome access; only the new grant runs these cells.
        val legacy = DikcizActor.script("legacy", setOf("commandLauncher"))
        assertFalse(DikcizActorPipeline.allowsCommand(
            legacy, "chromeGet", org.json.JSONObject(),
        ))
        assertFalse(DikcizActorPipeline.allowsCommand(
            legacy, "chromeSet",
            org.json.JSONObject().put("dockMode", "static"),
        ))
        val granted = DikcizActor.script("chrome", setOf("commandLauncherChrome"))
        assertTrue(DikcizActorPipeline.allowsCommand(
            granted, "chromeGet", org.json.JSONObject(),
        ))
    }

    @Test
    fun keepaliveCellsHaveOwnBucketAndGrant() {
        val get = DikcizCommandRegistry.CELLS.single { it.type == "listenerKeepaliveGet" }
        val set = DikcizCommandRegistry.CELLS.single { it.type == "listenerKeepaliveSet" }
        for (cell in listOf(get, set)) {
            assertEquals("CONTROL_KEEPALIVE", cell.bucket)
            assertEquals("commandControlKeepalive", cell.scriptGrant)
            assertFalse(cell.widgetAllowed)
            assertFalse(cell.customAppAllowed)
            assertTrue(cell.safeModeAllowed)
        }
        assertTrue(get.readOnly)
        assertFalse(set.readOnly)
        val legacy = DikcizActor.script("legacy", setOf("commandLauncher"))
        assertFalse(DikcizActorPipeline.allowsCommand(
            legacy, "listenerKeepaliveSet",
            org.json.JSONObject().put("enabled", false),
        ))
    }

    @Test
    fun fixedNotificationIdsAreUniqueAcrossServices() {
        val fixed = DikcizNotificationIds.FIXED
        assertEquals(fixed.size, fixed.distinct().size)
        // The shipped collision: keepalive reused the microphone ID.
        assertTrue(
            DikcizNotificationIds.CONTROL_PLANE_KEEPALIVE !=
                DikcizNotificationIds.MICROPHONE_CAPTURE,
        )
        // Permission-request range and dynamic range stay clear of fixed.
        assertTrue(fixed.none {
            it in DikcizNotificationIds.PERMISSION_REQUEST_BASE until
                DikcizNotificationIds.PERMISSION_REQUEST_LIMIT
        })
        assertTrue(fixed.none { it >= 200_000 })
        val dynamic = DikcizNotificationIds.dynamicId("anything")
        assertTrue(dynamic in 200_000 until 300_000)
        assertEquals(dynamic, DikcizNotificationIds.dynamicId("anything"))
    }

    @Test
    fun partitionIsDisjointAndSelectorFieldsMatch() {
        val ids = DikcizCommandRegistry.CELLS.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        for (cell in DikcizCommandRegistry.CELLS) {
            assertEquals(
                DikcizCommandRegistry.SELECTOR_FIELDS[cell.type].orEmpty().toSet(),
                cell.predicate.keys,
            )
        }
    }

    @Test
    fun dataBucketsSplitByResourceWithOwnGrants() {
        val dataCells = DikcizCommandRegistry.CELLS.filter {
            it.bucket.startsWith("DATA_READ.") || it.bucket.startsWith("DATA_WRITE.")
        }
        assertTrue(dataCells.isNotEmpty())
        for (cell in dataCells) {
            val domain = cell.bucket.substringAfter('.')
            val expected = if (cell.bucket.startsWith("DATA_READ")) {
                "commandDataRead.$domain"
            } else {
                "commandDataWrite.$domain"
            }
            // G1 epoch carve-out (0.43.1): T3 frecency reads stay in the
            // DATA_READ.usage resource bucket but ride the dedicated
            // commandFrecencyRead script grant, so pre-existing
            // commandDataRead.usage scripts gain nothing.
            val epochExpected = if (cell.scriptGrant == "commandFrecencyRead") {
                "commandFrecencyRead"
            } else {
                expected
            }
            assertEquals(epochExpected, cell.scriptGrant)
            // Carve-out (coordinator decision): DATA_READ.appInventory and
            // DATA_READ.deviceTelemetry are intended widget/custom access —
            // launcher widgets need the app list/icons and device status.
            // Every other data bucket, usage included, denies widgets.
            if (cell.bucket !in WIDGET_DATA_CARVE_OUT) {
                assertFalse("${cell.id} widget", cell.widgetAllowed)
            }
        }
    }

    @Test
    fun denialMatrixSensitiveBucketsNeverWidgetOrCustom() {
        val sensitive = setOf(
            "SHELL", "INSTALL", "TOKENS", "CONFIG", "LAUNCHER", "LAUNCHER.chrome",
            "CONTROL_KEEPALIVE", "BACKUP",
            "AUDIT", "CLIPBOARD", "COMMS", "CUSTOM_APPS", "AUTOMATION", "INTENT",
            "CAPABILITIES", "DEVICE_CONTROL.wake",
        )
        for (cell in DikcizCommandRegistry.CELLS) {
            // Carve-out (coordinator decision): DATA_READ.appInventory and
            // DATA_READ.deviceTelemetry are intended widget/custom access —
            // launcher widgets need the app list/icons and device status.
            // That exemption is bucket-exact: DATA_READ.usage (foreground
            // time) is not carved out and stays denied below.
            val dataDenied = cell.bucket.startsWith("DATA_") && cell.bucket !in WIDGET_DATA_CARVE_OUT
            // INTENT carve-out is cell-exact: only activity VIEW (with
            // http/https data, pipeline-enforced) is placed-content
            // access; every other intent cell denies widget/custom.
            val intentDenied = cell.bucket == "INTENT" && cell.id != INTENT_VIEW_CELL
            if ((cell.bucket in sensitive && cell.bucket != "INTENT" || intentDenied) || dataDenied) {
                assertFalse("${cell.id} widget", cell.widgetAllowed)
            }
            if ((cell.bucket in sensitive - "CUSTOM_APPS" && cell.bucket != "INTENT" || intentDenied) || dataDenied) {
                assertFalse("${cell.id} custom", cell.customAppAllowed)
            }
        }
        // Usage (foreground time) is never widget/custom, however reached:
        // sort=foreground is denied outright, and the appInventory cells
        // strip foregroundMilliseconds for actors without usage authority.
        val importantCells = DikcizCommandRegistry.CELLS
            .filter { it.bucket == "DATA_READ.notificationsImportant" }
        assertTrue(importantCells.isNotEmpty())
        for (cell in importantCells) {
            assertTrue("${cell.id} widget", cell.widgetAllowed)
            assertFalse("${cell.id} custom", cell.customAppAllowed)
        }
        val usageCells = DikcizCommandRegistry.CELLS.filter { it.bucket == "DATA_READ.usage" }
        assertTrue(usageCells.isNotEmpty())
        for (cell in usageCells) {
            assertFalse("${cell.id} widget", cell.widgetAllowed)
            assertFalse("${cell.id} custom", cell.customAppAllowed)
        }
        // Own-scope custom-app cells are the only CUSTOM_APPS exception.
        val customAllowed = DikcizCommandRegistry.CELLS
            .filter { it.bucket == "CUSTOM_APPS" && it.customAppAllowed }
            .map { it.type }.toSet()
        assertTrue(customAllowed.all { it in DikcizCommandRegistry.OWN_SCOPE_TYPES })
    }

    @Test
    fun safeModeExcludesContentReads() {
        val safeTypes = DikcizCommandRegistry.SAFE_MODE_TYPES
        for (type in listOf(
            "contentQuery", "notificationsList", "clipboardGet", "locationGet",
            "fileRead", "simList", "eventJournalRead", "backupList", "scriptLogs",
        )) {
            assertFalse(type, type in safeTypes)
        }
        for (type in listOf("configReplace", "configSeed", "reset", "restart", "configValidate")) {
            assertTrue(type, type in safeTypes)
        }
        // Foreground usage is a content read, not safe-mode recovery.
        val foreground = DikcizCommandRegistry.CELLS.filter {
            it.type == "appCatalogue" && it.predicate["sort"] == "foreground"
        }
        assertTrue(foreground.isNotEmpty())
        assertTrue(foreground.none { it.safeModeAllowed })
        // T3: frecency/hidden catalogue variants and usage reads are
        // content reads too; only the label catalogue stays.
        val frecencyCells = DikcizCommandRegistry.CELLS.filter {
            it.type in setOf("frecencyExplain", "usageAnalytics", "frecencyUpdate") ||
                (it.type == "appCatalogue" &&
                    (it.predicate["sort"] == "frecency" ||
                        it.predicate["includeHidden"] == "true"))
        }
        assertTrue(frecencyCells.isNotEmpty())
        assertTrue(frecencyCells.none { it.safeModeAllowed })
        // autoRequestPermissions: placed content/scripts never prompt owner.
        val widget = DikcizActor.htmlWidget("1H1V-w")
        assertFalse(DikcizActorPipeline.allowsCommand(
            widget, "deviceInfo",
            org.json.JSONObject().put("autoRequestPermissions", true),
        ))
        assertTrue(DikcizActorPipeline.allowsCommand(
            widget, "deviceInfo", org.json.JSONObject(),
        ))
    }

    @Test
    fun actionRegistryCovers19ActionsWithWidgetDenials() {
        assertEquals(19, DikcizActionRegistry.CELLS.map { it.action }.distinct().size)
        val widget = DikcizActor.htmlWidget("1H1V-w")
        assertTrue(DikcizActorPipeline.allowsAction(widget, DikcizLuaAutomationAction.LaunchApp("a/b")))
        assertTrue(DikcizActorPipeline.allowsAction(widget, DikcizLuaAutomationAction.LockDevice))
        assertFalse(
            DikcizActorPipeline.allowsAction(
                widget,
                DikcizLuaAutomationAction.SendSms("+1", "hi"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsAction(
                widget,
                DikcizLuaAutomationAction.ExplicitIntent(
                    DikcizAutomationIntentType.Activity, "a/b", null,
                ),
            ),
        )
        val scriptNoGrants = DikcizActor.script("s", emptySet())
        assertFalse(DikcizActorPipeline.allowsAction(scriptNoGrants, DikcizLuaAutomationAction.LockDevice))
        val scriptLock = DikcizActor.script("s", setOf("lockDevice"))
        assertTrue(DikcizActorPipeline.allowsAction(scriptLock, DikcizLuaAutomationAction.LockDevice))
        val custom = DikcizActor.customApp("app")
        assertFalse(DikcizActorPipeline.allowsAction(custom, DikcizLuaAutomationAction.LaunchApp("a/b")))
    }

    @Test
    fun smsEmptyInversionAttenuation() {
        val unrestricted = DikcizTokenRules()
        val restricted = DikcizTokenRules(smsAddresses = setOf("+1", "+2"))
        // Restricted parent: empty child is unrestricted, must deny.
        assertFalse(DikcizTokenAttenuation.rulesAttenuated(restricted, unrestricted))
        assertTrue(
            DikcizTokenAttenuation.rulesAttenuated(
                restricted,
                DikcizTokenRules(smsAddresses = setOf("+1")),
            ),
        )
        assertFalse(
            DikcizTokenAttenuation.rulesAttenuated(
                restricted,
                DikcizTokenRules(smsAddresses = setOf("+3")),
            ),
        )
        // Unrestricted parent: empty or any subset child is fine.
        assertTrue(DikcizTokenAttenuation.rulesAttenuated(unrestricted, unrestricted))
        assertTrue(DikcizTokenAttenuation.rulesAttenuated(unrestricted, restricted))
    }

    @Test
    fun expiryAndRateAttenuation() {
        val parent = DikcizTokenRules(expiresAt = 1000, requestsPerMinute = 10)
        assertFalse(DikcizTokenAttenuation.rulesAttenuated(parent, DikcizTokenRules()))
        assertTrue(
            DikcizTokenAttenuation.rulesAttenuated(
                parent,
                DikcizTokenRules(expiresAt = 500, requestsPerMinute = 5),
            ),
        )
        assertFalse(
            DikcizTokenAttenuation.rulesAttenuated(
                parent,
                DikcizTokenRules(expiresAt = 2000, requestsPerMinute = 5),
            ),
        )
        assertTrue(DikcizTokenAttenuation.rulesAttenuated(DikcizTokenRules(), parent))
    }

    @Test
    fun cascadeDisableNarrowRevoke() {
        val rows = listOf(
            DikcizTokenLineageRow("parent", null, true, 1),
            DikcizTokenLineageRow("child", "parent", true, 2),
            DikcizTokenLineageRow("grandchild", "child", true, 3),
        )
        val enabled = mapOf("parent" to true, "child" to true, "grandchild" to true)
        assertTrue(
            DikcizTokenAttenuation.effectiveState("grandchild", enabled, rows) { _, _ -> true }.enabled,
        )
        // Parent disabled: subtree effectively disabled, stored unchanged.
        val parentOff = enabled + ("parent" to false)
        val state = DikcizTokenAttenuation.effectiveState("grandchild", parentOff, rows) { _, _ -> true }
        assertFalse(state.enabled)
        assertEquals(DikcizTokenAttenuation.REASON_PARENT_DISABLED, state.reason)
        // Narrowed parent: link no longer attenuated.
        val narrowed = DikcizTokenAttenuation.effectiveState("child", enabled, rows) { _, _ -> false }
        assertEquals(DikcizTokenAttenuation.REASON_EXCEEDS_PARENT, narrowed.reason)
        // Revoked parent: row remains, token gone.
        val revoked = DikcizTokenAttenuation.effectiveState(
            "child",
            mapOf("child" to true, "grandchild" to true),
            rows,
        ) { _, _ -> true }
        assertEquals(DikcizTokenAttenuation.REASON_PARENT_REVOKED, revoked.reason)
        assertEquals(setOf("child", "grandchild"), DikcizTokenAttenuation.descendants(rows, "parent"))
        assertEquals(listOf("child", "parent"), DikcizTokenAttenuation.ancestors(rows, "grandchild"))
    }

    @Test
    fun aggregateRateIsNearestFiniteAncestor() {
        val rows = listOf(
            DikcizTokenLineageRow("parent", null, true, 1),
            DikcizTokenLineageRow("child", "parent", true, 2),
        )
        assertEquals(
            10,
            DikcizTokenAttenuation.aggregateRate("child", rows, mapOf("parent" to 10, "child" to 5)),
        )
        assertEquals(0, DikcizTokenAttenuation.aggregateRate("parent", rows, mapOf("parent" to 10)))
    }

    @Test
    fun aggregateBucketSiblingsShareNearestFiniteAncestor() {
        val rows = listOf(
            DikcizTokenLineageRow("parent", null, true, 1),
            DikcizTokenLineageRow("siblingA", "parent", true, 2),
            DikcizTokenLineageRow("siblingB", "parent", true, 3),
            DikcizTokenLineageRow("grandchild", "siblingA", true, 4),
        )
        val rates = mapOf("parent" to 10, "siblingA" to 0, "siblingB" to 0, "grandchild" to 0)
        // B2: both siblings (and the grandchild) count against the same
        // shared set: the parent's whole subtree, parent included.
        val expected = setOf("parent", "siblingA", "siblingB", "grandchild")
        assertEquals(10 to expected, DikcizTokenAttenuation.aggregateBucket("siblingA", rows, rates))
        assertEquals(10 to expected, DikcizTokenAttenuation.aggregateBucket("siblingB", rows, rates))
        assertEquals(10 to expected, DikcizTokenAttenuation.aggregateBucket("grandchild", rows, rates))
        // Nearest finite ancestor wins over a farther one.
        val nearer = rates + ("siblingA" to 4)
        assertEquals(
            4 to setOf("siblingA", "grandchild"),
            DikcizTokenAttenuation.aggregateBucket("grandchild", rows, nearer),
        )
        // No finite ancestor: no aggregate bucket.
        assertEquals(
            0 to emptySet<String>(),
            DikcizTokenAttenuation.aggregateBucket("parent", rows, rates),
        )
    }

    @Test
    fun attenuationIncludesResultFilterFacets() {
        // B3 canonical case: sms.send permits simList with numbers
        // stripped; command.simList exposes numbers. Delegating it from
        // an sms.send parent is widening even though permits() agrees.
        assertFalse(
            DikcizTokenAttenuation.grantsAttenuated(
                setOf(DikcizRemotePolicy.PERMISSION_SMS_SEND), DikcizTokenRules(),
                setOf("command.simList"), DikcizTokenRules(),
            ),
        )
        // sim.read parent does see numbers, so it may delegate.
        assertTrue(
            DikcizTokenAttenuation.grantsAttenuated(
                setOf(DikcizRemotePolicy.PERMISSION_SIM_READ), DikcizTokenRules(),
                setOf("command.simList"), DikcizTokenRules(),
            ),
        )
        // Identity delegation always attenuates.
        assertTrue(
            DikcizTokenAttenuation.grantsAttenuated(
                setOf(DikcizRemotePolicy.PERMISSION_SMS_SEND), DikcizTokenRules(),
                setOf(DikcizRemotePolicy.PERMISSION_SMS_SEND), DikcizTokenRules(),
            ),
        )
        // A grant the parent does not hold at all is denied.
        assertFalse(
            DikcizTokenAttenuation.grantsAttenuated(
                setOf(DikcizRemotePolicy.PERMISSION_SMS_SEND), DikcizTokenRules(),
                setOf(DikcizRemotePolicy.PERMISSION_SIM_READ), DikcizTokenRules(),
            ),
        )
    }

    @Test
    fun placedContentIntentOnlyNarrowView() {
        val widget = DikcizActor.htmlWidget("1H1V-w")
        val custom = DikcizActor.customApp("app")
        fun intent(type: String, action: String, data: String? = null) =
            org.json.JSONObject().put("intentType", type).put("action", action).apply {
                if (data != null) put("data", data)
            }
        // Narrow VIEW over http/https is the only placed-content intent.
        assertTrue(DikcizActorPipeline.allowsCommand(
            widget, "intent", intent("activity", "android.intent.action.VIEW", "https://example.com/"),
        ))
        assertTrue(DikcizActorPipeline.allowsCommand(
            custom, "intent", intent("activity", "android.intent.action.VIEW", "http://example.com/"),
        ))
        // Settings actions, custom schemes, missing data, broadcasts: denied.
        assertFalse(DikcizActorPipeline.allowsCommand(
            widget, "intent", intent("activity", "android.settings.DISPLAY_SETTINGS"),
        ))
        assertFalse(DikcizActorPipeline.allowsCommand(
            widget, "intent", intent("activity", "android.intent.action.VIEW", "file:///etc/passwd"),
        ))
        assertFalse(DikcizActorPipeline.allowsCommand(
            widget, "intent", intent("activity", "android.intent.action.VIEW"),
        ))
        assertFalse(DikcizActorPipeline.allowsCommand(
            custom, "intent", intent("broadcast", "android.intent.action.VIEW", "https://example.com/"),
        ))
        assertFalse(DikcizActorPipeline.allowsCommand(
            custom, "intent", intent("activity", "android.settings.APPLICATION_SETTINGS"),
        ))
    }

    @Test
    fun placedContentEventStripsContentAndActionTokens() {
        val payload = org.json.JSONObject()
            .put("packageName", "com.example")
            .put("title", "secret title")
            .put("text", "secret text")
            .put("actionTokens", org.json.JSONArray().put("token"))
        val event = DikcizAutomationEvent(
            DikcizAutomationEventType.NotificationPosted, "test", 1L, "key", payload,
        )
        val visible = DikcizAutomationEventAccess.placedContentEvent(event)
        assertEquals("com.example", visible.payload.getString("packageName"))
        assertFalse(visible.payload.has("title"))
        assertFalse(visible.payload.has("text"))
        assertFalse(visible.payload.has("actionTokens"))
        // Original event is untouched for consenting script policies.
        assertTrue(event.payload.has("title"))
    }

    @Test
    fun activationOnlyExplicitOwnerActor() {
        // B1: null/unknown actor never activates; only owner UI/token do.
        assertFalse(DikcizActorContext.mayActivate(null))
        assertTrue(DikcizActorContext.mayActivate(DikcizActor.ownerUi("settings:resources")))
        val ownerToken = DikcizActor.token(
            DikcizRemoteAccess("owner", "owner", setOf(DikcizRemotePolicy.OWNER)) { true },
        )
        assertTrue(DikcizActorContext.mayActivate(ownerToken))
        val scoped = DikcizActor.token(
            DikcizRemoteAccess("scoped", "scoped", setOf("commandAutomation")) { true },
        )
        assertFalse(DikcizActorContext.mayActivate(scoped))
        assertFalse(DikcizActorContext.mayActivate(DikcizActor.script("s", setOf("commandAutomation"))))
        assertFalse(DikcizActorContext.mayActivate(DikcizActor.rule("r", setOf("commandAutomation"))))
        assertFalse(DikcizActorContext.mayActivate(DikcizActor.htmlWidget("1H1V-w")))
        assertFalse(DikcizActorContext.mayActivate(DikcizActor.customApp("app")))
        assertFalse(DikcizActorContext.mayActivate(DikcizActor.system("migration")))
        assertFalse(DikcizActorContext.mayActivate(DikcizActor.externalFile("import")))
        // Wrappers inherit the origin verdict, never upgrade it.
        assertTrue(DikcizActorContext.mayActivate(DikcizActor.job("j", ownerToken)))
        assertFalse(DikcizActorContext.mayActivate(DikcizActor.job("j", scoped)))
        // Thread-local absence is not owner.
        DikcizActorContext.withActor(null) {
            assertFalse(DikcizActorContext.mayActivate())
        }
        DikcizActorContext.withActor(scoped) {
            assertFalse(DikcizActorContext.mayActivate())
        }
        // The explicit activation cell itself denies placed content.
        val activation = DikcizCommandRegistry.CELLS.single {
            it.type == "resourceControl" && it.predicate["target"] == "activation"
        }
        assertFalse(activation.widgetAllowed)
        assertFalse(activation.customAppAllowed)
        assertFalse(activation.safeModeAllowed)
    }

    @Test
    fun t1bFoundationsDenialMatrix() {
        // T1b: every new cell denies widget/custom, names its own
        // script grant (no silent widening of existing grants), and
        // safe-mode/read-only flags match the design table.
        val expected = mapOf(
            // type -> (bucket, scriptGrant, safeMode, readOnly)
            "capabilities" to listOf("CAPABILITIES", "commandCapabilities", true, true),
            "stateSnapshot" to listOf("DATA_READ.state", "commandDataRead.state", true, false),
            "stateDiff" to listOf("DATA_READ.state", "commandDataRead.state", true, true),
            "configDiff" to listOf("CONFIG", "commandConfigDiff", true, true),
            "undoList" to listOf("CONFIG", "commandUndo", true, true),
            "undoPreview" to listOf("CONFIG", "commandUndo", true, true),
            "undoApply" to listOf("CONFIG", "commandUndo", true, false),
            "activityConfigure" to listOf("AUDIT", "commandAudit", false, false),
            "presenceGet" to listOf("DATA_READ.presence", "commandDataRead.presence", true, true),
            "wake" to listOf("DEVICE_CONTROL.wake", "commandWake", false, false),
            "keepAwake" to listOf("DEVICE_CONTROL.wake", "commandWake", false, false),
            "keepAwakeRelease" to listOf("DEVICE_CONTROL.wake", "commandWake", false, false),
        )
        for ((type, want) in expected) {
            val cell = DikcizCommandRegistry.CELLS.single { it.type == type }
            assertEquals(type, want[0], cell.bucket)
            assertEquals(type, want[1], cell.scriptGrant)
            assertEquals(type, want[2], cell.safeModeAllowed)
            assertEquals(type, want[3], cell.readOnly)
            assertFalse("$type widget", cell.widgetAllowed)
            assertFalse("$type custom", cell.customAppAllowed)
            // A script with only legacy grants gains nothing.
            val legacy = DikcizActor.script(
                "legacy",
                setOf("commandLauncher", "commandDeviceControl", "commandDataRead.deviceTelemetry"),
            )
            assertFalse(
                "$type legacy script",
                DikcizActorPipeline.allowsCommand(legacy, type, org.json.JSONObject()),
            )
            // The named grant does run it.
            val granted = DikcizActor.script("granted", setOf(want[1] as String))
            assertTrue(
                "$type granted script",
                DikcizActorPipeline.allowsCommand(granted, type, org.json.JSONObject()),
            )
            // Placed content never runs it.
            assertFalse(
                "$type widget actor",
                DikcizActorPipeline.allowsCommand(
                    DikcizActor.htmlWidget("1H1V-w"), type, org.json.JSONObject(),
                ),
            )
            assertFalse(
                "$type custom actor",
                DikcizActorPipeline.allowsCommand(
                    DikcizActor.customApp("app"), type, org.json.JSONObject(),
                ),
            )
        }
        // Capabilities is explicit-grant only, never a base tool: a
        // scoped token with no grants cannot call it, one with the
        // explicit grant can.
        val bare = DikcizRemoteAccess("aaaaaaaaaaaaaaaa", "bare", emptySet()) { true }
        assertFalse(DikcizRemotePolicy.permits(bare, "capabilities", org.json.JSONObject()))
        val explicit = DikcizRemoteAccess(
            "bbbbbbbbbbbbbbbb", "explicit", setOf("command.capabilities"),
        ) { true }
        assertTrue(DikcizRemotePolicy.permits(explicit, "capabilities", org.json.JSONObject()))
        assertEquals(
            "command.capabilities",
            DikcizRemotePolicy.authorize(explicit, "capabilities", org.json.JSONObject()),
        )
        // No bundle gained the new tools.
        for (grant in DikcizRemotePolicy.GRANTS) {
            if (grant.id.startsWith("command.")) continue
            for (tool in listOf(
                "dikciz_capabilities", "dikciz_state_snapshot", "dikciz_state_diff",
                "dikciz_config_diff", "dikciz_undo_list", "dikciz_undo_preview",
                "dikciz_undo_apply", "dikciz_activity_configure", "dikciz_presence_get",
                "dikciz_wake", "dikciz_keep_awake", "dikciz_keep_awake_release",
            )) {
                assertFalse("${grant.id} must not contain $tool", tool in grant.tools)
            }
        }
    }

    private companion object {
        /**
         * The only DATA buckets with intended widget/custom cells:
         * appInventory (app list/icons for launcher widgets) and
         * deviceTelemetry (device status). Usage is deliberately absent.
         */
        val WIDGET_DATA_CARVE_OUT = setOf(
            "DATA_READ.appInventory", "DATA_READ.deviceTelemetry",
            // T7: placed-widget important-notification projection;
            // handler requires owner-enrolled widget address +
            // notification gate/policy. Custom apps stay denied.
            "DATA_READ.notificationsImportant",
            // T8: placed-widget data projections; handler requires
            // per-widget consent (address + source hash) plus
            // enrolment/permission for agenda/contacts. Custom
            // apps hold no consent and stay denied.
            "DATA_READ.projectionAgenda",
            "DATA_READ.projectionContacts",
            "DATA_READ.projectionFrecency",
            "DATA_READ.projectionNotifications",
            "DATA_READ.projectionDevice",
            "DATA_READ.projectionClock",
            // 0.52.0: weather projection; manual city only, no
            // location data, same per-widget consent.
            "DATA_READ.projectionWeather",
        )
        const val INTENT_VIEW_CELL =
            "intent[action=android.intent.action.VIEW,intentType=activity]"
    }
}
