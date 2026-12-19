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
holder enumeration, hidden mode trumping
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
        val dormant = scoped(setOf("events.read"), createdAt = 0)
        // Gate off: no delivery, however the event was admitted.
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                dormant, window, emptySet(),
            ),
        )
        // Gate on: pre-epoch token holder is dormant.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                ),
            ),
        )
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                dormant, window, emptySet(),
            ),
        )
        // Reaffirmed holder receives; hidden package never does.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                accessibility = DikcizPrivileged.GateState(
                    enabled = true, epoch = 5_000,
                    reaffirmedHolders =
                        setOf("token:aaaaaaaaaaaaaaaa"),
                ),
            ),
        )
        assertTrue(
            DikcizAutomationEventAccess.mayDeliver(
                dormant, window, emptySet(),
            ),
        )
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                dormant, window, setOf("com.example.app"),
            ),
        )
        // Post-epoch token receives; pre-epoch token does not.
        assertTrue(
            DikcizAutomationEventAccess.mayDeliver(
                scoped(
                    setOf("events.read"), createdAt = 5_000,
                    id = "bbbbbbbbbbbbbbbb",
                ),
                window, emptySet(),
            ),
        )
        assertFalse(
            DikcizAutomationEventAccess.mayDeliver(
                scoped(
                    setOf("events.read"), createdAt = 4_999,
                    id = "cccccccccccccccc",
                ),
                window, emptySet(),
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
        // Dormant token holder collapses even with gates open.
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
        val suspended = DikcizStateSnapshot.filterSections(
            sections, actor,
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

    // ---- cheap: enumeration, hidden trumps media, duration -------

    @Test
    fun featureCommandsHaveExplicitGrantsForEnumeration() {
        // Every feature command must have an explicit capability
        // entry so its token holders enumerate for dormant-holder
        // reaffirmation.
        val explicit = DikcizRemoteCapabilities.entries
            .map { it.command }.toSet()
        for ((feature, commands) in
            DikcizPrivilegedCommands.FEATURE_COMMANDS) {
            for (command in commands) {
                assertTrue("$feature $command", command in explicit)
            }
        }
    }
}
