package org.fossify.home.dikciz.eval

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P5a-E1 corpus hygiene: pool sizes/uniqueness, C1 non-subsequence
 * guarantee, Cat H disjoint partitions + collision freedom +
 * byte determinism, curated counts per category. Runs before any
 * baseline measurement (expansion spec section 3.2 step 1).
 */
class DikcizSearchEvalCorpusHygieneTest {

    private val dev = DikcizSearchEvalCorpusLoader.loadDev()
    private val heldOut = DikcizSearchEvalCorpusLoader.loadHeldOut(dev)

    @Test
    fun corePoolsAreExactAndUnique() {
        assertEquals(124, dev.core124.size)
        val core512 = dev.pool("core-512")
        assertEquals(512, core512.size)
        assertEquals(
            512,
            core512.map { it.packageName }.toSet().size,
        )
        assertEquals(512, core512.map { it.component }.toSet().size)
        assertEquals(
            512,
            core512.map { it.label.lowercase(Locale.ROOT) }
                .toSet().size,
        )
        val synthetic = core512.drop(124)
        assertEquals(388, synthetic.size)
        // Deterministic: regenerating yields the identical pool.
        assertEquals(core512, dev.pool("core-512"))
        // No synthetic label carries a banned segment initialism.
        val banned = dev.syntheticPool!!.bannedInitialisms
        for (app in synthetic) {
            val initials = app.label.split(" ")
                .map { it.first() }
                .joinToString("")
                .uppercase(Locale.ROOT)
            assertTrue(
                "${app.label} initialism $initials banned",
                initials !in banned,
            )
        }
    }

    @Test
    fun c1QueriesAreNonSubsequenceOfEveryCore512LabelAndPackage() {
        // P5a-F1 widening (E6 adjudication): xyz matched mpv /
        // Bluesky via the literal .xyz package segment, which the
        // label-only check missed. Every C1 query must be a
        // non-subsequence of BOTH label and packageName across
        // all 512 apps (real core-124 + synthetic 388).
        val core512 = dev.pool("core-512")
        val c1 = dev.cases.filter { it.category == "garbage-c1" }
        assertEquals(24, c1.size)
        for (case in c1) {
            val query = case.query!!.lowercase(Locale.ROOT)
            for (app in core512) {
                assertTrue(
                    "C1 $query is a label subsequence of ${app.label}",
                    !DikcizSearchEvalCorpusLoader.isSubsequence(
                        query,
                        app.label.lowercase(Locale.ROOT),
                    ),
                )
                assertTrue(
                    "C1 $query is a package subsequence of " +
                        app.packageName,
                    !DikcizSearchEvalCorpusLoader.isSubsequence(
                        query,
                        app.packageName.lowercase(Locale.ROOT),
                    ),
                )
            }
        }
    }

