package org.fossify.home.dikciz.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * AG-W2 replay gates (E6 adjudication §13.5): RP1
 * harness with the graph follow signal replacing
 * today's, first on DEV seeds 81001-81010, constants
 * frozen, no tuning. G-14: one-tap hits with the
 * graph minus today's signal, lower limit >= -0.01.
 * Labels audited with the evidence gate (G-13 shape:
 * 0 wrong). If DEV fails, AG-W2 does not merge and
 * seeds 83001-83010 stay untouched; that run is
 * property-gated so it happens exactly once, by hand,
 * after DEV passes.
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
        val graphLabelsWrong = graph.sumOf { it.labelsWrong }
        val graphLabelsChecked = graph.sumOf { it.labelsChecked }
        println(
            "AGW_GRAPH_REPLAY split=$split " +
                "oneTapGraph=${graph.map { it.oneTapRate }.average()} " +
                "oneTapToday=${design.map { it.oneTapRate }.average()} " +
                "paired=$paired " +
                "labelsChecked=$graphLabelsChecked " +
                "labelsWrong=$graphLabelsWrong " +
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
        assertEquals(0, graphLabelsWrong)
        assertTrue(
            "G-14 $split paired one-tap $paired lower < -0.01",
            paired.lower >= -0.01,
        )
    }

    @Test
    fun devGraphGates() {
        assertGraphGates(
            DikcizSurfaceSplits.runDev(), "dev81001",
        )
    }

    /**
     * Seeds 83001-83010, once, only after DEV passes:
     * `-Dagw.graph.heldOut=true`. Skipped otherwise so
     * the seeds are not spent by routine gate runs.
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
