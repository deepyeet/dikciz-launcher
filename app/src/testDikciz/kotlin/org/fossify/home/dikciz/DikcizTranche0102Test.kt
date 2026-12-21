package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
 * 0.102.0: MCP tile pause/resume. Pausing remote auth is
 * temporary and must never demand revoking access tokens
 * (owner hit "Revoke every access token before disabling"
 * trying to reboot a dead listener on 2026-12-20). Tokens
 * stay in the record, resolve() fails closed while paused,
 * resume reuses the same tokens, and both tile directions
 * restart the listeners/tsnet so off/on is the reboot path.
 * Only clearing authentication (deletes the record, tokens
 * included) still requires revoking first.
 *
 * FT-1 (PLAN.md v2): these are real runtime behavioral tests
 * against DikcizRemoteAccessAuth, replacing the former
 * source-text assertions. The auth record IO, token lineage
 * and log sink are injected through the seams in
 * DikcizRemoteAccessAuth because AtomicFile / Log are stubbed
 * on the JVM; production defaults are unchanged.
 */
class DikcizTranche0102Test {

    @Test
    fun mcpPausedStateKeepsTokensWording() {
        val paused = DikcizToggleLogic.mcpState(
            configured = true, enabled = false, valid = true,
        )
        assertEquals(false, paused.on)
        assertEquals(
            DikcizToggleAvailability.Available, paused.availability,
        )
        assertTrue(paused.detail.contains("paused"))
        assertTrue(paused.detail.contains("tokens kept"))
        val on = DikcizToggleLogic.mcpState(
            configured = true, enabled = true, valid = true,
        )
        assertEquals(true, on.on)
    }

    @Test
    fun phonePauseKeepsTokensAndFailsClosedUntilResume() {
        withFixture { fixture ->
            val scopedBearer = fixture.createScopedToken()
            assertNotNull(fixture.auth.resolve(scopedBearer))
            assertNotNull(fixture.auth.resolve(OWNER_BEARER))

            // Phone pause is idempotent and never demands
            // token revocation, however often it is tapped.
            fixture.auth.setEnabledFromPhone(false)
            fixture.auth.setEnabledFromPhone(false)

            // Token metadata survives the pause...
            val listed = fixture.auth.tokenCommandFromPhone(
                JSONObject().put("action", "list"),
            ).getJSONArray(DikcizRemotePolicy.KEY_TOKENS)
            assertEquals(1, listed.length())
            assertEquals(
                fixture.scopedTokenId,
                listed.getJSONObject(0)
                    .getString(DikcizRemotePolicy.KEY_ID),
            )
            // ...but every remote caller fails closed.
            assertNull(fixture.auth.resolve(OWNER_BEARER))
            assertNull(fixture.auth.resolve(scopedBearer))
            assertEquals(false, fixture.auth.status().enabled)
            assertTrue(fixture.auth.status().valid)

            // Resume reuses the very same token secret.
            fixture.auth.setEnabledFromPhone(true)
            assertNotNull(fixture.auth.resolve(scopedBearer))
            assertNotNull(fixture.auth.resolve(OWNER_BEARER))
        }
    }

    @Test
    fun clearPasswordStillRefusesWhileTokensExist() {
        withFixture { fixture ->
            fixture.createScopedToken()

            // Enabled and paused alike: clearing deletes the
            // tokens with the record, so it refuses until they
            // are revoked explicitly, and leaves the record
            // intact when it refuses.
            assertClearRefused(fixture)
            fixture.auth.setEnabledFromPhone(false)
            assertClearRefused(fixture)
            assertTrue(fixture.auth.status().configured)
            assertTrue(fixture.auth.status().valid)

            fixture.auth.tokenCommandFromPhone(
                JSONObject()
                    .put("action", "revoke")
                    .put(
                        DikcizRemotePolicy.KEY_ID,
                        fixture.scopedTokenId,
                    ),
            )
            fixture.auth.clearPasswordFromPhone()
            assertEquals(false, fixture.auth.status().configured)
            assertNull(fixture.auth.resolve(OWNER_BEARER))
        }
    }

