package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Timed enablement: a deadline on the global remote-auth
 * switch auto-pauses (tokens kept) when it passes. Expiry is
 * effective in status/resolve/isCurrent immediately and is
 * materialised into a persisted pause at first observation, so
 * clock rollback cannot revive the window. Deadline-free
 * records stay at the old format versions; a timed record is
 * v3, which older builds reject (fail closed) instead of
 * honouring the window forever.
 */
class TimedRemoteAuthTest {

    @Test
    fun timedWindowExpiresIntoPauseAndKeepsTokens() {
        withFixture { fixture ->
            val scopedBearer = fixture.createScopedToken()
            fixture.auth.setEnabledFromPhone(true, durationMs = HOUR_MS)
            val status = fixture.auth.status()
            assertTrue(status.enabled)
            assertEquals(fixture.now + HOUR_MS, status.enabledUntil)
            assertNotNull(fixture.auth.resolve(scopedBearer))
            val access = fixture.auth.resolve(scopedBearer)
            assertNotNull(access)
            assertTrue(access!!.isCurrent())

            fixture.now += HOUR_MS
            // Effective immediately, before any materialisation.
            assertFalse(access.isCurrent())
            assertNull(fixture.auth.resolve(scopedBearer))
            assertNull(fixture.auth.resolve(OWNER_BEARER))
            val expired = fixture.auth.status()
            assertFalse(expired.enabled)
            assertEquals("disabled", expired.state)
            assertEquals(0L, expired.enabledUntil)
            assertTrue(
                fixture.log.events.any {
                    it.first ==
                        DikcizRemoteAccessAuth.EVENT_REMOTE_AUTH_EXPIRED
                },
            )
            // Materialised: rolling the clock back revives nothing.
            fixture.now -= HOUR_MS
            assertFalse(fixture.auth.status().enabled)
            assertNull(fixture.auth.resolve(scopedBearer))
            // Tokens kept: plain resume reuses the same token.
            fixture.auth.setEnabledFromPhone(true)
            assertNotNull(fixture.auth.resolve(scopedBearer))
            assertEquals(0L, fixture.auth.status().enabledUntil)
        }
    }

    @Test
    fun deadlineFreeRecordStaysOldVersionAndTimedIsV3() {
        withFixture { fixture ->
            fixture.createScopedToken()
            assertEquals(2, fixture.recordVersion())
            fixture.auth.setEnabledFromPhone(true, durationMs = HOUR_MS)
            assertEquals(3, fixture.recordVersion())
            assertEquals(
                fixture.now + HOUR_MS,
                fixture.recordDocument().getLong("enabledUntil"),
            )
            // Pause clears the deadline and returns to v2.
            fixture.auth.setEnabledFromPhone(false)
            assertEquals(2, fixture.recordVersion())
            assertFalse(fixture.recordDocument().has("enabledUntil"))
        }
    }

    @Test
    fun malformedTimedRecordsFailClosed() {
        withFixture { fixture ->
            fixture.auth.setEnabledFromPhone(true, durationMs = HOUR_MS)
            val good = fixture.recordDocument()
            // Unknown version (what an old build sees in v3, and
            // what this build must see in a future v4).
            fixture.writeRecord(
                JSONObject(good.toString()).put("version", 4),
            )
            assertFalse(fixture.auth.status().valid)
            assertNull(fixture.auth.resolve(OWNER_BEARER))
            // Deadline smuggled into a v2 record.
            fixture.writeRecord(
                JSONObject(good.toString()).put("version", 2),
            )
            assertFalse(fixture.auth.status().valid)
            // Non-positive deadline.
            fixture.writeRecord(
                JSONObject(good.toString()).put("enabledUntil", 0),
            )
            assertFalse(fixture.auth.status().valid)
            assertNull(fixture.auth.resolve(OWNER_BEARER))
        }
    }

    @Test
    fun ownerRemoteEnableAcceptsDurationAndRejectsBadOnes() {
        withFixture { fixture ->
            val result = fixture.auth.executeRemoteCommand(
                DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_ENABLE,
                OWNER_BEARER,
                JSONObject().put("durationMinutes", 90),
            )
            assertTrue(result.getBoolean("enabled"))
            assertEquals(
                fixture.now + 90 * 60_000L,
                result.getLong("enabledUntil"),
            )
            // Indefinite enable clears an existing deadline.
            val indefinite = fixture.auth.executeRemoteCommand(
                DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_ENABLE,
                OWNER_BEARER,
                JSONObject(),
            )
            assertEquals(0L, indefinite.getLong("enabledUntil"))
            for (bad in listOf(0, -1, 10_081)) {
                try {
                    fixture.auth.executeRemoteCommand(
                        DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_ENABLE,
                        OWNER_BEARER,
                        JSONObject().put("durationMinutes", bad),
                    )
                    fail("durationMinutes=$bad must be rejected")
                // detekt: durationMinutes outside 1..10080 is rejected; rejection is the assertion
                } catch (_: DikcizAutomationRequestException) {
                    // strictInteger validation failure
                }
            }
            // A deadline on disable is rejected, not ignored.
            try {
                fixture.auth.executeRemoteCommand(
                    DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_DISABLE,
                    OWNER_BEARER,
                    JSONObject().put("durationMinutes", 5),
                )
                fail("durationMinutes on disable must be rejected")
            // detekt: a deadline on disable is rejected, not ignored; rejection is the assertion
            } catch (_: DikcizRemoteAccessAuthException) {
                // expected
            }
            assertTrue(fixture.auth.status().enabled)
        }
    }

