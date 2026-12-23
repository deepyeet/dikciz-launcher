package org.fossify.home.dikciz.eval

import org.fossify.home.dikciz.DikcizFrequentRanker
import org.fossify.home.dikciz.DikcizTaskbarRanker
import org.fossify.home.dikciz.FrequentInput
import org.fossify.home.dikciz.FrequentState
import org.fossify.home.dikciz.SurfaceWeights
import org.fossify.home.dikciz.TaskbarInput
import org.fossify.home.dikciz.TaskbarState
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G-11 (amendment v2 §10.4): both surface commits together
 * ≤ 2 ms p95 at 300 apps on the JVM; snapshot build time is
 * reported, not gated. Inputs are prebuilt so the timed
 * section is the two production ranker commits; the snapshot
 * measurement covers the SG0 accessor, normalization and the
 * harness's breakdown scores at the same catalogue size with
 * a full 4,000-event log.
 */
class DikcizSurfaceCommitBenchmarkTest {

    @Test
    fun bothCommitsP95Within2msAt300Apps() {
        val apps = (0 until 300).map { "bench%03d".format(it) }
        val eligible = apps.toSet()
        val base = DikcizSurfaceTraceGenerator.START_MS
        val utility = apps.mapIndexed { index, pkg ->
            pkg to (1.0 - index / 300.0)
        }.toMap()
        val rank = apps.mapIndexed { index, pkg -> pkg to index }.toMap()
        // Rotating last-used maps so commits do real admission
        // and eviction work instead of settling into a no-op.
        val lastUsedVariants = (0 until 64).map { variant ->
            (0 until 40).associate { offset ->
                val app = apps[(variant * 7 + offset) % 60]
                app to base - offset * 60_000L
            }
        }
        var taskbar: TaskbarState? = null
        var frequent: FrequentState? = null
        fun commitPair(iteration: Int) {
            val lastUsed = lastUsedVariants[iteration % 64]
            val tb = DikcizTaskbarRanker.commit(
                taskbar,
                TaskbarInput(
                    8, emptyList(), eligible, lastUsed, utility,
                    rank, fresh = true,
                ),
            )
            taskbar = tb.state
            val bar = (tb.anchors + tb.state.recency + tb.state.smart)
                .filterNotNull().toSet()
            val fq = DikcizFrequentRanker.commit(
                frequent,
                FrequentInput(
                    8, emptyList(), eligible, bar, utility, rank,
                    lastUsed, null, base + iteration * 60_000L,
                    fresh = true,
                ),
            )
            frequent = fq.state
        }
        repeat(300) { commitPair(it) }
        val samples = LongArray(1000)
        for (iteration in samples.indices) {
            val start = System.nanoTime()
            commitPair(iteration + 300)
            samples[iteration] = System.nanoTime() - start
        }
        samples.sort()
        val medianUs = samples[samples.size / 2] / 1000.0
        val p95Us = samples[(samples.size * 95) / 100] / 1000.0
        println(
            "G-11 both commits at 300 apps: median %.1f us, p95 %.1f us"
                .format(medianUs, p95Us),
        )
        assertTrue("p95 ${p95Us}us exceeds 2000us", p95Us <= 2000.0)
    }

    @Test
    fun snapshotBuildTimeReportedAt300Apps() {
        val apps = (0 until 300).map { "bench%03d".format(it) }
        val engine = SurfaceEngineState()
        val base = DikcizSurfaceTraceGenerator.START_MS
        // 4,000 own launches (the event-log cap) over 14 days.
        for (index in 0 until 4000) {
            val app = apps[(index * 37) % 120]
            engine.recordOwn(
                app,
                base + (index % 14) * DAY_MS + (index % 600) * MINUTE_MS,
            )
        }
        val now = base + 14 * DAY_MS
        repeat(20) { engine.snapshot(now, apps.toSet()) }
        val samples = LongArray(200)
        for (iteration in samples.indices) {
            val start = System.nanoTime()
            val snapshot = engine.snapshot(now, apps.toSet())
            snapshot.utility(SurfaceWeights.TASKBAR)
            snapshot.utility(SurfaceWeights.FREQUENT)
            samples[iteration] = System.nanoTime() - start
        }
        samples.sort()
        val medianUs = samples[samples.size / 2] / 1000.0
        val p95Us = samples[(samples.size * 95) / 100] / 1000.0
        println(
            "G-11 snapshot build at 300 apps / 4000 events: " +
                "median %.1f us, p95 %.1f us (reported, not gated)"
                    .format(medianUs, p95Us),
        )
        // Sanity guard only: a pathological regression (orders
        // of magnitude) should still trip something.
        assertTrue("snapshot p95 ${p95Us}us pathological", p95Us <= 50_000.0)
    }

    private companion object {
        const val MINUTE_MS = 60_000L
        const val DAY_MS = 24L * 60L * MINUTE_MS
    }
}
