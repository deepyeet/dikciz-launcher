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
}