    @Test
    fun remotePauseLogsOwnerActorIdAndTriggersRestartCallback() {
        withFixture { fixture ->
            val scopedBearer = fixture.createScopedToken()
            var callbackCount = 0
            DikcizRemoteAccessAuth.restartCallback = { callbackCount++ }
            try {
                // Scoped tokens can never pause: resume is
                // phone-only while paused, so a delegated token
                // must not be able to lock everyone out.
                try {
                    fixture.auth.executeRemoteCommand(
                        DikcizAutomationControlPlane
                            .TYPE_REMOTE_AUTH_DISABLE,
                        scopedBearer,
                    )
                    fail("scoped token must not pause remote auth")
                } catch (exception: DikcizAutomationRequestException) {
                    assertEquals(
                        DikcizRemotePolicy.ERROR_DENIED,
                        exception.code,
                    )
                }
                assertEquals(0, callbackCount)
                assertTrue(fixture.auth.status().enabled)

                val response = fixture.auth.executeRemoteCommand(
                    DikcizAutomationControlPlane
                        .TYPE_REMOTE_AUTH_DISABLE,
                    OWNER_BEARER,
                )
                assertEquals(false, response.getBoolean("enabled"))
                assertEquals(1, callbackCount)

                // The audit record names the owner, not the
                // generic remote actor: the actor is captured
                // before the pause write flips enabled=false
                // (after which resolve fails closed).
                val changed = fixture.log.events.filter {
                    it.first ==
                        DikcizRemoteAccessAuth
                            .EVENT_REMOTE_AUTH_CHANGED &&
                        it.second[
                            DikcizRemoteAccessAuth.FIELD_ENABLED
                        ] == false
                }
                assertEquals(1, changed.size)
                assertEquals(
                    DikcizRemoteAccessAuth.OWNER_ID,
                    changed.single().second[
                        DikcizRemoteAccessAuth.FIELD_ACTOR
                    ],
                )

                // Remote pause while already paused is refused
                // fail-closed, never idempotent: the owner
                // credential no longer resolves.
                try {
                    fixture.auth.executeRemoteCommand(
                        DikcizAutomationControlPlane
                            .TYPE_REMOTE_AUTH_DISABLE,
                        OWNER_BEARER,
                    )
                    fail("remote pause while paused must be refused")
                } catch (exception: DikcizRemoteAccessAuthException) {
                    assertEquals(
                        DikcizRemoteAccessAuth.ERROR_AUTH_REQUIRED,
                        exception.code,
                    )
                }
                assertEquals(1, callbackCount)
            } finally {
                DikcizRemoteAccessAuth.restartCallback = null
            }
        }
    }


    @Test
    fun ownerResolveVerifiesOnceOutsideLockAndTokenSkipsBcrypt() {
        withFixture { fixture ->
            val scopedBearer = fixture.createScopedToken()
            // Token resolve is digest-only: no bcrypt verify.
            val beforeToken = fixture.verifyCount.get()
            assertNotNull(fixture.auth.resolve(scopedBearer))
            assertEquals(beforeToken, fixture.verifyCount.get())

            // Hold the owner verify open mid-flight: status()
            // (the watchdog path) must answer while it runs,
            // proving bcrypt no longer holds the record lock.
            val verifyEntered = CountDownLatch(1)
            val releaseVerify = CountDownLatch(1)
            fixture.verifyHook = {
                verifyEntered.countDown()
                releaseVerify.await(10, TimeUnit.SECONDS)
            }
            val executor = Executors.newFixedThreadPool(2)
            try {
                val beforeOwner = fixture.verifyCount.get()
                val resolved = executor.submit<DikcizRemoteAccess?> {
                    fixture.auth.resolve(OWNER_BEARER)
                }
                assertTrue(verifyEntered.await(5, TimeUnit.SECONDS))
                val status = executor.submit<DikcizRemoteAccessAuthStatus> {
                    fixture.auth.status()
                }
                assertTrue(status.get(5, TimeUnit.SECONDS).enabled)
                releaseVerify.countDown()
                assertNotNull(resolved.get(5, TimeUnit.SECONDS))
                assertEquals(beforeOwner + 1, fixture.verifyCount.get())
            } finally {
                releaseVerify.countDown()
                fixture.verifyHook = null
                executor.shutdownNow()
            }

            // Unknown token-shaped secret falls through to the
            // owner verify exactly once, as before.
            val beforeUnknownToken = fixture.verifyCount.get()
            assertNull(
                fixture.auth.resolve(
                    "Bearer dkt1.0123456789abcdef." + "A".repeat(43),
                ),
            )
            assertEquals(beforeUnknownToken + 1, fixture.verifyCount.get())

            // Wrong password: exactly one verify, fail closed.
            val beforeWrong = fixture.verifyCount.get()
            assertNull(fixture.auth.resolve("Bearer wrong-password-123"))
            assertEquals(beforeWrong + 1, fixture.verifyCount.get())
        }
    }

