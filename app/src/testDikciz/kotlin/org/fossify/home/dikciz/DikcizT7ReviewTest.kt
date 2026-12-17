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
 * T7 review blockers B1/B2 plus the cheap media fixes:
 * privileged undo restores through the forward operation's
 * enrolment/confirmation/caps/selector/policy checks and refuses
 * safe mode; gate+dormant rechecks on accessibility window
 * events, image streams, snapshot sections and retained replay;
 * media script-holder enumeration, hidden mode trumping
 * media-allowed, and track-duration content gating.
 */
class DikcizT7ReviewTest {
    @Before
    fun installDefaults() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = false
        DikcizPrivileged.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizPrivileged.resetForTest()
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

    private fun entry(
        operation: String,
        target: JSONObject,
        before: JSONObject,
        after: JSONObject = JSONObject(),
    ) = DikcizPrivileged.UndoEntry(
        undoId = "u1", at = 1, actorLabel = "aaaaaaaaaaaaaaaa",
        operation = operation, summary = "test",
        target = target, before = before, after = after,
    )

    // ---- B1: forward request synthesis ---------------------------

    @Test
    fun undoForwardRequestMatrix() {
        val disable = DikcizPrivilegedExecution.undoForwardRequest(
            entry(
                DikcizPrivileged.TYPE_APP_STATE,
                JSONObject().put("packageName", "com.example.app"),
                JSONObject().put("enabled", false),
            ),
        )!!
        assertEquals("disable", disable.getString("action"))
        assertEquals("com.example.app", disable.getString("packageName"))

        val grant = DikcizPrivilegedExecution.undoForwardRequest(
            entry(
                DikcizPrivileged.TYPE_PERMISSION,
                JSONObject().put("packageName", "com.example.app")
                    .put("permission", "android.permission.CAMERA"),
                JSONObject().put("granted", true),
            ),
        )!!
        assertEquals("grant", grant.getString("action"))

        val appops = DikcizPrivilegedExecution.undoForwardRequest(
            entry(
                DikcizPrivileged.TYPE_APPOPS,
                JSONObject().put("packageName", "com.example.app")
                    .put("op", "wakeLock"),
                JSONObject().put("mode", "ignore"),
            ),
        )!!
        assertEquals("ignore", appops.getString("mode"))

        // Role undo targets the previous holder, as the forward
        // role call would.
        val role = DikcizPrivilegedExecution.undoForwardRequest(
            entry(
                DikcizPrivileged.TYPE_ROLE,
                JSONObject().put("role", "home")
                    .put("packageName", "com.new.launcher")
                    .put("previousHolder", "com.old.launcher"),
                JSONObject(),
            ),
        )!!
        assertEquals("com.old.launcher", role.getString("packageName"))
        assertEquals("home", role.getString("role"))

        val setting = DikcizPrivilegedExecution.undoForwardRequest(
            entry(
                DikcizPrivileged.TYPE_SETTING,
                JSONObject().put("settingId", "windowAnimationScale"),
                JSONObject().put("storedValue", "0.5"),
            ),
        )!!
        assertEquals(0.5, setting.getDouble("value"), 0.0)
    }

