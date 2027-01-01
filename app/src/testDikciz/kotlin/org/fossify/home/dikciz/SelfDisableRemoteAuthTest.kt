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
 * Self-disable kill switch: any authenticated token disables
 * only itself with no grant (previously this needed the
 * credential-administration grant), descendants die with it,
 * the owner password pauses everything, and the phone is
 * refused. The caller is the verified credential, never a
 * request-supplied id.
 */
class SelfDisableRemoteAuthTest {

    @Test
    fun scopedTokenWithoutAdminGrantDisablesOnlyItself() {
        withFixture { fixture ->
            val scopedBearer = fixture.createToken(
                "scoped", listOf("ui.read"),
            )
            val otherBearer = fixture.createToken(
                "other", listOf("ui.read"),
            )
            assertNotNull(fixture.auth.resolve(scopedBearer))
            val result = fixture.auth.executeRemoteCommand(
                DikcizRemotePolicy.TYPE_TOKENS,
                scopedBearer,
                JSONObject().put("action", "selfDisable"),
            )
            assertEquals("selfDisable", result.getString("action"))
            assertFalse(result.getJSONObject("item").getBoolean("enabled"))
            assertNull(fixture.auth.resolve(scopedBearer))
            // Other tokens and the global switch are untouched.
            assertNotNull(fixture.auth.resolve(otherBearer))
            assertTrue(fixture.auth.status().enabled)
            // It cannot re-enable itself: it no longer resolves.
            try {
                fixture.auth.executeRemoteCommand(
                    DikcizRemotePolicy.TYPE_TOKENS,
                    scopedBearer,
                    JSONObject().put("action", "selfDisable"),
                )
                fail("disabled token must not resolve")
            // detekt: disabled token must not resolve; auth refusal is the assertion
            } catch (_: DikcizRemoteAccessAuthException) {
                // expected: auth required
            }
        }
    }

    @Test
    fun selfDisableCannotBeAimedAtAnotherToken() {
        withFixture { fixture ->
            val scopedBearer = fixture.createToken(
                "scoped", listOf("ui.read"),
            )
            val otherBearer = fixture.createToken(
                "other", listOf("ui.read"),
            )
            val otherId = fixture.auth.resolve(otherBearer)!!.id
            try {
                fixture.auth.executeRemoteCommand(
                    DikcizRemotePolicy.TYPE_TOKENS,
                    scopedBearer,
                    JSONObject()
                        .put("action", "selfDisable")
                        .put("id", otherId),
                )
                fail("selfDisable with an id must be rejected")
            // detekt: selfDisable aimed at another token is rejected; rejection is the assertion
            } catch (_: DikcizAutomationRequestException) {
                // validation: only the action field is accepted
            }
            assertNotNull(fixture.auth.resolve(otherBearer))
            assertNotNull(fixture.auth.resolve(scopedBearer))
        }
    }

    @Test
    fun descendantsDieWithSelfDisabledParent() {
        withFixture { fixture ->
            val parentBearer = fixture.createToken(
                "parent",
                listOf("ui.read", "command.remoteTokens"),
            )
            val child = fixture.auth.executeRemoteCommand(
                DikcizRemotePolicy.TYPE_TOKENS,
                parentBearer,
                JSONObject()
                    .put("action", "create")
                    .put("name", "child")
                    .put("permissions", JSONArray(listOf("ui.read"))),
            )
            val childBearer = "Bearer " +
                child.getString(DikcizRemotePolicy.KEY_TOKEN)
            assertNotNull(fixture.auth.resolve(childBearer))
            fixture.auth.executeRemoteCommand(
                DikcizRemotePolicy.TYPE_TOKENS,
                parentBearer,
                JSONObject().put("action", "selfDisable"),
            )
            assertNull(fixture.auth.resolve(parentBearer))
            assertNull(fixture.auth.resolve(childBearer))
        }
    }

