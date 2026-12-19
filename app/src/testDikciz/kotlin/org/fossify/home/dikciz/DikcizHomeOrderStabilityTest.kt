package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home-return order stability (0.87.0): an async frecency
 * refresh landing ~1s after return must not reorder the
 * dock/Frequent/categories icons under the owner's finger.
 * The displayed order freezes while Home is visible; the
 * fresh order applies at the next return, off-screen, or
 * after a long no-touch idle stretch.
 */
class DikcizHomeOrderStabilityTest {
    private val idle = DikcizHomeOrderStability.IDLE_APPLY_MILLISECONDS

    private fun decide(
        homeVisible: Boolean = true,
        displayed: List<String> = listOf("a", "b", "c"),
        candidate: List<String> = listOf("b", "a", "c"),
        now: Long = 10_000L,
        visibleSince: Long = 9_000L,
        lastTouch: Long = 9_000L,
        userInitiated: Boolean = false,
    ) = DikcizHomeOrderStability.decide(
        homeVisible = homeVisible,
        displayedKeys = displayed,
        candidateKeys = candidate,
        nowMilliseconds = now,
        visibleSinceMilliseconds = visibleSince,
        lastTouchMilliseconds = lastTouch,
        userInitiated = userInitiated,
    )

    @Test
    fun asyncRefreshLandingAfterReturnHoldsPending() {
        // The reported bug: scan lands ~1s after return while
        // the owner is aiming at the displayed order.
        assertEquals(
            DikcizHomeOrderStability.Decision.HoldPending,
            decide(now = 10_000L, visibleSince = 9_000L),
        )
        // Still held well past the old jump moment.
        assertEquals(
            DikcizHomeOrderStability.Decision.HoldPending,
            decide(now = 30_000L, visibleSince = 9_000L, lastTouch = 9_000L),
        )
    }

    @Test
    fun touchRestartsIdleClock() {
        // Visible long enough, but touched recently: hold.
        assertEquals(
            DikcizHomeOrderStability.Decision.HoldPending,
            decide(
                now = idle + 20_000L,
                visibleSince = 0L,
                lastTouch = idle,
            ),
        )
    }

    @Test
    fun idleVisibleHomeAdopts() {
        assertEquals(
            DikcizHomeOrderStability.Decision.ApplyNow,
            decide(now = idle, visibleSince = 0L, lastTouch = 0L),
        )
    }

    @Test
    fun offScreenAdoptsImmediately() {
        // Stop-triggered refresh applies before next return.
        assertEquals(
            DikcizHomeOrderStability.Decision.ApplyNow,
            decide(homeVisible = false),
        )
    }

    @Test
    fun firstFillAndIdenticalAndUserInitiatedApply() {
        assertEquals(
            DikcizHomeOrderStability.Decision.ApplyNow,
            decide(displayed = emptyList()),
        )
        assertEquals(
            DikcizHomeOrderStability.Decision.ApplyNow,
            decide(candidate = listOf("a", "b", "c")),
        )
        assertEquals(
            DikcizHomeOrderStability.Decision.ApplyNow,
            decide(userInitiated = true),
        )
    }

    @Test
    fun clearingDisplayedOrderWhileVisibleHolds() {
        // Usage access transiently unavailable must not blank
        // the dock mid-aim.
        assertEquals(
            DikcizHomeOrderStability.Decision.HoldPending,
            decide(candidate = emptyList()),
        )
    }

    @Test
    fun transientEmptyDockScanIsDiscardedNotAdopted() {
        fun transient(
            usageAvailable: Boolean,
            hasScores: Boolean,
            userInitiated: Boolean = false,
            staticMode: Boolean = false,
            displayed: List<String> = listOf("a", "b"),
            candidate: List<String> = emptyList(),
        ) = DikcizHomeOrderStability.isTransientEmptyDock(
            displayedKeys = displayed,
            candidateKeys = candidate,
            usageAvailable = usageAvailable,
            hasScores = hasScores,
            userInitiated = userInitiated,
            staticMode = staticMode,
        )
        // Usage briefly unavailable around launch/return.
        assertTrue(transient(usageAvailable = false, hasScores = false))
        // Scores exist but every entry dropped in building.
        assertTrue(transient(usageAvailable = true, hasScores = true))
        // Genuinely empty, owner-initiated, static, first
        // fill and non-empty candidates all adopt normally.
        assertFalse(transient(usageAvailable = true, hasScores = false))
        assertFalse(
            transient(
                usageAvailable = false,
                hasScores = false,
                userInitiated = true,
            ),
        )
        assertFalse(
            transient(
                usageAvailable = false,
                hasScores = false,
                staticMode = true,
            ),
        )
        assertFalse(
            transient(
                usageAvailable = false,
                hasScores = false,
                displayed = emptyList(),
            ),
        )
        assertFalse(
            transient(
                usageAvailable = false,
                hasScores = false,
                candidate = listOf("a"),
            ),
        )
    }

