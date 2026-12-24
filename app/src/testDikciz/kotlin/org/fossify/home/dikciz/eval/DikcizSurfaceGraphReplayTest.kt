package org.fossify.home.dikciz.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * AG-W2 replay gates (E6 adjudication §13.5): RP1
 * harness with the graph follow signal replacing
 * today's, first on DEV seeds 81001-81010, constants
 * frozen, no tuning. §13.5.3 completeness (review B2):
 * G-1..G-10 and G-13 evaluated for the GRAPH design,
 * G-14 pooled and on both surfaces, changes per return
 * and "After {App}" label counts with/without graph
 * reported. Held-out seeds 83001-83010 were spent on
 * the incomplete gate and are never rerun. E6 final
 * ruling: one new block 85001-85010, run once under
 * the complete gate on the integrated commit, behind
 * the agw.graph.heldOut property; routine gates must
 * not set it. G-11/G-12 are asserted in their own
 * tests in the same run.
 */
class DikcizSurfaceGraphReplayTest {

    private fun assertGraphGates(
        result: SurfaceSplitResult,
        split: String,
    ) {
        val graph = result.byDesign.getValue(SurfaceDesign.GRAPH)
        val design = result.byDesign.getValue(SurfaceDesign.DESIGN)
        val paired = result.paired(
            SurfaceDesign.GRAPH,
            SurfaceDesign.DESIGN,
        ) { it.oneTapRate }
        val pairedBar = result.paired(
            SurfaceDesign.GRAPH,
            SurfaceDesign.DESIGN,
        ) { it.barOneTapRate }
        val pairedFrequent = result.paired(
            SurfaceDesign.GRAPH,
            SurfaceDesign.DESIGN,
        ) { it.frequentOneTapRate }
        val gates = DikcizSurfaceGates.evaluateFor(
            result, SurfaceDesign.GRAPH,
        )
        println(
            "AGW_GRAPH_REPLAY split=$split " +
                "oneTapGraph=${graph.map { it.oneTapRate }.average()} " +
                "oneTapToday=${design.map { it.oneTapRate }.average()} " +
                "paired=$paired pairedBar=$pairedBar " +
                "pairedFrequent=$pairedFrequent " +
                "labelsChecked=${graph.sumOf { it.labelsChecked }} " +
                "labelsWrong=${graph.sumOf { it.labelsWrong }} " +
                "afterLabelsGraph=${graph.sumOf { it.afterLabels }} " +
                "(bar ${graph.sumOf { it.afterLabelsBar }}, " +
                "frequent ${graph.sumOf { it.afterLabelsFrequent }}) " +
                "afterLabelsToday=${design.sumOf { it.afterLabels }} " +
                "(bar ${design.sumOf { it.afterLabelsBar }}, " +
                "frequent ${design.sumOf { it.afterLabelsFrequent }}) " +
                "changesPerReturnGraph=" +
                "${graph.map { it.changesPerReturn }.average()} " +
                "changesPerReturnToday=" +
                "${design.map { it.changesPerReturn }.average()} " +
                "maxCountedGraph=" +
                "${graph.maxOf { it.maxCountedChanges }} " +
                "duplicatesPerReturnGraph=" +
                "${graph.map { it.duplicatesPerReturn }.average()} " +
                "duplicatesPerReturnToday=" +
                "${design.map { it.duplicatesPerReturn }.average()} " +
                "barMovesGraph=${graph.sumOf { it.barMoves }} " +
                "barMovesToday=${design.sumOf { it.barMoves }} " +
                "frequentMovesGraph=" +
                "${graph.sumOf { it.frequentMoves }} " +
                "frequentMovesToday=" +
                "${design.sumOf { it.frequentMoves }}",
        )
        for (gate in gates) {
            println(
                "AGW_GRAPH_GATE split=$split ${gate.id} " +
                    "pass=${gate.pass} ${gate.description}: " +
                    gate.value,
            )
        }
        assertEquals(0, graph.sumOf { it.labelsWrong })
        for (gate in gates) {
            assertTrue(
                "graph ${gate.id} $split: ${gate.description} " +
                    "= ${gate.value}",
                gate.pass,
            )
        }
        assertTrue(
            "G-14 $split pooled paired one-tap $paired < -0.01",
            paired.lower >= -0.01,
        )
        assertTrue(
            "G-14 $split taskbar paired one-tap $pairedBar < -0.01",
            pairedBar.lower >= -0.01,
        )
        assertTrue(
            "G-14 $split Frequent paired one-tap " +
                "$pairedFrequent < -0.01",
            pairedFrequent.lower >= -0.01,
        )
    }

    @Test
    fun devGraphGates() {
        assertGraphGates(
            DikcizSurfaceSplits.runDev(), "dev81001",
        )
    }

    /**
     * F8a ordinary record check: the spent incomplete
     * block stays recorded and marked, and no code path
     * in this test runs the old seeds.
     */
    @Test
    fun replayRecordMarksSpentIncompleteBlock() {
        val text = javaClass.classLoader
            ?.getResourceAsStream("surface-graph-replay-v1.json")
            ?.bufferedReader()?.readText()
            ?: error("surface-graph-replay-v1.json missing")
        val record = org.json.JSONObject(text)
        val spent = record.getJSONObject("agw83001")
        assertEquals("83001-83010", spent.getString("seeds"))
        assertEquals(
            "incomplete: G-14 overall, label check",
            spent.getString("gateScope"),
        )
        assertEquals(
            "spent, not to be rerun",
            spent.getString("status"),
        )
        val dev = record.getJSONObject("dev81001")
        assertEquals("81001-81010", dev.getString("seeds"))
        for (block in listOf(spent, dev)) {
            assertTrue(block.has("codeCommit"))
            assertTrue(block.has("gateScope"))
            assertTrue(block.has("status"))
        }
        // The only held-out range this test can run.
        assertEquals(85001..85010, HELD_OUT_SEEDS)
    }

    /**
     * Seeds 85001-85010: run once, complete gate, on
     * the integrated commit. Property-gated so routine
     * gates skip it (the one allowed skipped test).
     */
    @Test
    fun heldOutGraphGatesOnce() {
        assumeTrue(
            System.getProperty("agw.graph.heldOut") == "true",
        )
        assertGraphGates(
            DikcizSurfaceSplits.runSplit(
                "agw85001", HELD_OUT_SEEDS,
                variantOptions = emptyMap(),
            ),
            "agw85001",
        )
    }

    companion object {
        val HELD_OUT_SEEDS = 85001..85010
    }
}
