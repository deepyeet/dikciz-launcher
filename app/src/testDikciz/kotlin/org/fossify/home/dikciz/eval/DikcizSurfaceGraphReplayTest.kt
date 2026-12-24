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
 * the incomplete gate (pooled G-14 + label parity);
 * the recorded aggregates cannot recompute the full
 * gate, so any further held-out run needs an E6 ruling
 * — this test stays property-gated and routine gates
 * must not set the property.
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
     * Seeds 83001-83010: spent once on the incomplete
     * gate; do not rerun without an E6 ruling (B2).
     * Property-gated so routine gates skip it.
     */
    @Test
    fun heldOutGraphGatesOnce() {
        assumeTrue(
            System.getProperty("agw.graph.heldOut") == "true",
        )
        assertGraphGates(
            DikcizSurfaceSplits.runSplit(
                "agw83001", 83001..83010,
                variantOptions = emptyMap(),
            ),
            "agw83001",
        )
    }
}