    @Test
    fun undoForwardRequestRejectsTamperedEntries() {
        for (tampered in listOf(
            entry(
                DikcizPrivileged.TYPE_APP_STATE,
                JSONObject().put("packageName", "not a package"),
                JSONObject().put("enabled", true),
            ),
            entry(
                DikcizPrivileged.TYPE_APP_STATE,
                JSONObject().put("packageName", "com.example.app"),
                JSONObject().put("enabled", "yes"),
            ),
            entry(
                DikcizPrivileged.TYPE_PERMISSION,
                JSONObject().put("packageName", "com.example.app")
                    .put("permission", "CAMERA"),
                JSONObject().put("granted", true),
            ),
            entry(
                DikcizPrivileged.TYPE_APPOPS,
                JSONObject().put("packageName", "com.example.app")
                    .put("op", "camera"),
                JSONObject().put("mode", "allow"),
            ),
            entry(
                DikcizPrivileged.TYPE_APPOPS,
                JSONObject().put("packageName", "com.example.app")
                    .put("op", "wakeLock"),
                JSONObject().put("mode", "sometimes"),
            ),
            entry(
                DikcizPrivileged.TYPE_ROLE,
                JSONObject().put("role", "wallet")
                    .put("previousHolder", "com.example.app"),
                JSONObject(),
            ),
            entry(
                DikcizPrivileged.TYPE_SETTING,
                JSONObject().put("settingId", "windowAnimationScale"),
                JSONObject().put("storedValue", "0.7"),
            ),
            entry(
                DikcizPrivileged.TYPE_SETTING,
                JSONObject().put(
                    "settingId", "enabledAccessibilityServices",
                ),
                JSONObject().put("storedValue", "com.evil/.Service"),
            ),
        )) {
            assertNull(
                tampered.operation,
                DikcizPrivilegedExecution.undoForwardRequest(tampered),
            )
        }
    }

    @Test
    fun undoCapAndConfirmationFollowForwardClass() {
        fun plan(
            operation: String,
            target: JSONObject,
            before: JSONObject,
            launcher: Boolean = false,
        ): Pair<String?, Pair<String, String>?> {
            val undoEntry = entry(operation, target, before)
            val forward = DikcizPrivilegedExecution
                .undoForwardRequest(undoEntry)!!
            return DikcizPrivilegedExecution
                .undoCapClass(undoEntry, forward) to
                DikcizPrivilegedExecution.undoConfirmationPlan(
                    undoEntry, forward, launcher,
                )
        }
        // Undoing an enable is a disable: daily cap, and phone
        // confirmation when the package is launcher/IME/telephony.
        val (disableCap, disableConfirm) = plan(
            DikcizPrivileged.TYPE_APP_STATE,
            JSONObject().put("packageName", "com.example.app"),
            JSONObject().put("enabled", false),
            launcher = true,
        )
        assertEquals("disable", disableCap)
        assertNotNull(disableConfirm)
        assertEquals(
            DikcizBridges.sha256Hex(
                "appState|com.example.app|disable",
            ),
            disableConfirm!!.first,
        )
        val (plainDisableCap, plainDisableConfirm) = plan(
            DikcizPrivileged.TYPE_APP_STATE,
            JSONObject().put("packageName", "com.example.app"),
            JSONObject().put("enabled", false),
        )
        assertEquals("disable", plainDisableCap)
        assertNull(plainDisableConfirm)
        // Undoing a disable is an enable: no destructive cap, no
        // confirmation.
        val (enableCap, enableConfirm) = plan(
            DikcizPrivileged.TYPE_APP_STATE,
            JSONObject().put("packageName", "com.example.app"),
            JSONObject().put("enabled", true),
            launcher = true,
        )
        assertNull(enableCap)
        assertNull(enableConfirm)
        // Undoing a revoke is a grant: cap + confirmation with the
        // forward digest. Undoing a grant is a plain revoke.
        val (grantCap, grantConfirm) = plan(
            DikcizPrivileged.TYPE_PERMISSION,
            JSONObject().put("packageName", "com.example.app")
                .put("permission", "android.permission.CAMERA"),
            JSONObject().put("granted", true),
        )
        assertEquals("permissionGrant", grantCap)
        assertEquals(
            DikcizBridges.sha256Hex(
                "permission|com.example.app|" +
                    "android.permission.CAMERA|grant",
            ),
            grantConfirm!!.first,
        )
        val (revokeCap, revokeConfirm) = plan(
            DikcizPrivileged.TYPE_PERMISSION,
            JSONObject().put("packageName", "com.example.app")
                .put("permission", "android.permission.CAMERA"),
            JSONObject().put("granted", false),
        )
        assertNull(revokeCap)
        assertNull(revokeConfirm)
        // Home role restore confirms; other roles do not.
        val (_, homeConfirm) = plan(
            DikcizPrivileged.TYPE_ROLE,
            JSONObject().put("role", "home")
                .put("previousHolder", "com.old.launcher"),
            JSONObject(),
        )
        assertEquals(
            DikcizBridges.sha256Hex("role|home|com.old.launcher"),
            homeConfirm!!.first,
        )
        val (_, smsConfirm) = plan(
            DikcizPrivileged.TYPE_ROLE,
            JSONObject().put("role", "sms")
                .put("previousHolder", "com.example.sms"),
            JSONObject(),
        )
        assertNull(smsConfirm)
    }

