package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T10 residual blockers (0.50.2): lifecycle state must round-trip
 * through parse before it is persisted or cached, remote manifest
 * fields are bounded to what a real publish writes, reaffirmation
 * caps cumulatively, folder publish retention never prunes the
 * live head, weak ETags fall back instead of forging If-Match,
 * and a conditional manifest write fails closed on redirect.
 */
class DikcizT10ResidualTest {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizLifecycle.resetForTest()
        DikcizLifecycleHealth.resetForTest()
    }

    // A: saveLocked round-trips parse(toDocument(state)). States
    // validateState alone would pass (out-of-range retention,
    // oversized strings, over-cap reaffirmations, an unbounded
    // recorded revision) are refused by update and never cached
    // by record, so they cannot corrupt the file on reload.
    @Test
    fun unparseableStateNeverPersistsOrCaches() {
        val good = DikcizLifecycle.State(
            deviceId = "123e4567-e89b-12d3-a456-426614174000",
            epoch = 7,
        )
        DikcizLifecycle.resetForTest(good)
        val badStates = listOf(
            good.copy(
                backupSchedule = DikcizLifecycle.BackupSchedule(
                    retention = 0,
                ),
            ),
            good.copy(
                backupSchedule = DikcizLifecycle.BackupSchedule(
                    intervalHours = 0,
                ),
            ),
            good.copy(
                sync = DikcizLifecycle.SyncRecord(
                    baseRevision = "x".repeat(129),
                    lastRemoteDeviceId = "y".repeat(65),
                ),
            ),
            good.copy(
                reaffirmedHolders = (1..257)
                    .map { "token:%016x".format(it) }.toSet(),
            ),
            good.copy(
                heartbeat = DikcizLifecycle.Heartbeat(
                    lastError = "e".repeat(257),
                ),
            ),
            good.copy(
                watchPackages = (1..65).map { "com.example.app$it" },
            ),
        )
        for (bad in badStates) {
            try {
                DikcizLifecycle.validatedDocument(bad)
                fail("unparseable state must not validate: $bad")
            } catch (_: Exception) {
                // expected
            }
            try {
                DikcizLifecycle.update(null) { bad }
                fail("update must refuse an unparseable state")
            } catch (_: Exception) {
                // expected
            }
            assertEquals(good, DikcizLifecycle.state())
            // Bookkeeping record drops the invalid state instead
            // of caching poison for the next successful save.
            assertEquals(
                good,
                DikcizLifecycle.record { bad },
            )
            assertEquals(good, DikcizLifecycle.state())
        }
        // A valid state still updates and records.
        val next = DikcizLifecycle.update(null) {
            it.copy(epoch = 8)
        }
        assertEquals(8L, next.epoch)
        assertEquals(
            9L,
            DikcizLifecycle.record { it.copy(epoch = 9) }.epoch,
        )
    }

    // A: manifest deviceId/revision (and every other field) are
    // bounded to the exact shapes a publish writes, because they
    // are recorded into private state with strict parse bounds.
    @Test
    fun manifestFieldsAreBoundedAndTyped() {
        val deviceId = "123e4567-e89b-12d3-a456-426614174000"
        val sha = "a".repeat(64)
        fun manifest() = JSONObject()
            .put("version", 1)
            .put("deviceId", deviceId)
            .put("revision", "sha256:" + "b".repeat(64))
            .put("parentRevision", "")
            .put("createdAt", 1_700_000_000_000L)
            .put(
                "bundleName",
                "frecency-sync-123e4567-20261218000000-" +
                    "aaaaaaaa.dikciz-backup",
            )
            .put("bundleSha256", sha)
            .put("bundleBytes", 4096)
        DikcizLifecycleCommands.validateManifest(manifest())
        DikcizLifecycleCommands.validateManifest(
            manifest().put(
                "parentRevision", "sha256:" + "c".repeat(64),
            ),
        )
        val bad = listOf(
            manifest().put("deviceId", "x".repeat(65)),
            manifest().put("deviceId", "not-a-uuid"),
            manifest().put(
                "deviceId", "123E4567-E89B-12D3-A456-426614174000",
            ),
            manifest().put("revision", "x".repeat(129)),
            manifest().put("revision", "rev-a"),
            manifest().put(
                "revision", "sha256:" + "B".repeat(64),
            ),
            manifest().put("parentRevision", "rev-parent"),
            manifest().put("version", "1"),
            manifest().put("createdAt", "1700000000000"),
            manifest().put("createdAt", -1),
            manifest().put("bundleBytes", "4096"),
            manifest().put("bundleBytes", 0),
            manifest().put(
                "bundleBytes", 64 * 1024 * 1024 + 1,
            ),
            // Bundle name must be this device's generated name
            // for this bundle hash, not a foreign file.
            manifest().put(
                "bundleName",
                "frecency-sync-ffffffff-20261218000000-" +
                    "aaaaaaaa.dikciz-backup",
            ),
            manifest().put(
                "bundleName",
                "frecency-sync-123e4567-20261218000000-" +
                    "bbbbbbbb.dikciz-backup",
            ),
            manifest().put(
                "bundleName", "frecency-sync-../escape.dikciz-backup",
            ),
            manifest().put("extra", true),
        )
        for (document in bad) {
            try {
                DikcizLifecycleCommands.validateManifest(document)
                fail("invalid manifest must refuse: $document")
            } catch (exception: DikcizAutomationRequestException) {
                assertEquals(
                    DikcizLifecycle.ERROR_SYNC_CONFLICT,
                    exception.code,
                )
            }
        }
    }

    // A: the reaffirmation cap is cumulative across patches.
    @Test
    fun reaffirmCapIsCumulative() {
        val full = (1..DikcizLifecycle.MAXIMUM_REAFFIRMED)
            .map { "token:%016x".format(it) }.toSet()
        assertNull(
            DikcizLifecycleCommands.cumulativeReaffirmed(
                full, listOf("token:ffffffffffffffff"),
            ),
        )
        // Re-reaffirming an existing holder is not growth.
        assertEquals(
            full,
            DikcizLifecycleCommands.cumulativeReaffirmed(
                full, listOf(full.first()),
            ),
        )
        assertEquals(
            DikcizLifecycle.MAXIMUM_REAFFIRMED,
            DikcizLifecycleCommands.cumulativeReaffirmed(
                full - full.first(),
                listOf("token:ffffffffffffffff"),
            )?.size,
        )
        assertNull(
            DikcizLifecycleCommands.cumulativeReaffirmed(
                emptySet(),
                (1..257).map { "token:%016x".format(it) },
            ),
        )
    }

    // B: weak/malformed ETags fall back to no If-Match (a weak
    // validator never satisfies strong comparison, and stripping
    // W/ would forge one); strong ETags and If-None-Match stand.
    @Test
    fun weakEtagFallsBackInsteadOfForgingIfMatch() {
        val revision = "sha256:" + "b".repeat(64)
        assertEquals(
            mapOf("If-Match" to "\"etag-1\""),
            DikcizLifecycleCommands.conditionalManifestHeaders(
                revision, "\"etag-1\"",
            ),
        )
        for (etag in listOf(
            "W/\"etag-1\"", "etag-1", "", "\"unterminated",
            "\"bad\u0001etag\"", "\"" + "x".repeat(600) + "\"",
            null,
        )) {
            assertTrue(
                "etag $etag must fall back",
                DikcizLifecycleCommands
                    .conditionalManifestHeaders(revision, etag)
                    .isEmpty(),
            )
        }
        assertEquals(
            mapOf("If-None-Match" to "*"),
            DikcizLifecycleCommands.conditionalManifestHeaders(
                "", "W/\"etag-1\"",
            ),
        )
    }

    // B: a conditional manifest write refuses redirects instead
    // of stripping its validators and replaying unconditional.
    @Test
    fun conditionalWriteRefusesRedirect() {
        assertTrue(
            DikcizLifecycleCommands.redirectRefusedForConditional(
                mapOf("If-Match" to "\"etag-1\""),
            ),
        )
        assertTrue(
            DikcizLifecycleCommands.redirectRefusedForConditional(
                mapOf("if-none-match" to "*"),
            ),
        )
        assertFalse(
            DikcizLifecycleCommands.redirectRefusedForConditional(
                mapOf("Accept" to "application/json"),
            ),
        )
        assertFalse(
            DikcizLifecycleCommands.redirectRefusedForConditional(
                emptyMap(),
            ),
        )
    }

    // B: retention keeps the current head bundle even when it
    // sorts as prunable (publisher clock behind), a head that
    // moves mid-retention is re-checked before each delete, and
    // the post-retention verdict refuses a dangling/lost head.
    @Test
    fun retentionNeverPrunesLiveHead() {
        val headBundle =
            "frecency-sync-aaaaaaaa-20261201000000-" +
                "11111111.dikciz-backup"
        val names = listOf(
            "frecency-sync-bbbbbbbb-20261203000000-" +
                "22222222.dikciz-backup",
            "frecency-sync-bbbbbbbb-20261202000000-" +
                "33333333.dikciz-backup",
            headBundle,
        )
        assertEquals(
            listOf(names[1]),
            DikcizLifecycle.retentionDeletions(
                names,
                DikcizLifecycle.SYNC_PREFIX,
                retention = 1,
                keep = setOf(headBundle),
            ),
        )
        // Head moves onto the second candidate after the first
        // delete: the per-delete re-read skips it.
        var head = "frecency-sync-cccccccc-20261204000000-" +
            "44444444.dikciz-backup"
        val deleted = DikcizLifecycleCommands.executeRetention(
            listOf(names[1], headBundle),
            currentHeadBundle = { head },
        ) { name ->
            if (name == names[1]) head = headBundle
            true
        }
        assertEquals(listOf(names[1]), deleted)

        val local = "sha256:" + "b".repeat(64)
        val other = "sha256:" + "c".repeat(64)
        fun verdict(
            headRevision: String,
            parent: String = "",
            bundle: String = headBundle,
            gone: Set<String> = emptySet(),
            present: Boolean? = true,
        ) = DikcizLifecycleCommands.syncHeadVerdict(
            local, headRevision, parent, bundle, gone, present,
        )
        assertEquals("head", verdict(local))
        assertEquals("superseded", verdict(other, parent = local))
        assertEquals("lost", verdict(other))
        assertEquals("lost", verdict(""))
        assertEquals(
            "bundle_missing",
            verdict(local, gone = setOf(headBundle)),
        )
        assertEquals(
            "bundle_missing",
            verdict(other, parent = local, present = false),
        )
        // Unavailable https listing proves nothing.
        assertEquals("head", verdict(local, present = null))
    }
}
