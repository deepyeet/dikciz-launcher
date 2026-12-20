package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun pauseNeverRequiresRevokingTokens() {
        val auth = source("DikcizRemoteAccessAuth.kt")
        // The old disable guard is gone entirely.
        assertFalse(auth.contains("requireMayDisable"))
        assertFalse(
            auth.contains(
                "before disabling or clearing authentication",
            ),
        )
        // A disabled record carrying tokens parses as the
        // valid paused state, never as invalid (which would
        // brick resume).
        assertFalse(auth.contains("!enabled && parsed.isNotEmpty()"))
        // Clearing still guards: it deletes tokens with the
        // record, so revocation stays explicit there.
        assertTrue(auth.contains("requireMayClear"))
        assertTrue(
            auth.contains(
                "Revoke every access token before clearing " +
                    "authentication (pausing keeps them)",
            ),
        )
        // Fail-closed while paused is unchanged.
        assertTrue(auth.contains("if (!record.enabled) return null"))
    }

    @Test
    fun tilePauseResumeRestartsListeners() {
        val dock = source("DikcizDockToggles.kt")
        assertTrue(dock.contains("restartControlPlanes()"))
        assertTrue(
            dock.contains(
                "MCP paused; tokens kept, tap again to resume",
            ),
        )
        assertTrue(
            dock.contains("MCP resumed; listeners restarting"),
        )
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(
            activity.contains(
                "restartControlPlanes = { restartControlPlanes() }",
            ),
        )
        assertTrue(activity.contains("\"Pause MCP?\""))
        assertTrue(activity.contains("tokens are kept, not revoked"))
    }

    @Test
    fun remotePauseIsOwnerOnly() {
        // Pause is one-way from remote (resume is phone-only
        // while paused), so scoped grants must be inert or a
        // delegated token could lock everyone out.
        val policy = source("DikcizRemotePolicy.kt")
        assertTrue(
            policy.contains(
                "setOf(\"remoteAuthEnable\", \"remoteAuthDisable\")",
            ),
        )
        val auth = source("DikcizRemoteAccessAuth.kt")
        assertTrue(auth.contains("restartCallback?.invoke()"))
    }

    private fun source(name: String): String {
        val relative =
            "src/dikciz/kotlin/org/fossify/home/dikciz/$name"
        val file = listOf(File(relative), File("app/$relative"))
            .firstOrNull { it.isFile }
        assertTrue("source $name not found", file != null)
        return file!!.readText()
    }
}
