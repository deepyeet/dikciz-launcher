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

    // parentRevision gate: only the exact sha256 revision
    // shape may be written; a legacy recorded base becomes an
    // empty parent rather than a head no reader accepts.
    @Test
    fun parentRevisionIsSha256Gated() {
        val remote = "sha256:" + "b".repeat(64)
        val base = "sha256:" + "c".repeat(64)
        assertEquals(
            remote,
            DikcizLifecycleCommands.parentRevisionForPublish(
                remote, base,
            ),
        )
        assertEquals(
            base,
            DikcizLifecycleCommands.parentRevisionForPublish(
                "", base,
            ),
        )
        for (legacy in listOf(
            "", "rev-legacy", "sha256:" + "B".repeat(64),
            "sha256:short", "x".repeat(128),
        )) {
            assertEquals(
                "",
                DikcizLifecycleCommands.parentRevisionForPublish(
                    "", legacy,
                ),
            )
        }
    }

    // validateManifest before write: the manifest a publish
    // constructs from a canonical deviceId and the gated
    // parent passes the readers' validation; the ungated
    // legacy parent (or a non-canonical deviceId) would not,
    // which is why publish validates before writing anything.
    @Test
    fun publishManifestValidatesBeforeWrite() {
        val deviceId = DikcizLifecycle.canonicalDeviceId(
            "123E4567-E89B-12D3-A456-426614174000",
        )
        val sha = "a".repeat(64)
        fun manifest(parent: String) = JSONObject()
            .put("version", 1)
            .put("deviceId", deviceId)
            .put("revision", "sha256:" + "b".repeat(64))
            .put("parentRevision", parent)
            .put("createdAt", 1_700_000_000_000L)
            .put(
                "bundleName",
                "frecency-sync-123e4567-20261218000000-" +
                    "aaaaaaaa.dikciz-backup",
            )
            .put("bundleSha256", sha)
            .put("bundleBytes", 4096)
        DikcizLifecycleCommands.validateManifest(
            manifest(
                DikcizLifecycleCommands.parentRevisionForPublish(
                    "", "rev-legacy",
                ),
            ),
        )
        try {
            DikcizLifecycleCommands.validateManifest(
                manifest("rev-legacy"),
            )
            fail("ungated legacy parent must not validate")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizLifecycle.ERROR_SYNC_CONFLICT,
                exception.code,
            )
        }
    }

    // Retention (either target kind): a head that cannot be
    // re-read before a delete stops pruning instead of
    // deleting blind; deletions already done stand.
    @Test
    fun retentionStopsWhenHeadUnreadable() {
        val names = listOf("old-1", "old-2", "old-3")
        var reads = 0
        val deleted = DikcizLifecycleCommands.executeRetention(
            names,
            currentHeadBundle = {
                reads++
                if (reads > 1) {
                    throw IllegalStateException("head unreadable")
                }
                "head-bundle"
            },
        ) { true }
        assertEquals(listOf("old-1"), deleted)
        // Unreadable from the start: nothing is deleted.
        assertEquals(
            emptyList<String>(),
            DikcizLifecycleCommands.executeRetention(
                names,
                currentHeadBundle = {
                    throw IllegalStateException("head unreadable")
                },
            ) { true },
        )
    }

    // Final presence verdict, as applied on https too: a
    // listing that shows the head bundle absent refuses
    // success; an unavailable listing (null) proves nothing.
    @Test
    fun finalPresenceVerdict() {
        val local = "sha256:" + "b".repeat(64)
        val bundle = "frecency-sync-aaaaaaaa-20261201000000-" +
            "11111111.dikciz-backup"
        assertEquals(
            "bundle_missing",
            DikcizLifecycleCommands.syncHeadVerdict(
                local, local, "", bundle, emptySet(), false,
            ),
        )
        assertEquals(
            "head",
            DikcizLifecycleCommands.syncHeadVerdict(
                local, local, "", bundle, emptySet(), null,
            ),
        )
        assertEquals(
            "head",
            DikcizLifecycleCommands.syncHeadVerdict(
                local, local, "", bundle, emptySet(), true,
            ),
        )
    }
}