    @Test
    fun curatedCountsMatchExpansionSpec() {
        val byCategory = dev.cases.groupingBy { it.category }
            .eachCount()
        assertEquals(8, byCategory["acceptance"])
        assertEquals(25, byCategory["window-typo"])
        assertEquals(24, byCategory["garbage-c1"])
        assertEquals(20, byCategory["garbage-c2"])
        assertEquals(16, byCategory["garbage-c3"])
        assertEquals(24, byCategory["alias-tier"])
        // AN-F1 B2: Cat D-ext Dev synonyms, never held-out.
        assertEquals(8, byCategory["alias-dev-ext"])
        assertEquals(4, byCategory["new-install"])
        assertEquals(1, byCategory["centerpiece-churn"])
        assertEquals(5, byCategory["app-graph"])
        assertEquals(10, byCategory["cap-invariant"])
        assertEquals(145, dev.cases.size)
        // Pure 212 window held-out: 12 curated B cases here
        // plus 200 generated H cases (AN-F1 B2).
        assertEquals(12, heldOut.cases.size)
        assertTrue(
            heldOut.cases.all {
                it.category == "window-typo-heldout"
            },
        )
        val allIds = dev.cases.map { it.id } +
            heldOut.cases.map { it.id }
        assertEquals(allIds.size, allIds.toSet().size)
        // C3 forbidden-pair denominator >= 48.
        val forbiddenPairs = dev.cases
            .filter { it.category == "garbage-c3" }
            .sumOf { it.desired.mustNotAppear.size }
        assertTrue("C3 pairs $forbiddenPairs", forbiddenPairs >= 48)
        // Baseline/gate consistency on curated cases.
        for (case in dev.cases + heldOut.cases) {
            assertTrue(
                "${case.id} status ${case.baselineStatus}",
                case.baselineStatus in setOf("PASS", "KNOWN_FAIL"),
            )
            assertEquals(
                "${case.id} gateClass",
                if (case.baselineStatus == "PASS") {
                    "BLOCKING_NOW"
                } else {
                    "P5B_GATE"
                },
                case.gateClass,
            )
            if (case.baselineStatus == "KNOWN_FAIL") {
                assertTrue(
                    "${case.id} needs targetAdd",
                    case.targetAdd != null,
                )
            }
        }
        // jsParityRequired: Cats A + B + C only.
        val jsCases = (dev.cases + heldOut.cases)
            .filter { it.jsParityRequired }
        // Cats A+B+C minus win-23-gemqini (W-3 whole-word
        // fallback) minus garb-c3-09-cmr (AN-F1 B3
        // CATALOG_ALIAS_KOTLIN_ONLY exclusion) = 103.
        assertEquals(8 + 25 + 60 + 12 - 2, jsCases.size)
        val exclusions = (dev.cases + heldOut.cases)
            .filter { it.jsParityExclusionClass != null }
        assertTrue(
            "CATALOG_ALIAS_KOTLIN_ONLY exclusions " +
                "${exclusions.size} > 3 (E6 sign-off)",
            exclusions.size <= 3,
        )
        assertTrue(
            exclusions.all {
                it.jsParityExclusionClass ==
                    "CATALOG_ALIAS_KOTLIN_ONLY" &&
                    !it.jsParityRequired &&
                    !it.jsParityExclusionReason.isNullOrBlank()
            },
        )
        assertTrue(
            jsCases.all {
                it.category in setOf(
                    "acceptance",
                    "window-typo",
                    "window-typo-heldout",
                    "garbage-c1",
                    "garbage-c2",
                    "garbage-c3",
                )
            },
        )
        // corpusVersion agrees across splits (baseline asserted
        // against it in Dev/Gate tests).
        assertEquals(dev.corpusVersion, heldOut.corpusVersion)
        // B3 wired (Add 6): expectedCatalogTierLabel is
        // enforced by the harness against production tiers;
        // no inert-input acknowledgments remain anywhere.
        val alias = dev.cases.filter { it.category == "alias-tier" }
        assertEquals(24, alias.size)
        assertTrue(
            alias.filter { it.desired.catalogTargets.isNotEmpty() }
                .all {
                    it.desired.expectedCatalogTierLabel == "TIER_2_5"
                },
        )
        assertTrue(
            (dev.cases + heldOut.cases).all {
                it.acknowledgedInertInputs.isEmpty()
            },
        )
        // B3: exactly cap-07/09/10 set prior/alias override
        // inputs, now consumed by the shipped adapter.
        val inertCases = dev.cases.filter { case ->
            case.poolOverrides.any { override ->
                override.graphPrior != null ||
                    override.newInstallPrior != null ||
                    override.queryLearningPrior != null ||
                    override.catalogAliases.isNotEmpty()
            }
        }
        assertEquals(
            setOf(
                "cap-07-overflow",
                "cap-09-saturation",
                "cap-10-alias-vs-literal",
            ),
            inertCases.map { it.id }.toSet(),
        )
        assertTrue(
            inertCases.all { it.acknowledgedInertInputs.isEmpty() },
        )
        // W-4 pool exclusion is exactly the FairEmail split case.
        val excluding = dev.cases.filter {
            it.poolExcludePackages.isNotEmpty()
        }
        assertEquals(
            listOf("win-01b-fen-no-fairemail"),
            excluding.map { it.id },
        )
        assertEquals(
            listOf("eu.faircode.email"),
            excluding.single().poolExcludePackages,
        )
    }

    @Test
    fun synthSplitsAreDisjointDeterministicAndCollisionFree() {
        val hDev = DikcizSearchSynthGenerator.generate(
            dev.core124,
            dev.syntheticSeed,
            heldOut = false,
        )
        val hHeld = DikcizSearchSynthGenerator.generate(
            dev.core124,
            heldOut.syntheticSeed,
            heldOut = true,
        )
        assertEquals(71001L, dev.syntheticSeed)
        assertEquals(72002L, heldOut.syntheticSeed)
        assertEquals(200, hDev.size)
        assertEquals(200, hHeld.size)
        assertEquals(200, dev.syntheticCount)
        assertEquals(200, heldOut.syntheticCount)
        for (bucket in 0 until 4) {
            assertEquals(
                50,
                hDev.count { it.id.contains("-b$bucket-") },
            )
            assertEquals(
                50,
                hHeld.count { it.id.contains("-b$bucket-") },
            )
        }
        // Query uniqueness within and across splits (effective N;
        // a dev query reused held-out would leak tuning signal).
        val devQueries = hDev.map { it.query }
        val heldQueries = hHeld.map { it.query }
        assertEquals(devQueries.size, devQueries.toSet().size)
        assertEquals(heldQueries.size, heldQueries.toSet().size)
        assertTrue(
            "synth query reuse across splits",
            devQueries.toSet().intersect(heldQueries.toSet())
                .isEmpty(),
        )
        // Disjoint target partitions.
        val devTargets = hDev.map { it.targetPackage }.toSet()
        val heldTargets = hHeld.map { it.targetPackage }.toSet()
        assertTrue(
            "synth partitions overlap: " +
                devTargets.intersect(heldTargets),
            devTargets.intersect(heldTargets).isEmpty(),
        )
        // Byte determinism across generator runs.
        val again = DikcizSearchSynthGenerator.generate(
            dev.core124,
            dev.syntheticSeed,
            heldOut = false,
        )
        assertEquals(
            hDev.map { Triple(it.id, it.query, it.targetPackage) },
            again.map { Triple(it.id, it.query, it.targetPackage) },
        )
        // Collision hygiene re-verified independently.
        val byPackage = dev.core124.associateBy { it.packageName }
        for (case in hDev + hHeld) {
            val target = byPackage.getValue(case.targetPackage!!)
            assertTrue(
                "${case.id} query ${case.query} collides",
                DikcizSearchSynthGenerator.collisionFree(
                    case.query!!,
                    target,
                    dev.core124,
                ),
            )
        }
    }
}