    @Test
    fun scopedTokenCannotSetDeadline() {
        withFixture { fixture ->
            val scopedBearer = fixture.createScopedToken()
            try {
                fixture.auth.executeRemoteCommand(
                    DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_ENABLE,
                    scopedBearer,
                    JSONObject().put("durationMinutes", 5),
                )
                fail("scoped enable must stay owner-only")
            // detekt: scoped token setting a deadline is refused; grant denial is the assertion
            } catch (_: DikcizAutomationRequestException) {
                // grant check denial
            }
            assertEquals(0L, fixture.auth.status().enabledUntil)
        }
    }

    @Test
    fun passwordSetClearsDeadline() {
        withFixture { fixture ->
            fixture.auth.setEnabledFromPhone(true, durationMs = HOUR_MS)
            fixture.auth.setPasswordFromPhone(
                "replacement-passphrase-99".toCharArray(),
            )
            val status = fixture.auth.status()
            assertTrue(status.enabled)
            assertEquals(0L, status.enabledUntil)
        }
    }

    private class FileRecordStorage :
        DikcizRemoteAccessAuth.RecordStorage {
        override fun read(file: File): ByteArray? =
            if (file.isFile) Files.readAllBytes(file.toPath()) else null

        override fun write(file: File, bytes: ByteArray) {
            val parent = file.parentFile
            if (!parent.exists()) parent.mkdirs()
            val temporary = File(parent, file.name + ".tmp")
            Files.write(temporary.toPath(), bytes)
            Files.move(
                temporary.toPath(), file.toPath(),
                ATOMIC_MOVE, REPLACE_EXISTING,
            )
        }

        override fun delete(file: File): Boolean =
            Files.deleteIfExists(file.toPath())
    }

    private class MemoryLineageStorage :
        DikcizRemoteAccessAuth.LineageStorage {
        private var state: DikcizTokenLineageStore.State? = null
        override fun read(): DikcizTokenLineageStore.State? = state
        override fun write(state: DikcizTokenLineageStore.State) {
            this.state = state
        }
    }

    private class CapturingLog : DikcizRemoteAccessAuth.LogSink {
        val events = mutableListOf<Pair<String, Map<String, Any>>>()
        override fun info(event: String, fields: Map<String, Any>) {
            events.add(event to fields)
        }

        override fun warn(event: String, fields: Map<String, Any>) {
            events.add(event to fields)
        }
    }

    private class Fixture(private val root: File) {
        var now: Long = 1_800_000_000_000L
        val log = CapturingLog()
        val recordFile: File
            get() = File(root, "private/control/remote-auth.json")
        val auth = DikcizRemoteAccessAuth(
            File(root, "private"),
            File(root, "legacy"),
            DikcizLogger("test-auth", File(root, "logs")),
            recordStorage = FileRecordStorage(),
            lineageStorage = MemoryLineageStorage(),
            logSink = log,
            clock = { now },
        )

        init {
            auth.setPasswordFromPhone(OWNER_PASSWORD.toCharArray())
        }

        fun createScopedToken(): String {
            val created = auth.tokenCommandFromPhone(
                JSONObject()
                    .put("action", "create")
                    .put("name", "scoped")
                    .put("permissions", JSONArray(listOf("ui.read"))),
            )
            return "Bearer " +
                created.getString(DikcizRemotePolicy.KEY_TOKEN)
        }

        fun recordDocument(): JSONObject =
            JSONObject(recordFile.readText(Charsets.UTF_8))

        fun recordVersion(): Int = recordDocument().getInt("version")

        fun writeRecord(document: JSONObject) {
            recordFile.writeText(document.toString(), Charsets.UTF_8)
            // Same-length rewrites must still invalidate the
            // parsed-record cache fingerprint.
            recordFile.setLastModified(
                recordFile.lastModified() + 10_000,
            )
        }
    }

    private fun withFixture(block: (Fixture) -> Unit) {
        val root = Files.createTempDirectory("dikciz-timed-auth-test")
            .toFile()
        try {
            block(Fixture(root))
        } finally {
            DikcizRemoteAccessAuth.restartCallback = null
            root.deleteRecursively()
        }
    }

    private companion object {
        const val OWNER_PASSWORD = "invented-owner-passphrase-42"
        const val OWNER_BEARER = "Bearer $OWNER_PASSWORD"
        const val HOUR_MS = 3_600_000L
    }
}
