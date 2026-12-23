package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TB1 reason labels (amendment v2 §6): truth rule, removal test
 * boundaries, age steps, and copy-resource coverage. The 12
 * golden labels are checked in DikcizSurfaceGoldenVectorTest.
 */
class DikcizWhyLabelsTest {

    private fun why(
        place: WhyPlace = WhyPlace.SMART,
        ageMs: Long? = null,
        utility: Double = 0.5,
        signal: SurfaceSignal = SurfaceSignal(0.8, 0.5, 0.0, 0.0),
        weights: SurfaceWeights = SurfaceWeights.TASKBAR,
        demotion: Double = 1.0,
        bestOffSurface: Double = 0.3,
        frecencyRank: Int? = 3,
        anchorNameable: Boolean = true,
        rankLimit: Int = 16,
    ) = WhyInput(
        place, ageMs, utility, signal, weights, demotion,
        bestOffSurface, frecencyRank, anchorNameable, rankLimit,
    )

    @Test
    fun placeRulesComeFirst() {
        // Recency slot is RECENT regardless of age.
        assertEquals(WhyReason.RECENT, DikcizWhyLabels.reason(why(WhyPlace.RECENCY)))
        assertEquals(
            WhyReason.RECENT,
            DikcizWhyLabels.reason(why(WhyPlace.RECENCY, ageMs = 999_999_999L)),
        )
        // Anchor/smart used within 60 minutes is RECENT (inclusive).
        assertEquals(
            WhyReason.RECENT,
            DikcizWhyLabels.reason(why(WhyPlace.ANCHOR, ageMs = 60 * 60_000L)),
        )
        assertEquals(
            WhyReason.RECENT,
            DikcizWhyLabels.reason(why(WhyPlace.SMART, ageMs = 5 * 60_000L)),
        )
        // Anchor past the window is PINNED; Frequent pin always is.
        assertEquals(
            WhyReason.PINNED,
            DikcizWhyLabels.reason(why(WhyPlace.ANCHOR, ageMs = 61 * 60_000L)),
        )
        assertEquals(WhyReason.PINNED, DikcizWhyLabels.reason(why(WhyPlace.ANCHOR)))
        assertEquals(
            WhyReason.PINNED,
            DikcizWhyLabels.reason(why(WhyPlace.FREQUENT_PIN, ageMs = 60_000L)),
        )
        assertEquals(
            WhyReason.NEW_INSTALL,
            DikcizWhyLabels.reason(why(WhyPlace.FREQUENT_NEW, ageMs = 60_000L)),
        )
        // Dynamic Frequent is never RECENT by age alone.
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(
                why(
                    WhyPlace.FREQUENT,
                    ageMs = 60_000L,
                    signal = SurfaceSignal(0.9, 0.0, 0.0, 0.0),
                    weights = SurfaceWeights.FREQUENT,
                    bestOffSurface = 0.1,
                ),
            ),
        )
    }

    @Test
    fun removalTestNamesDecisiveSignal() {
        // follow contribution 0.60*0.5 = 0.30; 0.5-0.30 = 0.2 < cut 0.3.
        assertEquals(WhyReason.AFTER_APP, DikcizWhyLabels.reason(why()))
        // Cut low enough that the app stays without follow: no claim.
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(why(bestOffSurface = 0.1)),
        )
        // Utility below cut: nothing may be named.
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(why(utility = 0.29)),
        )
    }

    @Test
    fun removalTestBoundariesAreExact() {
        // U exactly at cut: named if removal drops below cut.
        assertEquals(
            WhyReason.AFTER_APP,
            DikcizWhyLabels.reason(why(utility = 0.3, bestOffSurface = 0.3)),
        )
        // U - contribution exactly at cut: not decisive, not named.
        // contribution 0.30, U 0.6, cut 0.3.
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(why(utility = 0.6, bestOffSurface = 0.3)),
        )
        // Zero signal is never named even at the cut.
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(
                why(
                    utility = 0.3,
                    signal = SurfaceSignal(0.8, 0.0, 0.0, 0.0),
                    bestOffSurface = 0.3,
                ),
            ),
        )
    }

    @Test
    fun removalTestLargestWinsAndTiesBreakInOrder() {
        // time 0.15*1.0=0.15 vs follow 0.60*0.1=0.06: time wins.
        assertEquals(
            WhyReason.USUAL_TIME,
            DikcizWhyLabels.reason(
                why(signal = SurfaceSignal(0.0, 0.1, 1.0, 0.0), utility = 0.3, bestOffSurface = 0.2),
            ),
        )
        // Equal contributions (follow 0.60*0.25 = time 0.15*1.0): follow wins.
        assertEquals(
            WhyReason.AFTER_APP,
            DikcizWhyLabels.reason(
                why(signal = SurfaceSignal(0.0, 0.25, 1.0, 0.0), utility = 0.3, bestOffSurface = 0.2),
            ),
        )
        // Frequent: time 0.15 vs burst 0.05 tie needs burst signal 3x;
        // use weights where they tie exactly: time 0.15*0.2=0.03,
        // burst 0.05*0.6=0.03 -> time wins.
        assertEquals(
            WhyReason.USUAL_TIME,
            DikcizWhyLabels.reason(
                why(
                    place = WhyPlace.FREQUENT,
                    signal = SurfaceSignal(0.0, 0.0, 0.2, 0.6),
                    weights = SurfaceWeights.FREQUENT,
                    utility = 0.1,
                    bestOffSurface = 0.08,
                ),
            ),
        )
    }

    @Test
    fun heavyUseIsFrequentOnly() {
        val burstOnly = SurfaceSignal(0.0, 0.0, 0.0, 1.0)
        assertEquals(
            WhyReason.HEAVY_USE,
            DikcizWhyLabels.reason(
                why(
                    place = WhyPlace.FREQUENT,
                    signal = burstOnly,
                    weights = SurfaceWeights.FREQUENT,
                    utility = 0.4,
                    bestOffSurface = 0.38,
                ),
            ),
        )
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(
                why(
                    place = WhyPlace.SMART,
                    signal = burstOnly,
                    weights = SurfaceWeights.FREQUENT,
                    utility = 0.4,
                    bestOffSurface = 0.38,
                ),
            ),
        )
    }

    @Test
    fun unnameableAnchorZeroesFollow() {
        // WL-2: follow decisive but anchor may not be named.
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(why(anchorNameable = false)),
        )
        // Time can still be named in its place.
        assertEquals(
            WhyReason.USUAL_TIME,
            DikcizWhyLabels.reason(
                why(
                    signal = SurfaceSignal(0.0, 0.5, 1.0, 0.0),
                    utility = 0.3,
                    bestOffSurface = 0.2,
                    anchorNameable = false,
                ),
            ),
        )
    }

    @Test
    fun demotionScalesRemovalContribution() {
        // contribution 0.30 * demotion 0.5 = 0.15; U 0.5-0.15=0.35 >= cut 0.3.
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(why(demotion = 0.5)),
        )
        assertEquals(WhyReason.AFTER_APP, DikcizWhyLabels.reason(why(demotion = 1.0)))
    }

    @Test
    fun fallbackRankBoundary() {
        val noSignal = SurfaceSignal(0.0, 0.0, 0.0, 0.0)
        assertEquals(
            WhyReason.FREQUENT,
            DikcizWhyLabels.reason(why(signal = noSignal, frecencyRank = 15)),
        )
        assertEquals(
            WhyReason.SUGGESTED,
            DikcizWhyLabels.reason(why(signal = noSignal, frecencyRank = 16)),
        )
        assertEquals(
            WhyReason.SUGGESTED,
            DikcizWhyLabels.reason(why(signal = noSignal, frecencyRank = null)),
        )
    }

    @Test
    fun ageStepsAtBoundaries() {
        fun recent(ageMs: Long, tier: WhyTier = WhyTier.COMPACT) =
            DikcizWhyLabels.copy(WhyReason.RECENT, ageMs, tier, usageAccess = true)
        assertEquals("why_recent_now_compact", recent(0)?.resName)
        assertEquals("why_recent_now_compact", recent(119_000)?.resName) // 1:59
        assertEquals(WhyCopy("why_recent_minutes_compact", 2), recent(120_000)) // 2:00
        assertEquals(WhyCopy("why_recent_minutes_compact", 59), recent(59 * 60_000L))
        assertEquals(WhyCopy("why_recent_hours_compact", 1), recent(60 * 60_000L))
        assertEquals(
            WhyCopy("why_recent_hours_compact", 23),
            recent(23 * 3_600_000L + 59 * 60_000L), // 23:59
        )
        assertEquals(WhyCopy("why_recent_days_compact", 1), recent(24 * 3_600_000L))
        assertEquals(WhyCopy("why_recent_days_compact", 2), recent(49 * 3_600_000L))
        // Negative age (clock skew) reads as now, never a negative quantity.
        assertEquals("why_recent_now_compact", recent(-5_000)?.resName)
        // No age: no truthful age copy at any tier.
        for (tier in WhyTier.entries) {
            assertNull(DikcizWhyLabels.copy(WhyReason.RECENT, null, tier, usageAccess = true))
        }
    }

    @Test
    fun copyTiersAndUsageAccessWording() {
        val age = 5 * 60_000L
        assertEquals(
            "why_recent_minutes_regular",
            DikcizWhyLabels.copy(WhyReason.RECENT, age, WhyTier.REGULAR, true)?.resName,
        )
        assertEquals(
            "why_recent_minutes_spoken",
            DikcizWhyLabels.copy(WhyReason.RECENT, age, WhyTier.SPOKEN, true)?.resName,
        )
        // Without usage access, spoken/sheet say "opened from here".
        assertEquals(
            "why_recent_minutes_spoken_opened",
            DikcizWhyLabels.copy(WhyReason.RECENT, age, WhyTier.SPOKEN, false)?.resName,
        )
        assertEquals(
            "why_recent_minutes_sheet_opened",
            DikcizWhyLabels.copy(WhyReason.RECENT, age, WhyTier.SHEET, false)?.resName,
        )
        // Cell tiers never say "used", so they do not change.
        assertEquals(
            "why_recent_minutes_compact",
            DikcizWhyLabels.copy(WhyReason.RECENT, age, WhyTier.COMPACT, false)?.resName,
        )
        assertEquals(
            "why_frequent_spoken_opened",
            DikcizWhyLabels.copy(WhyReason.FREQUENT, null, WhyTier.SPOKEN, false)?.resName,
        )
        assertEquals(
            "why_usual_time_sheet",
            DikcizWhyLabels.copy(WhyReason.USUAL_TIME, null, WhyTier.SHEET, true)?.resName,
        )
    }

    @Test
    fun afterAppCopyNeedsAnchorNameExceptCompact() {
        val compact = DikcizWhyLabels.copy(WhyReason.AFTER_APP, null, WhyTier.COMPACT, true)
        assertEquals("why_after_app_compact", compact?.resName)
        assertFalse(compact!!.needsAnchorName)
        for (tier in listOf(WhyTier.REGULAR, WhyTier.SPOKEN, WhyTier.SHEET)) {
            val copy = DikcizWhyLabels.copy(WhyReason.AFTER_APP, null, tier, true)
            assertTrue("$tier needs anchor name", copy!!.needsAnchorName)
        }
    }

    @Test
    fun newInstallCopy() {
        assertEquals(
            "why_new_install_compact",
            DikcizWhyLabels.copy(WhyReason.NEW_INSTALL, null, WhyTier.COMPACT, true)?.resName,
        )
        assertEquals(
            WhyCopy("why_new_install_sheet", 42),
            DikcizWhyLabels.copy(WhyReason.NEW_INSTALL, 42 * 60_000L, WhyTier.SHEET, true),
        )
        assertNull(
            DikcizWhyLabels.copy(WhyReason.NEW_INSTALL, null, WhyTier.SHEET, true),
        )
    }

    @Test
    fun allResNamesCoversEveryCopyAndOnlyThose() {
        val ages = listOf(null, 0L, 5 * 60_000L, 3 * 3_600_000L, 2 * 24 * 3_600_000L)
        val seen = mutableSetOf<String>()
        for (reason in WhyReason.entries) {
            for (tier in WhyTier.entries) {
                for (age in ages) {
                    for (usageAccess in listOf(true, false)) {
                        DikcizWhyLabels.copy(reason, age, tier, usageAccess)
                            ?.let { seen += it.resName }
                    }
                }
            }
        }
        assertEquals(DikcizWhyLabels.ALL_RES_NAMES, seen)
    }
}