    @Test
    fun recordChangeDuringVerifyRejectsGrant() {
        withFixture { fixture ->
            // Pause landing during the out-of-lock verify: the
            // password matches the snapshot, but the grant must
            // be rejected against the record as it now stands.
            val pauseOnce = AtomicBoolean(true)
            fixture.verifyHook = {
                if (pauseOnce.compareAndSet(true, false)) {
                    fixture.auth.setEnabledFromPhone(false)
                }
            }
            try {
                assertNull(fixture.auth.resolve(OWNER_BEARER))
            } finally {
                fixture.verifyHook = null
            }
            fixture.auth.setEnabledFromPhone(true)
            assertNotNull(fixture.auth.resolve(OWNER_BEARER))

            // Password rotation during verify likewise rejects
            // the old credential; the new one resolves.
            val rotateOnce = AtomicBoolean(true)
            fixture.verifyHook = {
                if (rotateOnce.compareAndSet(true, false)) {
                    fixture.auth.setPasswordFromPhone(
                        "rotated-password-456".toCharArray(),
                    )
                }
            }
            try {
                assertNull(fixture.auth.resolve(OWNER_BEARER))
            } finally {
                fixture.verifyHook = null
            }
            assertNull(fixture.auth.resolve(OWNER_BEARER))
            assertNotNull(
                fixture.auth.resolve("Bearer rotated-password-456"),
            )
        }
    }

    @Test
    fun threadedAccessStillEnforcesRevocation() {
        withFixture { fixture ->
            val scopedBearer = fixture.createScopedToken()
            val scopedAccess = fixture.auth.resolve(scopedBearer)
            assertNotNull(scopedAccess)
            val ownerAccess = fixture.auth.resolve(OWNER_BEARER)
            assertNotNull(ownerAccess)

            // Revoking the token kills the already-threaded
            // access: currency and executeRemoteCommand both
            // refuse it, no fresh resolve needed to notice.
            fixture.auth.tokenCommandFromPhone(
                JSONObject()
                    .put("action", "revoke")
                    .put(DikcizRemotePolicy.KEY_ID, fixture.scopedTokenId),
            )
            assertFalse(scopedAccess!!.isCurrent())
            try {
                fixture.auth.executeRemoteCommand(
                    DikcizRemotePolicy.TYPE_TOKENS,
                    scopedBearer,
                    JSONObject().put("action", "list"),
                    verifiedAccess = scopedAccess,
                )
                fail("revoked threaded access must be refused")
            } catch (exception: DikcizRemoteAccessAuthException) {
                assertEquals(
                    DikcizRemoteAccessAuth.ERROR_AUTH_REQUIRED,
                    exception.code,
                )
            }

            // Pausing kills threaded owner access the same way.
            fixture.auth.setEnabledFromPhone(false)
            assertFalse(ownerAccess!!.isCurrent())
            try {
                fixture.auth.executeRemoteCommand(
                    DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_DISABLE,
                    OWNER_BEARER,
                    verifiedAccess = ownerAccess,
                )
                fail("paused threaded owner access must be refused")
            } catch (exception: DikcizRemoteAccessAuthException) {
                assertEquals(
                    DikcizRemoteAccessAuth.ERROR_AUTH_REQUIRED,
                    exception.code,
                )
            }
        }
    }

    @Test
    fun executeRemoteCommandResolvesOnceOrNotAtAllWhenThreaded() {
        withFixture { fixture ->
            val before = fixture.verifyCount.get()
            fixture.auth.executeRemoteCommand(
                DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_DISABLE,
                OWNER_BEARER,
            )
            // One verify for the whole command (was: capability
            // check plus actor capture, both under the lock).
            assertEquals(before + 1, fixture.verifyCount.get())
            fixture.auth.setEnabledFromPhone(true)

            val ownerAccess = fixture.auth.resolve(OWNER_BEARER)
            assertNotNull(ownerAccess)
            val beforeThreaded = fixture.verifyCount.get()
            fixture.auth.executeRemoteCommand(
                DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_DISABLE,
                OWNER_BEARER,
                verifiedAccess = ownerAccess,
            )
            assertEquals(beforeThreaded, fixture.verifyCount.get())
        }
    }