    @Test
    fun hysteresisKeepsNearPeersAndAdmitsClearWinners() {
        val scores = mapOf("a" to 10.0, "b" to 10.1, "c" to 1.0)
        // b edges a by less than the margin: displayed wins.
        assertEquals(
            listOf("a", "b", "c"),
            DikcizHomeOrderStability.hysteresisOrder(
                previousOrder = listOf("a", "b", "c"),
                candidateOrder = listOf("b", "a", "c"),
                scores = scores,
                margin = 0.15,
            ),
        )
        // Clear winner swaps even at adoption.
        assertEquals(
            listOf("b", "a", "c"),
            DikcizHomeOrderStability.hysteresisOrder(
                previousOrder = listOf("a", "b", "c"),
                candidateOrder = listOf("b", "a", "c"),
                scores = mapOf("a" to 10.0, "b" to 20.0, "c" to 1.0),
                margin = 0.15,
            ),
        )
        // Pins take their ranked place regardless of margin.
        assertEquals(
            listOf("b", "a", "c"),
            DikcizHomeOrderStability.hysteresisOrder(
                previousOrder = listOf("a", "b", "c"),
                candidateOrder = listOf("b", "a", "c"),
                scores = scores,
                margin = 0.15,
                pinned = setOf("b"),
            ),
        )
    }

    @Test
    fun frozenSectionOrderKeepsSurvivorsAppendsNewcomers() {
        assertEquals(
            listOf("b", "a", "d"),
            DikcizHomeOrderStability.frozenOrder(
                displayedOrder = listOf("b", "a", "c"),
                candidateOrder = listOf("a", "d", "b"),
            ),
        )
        assertEquals(
            listOf("a", "b"),
            DikcizHomeOrderStability.frozenOrder(
                displayedOrder = emptyList(),
                candidateOrder = listOf("a", "b"),
            ),
        )
    }

    @Test
    fun frequentPoolFreezesWhileVisibleAndFiltersBlocked() {
        DikcizFrequentOrderCache.clear()
        try {
            val pool = DikcizFrequentPool(
                items = listOf("a", "b", "c").map { pkg ->
                    DikcizFrequentPoolItem(
                        label = pkg,
                        component = "$pkg/.Main",
                        packageName = pkg,
                        category = null,
                        dock = false,
                    )
                },
                usageAvailable = true,
            )
            DikcizFrequentOrderCache.adopt(pool)
            // Visible, not idle: frozen serve, blocked dropped.
            val frozen = DikcizFrequentOrderCache.frozenPool(
                homeVisible = true,
                nowMilliseconds = 10_000L,
                visibleSinceMilliseconds = 9_000L,
                lastTouchMilliseconds = 9_000L,
                blockedPackages = setOf("b"),
                installedPackages = setOf("a", "b", "c"),
            )
            assertEquals(
                listOf("a", "c"),
                frozen?.items?.map { it.packageName },
            )
            // Uninstalled drops out of the frozen serve too.
            val uninstalled = DikcizFrequentOrderCache.frozenPool(
                homeVisible = true,
                nowMilliseconds = 10_000L,
                visibleSinceMilliseconds = 9_000L,
                lastTouchMilliseconds = 9_000L,
                blockedPackages = emptySet(),
                installedPackages = setOf("a", "b"),
            )
            assertEquals(
                listOf("a", "b"),
                uninstalled?.items?.map { it.packageName },
            )
            // Off-screen and idle both adopt fresh.
            assertNull(
                DikcizFrequentOrderCache.frozenPool(
                    homeVisible = false,
                    nowMilliseconds = 10_000L,
                    visibleSinceMilliseconds = 9_000L,
                    lastTouchMilliseconds = 9_000L,
                    blockedPackages = emptySet(),
                    installedPackages = setOf("a", "b", "c"),
                ),
            )
            assertNull(
                DikcizFrequentOrderCache.frozenPool(
                    homeVisible = true,
                    nowMilliseconds = idle,
                    visibleSinceMilliseconds = 0L,
                    lastTouchMilliseconds = 0L,
                    blockedPackages = emptySet(),
                    installedPackages = setOf("a", "b", "c"),
                ),
            )
        } finally {
            DikcizFrequentOrderCache.clear()
        }
    }

    @Test
    fun frequentAdoptionMergesThroughHysteresis() {
        DikcizFrequentOrderCache.clear()
        try {
            fun poolOf(vararg pkgs: String) = DikcizFrequentPool(
                items = pkgs.map { pkg ->
                    DikcizFrequentPoolItem(
                        label = pkg,
                        component = "$pkg/.Main",
                        packageName = pkg,
                        category = null,
                        dock = false,
                    )
                },
                usageAvailable = true,
            )
            DikcizFrequentOrderCache.adopt(poolOf("a", "b", "c"))
            val adopted = DikcizFrequentOrderCache.adoptFresh(
                fresh = poolOf("b", "a", "c"),
                scores = mapOf("a" to 10.0, "b" to 10.1, "c" to 1.0),
                margin = 0.15,
                pinnedPackages = emptySet(),
            )
            assertEquals(
                listOf("a", "b", "c"),
                adopted.items.map { it.packageName },
            )
        } finally {
            DikcizFrequentOrderCache.clear()
        }
    }
}
