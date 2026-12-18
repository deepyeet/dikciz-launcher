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

    // Archive revision covers configuration and files, is
    // order-independent, and ignores runtime churn. Legacy
    // appRuntime sections are ignored at preview/restore.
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
        val baseFiles = files(
            "config.json" to "c".repeat(64),
            "themes/coastal/theme.json" to "a".repeat(64),
            "assistant/rules.md" to "b".repeat(64),
        )
        val base = DikcizBackups.archiveRevision(configuration(), baseFiles)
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
