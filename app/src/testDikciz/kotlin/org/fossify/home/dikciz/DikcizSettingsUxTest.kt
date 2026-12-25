package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 0.56.0 tranche B settings UX models: calendar/contacts
 * permission state machine, notification-policy picker model
 * and patch construction, and bridge what/where/prerequisite/
 * test derivation. The dialogs, runtime prompt and deep links
 * need a device; every decision they render is pinned here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DikcizSettingsUxTest {

    private val resources
        get() = RuntimeEnvironment.getApplication().resources

    // ---- permission state machine --------------------------------

    @Test
    fun grantStateDistinguishesNeverAskedFromPermanentDenial() {
        // Granted wins over every other flag.
        assertEquals(
            DikcizPermissionUx.GrantState.Granted,
            DikcizPermissionUx.grantState(
                granted = true, rationale = false,
                requestedBefore = true,
            ),
        )
        // Never asked: rationale is false but the prompt will
        // still show.
        assertEquals(
            DikcizPermissionUx.GrantState.Askable,
            DikcizPermissionUx.grantState(
                granted = false, rationale = false,
                requestedBefore = false,
            ),
        )
        // Denied once: rationale true, askable again.
        assertEquals(
            DikcizPermissionUx.GrantState.Askable,
            DikcizPermissionUx.grantState(
                granted = false, rationale = true,
                requestedBefore = true,
            ),
        )
        // Asked, no rationale: Android will swallow further
        // requests; this is the permanent-denial state.
        assertEquals(
            DikcizPermissionUx.GrantState.PermanentlyDenied,
            DikcizPermissionUx.grantState(
                granted = false, rationale = false,
                requestedBefore = true,
            ),
        )
    }

    @Test
    fun permissionActionAndLabelFollowState() {
        val calendar = DikcizPermissionUx.CALENDAR
        assertEquals(
            DikcizPermissionUx.Action.None,
            DikcizPermissionUx.action(
                enrolled = true,
                DikcizPermissionUx.GrantState.Granted,
            ),
        )
        assertNull(
            DikcizPermissionUx.actionLabel(
                resources,
                calendar, enrolled = true,
                DikcizPermissionUx.GrantState.Granted,
            ),
        )
        assertEquals(
            "Grant calendar permission",
            DikcizPermissionUx.actionLabel(
                resources,
                calendar, enrolled = true,
                DikcizPermissionUx.GrantState.Askable,
            ),
        )
        assertEquals(
            "Turn on contacts reading (enrol + permission)",
            DikcizPermissionUx.actionLabel(
                resources,
                DikcizPermissionUx.CONTACTS, enrolled = false,
                DikcizPermissionUx.GrantState.Askable,
            ),
        )
        // Permanent denial never offers the runtime prompt,
        // enrolled or not.
        for (enrolled in listOf(true, false)) {
            assertEquals(
                DikcizPermissionUx.Action.OpenAppSettings,
                DikcizPermissionUx.action(
                    enrolled,
                    DikcizPermissionUx.GrantState.PermanentlyDenied,
                ),
            )
            assertEquals(
                "Open Android settings",
                DikcizPermissionUx.actionLabel(
                    resources,
                    calendar, enrolled,
                    DikcizPermissionUx.GrantState.PermanentlyDenied,
                ),
            )
        }
    }

    @Test
    fun statusLineStatesGrantedAndPermanentDenialPlainly() {
        val ready = DikcizPermissionUx.statusLine(
            resources,
            DikcizPermissionUx.CALENDAR, enrolled = true,
            DikcizPermissionUx.GrantState.Granted,
        )
        assertTrue(ready.contains("permission granted"))
        val denied = DikcizPermissionUx.statusLine(
            resources,
            DikcizPermissionUx.CONTACTS, enrolled = true,
            DikcizPermissionUx.GrantState.PermanentlyDenied,
        )
        assertTrue(denied.contains("permanently denied"))
        assertTrue(denied.contains("won't show"))
        assertTrue(denied.contains("Android settings"))
    }

    @Test
    fun domainMappingIsClosed() {
        assertEquals(
            "calendar",
            DikcizPermissionUx.forKind("agenda")?.domain,
        )
        assertEquals(
            "android.permission.READ_CONTACTS",
            DikcizPermissionUx.forDomain("contacts")?.permission,
        )
        assertNull(DikcizPermissionUx.forKind("weather"))
        assertNull(DikcizPermissionUx.forDomain("sms"))
    }

    // ---- on-widget next-step card ---------------------------------

    private fun step(kind: String, reason: String) =
        DikcizDataConsentPrompt.NextStep(
            kind = kind,
            reason = reason,
            target = DikcizDataConsentPrompt.NextStepTarget
                .DataSurface,
        )

    @Test
    fun widgetCardGrantsInPlaceInsteadOfOpeningSettings() {
        val askable = DikcizPermissionUx.GrantState.Askable
        assertEquals(
            DikcizDataConsentPrompt.NextStepAction.GrantPermission,
            DikcizDataConsentPrompt.nextStepAction(
                step("agenda", "permission_required"), askable,
            ),
        )
        assertEquals(
            "Grant calendar permission",
            DikcizDataConsentPrompt.nextStepButtonText(
                resources,
                step("agenda", "permission_required"), askable,
            ),
        )
        assertEquals(
            "Grant contacts permission",
            DikcizDataConsentPrompt.nextStepButtonText(
                resources,
                step("contacts", "permission_required"), askable,
            ),
        )
        assertEquals(
            DikcizDataConsentPrompt.NextStepAction.TurnOnDomain,
            DikcizDataConsentPrompt.nextStepAction(
                step("agenda", "enrolment_required"), askable,
            ),
        )
        assertEquals(
            "Turn on calendar",
            DikcizDataConsentPrompt.nextStepButtonText(
                resources,
                step("agenda", "enrolment_required"), askable,
            ),
        )
    }

    @Test
    fun widgetCardDeepLinksWhenPermanentlyDenied() {
        val denied =
            DikcizPermissionUx.GrantState.PermanentlyDenied
        for (reason in listOf(
            "permission_required", "enrolment_required",
        )) {
            assertEquals(
                DikcizDataConsentPrompt.NextStepAction
                    .OpenAppSettings,
                DikcizDataConsentPrompt.nextStepAction(
                    step("agenda", reason), denied,
                ),
            )
            assertEquals(
                "Open Android settings",
                DikcizDataConsentPrompt.nextStepButtonText(
                    resources,
                    step("agenda", reason), denied,
                ),
            )
            assertTrue(
                DikcizDataConsentPrompt.nextStepMessage(
                    resources,
                    step("agenda", reason), denied,
                ).contains("permanently denied"),
            )
        }
    }

    @Test
    fun nonPermissionNextStepsStillOpenTheirSurface() {
        val listener = DikcizDataConsentPrompt.NextStep(
            kind = "notifications",
            reason = "notification_listener_unavailable",
            target = DikcizDataConsentPrompt.NextStepTarget
                .Privileged,
        )
        assertEquals(
            DikcizDataConsentPrompt.NextStepAction.OpenPrivileged,
            DikcizDataConsentPrompt.nextStepAction(listener, null),
        )
        // Without a grant state the legacy label is kept.
        assertEquals(
            "Open Data surface",
            DikcizDataConsentPrompt.nextStepButtonText(
                resources,
                step("agenda", "permission_required"),
            ),
        )
    }

    // ---- notification policy picker -------------------------------

    private fun policy() = DikcizPrivileged.NotificationPolicy(
        apps = mapOf(
            "com.example.mail" to DikcizPrivileged.MODE_FULL,
            "com.example.bank" to DikcizPrivileged.MODE_HIDDEN,
        ),
        replyAllowedApps = setOf("com.example.mail"),
        actionAllowedApps = setOf("com.example.chat"),
        mediaAllowedApps = setOf("com.example.music"),
        importantWidgetAddresses = setOf("1H1V-agenda"),
    )

    @Test
    fun plainLabelsReplaceRawModes() {
        assertEquals(
            "Metadata only",
            DikcizNotificationPolicyUx.modeLabel(resources, "metadata"),
        )
        assertEquals(
            "Full text",
            DikcizNotificationPolicyUx.modeLabel(resources, "full"),
        )
        assertEquals(
            "Hidden",
            DikcizNotificationPolicyUx.modeLabel(resources, "hidden"),
        )
        assertTrue(
            DikcizNotificationPolicyUx.modeExplanation(resources, "metadata")
                .contains("default"),
        )
    }

    @Test
    fun summaryIsPlainAndNamesEveryConfiguredApp() {
        val lines = DikcizNotificationPolicyUx.summaryLines(
            resources,
            policy(),
        ) { it.substringAfterLast('.').replaceFirstChar { c ->
            c.uppercaseChar()
        } }
        assertEquals(4, lines.size)
        assertTrue(lines.any { it == "Mail — Full text · allow reply" })
        assertTrue(lines.any { it == "Bank — Hidden" })
        assertTrue(
            lines.any { it == "Chat — Metadata only · allow actions" },
        )
        assertTrue(
            lines.any { it == "Music — Metadata only · allow media" },
        )
        // No JSON anywhere in the summary.
        assertFalse(lines.joinToString().contains("{"))
        assertEquals(
            listOf(
                "Every app is Metadata only (the default). " +
                    "No app allows reply, actions or media.",
            ),
            DikcizNotificationPolicyUx.summaryLines(
                resources,
                DikcizPrivileged.NotificationPolicy(),
            ) { it },
        )
    }

    @Test
    fun pickerSearchesAndSortsConfiguredFirst() {
        val apps = listOf(
            "Calendar" to "com.example.calendar",
            "Mail" to "com.example.mail",
            "Maps" to "com.example.maps",
            "Bank" to "com.example.bank",
        )
        val all = DikcizNotificationPolicyUx.pickerApps(
            resources,
            apps, policy(), "",
        )
        // Configured (Bank, Mail) first, alphabetical within.
        assertEquals(
            listOf("Bank", "Mail", "Calendar", "Maps"),
            all.map { it.label },
        )
        assertEquals(
            "Full text · allow reply",
            all.first { it.label == "Mail" }.summary,
        )
        assertEquals(
            "Metadata only (default)",
            all.first { it.label == "Maps" }.summary,
        )
        // Search matches label and package, case-insensitively.
        assertEquals(
            listOf("Mail", "Maps"),
            DikcizNotificationPolicyUx.pickerApps(
                resources,
                apps, policy(), "MA",
            ).map { it.label }.sorted(),
        )
        assertEquals(
            listOf("Bank"),
            DikcizNotificationPolicyUx.pickerApps(
                resources,
                apps, policy(), "example.bank",
            ).map { it.label },
        )
        assertTrue(
            DikcizNotificationPolicyUx.pickerApps(
                resources,
                apps, policy(), "zzz",
            ).isEmpty(),
        )
    }

    @Test
    fun patchPreservesOtherAppsAndOmitsWidgetAddresses() {
        val updated = DikcizNotificationPolicyUx.AppPolicy(
            packageName = "com.example.chat",
            mode = DikcizPrivileged.MODE_FULL,
            replyAllowed = true,
            actionsAllowed = false,
            mediaAllowed = true,
        )
        val patch = DikcizNotificationPolicyUx.patch(
            policy(), updated,
        ).getJSONObject("notificationPolicy")
        val apps = patch.getJSONObject("apps")
        assertEquals("full", apps.getString("com.example.mail"))
        assertEquals("hidden", apps.getString("com.example.bank"))
        assertEquals("full", apps.getString("com.example.chat"))
        assertEquals(
            setOf("com.example.mail", "com.example.chat"),
            patch.getJSONArray("replyAllowedApps").let { array ->
                (0 until array.length()).map { array.getString(it) }
                    .toSet()
            },
        )
        // Actions toggled off for chat; nobody else had it.
        assertEquals(0, patch.getJSONArray("actionAllowedApps").length())
        assertEquals(
            setOf("com.example.music", "com.example.chat"),
            patch.getJSONArray("mediaAllowedApps").let { array ->
                (0 until array.length()).map { array.getString(it) }
                    .toSet()
            },
        )
        // Untouched collections stay out of the patch.
        assertFalse(patch.has("importantWidgetAddresses"))
        assertFalse(patch.has("defaultMode"))
    }

    @Test
    fun metadataChoiceRemovesTheOverride() {
        val reset = DikcizNotificationPolicyUx.AppPolicy(
            packageName = "com.example.mail",
            mode = DikcizPrivileged.MODE_METADATA,
            replyAllowed = false,
            actionsAllowed = false,
            mediaAllowed = false,
        )
        assertTrue(reset.isDefault)
        val patch = DikcizNotificationPolicyUx.patch(
            policy(), reset,
        ).getJSONObject("notificationPolicy")
        assertFalse(patch.getJSONObject("apps").has("com.example.mail"))
        assertEquals(
            0, patch.getJSONArray("replyAllowedApps").length(),
        )
        // The bank's Hidden override survives.
        assertEquals(
            "hidden",
            patch.getJSONObject("apps").getString("com.example.bank"),
        )
    }

    // ---- bridge UX -------------------------------------------------

    @Test
    fun everyBridgeRowExplainsWhatWherePrereqsAndTest() {
        val rows = DikcizBridgeUx.rows(resources, DikcizBridgeUx.Input())
        assertEquals(
            DikcizBridges.BRIDGES, rows.map { it.bridge },
        )
        for (row in rows) {
            assertTrue(row.whatChanged.isNotBlank())
            assertTrue(row.whereAppears.isNotBlank())
            assertTrue(row.prereqs.isNotEmpty())
            assertTrue(row.test.label.startsWith("Test:"))
            // Everything off/absent: every test is blocked
            // with a plain reason, never silently disabled.
            assertTrue(row.test.blockedReason!!.isNotBlank())
        }
        val termux = rows.first { it.bridge == "termux" }
        assertTrue(
            termux.checklistText(resources).contains("allow-external-apps"),
        )
        assertTrue(
            termux.checklistText(resources).contains("Unknown:"),
        )
    }

    @Test
    fun termuxTestBlockedReasonsNameTheGrantRoute() {
        val noPermission = DikcizBridgeUx.row(
            resources,
            DikcizBridgeUx.Input(
                termuxEnabled = true, termuxInstalled = true,
            ),
            "termux",
        )
        assertTrue(
            noPermission.test.blockedReason!!
                .contains("RUN_COMMAND"),
        )
        assertTrue(
            noPermission.test.blockedReason!!
                .contains("cannot grant it from its own UI"),
        )
        val ready = DikcizBridgeUx.row(
            resources,
            DikcizBridgeUx.Input(
                termuxEnabled = true,
                termuxInstalled = true,
                termuxPermissionGranted = true,
                termuxRoots = listOf("/data/data/com.termux/files/home"),
            ),
            "termux",
        )
        assertNull(ready.test.blockedReason)
        assertTrue(ready.whereAppears.contains("files/home"))
        // allow-external-apps stays honestly Unknown until a run.
        assertTrue(
            ready.prereqs.any {
                it.state == DikcizBridgeUx.PrereqState.Unknown &&
                    it.label.contains("allow-external-apps")
            },
        )
    }

    @Test
    fun taskerRowIsGeneralBridgeWithLegacyNotice() {
        val base = DikcizBridgeUx.Input(
            taskerEnabled = true,
            taskerInstalled = true,
            taskerPermissionGranted = true,
        )
        val ready = DikcizBridgeUx.row(resources, base, "tasker")
        // No allowlist prerequisite: test asks for a task name.
        assertNull(ready.test.blockedReason)
        assertTrue(ready.whatChanged.contains("any named"))
        assertTrue(
            ready.prereqs.none {
                it.label.contains("allowlist", ignoreCase = true)
            },
        )
        val legacy = DikcizBridgeUx.row(
            resources,
            base.copy(
                taskerLegacyAllowedTasks = listOf("Morning"),
                taskerLegacyInboundEnabled = true,
                taskerLastRun = "\"Morning\" submitted",
            ),
            "tasker",
        )
        assertTrue(legacy.whereAppears.contains("Morning"))
        assertTrue(legacy.whereAppears.contains("allowlisted"))
        assertTrue(legacy.whereAppears.contains("Inbound"))
        assertTrue(legacy.whereAppears.contains("Last run"))
        val off = DikcizBridgeUx.row(
            resources,
            base.copy(taskerEnabled = false), "tasker",
        )
        assertTrue(
            off.test.blockedReason!!.contains("Turn the Tasker"),
        )
    }

    @Test
    fun museAndShareRowsReflectLiveState() {
        val input = DikcizBridgeUx.Input(
            museEnabled = true,
            museInstalled = true,
            museLaunchable = true,
            shareEnabled = true,
            shareDestinationLabels = listOf("Ask Muse"),
            shareInboxCount = 0,
        )
        assertNull(
            DikcizBridgeUx.row(resources, input, "muse").test.blockedReason,
        )
        val share = DikcizBridgeUx.row(resources, input, "share")
        assertNull(share.test.blockedReason)
        assertTrue(share.whereAppears.contains("Ask Muse"))
        assertTrue(
            DikcizBridgeUx.shareInboxText(resources, 0).contains("empty"),
        )
        assertEquals(
            "Share inbox: 1 pending item.",
            DikcizBridgeUx.shareInboxText(resources, 1),
        )
        assertEquals(
            "Share inbox: 3 pending items.",
            DikcizBridgeUx.shareInboxText(resources, 3),
        )
    }

    @Test
    fun testResultsArePlainAndHonest() {
        assertTrue(
            DikcizBridgeUx.testResultText(
                resources,
                DikcizBridgeUx.TestAction.TermuxEcho,
                JSONObject()
                    .put("state", "completed")
                    .put(
                        "stdout",
                        DikcizBridgeUx.TERMUX_ECHO_TEXT + "\n",
                    ),
                null,
            ).contains("Test passed"),
        )
        assertTrue(
            DikcizBridgeUx.testResultText(
                resources,
                DikcizBridgeUx.TestAction.TermuxEcho,
                JSONObject()
                    .put("externalAppsDisabled", true),
                null,
            ).contains("allow-external-apps"),
        )
        assertTrue(
            DikcizBridgeUx.testResultText(
                resources,
                DikcizBridgeUx.TestAction.TermuxEcho,
                JSONObject().put("state", "timeout"),
                null,
            ).contains("inconclusive"),
        )
        // Tasker completion is never claimed.
        val tasker = DikcizBridgeUx.testResultText(
            resources,
            DikcizBridgeUx.TestAction.TaskerRun,
            JSONObject().put("taskName", "Morning"),
            null,
        )
        assertTrue(tasker.contains("does not confirm"))
        assertTrue(
            DikcizBridgeUx.testResultText(
                resources,
                DikcizBridgeUx.TestAction.MuseOpen,
                null, "not installed",
            ).startsWith("Test failed:"),
        )
    }

    @Test
    fun corruptStateBlocksEveryTest() {
        val rows = DikcizBridgeUx.rows(
            resources,
            DikcizBridgeUx.Input(
                corrupt = true,
                termuxEnabled = true,
                termuxInstalled = true,
                termuxPermissionGranted = true,
                museEnabled = true,
                museInstalled = true,
                museLaunchable = true,
                shareEnabled = true,
            ),
        )
        for (row in rows) {
            assertTrue(
                row.test.blockedReason!!.contains("corrupt"),
            )
        }
    }
}
