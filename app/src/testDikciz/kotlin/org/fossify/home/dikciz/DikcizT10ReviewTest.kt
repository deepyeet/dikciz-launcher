package org.fossify.home.dikciz

import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T10 review blockers (0.50.1): Keystore IV pattern, -1 baseline
 * reload, sync lock order/CAS/revision coverage, AtomicFile
 * reads, retention timestamp order and dormant token lineage.
 * Integration seams are the pure units the Android paths share;
 * concurrency and reload behaviour are exercised directly.
 */
class DikcizT10ReviewTest {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizLifecycle.resetForTest()
        DikcizLifecycleHealth.resetForTest()
    }

    // B1: the cipher generates the IV (AndroidKeyStore refuses
    // caller IVs); two wraps of one plaintext differ and both
    // unwrap, with a 12-byte stored IV.
    @Test
    fun wrapUsesCipherGeneratedIv() {
        val key = DikcizLifecycle.softwareKeyForTest()
        val first = DikcizLifecycle.wrapWithKey(key, "passphrase-123")
        val second = DikcizLifecycle.wrapWithKey(key, "passphrase-123")
        assertNotEquals(first, second)
        assertNotEquals(
            first.substringBefore(':'),
            second.substringBefore(':'),
        )
        assertEquals(
            12,
            java.util.Base64.getDecoder()
                .decode(first.substringBefore(':')).size,
        )
        assertEquals(
            "passphrase-123",
            DikcizLifecycle.unwrapWithKey(key, first),
        )
        assertEquals(
            "passphrase-123",
            DikcizLifecycle.unwrapWithKey(key, second),
        )
    }

    // B2 + reload: a -1 baseline (watched package not installed)
    // round-trips through the persisted document instead of
    // making the whole lifecycle file corrupt on next load;
    // anything below -1 still fails closed, and validateState
    // refuses to persist it in the first place.
    @Test
    fun minusOneBaselineSurvivesReload() {
        val state = DikcizLifecycle.State(
            deviceId = "123e4567-e89b-12d3-a456-426614174000",
            watchPackages = listOf("com.example.absent", "com.example.app"),
            watchBaselines = mapOf(
                "com.example.absent" to -1L,
                "com.example.app" to 42L,
            ),
        )
        val reloaded = DikcizLifecycle.parse(
            JSONObject(DikcizLifecycle.toDocument(state).toString()),
        )
        assertEquals(state, reloaded)
        assertEquals(-1L, reloaded.watchBaselines["com.example.absent"])

        val bad = state.copy(
            watchBaselines = mapOf("com.example.absent" to -2L),
        )
        try {
            DikcizLifecycle.parse(DikcizLifecycle.toDocument(bad))
            fail("baseline below -1 must fail closed")
        } catch (_: Exception) {
            // expected
        }
        try {
            DikcizLifecycle.validateState(bad)
            fail("validateState must refuse an unparseable baseline")
        } catch (_: Exception) {
            // expected
        }
    }

    // Reload: full state document bytes parse back to the same
    // state and revision (the loadLocked path minus AtomicFile,
    // whose openRead recovery is Android-side).
    @Test
    fun stateReloadPreservesRevision() {
        val state = DikcizLifecycle.State(
            deviceId = "123e4567-e89b-12d3-a456-426614174000",
            backupTarget = DikcizLifecycle.BackupTarget(
                kind = "folder",
                folderPath = "/storage/emulated/0/Backups",
            ),
            epoch = 1_700_000_000_000,
            reaffirmedHolders = setOf("token:0123456789abcdef"),
            sync = DikcizLifecycle.SyncRecord(
                baseRevision = "sha256:" + "a".repeat(64),
            ),
        )
        val bytes = DikcizLifecycle.toDocument(state).toString()
            .toByteArray(Charsets.UTF_8)
        val read = DikcizLifecycle.readBounded(
            ByteArrayInputStream(bytes),
            DikcizLifecycle.MAXIMUM_DOCUMENT_BYTES,
        )
        val reloaded = DikcizLifecycle.parse(
            JSONObject(read.toString(Charsets.UTF_8)),
        )
        assertEquals(state, reloaded)
        assertEquals(
            DikcizLifecycle.revision(state),
            DikcizLifecycle.revision(reloaded),
        )
        // Oversize reads are corrupt, never truncated-and-parsed.
        try {
            DikcizLifecycle.readBounded(
                ByteArrayInputStream(ByteArray(64)),
                maximum = 16,
            )
            fail("oversize document must fail")
        } catch (_: IllegalStateException) {
            // expected
        }
    }

    // B4/B5: archive revision covers files and app installs, is
    // order-independent, ignores runtime churn, and is derived
    // from the snapshot objects handed to it.
    @Test
    fun archiveRevisionCoversArchiveContent() {
        fun configuration(selectedPage: String = "home") = JSONObject(
            """
            {"launcher":{"home":{"selectedPageId":"$selectedPage",
             "pages":[]}},"scripts":[]}
            """.trimIndent(),
        )
        fun files(vararg rows: Pair<String, String>): JSONArray {
            val array = JSONArray()
            for ((path, sha) in rows) {
                array.put(
                    JSONObject().put("path", path).put("sha256", sha),
                )
            }
            return array
        }
        fun runtime(vararg rows: Triple<String, String, Boolean>) =
            JSONArray().apply {
                for ((kind, id, enabled) in rows) {
                    put(
                        JSONObject().put("kind", kind).put("id", id)
                            .put(
                                "document",
                                JSONObject().put("enabled", enabled),
                            ),
                    )
                }
            }
        val baseFiles = files(
            "config.json" to "c".repeat(64),
            "themes/coastal/theme.json" to "a".repeat(64),
            "assistant/rules.md" to "b".repeat(64),
        )
        val baseRuntime = runtime(
            Triple("app-install", "app1", true),
            Triple("app-timer", "app1:t1", true),
        )
        val base = DikcizBackups.archiveRevision(
            configuration(), baseFiles, baseRuntime,
        )
        assertTrue(base.startsWith("sha256:"))

        // Theme-only change moves the revision even though the
        // configuration document is identical.
        assertNotEquals(
            base,
            DikcizBackups.archiveRevision(
                configuration(),
                files(
                    "config.json" to "c".repeat(64),
                    "themes/coastal/theme.json" to "d".repeat(64),
                    "assistant/rules.md" to "b".repeat(64),
                ),
                baseRuntime,
            ),
        )
        // App install enablement is covered; timer churn is not.
        assertNotEquals(
            base,
            DikcizBackups.archiveRevision(
                configuration(), baseFiles,
                runtime(
                    Triple("app-install", "app1", false),
                    Triple("app-timer", "app1:t1", true),
                ),
            ),
        )
        assertEquals(
            base,
            DikcizBackups.archiveRevision(
                configuration(), baseFiles,
                runtime(
                    Triple("app-install", "app1", true),
                    Triple("app-timer", "app1:t1", false),
                ),
            ),
        )
        // Selected page and runtime state files are churn.
        assertEquals(
            base,
            DikcizBackups.archiveRevision(
                configuration(selectedPage = "other"),
                files(
                    "config.json" to "e".repeat(64),
                    "themes/coastal/theme.json" to "a".repeat(64),
                    "assistant/rules.md" to "b".repeat(64),
                    "scripts/s1/state.json" to "f".repeat(64),
                    "pages/home/widgets/w1/state.json" to "f".repeat(64),
                ),
                baseRuntime,
            ),
        )
        // Row order does not matter.
        assertEquals(
            base,
            DikcizBackups.archiveRevision(
                configuration(),
                files(
                    "assistant/rules.md" to "b".repeat(64),
                    "themes/coastal/theme.json" to "a".repeat(64),
                    "config.json" to "c".repeat(64),
                ),
                baseRuntime,
            ),
        )
        // Legacy archives without appRuntime still revision.
        assertNotEquals(
            base,
            DikcizBackups.archiveRevision(
                configuration(), baseFiles, null,
            ),
        )
    }

    // B6: remote CAS recheck decision and conditional headers.
    @Test
    fun remoteCasRecheckAndConditionalHeaders() {
        assertTrue(
            DikcizLifecycleCommands.remoteCasSatisfied("rev-a", "rev-a"),
        )
        assertFalse(
            DikcizLifecycleCommands.remoteCasSatisfied("rev-a", "rev-b"),
        )
        assertTrue(
            DikcizLifecycleCommands.remoteCasSatisfied("", ""),
        )
        assertFalse(
            DikcizLifecycleCommands.remoteCasSatisfied("", "rev-a"),
        )
        assertEquals(
            mapOf("If-None-Match" to "*"),
            DikcizLifecycleCommands.conditionalManifestHeaders("", null),
        )
        assertEquals(
            mapOf("If-Match" to "\"etag-1\""),
            DikcizLifecycleCommands.conditionalManifestHeaders(
                "rev-a", "\"etag-1\"",
            ),
        )
        // No validator from the server: no header, recheck and
        // post-write verification carry the race instead.
        assertTrue(
            DikcizLifecycleCommands.conditionalManifestHeaders(
                "rev-a", null,
            ).isEmpty(),
        )
    }

    // B8: retention orders by embedded timestamp across devices,
    // not by device id, and never touches foreign names.
    @Test
    fun retentionOrdersByTimestampAcrossDevices() {
        val names = listOf(
            // Device ffff... is lexicographically last but oldest.
            "frecency-backup-ffffffff-20261201000000-aaaaaaaa.dikciz-backup",
            "frecency-backup-00000000-20261203000000-bbbbbbbb.dikciz-backup",
            "frecency-backup-00000000-20261202000000-cccccccc.dikciz-backup",
            // Foreign files sharing the prefix are not retention's.
            "frecency-backup-important.dikciz-backup",
            "frecency-backup-zzzzzzzz-20261204000000-dddddddd.dikciz-backup",
            "frecency-sync-00000000-20261204000000-eeeeeeee.dikciz-backup",
        )
        assertEquals(
            listOf(
                "frecency-backup-00000000-20261202000000-cccccccc.dikciz-backup",
                "frecency-backup-ffffffff-20261201000000-aaaaaaaa.dikciz-backup",
            ),
            DikcizLifecycle.retentionDeletions(
                names, DikcizLifecycle.BACKUP_PREFIX, retention = 1,
            ),
        )
    }

    // B9: dormant suspension follows token lineage; a post-epoch
    // child of a pre-epoch parent suspends until the owner
    // reaffirms the child or the pre-epoch chain.
    @Test
    fun dormantSuspensionFollowsTokenLineage() {
        val epoch = 1_000L
        fun suspended(
            createdAt: Long,
            ancestors: List<Pair<String, Long>>,
            reaffirmed: Set<String> = emptySet(),
        ) = DikcizLifecycle.tokenDormantSuspended(
            "child", createdAt, ancestors, epoch, reaffirmed,
        )
        // Owner-created after the epoch: not suspended.
        assertFalse(suspended(1_500, emptyList()))
        // Minted after the epoch by a pre-epoch parent: suspended.
        assertTrue(suspended(1_500, listOf("parent" to 500L)))
        // Grandparent pre-epoch, parent post-epoch: suspended.
        assertTrue(
            suspended(
                1_500,
                listOf("parent" to 1_200L, "grandparent" to 500L),
            ),
        )
        // Reaffirming the child lifts it; reaffirming only the
        // parent does not lift a pre-epoch grandparent.
        assertFalse(
            suspended(
                1_500, listOf("parent" to 500L),
                setOf("token:child"),
            ),
        )
        assertFalse(
            suspended(
                1_500, listOf("parent" to 500L),
                setOf("token:parent"),
            ),
        )
        assertTrue(
            suspended(
                1_500,
                listOf("parent" to 1_200L, "grandparent" to 500L),
                setOf("token:parent"),
            ),
        )
        // Unknown ancestor creation fails closed; no epoch, no gate.
        assertTrue(suspended(1_500, listOf("parent" to 0L)))
        assertFalse(
            DikcizLifecycle.tokenDormantSuspended(
                "child", 500, listOf("parent" to 100L), 0, emptySet(),
            ),
        )
    }

    // B9 integration: wrapper lineage cannot launder a dormant
    // holder, and a reaffirmed holder passes through a wrapper.
    @Test
    fun dormantGateChecksWrapperLineage() {
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(epoch = 1_000),
        )
        val oldToken = DikcizActor.token(
            DikcizRemoteAccess(
                "0123456789abcdef", "old",
                setOf("command.nasBackupRun"),
                createdAt = 500,
            ) { true },
        )
        val wrapped = DikcizActor.job("job-1", oldToken)
        try {
            DikcizLifecycle.requireNotDormant(wrapped)
            fail("job wrapper must not launder a dormant holder")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizLifecycle.ERROR_SUSPENDED, exception.code,
            )
        }
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(
                epoch = 1_000,
                reaffirmedHolders = setOf("token:0123456789abcdef"),
            ),
        )
        DikcizLifecycle.requireNotDormant(wrapped)
    }

    // Concurrency: CAS update admits exactly one writer per
    // revision; concurrent bookkeeping records lose no updates.
    @Test
    fun concurrentCasAndRecordSerialize() {
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(
                deviceId = "123e4567-e89b-12d3-a456-426614174000",
            ),
        )
        val revision = DikcizLifecycle.revision()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val start = CountDownLatch(1)
            val wins = AtomicInteger(0)
            val conflicts = AtomicInteger(0)
            val futures = (1..16).map { index ->
                pool.submit {
                    start.await()
                    try {
                        DikcizLifecycle.update(revision) { current ->
                            current.copy(epoch = index.toLong())
                        }
                        wins.incrementAndGet()
                    } catch (exception: DikcizAutomationRequestException) {
                        assertEquals(
                            DikcizLifecycle.ERROR_CONFLICT,
                            exception.code,
                        )
                        conflicts.incrementAndGet()
                    }
                }
            }
            start.countDown()
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
            assertEquals(1, wins.get())
            assertEquals(15, conflicts.get())

            val increments = (1..64).map {
                pool.submit {
                    DikcizLifecycle.record { current ->
                        current.copy(epoch = current.epoch + 1)
                    }
                }
            }
            increments.forEach { it.get(30, TimeUnit.SECONDS) }
            // One CAS winner set epoch to its index (1..16); the
            // 64 records then each added exactly one.
            val epoch = DikcizLifecycle.state().epoch
            assertTrue(epoch in 65..80)
        } finally {
            pool.shutdownNow()
        }
    }
}
