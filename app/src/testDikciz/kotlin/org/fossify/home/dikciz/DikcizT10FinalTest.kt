package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T10 final residuals (0.50.3): https publish retention gets
 * the same per-delete head re-check and final bundle-presence
 * verification as a folder target, the manifest a publish
 * writes is validated before anything is written, the stored
 * deviceId is canonicalised to the shape manifest validation
 * requires, and a non-sha256 recorded base never becomes a
 * manifest parentRevision.
 */
class DikcizT10FinalTest {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizLifecycle.resetForTest()
        DikcizLifecycleHealth.resetForTest()
    }

    // deviceId: UUID.fromString accepts uppercase and short
    // forms; those must canonicalise on load and on hand-out,
    // or the bundle name/manifest built from them fails the
    // strict manifest validation every reader applies.
    @Test
    fun deviceIdCanonicalises() {
        val canonical = "123e4567-e89b-12d3-a456-426614174000"
        assertEquals(
            canonical,
            DikcizLifecycle.canonicalDeviceId(
                "123E4567-E89B-12D3-A456-426614174000",
            ),
        )
        assertEquals(
            "00000001-0001-0001-0001-000000000001",
            DikcizLifecycle.canonicalDeviceId("1-1-1-1-1"),
        )
        assertEquals("", DikcizLifecycle.canonicalDeviceId(""))
        // Unparseable stays for validateState to refuse.
        assertEquals(
            "not-a-uuid",
            DikcizLifecycle.canonicalDeviceId("not-a-uuid"),
        )
        // Parse canonicalises a stored non-canonical id.
        val stored = DikcizLifecycle.State(
            deviceId = "123E4567-E89B-12D3-A456-426614174000",
        )
        assertEquals(
            canonical,
            DikcizLifecycle.parse(
                JSONObject(
                    DikcizLifecycle.toDocument(stored).toString(),
                ),
            ).deviceId,
        )
        // ensureDeviceId canonicalises and persists the result
        // instead of handing out the non-canonical form.
        DikcizLifecycle.resetForTest(stored)
        assertEquals(canonical, DikcizLifecycle.ensureDeviceId())
        assertEquals(canonical, DikcizLifecycle.state().deviceId)
        // A fresh id is minted canonical.
        DikcizLifecycle.resetForTest()
        val minted = DikcizLifecycle.ensureDeviceId()
        assertEquals(minted, DikcizLifecycle.canonicalDeviceId(minted))
    }
}