    @Test
    fun parsedRecordCachedUntilFingerprintChanges() {
        withFixture { fixture ->
            val scopedBearer = fixture.createScopedToken()
            fixture.storage.readCount.set(0)
            val access = fixture.auth.resolve(scopedBearer)
            assertNotNull(access)
            assertNotNull(fixture.auth.resolve(OWNER_BEARER))
            assertTrue(fixture.auth.status().enabled)
            assertTrue(access!!.isCurrent())
            // Write-through cache: no record re-read/re-parse
            // across resolve, status and currency checks.
            assertEquals(0, fixture.storage.readCount.get())

            // An external writer flipping enabled invalidates
            // by fingerprint and fails closed immediately.
            val document = JSONObject(
                String(
                    Files.readAllBytes(fixture.recordFile.toPath()),
                    Charsets.UTF_8,
                ),
            )
            document.put("enabled", false)
            Files.write(
                fixture.recordFile.toPath(),
                document.toString().toByteArray(Charsets.UTF_8),
            )
            assertFalse(fixture.auth.status().enabled)
            assertTrue(fixture.storage.readCount.get() > 0)
            assertNull(fixture.auth.resolve(scopedBearer))
            assertFalse(access.isCurrent())
        }
    }

    private fun assertClearRefused(fixture: Fixture) {
        try {
            fixture.auth.clearPasswordFromPhone()
            fail("clearing with tokens present must be refused")
        } catch (exception: DikcizRemoteAccessAuthException) {
            assertTrue(
                exception.message.orEmpty()
                    .contains("Revoke every access token"),
            )
        }
    }

    /** Plain-file record IO standing in for AtomicFile. */
    private class FileRecordStorage :
        DikcizRemoteAccessAuth.RecordStorage {
        val readCount = AtomicInteger()

        override fun read(file: File): ByteArray? {
            readCount.incrementAndGet()
            return if (file.isFile) Files.readAllBytes(file.toPath()) else null
        }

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

    /** In-memory lineage: prepared/committed transitions run
     * for real; only the AtomicFile persistence is faked. */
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
        val log = CapturingLog()
        val storage = FileRecordStorage()
        val verifyCount = AtomicInteger()
        var verifyHook: (() -> Unit)? = null
        val recordFile: File
            get() = File(root, "private/control/remote-auth.json")
        val auth = DikcizRemoteAccessAuth(
            File(root, "private"),
            File(root, "legacy"),
            DikcizLogger("test-auth", File(root, "logs")),
            recordStorage = storage,
            lineageStorage = MemoryLineageStorage(),
            logSink = log,
            verifyObserver = {
                verifyCount.incrementAndGet()
                verifyHook?.invoke()
            },
        )
        var scopedTokenId: String? = null

        init {
            auth.setPasswordFromPhone(OWNER_PASSWORD.toCharArray())
        }

        /** Returns the scoped token's bearer header value. */
        fun createScopedToken(): String {
            val created = auth.tokenCommandFromPhone(
                JSONObject()
                    .put("action", "create")
                    .put("name", "scoped")
                    .put(
                        "permissions",
                        JSONArray(listOf("ui.read")),
                    ),
            )
            scopedTokenId = created
                .getJSONArray(DikcizRemotePolicy.KEY_TOKENS)
                .getJSONObject(0)
                .getString(DikcizRemotePolicy.KEY_ID)
            return "Bearer " +
                created.getString(DikcizRemotePolicy.KEY_TOKEN)
        }
    }

    private fun withFixture(block: (Fixture) -> Unit) {
        val root = Files.createTempDirectory("dikciz-auth-test")
            .toFile()
        try {
            block(Fixture(root))
        } finally {
            DikcizRemoteAccessAuth.restartCallback = null
            root.deleteRecursively()
        }
    }

    private companion object {
        const val OWNER_PASSWORD = "owner-password-123"
        const val OWNER_BEARER = "Bearer $OWNER_PASSWORD"
    }
}