    @Test
    fun ownerPasswordSelfDisablePausesEverything() {
        withFixture { fixture ->
            val scopedBearer = fixture.createToken(
                "scoped", listOf("ui.read"),
            )
            val result = fixture.auth.executeRemoteCommand(
                DikcizRemotePolicy.TYPE_TOKENS,
                OWNER_BEARER,
                JSONObject().put("action", "selfDisable"),
            )
            assertTrue(result.getBoolean("paused"))
            assertFalse(fixture.auth.status().enabled)
            assertNull(fixture.auth.resolve(scopedBearer))
            assertNull(fixture.auth.resolve(OWNER_BEARER))
            // Pause keeps tokens: phone resume reuses them.
            fixture.auth.setEnabledFromPhone(true)
            assertNotNull(fixture.auth.resolve(scopedBearer))
        }
    }

    @Test
    fun phoneCallerIsRefused() {
        withFixture { fixture ->
            fixture.createToken("scoped", listOf("ui.read"))
            try {
                fixture.auth.tokenCommandFromPhone(
                    JSONObject().put("action", "selfDisable"),
                )
                fail("phone selfDisable must be refused")
            // detekt: phone caller is refused selfDisable; refusal is the assertion
            } catch (_: DikcizRemoteAccessAuthException) {
                // expected
            }
            assertTrue(fixture.auth.status().enabled)
        }
    }

    @Test
    fun otherTokenActionsStillNeedTheAdminGrant() {
        withFixture { fixture ->
            val scopedBearer = fixture.createToken(
                "scoped", listOf("ui.read"),
            )
            for (action in listOf("list", "catalog", "create")) {
                try {
                    fixture.auth.executeRemoteCommand(
                        DikcizRemotePolicy.TYPE_TOKENS,
                        scopedBearer,
                        JSONObject().put("action", action),
                    )
                    fail("$action must still need the admin grant")
                // detekt: other token actions still need the admin grant; denial is the assertion
                } catch (_: DikcizAutomationRequestException) {
                    // grant denial (create also fails validation
                    // first; either way it does not execute)
                }
            }
            assertNotNull(fixture.auth.resolve(scopedBearer))
        }
    }

    @Test
    fun scopedCatalogueShowsOnlySelfDisable() {
        withFixture { fixture ->
            val scopedBearer = fixture.createToken(
                "scoped", listOf("ui.read"),
            )
            val access = fixture.auth.resolve(scopedBearer)!!
            val catalogue = DikcizRemotePolicy.filterCatalogue(
                DikcizMcpControlPlane.toolCatalogue(
                    includePermissions = false,
                ),
                access,
            )
            val tools = catalogue.getJSONArray("tools")
            val tokenTools = (0 until tools.length())
                .map { tools.getJSONObject(it) }
                .filter { it.getString("name") == "frecency_remote_tokens" }
            assertEquals(1, tokenTools.size)
            val properties = tokenTools.single()
                .getJSONObject("inputSchema")
                .getJSONObject("properties")
            assertEquals(
                listOf("action"),
                properties.keys().asSequence().toList(),
            )
            assertEquals(
                "selfDisable",
                properties.getJSONObject("action")
                    .getJSONArray("enum").getString(0),
            )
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
        override fun info(event: String, fields: Map<String, Any>) = Unit
        override fun warn(event: String, fields: Map<String, Any>) = Unit
    }

    private class Fixture(root: File) {
        val auth = DikcizRemoteAccessAuth(
            File(root, "private"),
            File(root, "legacy"),
            DikcizLogger("test-auth", File(root, "logs")),
            recordStorage = FileRecordStorage(),
            lineageStorage = MemoryLineageStorage(),
            logSink = CapturingLog(),
        )

        init {
            auth.setPasswordFromPhone(OWNER_PASSWORD.toCharArray())
        }

        fun createToken(name: String, permissions: List<String>): String {
            val created = auth.tokenCommandFromPhone(
                JSONObject()
                    .put("action", "create")
                    .put("name", name)
                    .put("permissions", JSONArray(permissions)),
            )
            return "Bearer " +
                created.getString(DikcizRemotePolicy.KEY_TOKEN)
        }
    }

    private fun withFixture(block: (Fixture) -> Unit) {
        val root = Files.createTempDirectory("dikciz-self-disable-test")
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
    }
}
