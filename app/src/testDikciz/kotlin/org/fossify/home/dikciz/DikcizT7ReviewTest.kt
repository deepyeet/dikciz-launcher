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
 * T7 review blockers B2 plus the cheap media fixes:
 * gate+dormant rechecks on accessibility window events, image
 * streams, snapshot sections and retained replay; media
 * script-holder enumeration, hidden mode trumping
 * media-allowed, and track-duration content gating. (The B1
 * privileged-undo tests went with the Shizuku facade in
 * 0.52.0.)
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