    @Test
    fun undoForwardTargetChecksEnrolmentAndFloors() {
        val permissionEntry = entry(
            DikcizPrivileged.TYPE_PERMISSION,
            JSONObject().put("packageName", "com.example.app")
                .put("permission", "android.permission.CAMERA"),
            JSONObject().put("granted", true),
        )
        val forward = DikcizPrivilegedExecution
            .undoForwardRequest(permissionEntry)!!
        // Unenrolled restore target: refused exactly as forward.
        assertCode(DikcizPrivileged.ERROR_NOT_ENROLLED) {
            DikcizPrivilegedExecution.requireUndoForwardTarget(
                permissionEntry, forward,
            )
        }
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                enrolments = listOf(
                    DikcizPrivileged.Enrolment(
                        "com.example.app", "permission",
                        "android.permission.CAMERA",
                    ),
                ),
            ),
        )
        DikcizPrivilegedExecution.requireUndoForwardTarget(
            permissionEntry, forward,
        )
        // Critical package floor applies to the restore too, even
        // if somehow enrolled.
        val criticalEntry = entry(
            DikcizPrivileged.TYPE_APP_STATE,
            JSONObject().put("packageName", "com.android.systemui"),
            JSONObject().put("enabled", false),
        )
        assertCode(DikcizPrivileged.ERROR_CRITICAL) {
            DikcizPrivilegedExecution.requireUndoForwardTarget(
                criticalEntry,
                DikcizPrivilegedExecution
                    .undoForwardRequest(criticalEntry)!!,
            )
        }
        // Role restore checks the previous holder's enrolment.
        val roleEntry = entry(
            DikcizPrivileged.TYPE_ROLE,
            JSONObject().put("role", "browser")
                .put("packageName", "com.new.browser")
                .put("previousHolder", "com.old.browser"),
            JSONObject(),
        )
        assertCode(DikcizPrivileged.ERROR_NOT_ENROLLED) {
            DikcizPrivilegedExecution.requireUndoForwardTarget(
                roleEntry,
                DikcizPrivilegedExecution
                    .undoForwardRequest(roleEntry)!!,
            )
        }
    }

    @Test
    fun undoSelectorGrantSeesForwardAction() {
        // A holder narrowed to revoke-only cannot undo a revoke
        // (which restores by granting); the forward request, not
        // the undoApply wrapper, decides.
        val revoker = scoped(
            setOf("command.privilegedPermission.action.revoke"),
        )
        val grantForward = DikcizPrivilegedExecution.undoForwardRequest(
            entry(
                DikcizPrivileged.TYPE_PERMISSION,
                JSONObject().put("packageName", "com.example.app")
                    .put("permission", "android.permission.CAMERA"),
                JSONObject().put("granted", true),
            ),
        )!!
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                revoker, DikcizPrivileged.TYPE_PERMISSION, grantForward,
            ),
        )
        val revokeForward = DikcizPrivilegedExecution
            .undoForwardRequest(
                entry(
                    DikcizPrivileged.TYPE_PERMISSION,
                    JSONObject().put("packageName", "com.example.app")
                        .put("permission", "android.permission.CAMERA"),
                    JSONObject().put("granted", false),
                ),
            )!!
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                revoker, DikcizPrivileged.TYPE_PERMISSION, revokeForward,
            ),
        )
    }

    @Test
    fun privilegedUndoRefusesSafeMode() {
        assertCode(DikcizActorPipeline.ERROR_DENIED) {
            DikcizPrivilegedExecution.requireUndoNotSafeMode(true)
        }
        DikcizPrivilegedExecution.requireUndoNotSafeMode(false)
        DikcizPrivilegedExecution.requireUndoNotSafeMode(null)
    }

    // ---- B2: event delivery gate/dormant/hidden ------------------

    private fun event(
        type: DikcizAutomationEventType,
        packageName: String,
    ) = DikcizAutomationEvent(
        type, "test", 1L, "key",
        JSONObject().put("packageName", packageName),
    )

    @Test
    fun windowEventDeliveryRechecksGateAndDormant() {
        val window = event(
            DikcizAutomationEventType.AccessibilityWindow,
            "com.example.app",
        )
        val script = DikcizActor.script(
            "s1", setOf("commandUiControl"),
        )
        // Gate off: no delivery, however the event was admitted.
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                script, window, emptySet(),
            ),
        )
        // Gate on: pre-existing script holder is dormant.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                ),
            ),
        )
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                script, window, emptySet(),
            ),
        )
        // Reaffirmed holder receives; hidden package never does.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                    reaffirmedHolders = setOf("script:s1"),
                ),
            ),
        )
        assertTrue(
            DikcizAutomationEventAccess.mayDeliver(
                script, window, emptySet(),
            ),
        )
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                script, window, setOf("com.example.app"),
            ),
        )
        // Post-epoch token receives; pre-epoch token does not.
        assertTrue(
            DikcizAutomationEventAccess.mayDeliver(
                scoped(setOf("events.read"), createdAt = 5_000),
                window, emptySet(),
            ),
        )
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                scoped(setOf("events.read"), createdAt = 4_999),
                window, emptySet(),
            ),
        )
    }

    @Test
    fun notificationAndMediaDeliveryRecheckPolicy() {
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                notification = DikcizPrivileged.GateState(
                    enabled = true, epoch = 0,
                ),
                notificationPolicy =
                    DikcizPrivileged.NotificationPolicy(
                        apps = mapOf(
                            "com.hidden.app" to "hidden",
                            "com.media.app" to "metadata",
                        ),
                        mediaAllowedApps = setOf(
                            "com.hidden.app", "com.media.app",
                        ),
                    ),
            ),
        )
        val actor = scoped(setOf("events.read"), createdAt = 1)
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                actor,
                event(
                    DikcizAutomationEventType.NotificationPosted,
                    "com.hidden.app",
                ),
                emptySet(),
            ),
        )
        // Hidden mode trumps media-allowed at delivery too.
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                actor,
                event(
                    DikcizAutomationEventType.MediaSession,
                    "com.hidden.app",
                ),
                emptySet(),
            ),
        )
        assertTrue(
            DikcizAutomationEventAccess.mayDeliver(
                actor,
                event(
                    DikcizAutomationEventType.MediaSession,
                    "com.media.app",
                ),
                emptySet(),
            ),
        )
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                actor,
                event(
                    DikcizAutomationEventType.MediaSession,
                    "com.other.app",
                ),
                emptySet(),
            ),
        )
    }

    // ---- B2: image stream actor binding --------------------------

    @Test
    fun imageStreamVisibilityIsActorBound() {
        val starter = scoped(setOf("command.imageStreamRead"))
        val other = scoped(
            setOf("command.imageStreamRead"),
            id = "bbbbbbbbbbbbbbbb",
        )
        assertTrue(
            DikcizImageStreams.visibleTo(starter.policyKey, starter),
        )
        assertFalse(
            DikcizImageStreams.visibleTo(starter.policyKey, other),
        )
        assertFalse(DikcizImageStreams.visibleTo(starter.policyKey, null))
        assertTrue(
            DikcizImageStreams.visibleTo(
                starter.policyKey, DikcizActor.ownerUi("home"),
            ),
        )
        // Wrapper of the starter matches by policy identity.
        assertTrue(
            DikcizImageStreams.visibleTo(
                starter.policyKey,
                DikcizActor.job("job1", starter),
            ),
        )
    }

    // ---- B2: snapshot gate recheck -------------------------------

    @Test
    fun snapshotSectionsCollapseWhenGateCloses() {
        val sections = JSONObject()
            .put(
                "notifications",
                JSONObject().put("available", true).put("count", 3),
            )
            .put(
                "foreground",
                JSONObject().put("package", "com.example.app")
                    .put("source", "accessibility")
                    .put("confidence", "exact"),
            )
        val actor = scoped(
            setOf("notifications.read", "apps.read"), createdAt = 1,
        )
        // Gates off (default): both sections collapse on read.
        val closed = DikcizStateSnapshot.filterSections(sections, actor)
        assertEquals(
            DikcizPrivileged.ERROR_DISABLED,
            closed.getJSONObject("notifications").getString("reason"),
        )
        assertTrue(
            closed.getJSONObject("foreground").isNull("package"),
        )
        // Gates on, post-epoch holder: sections survive.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 0,
                ),
                notification = DikcizPrivileged.GateState(
                    enabled = true, epoch = 0,
                ),
            ),
        )
        val open = DikcizStateSnapshot.filterSections(sections, actor)
        assertEquals(
            3, open.getJSONObject("notifications").getInt("count"),
        )
        assertEquals(
            "com.example.app",
            open.getJSONObject("foreground").getString("package"),
        )
        // Dormant script holder collapses even with gates open.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                ),
                notification = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                ),
            ),
        )
        val script = DikcizActor.script(
            "s1",
            setOf(
                "commandDataRead.notifications",
                "commandDataRead.usage",
            ),
        )
        val suspended = DikcizStateSnapshot.filterSections(
            sections, script,
        )
        assertEquals(
            DikcizPrivileged.ERROR_DISABLED,
            suspended.getJSONObject("notifications")
                .getString("reason"),
        )
        assertTrue(
            suspended.getJSONObject("foreground").isNull("package"),
        )
    }

    // ---- B2: retained replay visibility --------------------------

    @Test
    fun replayVisibilityRechecksHiddenAndPolicy() {
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                notificationPolicy =
                    DikcizPrivileged.NotificationPolicy(
                        apps = mapOf("com.hidden.app" to "hidden"),
                        mediaAllowedApps = setOf(
                            "com.hidden.app", "com.media.app",
                        ),
                    ),
            ),
        )
        val actor = scoped(setOf("events.read"), createdAt = 1)
        fun visible(
            type: DikcizAutomationEventType,
            packageName: String?,
            hidden: Set<String> = emptySet(),
        ) = DikcizEventReplayAccess.replayVisible(
            actor, type, packageName, hidden,
        )
        assertFalse(
            visible(
                DikcizAutomationEventType.AccessibilityWindow,
                "com.example.app", setOf("com.example.app"),
            ),
        )
        assertTrue(
            visible(
                DikcizAutomationEventType.AccessibilityWindow,
                "com.example.app",
            ),
        )
        assertFalse(
            visible(
                DikcizAutomationEventType.NotificationPosted,
                "com.hidden.app",
            ),
        )
        assertFalse(
            visible(
                DikcizAutomationEventType.MediaSession,
                "com.hidden.app",
            ),
        )
        assertTrue(
            visible(
                DikcizAutomationEventType.MediaSession,
                "com.media.app",
            ),
        )
        assertFalse(
            visible(
                DikcizAutomationEventType.MediaSession,
                "com.other.app",
            ),
        )
        assertEquals(
            "com.example.app",
            DikcizEventJournal.entryPackage(
                JSONObject().put(
                    "payload",
                    JSONObject().put(
                        "packageName", "com.example.app",
                    ),
                ).toString(),
            ),
        )
        assertNull(DikcizEventJournal.entryPackage("not json"))
    }

    // ---- cheap: enumeration, hidden trumps media, duration -------

    @Test
    fun scriptHolderEnumerationCoversEveryFeatureGrant() {
        // Every script bucket a feature command accepts must be
        // enumerated for dormant-holder reaffirmation; the media
        // read bucket was missing.
        for ((feature, commands) in
            DikcizPrivilegedCommands.FEATURE_COMMANDS) {
            val enumerated =
                DikcizPrivilegedCommands.FEATURE_SCRIPT_GRANTS
                    .getValue(feature)
            for (command in commands) {
                for (cell in DikcizCommandRegistry.cells(command)) {
                    val grant = cell.scriptGrant ?: continue
                    assertTrue(
                        "$feature $command $grant",
                        grant in enumerated,
                    )
                }
            }
        }
        assertTrue(
            "commandDataRead.media" in
                DikcizPrivilegedCommands.FEATURE_SCRIPT_GRANTS
                    .getValue(DikcizPrivileged.FEATURE_NOTIFICATION),
        )
    }

    @Test
    fun hiddenModeTrumpsMediaAllowed() {
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                notificationPolicy =
                    DikcizPrivileged.NotificationPolicy(
                        apps = mapOf("com.hidden.app" to "hidden"),
                        mediaAllowedApps = setOf(
                            "com.hidden.app", "com.media.app",
                        ),
                    ),
            ),
        )
        val actor = scoped(setOf("media.read"), createdAt = 1)
        assertFalse(
            DikcizNotificationAccess.mediaAllowed(
                actor, "com.hidden.app",
            ),
        )
        assertTrue(
            DikcizNotificationAccess.mediaAllowed(
                actor, "com.media.app",
            ),
        )
        // Direct owner-UI use stays local and unbound.
        assertTrue(
            DikcizNotificationAccess.mediaAllowed(
                DikcizActor.ownerUi("home"), "com.hidden.app",
            ),
        )
    }

    @Test
    fun mediaDurationIsContentNotMetadata() {
        val mediaEvent = DikcizAutomationEvent(
            DikcizAutomationEventType.MediaSession, "test", 1L, "key",
            JSONObject().put("packageName", "com.media.app")
                .put("title", "Song").put("artist", "Artist")
                .put("album", "Album")
                .put("durationMilliseconds", 213_000)
                .put("positionMilliseconds", 1_000),
        )
        fun policy(content: Boolean) = DikcizAutomationPolicy(
            id = "p", title = "p", enabled = true,
            capabilities = if (content) {
                setOf(
                    DikcizAutomationCapability.MediaSessionsMetadata,
                    DikcizAutomationCapability.MediaSessionsContent,
                )
            } else {
                setOf(
                    DikcizAutomationCapability.MediaSessionsMetadata,
                )
            },
            actions = emptySet(),
        )
        val metadataOnly = DikcizAutomationEventAccess.visibleEvent(
            policy(false), mediaEvent,
        )
        assertFalse(metadataOnly.payload.has("durationMilliseconds"))
        assertFalse(metadataOnly.payload.has("title"))
        val content = DikcizAutomationEventAccess.visibleEvent(
            policy(true), mediaEvent,
        )
        assertEquals(
            213_000,
            content.payload.getInt("durationMilliseconds"),
        )
        // Placed content and the journal strip it too.
        assertFalse(
            DikcizAutomationEventAccess.placedContentEvent(mediaEvent)
                .payload.has("durationMilliseconds"),
        )
        assertFalse(
            DikcizEventJournal.stripPayloadForJournal(
                mediaEvent.payload,
            ).has("durationMilliseconds"),
        )
    }
}
