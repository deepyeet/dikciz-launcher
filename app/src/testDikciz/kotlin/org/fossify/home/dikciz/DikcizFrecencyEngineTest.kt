package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.54.0 frecency-everywhere engine: saturation, session
 * dedupe, source weights, two-timescale burst (DEPSTECH
 * acceptance), hysteresis/churn, temp pins, demote/dont-learn,
 * context cap, shadow replay, codec back-compat.
 */
class DikcizFrecencyEngineTest {
    private val day = DikcizFrecencyScoring.DAY_MILLISECONDS
    private val now = 400L * day

    private fun breakdown(
        label: String,
        packageName: String,
        signals: DikcizAppSignals?,
        configuration: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
        at: Long = now,
    ) = DikcizFrecencyScoring.breakdown(
        label, packageName, "$packageName/.Main", signals,
        configuration, at,
    )

    @Test
    fun daySaturationCapsBinges() {
        assertEquals(0.0, DikcizFrecencyMath.saturatedDayCount(0.0), 0.0)
        assertTrue(
            DikcizFrecencyMath.saturatedDayCount(1.0) in 0.8..0.9,
        )
        assertTrue(
            DikcizFrecencyMath.saturatedDayCount(30.0) <= 3.0,
        )
        // 30 taps in one day < 3 taps on each of 7 days.
        val binge = DikcizFrecencyMath.decayedSaturated(
            mapOf(400L to 30.0), now, 7.0,
        )
        val habit = DikcizFrecencyMath.decayedSaturated(
            (394L..400L).associateWith { 3.0 }, now, 7.0,
        )
        assertTrue(habit > binge * 2)
    }

    @Test
    fun sessionDedupeAndSourceWeights() {
        val base = now
        val events = listOf(
            // One session: notification summon then dock taps.
            DikcizLaunchEvent(
                "com.a", base, DikcizLaunchSource.Notification,
            ),
            DikcizLaunchEvent(
                "com.a", base + 5 * 60_000, DikcizLaunchSource.Dock,
            ),
            DikcizLaunchEvent(
                "com.a", base + 10 * 60_000, DikcizLaunchSource.Dock,
            ),
            // New session after >30min idle, deliberate search pick.
            DikcizLaunchEvent(
                "com.a", base + 2 * 3_600_000, DikcizLaunchSource.Search,
            ),
        )
        val effective = DikcizFrecencyMath.effectiveCountsByDay(events)
        // Session 1 counts once at dock weight 0.5 (max in
        // session), session 2 at search weight 1.0.
        assertEquals(1.5, effective.values.sum(), 1e-9)
        // Notification-only training is near zero.
        val notifOnly = DikcizFrecencyMath.effectiveCountsByDay(
            listOf(
                DikcizLaunchEvent(
                    "com.b", base, DikcizLaunchSource.Notification,
                ),
            ),
        )
        assertEquals(0.05, notifOnly.values.sum(), 1e-9)
    }

    /**
     * DEPSTECH acceptance: a project app used heavily for 3
     * days rises into the top-8 during the burst, leaves the
     * top-8 by ~3 idle days, leaves the top-16 by ~7 idle
     * days, and returns fast on reuse.
     */
    @Test
    fun depstechBurstAcceptance() {
        val today = now / day
        // 24 baseline apps, graded daily habits over 28 days.
        // Baselines keep being used through the idle period:
        // their buckets are relative to the evaluation time.
        fun baseline(index: Int, at: Long): DikcizAppSignals {
            val (perDay, foregroundMinutes) = when {
                index < 4 -> 4 to 60L
                index < 8 -> 3 to 40L
                index < 16 -> 2 to 20L
                else -> 1 to 8L
            }
            val atDay = at / day
            return DikcizAppSignals(
                packageName = "com.base$index",
                launchesByDay = (atDay - 27..atDay)
                    .associateWith { perDay },
                foregroundMilliseconds = foregroundMinutes * 60_000,
                lastUsedMilliseconds = at - 3_600_000,
            )
        }
        fun rankOfDepstech(at: Long, extraDays: Map<Long, Int>): Int {
            val depstech = DikcizAppSignals(
                packageName = "com.depstech",
                launchesByDay = extraDays,
                foregroundMilliseconds = 240 * 60_000,
                lastUsedMilliseconds =
                    (extraDays.keys.max() * day) + day / 2,
            )
            val breakdowns = (0 until 24).map { index ->
                breakdown(
                    "Base$index", "com.base$index", baseline(index, at),
                    at = at,
                )
            } + breakdown(
                "DEPSTECH", "com.depstech", depstech, at = at,
            )
            val ranked = DikcizFrecencyScoring.rank(breakdowns)
            return ranked.indexOfFirst {
                it.packageName == "com.depstech"
            } + 1
        }
        // Burst days: today-2..today, 20 launches/day.
        val burst = mapOf(
            today - 2 to 20, today - 1 to 20, today to 20,
        )
        val duringBurst = rankOfDepstech(now, burst)
        assertTrue(
            "during burst rank=$duringBurst must be top-8",
            duringBurst <= 8,
        )
        // 3 idle days later: out of top-8. Baselines keep
        // being used (their buckets shift with `at` only via
        // decay, which is the conservative direction).
        val idle3 = rankOfDepstech(now + 3 * day, burst)
        assertTrue("idle3 rank=$idle3 must leave top-8", idle3 > 8)
        val idle7 = rankOfDepstech(now + 7 * day, burst)
        assertTrue("idle7 rank=$idle7 must leave top-16", idle7 > 16)
        // Fast return: by the second day of the resumed
        // project after the idle week it is back in top-8
        // (day one lands at the edge; burst is capped, so
        // return is earned, not stored).
        val reuse = burst + (today + 7 to 12) + (today + 8 to 12)
        val returned = rankOfDepstech(now + 8 * day, reuse)
        assertTrue(
            "reuse rank=$returned must return to top-8",
            returned <= 8,
        )
    }

    @Test
    fun burstIsCapped() {
        val today = now / day
        val huge = mapOf(today to 500.0)
        val score = DikcizFrecencyMath.burstScore(huge, now, cap = 1.1)
        assertEquals(1.1, score, 1e-9)
    }

    @Test
    fun hysteresisHoldsMarginalChallengerAndBudgetCapsChurn() {
        val previous = listOf("a", "b", "c", "d", "e", "f", "g", "h")
        // Challenger i barely beats h: held out of top-8.
        val scores = previous.associateWith { 2.0 } +
            mapOf("i" to 2.05)
        val held = DikcizStability.stabilize(
            previous, listOf("a", "b", "c", "d", "e", "f", "g", "i", "h"),
            scores, margin = 0.15, churnBudget = 4,
        )
        assertEquals("h", held.order[7])
        // Clear winner clears the margin.
        val clear = DikcizStability.stabilize(
            previous, listOf("a", "b", "c", "d", "e", "f", "g", "i", "h"),
            scores + ("i" to 3.0), margin = 0.15, churnBudget = 4,
        )
        assertEquals("i", clear.order[7])
        // Full reshuffle with budget 2: at most 2 protected
        // positions change identity.
        val reversed = previous.reversed()
        val capped = DikcizStability.stabilize(
            previous, reversed,
            reversed.mapIndexed { index, pkg ->
                pkg to (10.0 - index)
            }.toMap(),
            margin = 0.0, churnBudget = 2,
        )
        assertTrue("churn=${capped.churn}", capped.churn <= 2)
        // Pins are exempt from hysteresis.
        val pinned = DikcizStability.stabilize(
            previous, listOf("i") + previous,
            scores + ("i" to 0.0), pinned = setOf("i"),
            margin = 0.15, churnBudget = 4,
        )
        assertEquals("i", pinned.order.first())
    }

    @Test
    fun heldSwapsCountsRefusedPairOnceAcrossSwapPasses() {
        // b ranks ahead of a but only by 0.05 (< margin), so
        // the (a, b) swap is refused. e/d/c keep swapping
        // below them for several passes, re-examining (a, b)
        // each pass; it must still count as one held swap.
        val result = DikcizStability.stabilize(
            previousOrder = listOf("a", "b", "c", "d", "e"),
            ranked = listOf("b", "a", "e", "d", "c"),
            scores = mapOf(
                "a" to 2.0, "b" to 2.05,
                "c" to 0.0, "d" to 1.0, "e" to 2.0,
            ),
            margin = 0.15, churnBudget = 4,
        )
        assertEquals(listOf("a", "b", "e", "d", "c"), result.order)
        assertEquals(1, result.heldSwaps)
    }

    @Test
    fun tempPinRanksAfterPinsAndExpires() {
        val configuration = DikcizFrecencyConfiguration(
            pins = listOf("com.pinned"),
            tempPins = listOf(
                DikcizTempPin("com.project", now + 7 * day, "tray"),
                DikcizTempPin("com.expired", now - day),
            ),
        )
        val breakdowns = listOf(
            breakdown("Popular", "com.popular", DikcizAppSignals(
                "com.popular",
                launchesByDay = mapOf(now / day to 5),
                lastUsedMilliseconds = now,
            ), configuration),
            breakdown("Project", "com.project", null, configuration),
            breakdown("Pinned", "com.pinned", null, configuration),
            breakdown("Expired", "com.expired", null, configuration),
        )
        val ranked = DikcizFrecencyScoring.rank(breakdowns)
        assertEquals("com.pinned", ranked[0].packageName)
        assertEquals("com.project", ranked[1].packageName)
        assertFalse(
            ranked.first { it.packageName == "com.expired" }.tempPinned,
        )
        // Temp pin renders on the dock without usage access.
        val dock = DikcizFrecencyScoring.dockPackages(
            breakdowns, usageAvailable = false,
        )
        assertTrue("com.project" in dock)
        assertFalse("com.popular" in dock)
    }

    @Test
    fun demoteAndDontLearn() {
        val signals = DikcizAppSignals(
            "com.a",
            launchesByDay = mapOf(now / day to 5),
            lastUsedMilliseconds = now,
        )
        val plain = breakdown("A", "com.a", signals)
        val demoted = breakdown(
            "A", "com.a", signals,
            DikcizFrecencyConfiguration(
                demotions = mapOf("com.a" to 0.25),
            ),
        )
        assertEquals(plain.score * 0.25, demoted.score, 1e-9)
        val notLearned = breakdown(
            "A", "com.a", signals,
            DikcizFrecencyConfiguration(dontLearn = listOf("com.a")),
        )
        assertEquals(0.0, notLearned.score, 1e-9)
        assertEquals(0, notLearned.launches)
        assertTrue(notLearned.whyLabels(now).any {
            it.contains("Not learned")
        })
    }

    @Test
    fun whyLabelsExplain() {
        val signals = DikcizAppSignals(
            "com.a",
            launchesByDay = (now / day - 9..now / day)
                .associateWith { 3 },
            lastUsedMilliseconds = now - 3_600_000,
            searchSelectionsByDay = mapOf(now / day to 2),
        )
        val labels = breakdown("A", "com.a", signals).whyLabels(now)
        assertTrue(labels.any { it == "Used today" })
        assertTrue(labels.any { it.contains("Active 10 days") })
        assertTrue(labels.any { it.contains("search") })
    }

    @Test
    fun contextMultiplierCappedAndEvidenceGated() {
        val events = (0 until 20).map { index ->
            DikcizLaunchEvent(
                "com.morning",
                now - index * day + 8 * 3_600_000,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.alarm",
            )
        }
        val multiplier = DikcizContextBoost.multiplier(
            "com.morning", events,
            DikcizSearchContext(
                hourOfDay = 8, previousPackage = "com.alarm",
            ),
        ) { timestamp -> ((timestamp / 3_600_000) % 24).toInt() }
        assertTrue(multiplier > 1.0)
        assertTrue(multiplier <= 2.0)
        // No evidence: exactly 1.0.
        assertEquals(
            1.0,
            DikcizContextBoost.multiplier(
                "com.unknown", events,
                DikcizSearchContext(hourOfDay = 8),
            ) { 8 },
            0.0,
        )
    }

    @Test
    fun exactPrefixBeatsContextBoost() {
        data class App(val label: String, val pkg: String)
        val apps = listOf(
            App("Maps", "com.maps"),
            App("Maple Story", "com.maple"),
            App("Mango App", "com.mango"),
        )
        val ranked = DikcizFrecencyScoring.rankSearchMatchingBy(
            apps, "map",
            label = { it.label },
            packageName = { it.pkg },
            component = { "${it.pkg}/.Main" },
            score = { if (it.pkg == "com.mango") 100.0 else 0.0 },
            contextMultiplier = {
                if (it.pkg == "com.mango") 2.0 else 1.0
            },
        )
        // Prefix tier (Maps, Maple) ahead of fuzzy Mango
        // despite max context + frecency.
        assertEquals("com.mango", ranked.last().pkg)
    }

    @Test
    fun tierTwoPriorIsBoundedAndSingleCounted() {
        // Plan section 5.1: inside Tier 2 the prior is
        // min(12, min(8, round(2*ln(1+F))) + round(10*ln(C))),
        // frecency on raw F and context on clamped C, so usage
        // resolves close races (<=12 points) but never buries a
        // clearly better text match. "mail" raw scores:
        // K-9 Mail 90, Proton Mail 87.
        data class App(val label: String, val pkg: String)
        val apps = listOf(
            App("K-9 Mail", "com.k9"),
            App("Proton Mail", "ch.protonmail"),
        )
        fun ranked(
            frecency: Double,
            context: Double,
        ): List<String> = DikcizFrecencyScoring.rankSearchMatchingBy(
            apps, "mail",
            label = { it.label },
            packageName = { it.pkg },
            component = { "${it.pkg}/.Main" },
            score = { if (it.pkg == "ch.protonmail") frecency else 0.0 },
            contextMultiplier = {
                if (it.pkg == "ch.protonmail") context else 1.0
            },
        ).map { it.pkg }
        // No usage: text score decides.
        assertEquals("com.k9", ranked(0.0, 1.0).first())
        // Heavy frecency alone: +8 prior flips the 3-point race.
        assertEquals("ch.protonmail", ranked(200.0, 1.0).first())
        // Context alone at F=0 still applies: round(10*ln2)=+7.
        assertEquals("ch.protonmail", ranked(0.0, 2.0).first())
        // The 12-point cap cannot overcome a >12-point text
        // deficit: Reddit ("Rddt" 80, F=0) stays ahead of
        // RedReader (56) even at max frecency + context
        // (56 + 12 = 68 < 80).
        val typoApps = listOf(
            App("Reddit", "com.reddit.frontpage"),
            App("RedReader", "org.quantumbadger.redreader"),
        )
        val typoRanked = DikcizFrecencyScoring.rankSearchMatchingBy(
            typoApps, "Rddt",
            label = { it.label },
            packageName = { it.pkg },
            component = { "${it.pkg}/.Main" },
            score = {
                if (it.pkg == "org.quantumbadger.redreader") {
                    200.0
                } else {
                    0.0
                }
            },
            contextMultiplier = {
                if (it.pkg == "org.quantumbadger.redreader") {
                    2.0
                } else {
                    1.0
                }
            },
        )
        assertEquals("com.reddit.frontpage", typoRanked.first().pkg)
    }

    @Test
    fun shadowReplayWalkForwardNoLeakage() {
        // com.daily every day, com.rare once at the end.
        val events = mutableListOf<DikcizLaunchEvent>()
        for (index in 0 until 40) {
            events += DikcizLaunchEvent(
                "com.daily", now - (40 - index) * day,
                DikcizLaunchSource.Drawer,
            )
            events += DikcizLaunchEvent(
                "com.other${index % 5}",
                now - (40 - index) * day + 3_600_000,
                DikcizLaunchSource.Search,
            )
        }
        events += DikcizLaunchEvent(
            "com.rare", now, DikcizLaunchSource.Search,
        )
        val metrics = DikcizShadowEval.replay(events)
        assertEquals(81, metrics.events)
        assertTrue(metrics.evaluated > 0)
        assertTrue(metrics.hitAt8 > 0.8)
        assertTrue(metrics.meanReciprocalRank > 0.5)
        assertTrue(metrics.searchFallbackRate in 0.0..1.0)
        // Empty log: honest zeros, no NaN.
        val empty = DikcizShadowEval.replay(emptyList())
        assertEquals(0, empty.evaluated)
        assertEquals(0.0, empty.hitAt8, 0.0)
    }

    @Test
    fun eventLogCodecRoundTripAndPrune() {
        val events = listOf(
            DikcizLaunchEvent(
                "com.a", now, DikcizLaunchSource.Search,
                queryLength = 3, rankShown = 1,
                previousPackage = "com.b",
            ),
            DikcizLaunchEvent(
                "com.b", now - 100 * day, DikcizLaunchSource.Dock,
            ),
        )
        val decoded = DikcizLaunchEventLog.decode(
            DikcizLaunchEventLog.encode(events),
        )
        assertEquals(events, decoded)
        val pruned = DikcizLaunchEventLog.prune(events, now)
        assertEquals(1, pruned.size)
        assertEquals("com.a", pruned[0].packageName)
    }

    @Test
    fun codecOmitsNewKeysWhenDefaultAndParsesWhenPresent() {
        val defaultsJson = with(DikcizFrecencyCodec) {
            DikcizFrecencyConfiguration().toJson()
        }
        for (key in listOf(
            "preset", "tempPins", "demotions", "dontLearn",
            "aliases", "hysteresisMargin", "churnBudgetPerDay",
        )) {
            assertFalse("default json must omit $key", defaultsJson.has(key))
        }
        assertFalse(
            defaultsJson.getJSONObject("weights").has("burst"),
        )
        val configured = DikcizFrecencyConfiguration(
            preset = DikcizFrecencyPreset.Project,
            tempPins = listOf(
                DikcizTempPin("com.project", now + 7 * day, "depstech"),
            ),
            demotions = mapOf("com.noisy" to 0.25),
            dontLearn = listOf("com.private"),
            aliases = mapOf("gm" to "com.google.android.gm"),
            hysteresisMargin = 0.2,
            churnBudgetPerDay = 3,
            weights = DikcizFrecencyWeights(burst = 1.5),
        )
        val roundTripped = DikcizFrecencyCodec.parse(
            with(DikcizFrecencyCodec) { configured.toJson() },
            "test",
        )
        assertEquals(configured, roundTripped)
        // Patch path accepts the new fields.
        val patched = DikcizFrecencyCodec.applyPatch(
            DikcizFrecencyConfiguration(),
            JSONObject().put("preset", "stable")
                .put("aliases", JSONObject().put("yt", "com.yt")),
            "patch",
        )
        assertEquals(DikcizFrecencyPreset.Stable, patched.preset)
        assertEquals("com.yt", patched.aliases["yt"])
        // Invalid values reject.
        for (bad in listOf(
            JSONObject().put("preset", "wild"),
            JSONObject().put(
                "demotions", JSONObject().put("com.a", 2.0),
            ),
            JSONObject().put(
                "aliases", JSONObject().put("GM", "com.a"),
            ),
            JSONObject().put("hysteresisMargin", 9.0),
        )) {
            try {
                DikcizFrecencyCodec.applyPatch(
                    DikcizFrecencyConfiguration(), bad, "patch",
                )
                throw AssertionError("expected rejection: $bad")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
    }

    /**
     * OD-10 wave C: the batch multipliers() must reproduce
     * multiplier() exactly across hour-bucket, charging,
     * Bluetooth and transition branches, the <4-events
     * evidence gate, a self previous-package, and unknown /
     * duplicate packages. hourOf is consulted at most once
     * per distinct timestamp of an evidence-gated package.
     */
    @Test
    fun batchContextMultipliersMatchSingleMultipliers() {
        val hour = 3_600_000L
        val events = mutableListOf<DikcizLaunchEvent>()
        for (index in 0 until 12) {
            events += DikcizLaunchEvent(
                "com.morning", now - index * day + 8 * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.alarm",
                charging = true, bluetoothBucket = "bt:car",
            )
            events += DikcizLaunchEvent(
                "com.evening", now - index * day + 20 * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.work",
                charging = index % 3 == 0,
                bluetoothBucket = if (index % 4 == 0) {
                    "bt:car"
                } else {
                    null
                },
            )
            events += DikcizLaunchEvent(
                "com.alarm", now - index * day + 7 * hour,
                DikcizLaunchSource.External,
            )
        }
        // Duplicate timestamps: hourOf must be memoised.
        repeat(3) {
            events += DikcizLaunchEvent(
                "com.morning", now + 8 * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.alarm",
                charging = true, bluetoothBucket = "bt:car",
            )
        }
        // Below the evidence gate.
        for (index in 0 until 3) {
            events += DikcizLaunchEvent(
                "com.sparse", now - index * day + 8 * hour,
                DikcizLaunchSource.Drawer,
                previousPackage = "com.alarm",
            )
        }
        val hourOf: (Long) -> Int = { timestamp ->
            ((timestamp / hour) % 24).toInt()
        }
        val packages = listOf(
            "com.morning", "com.evening", "com.alarm",
            "com.sparse", "com.unknown", "com.morning",
        )
        val contexts = listOf(
            DikcizSearchContext(
                hourOfDay = 8, charging = true,
                previousPackage = "com.alarm",
                bluetoothBucket = "bt:car",
                useCharging = true, useBluetooth = true,
            ),
            DikcizSearchContext(
                hourOfDay = 20, charging = false,
                previousPackage = "com.morning",
                bluetoothBucket = "bt:other",
                useCharging = true, useBluetooth = true,
            ),
            DikcizSearchContext(hourOfDay = 8),
            DikcizSearchContext(
                hourOfDay = 3, previousPackage = "com.nobody",
                useCharging = true, useBluetooth = true,
            ),
        )
        for (context in contexts) {
            val batch = DikcizContextBoost.multipliers(
                packages, events, context, hourOf,
            )
            assertEquals(packages.distinct(), batch.keys.toList())
            for (packageName in packages.distinct()) {
                assertEquals(
                    "context=$context pkg=$packageName",
                    DikcizContextBoost.multiplier(
                        packageName, events, context, hourOf,
                    ),
                    batch.getValue(packageName), 0.0,
                )
            }
        }
        assertTrue(
            DikcizContextBoost.multipliers(
                packages, events, contexts[0], hourOf,
            ).getValue("com.morning") > 1.0,
        )
        // hourOf call budget: distinct timestamps of packages
        // with >= 4 own events only (com.sparse excluded).
        var hourCalls = 0
        DikcizContextBoost.multipliers(
            packages, events, contexts[0],
        ) { timestamp ->
            hourCalls += 1
            hourOf(timestamp)
        }
        val expectedCalls = events
            .filter { it.packageName != "com.sparse" }
            .map { it.timestampMilliseconds }
            .distinct().size
        assertEquals(expectedCalls, hourCalls)
    }

    /**
     * OD-10 wave C: breakdown derives the capped burst from
     * one uncapped computation (values identical to
     * burstScore), and the configuration package sets are
     * built once per instance instead of per access.
     */
    @Test
    fun breakdownBurstCapAndHoistedConfigSets() {
        val today = now / day
        val configuration = DikcizFrecencyConfiguration(
            hidden = listOf("com.hidden", "com.hidden"),
            exclusions = listOf("com.excluded"),
            dontLearn = listOf("com.private"),
            archived = listOf(
                DikcizArchivedApp("com.archived", now),
            ),
        )
        assertEquals(
            setOf("com.hidden", "com.archived"),
            configuration.hiddenPackages,
        )
        assertEquals(
            setOf("com.hidden"), configuration.explicitHiddenPackages,
        )
        assertEquals(
            setOf("com.archived"), configuration.archivedPackages,
        )
        assertEquals(
            setOf("com.excluded"), configuration.excludedPackages,
        )
        assertEquals(
            setOf("com.private"), configuration.dontLearnPackages,
        )
        assertSame(
            configuration.hiddenPackages, configuration.hiddenPackages,
        )
        assertSame(
            configuration.excludedPackages,
            configuration.excludedPackages,
        )
        assertSame(
            configuration.dontLearnPackages,
            configuration.dontLearnPackages,
        )
        // Heavy burst: capped exactly at the preset cap.
        val huge = breakdown(
            "Huge", "com.huge",
            DikcizAppSignals(
                "com.huge", launchesByDay = mapOf(today to 500),
                lastUsedMilliseconds = now,
            ),
            configuration,
        )
        assertEquals(
            DikcizFrecencyMath.burstScore(
                mapOf(today to 500.0), now, configuration.burstCap(),
            ),
            huge.burstScore, 0.0,
        )
        assertEquals(configuration.burstCap(), huge.burstScore, 0.0)
        assertTrue(huge.burstCapped)
        // Light use: uncapped value passes through.
        val light = breakdown(
            "Light", "com.light",
            DikcizAppSignals(
                "com.light", launchesByDay = mapOf(today to 1),
                lastUsedMilliseconds = now,
            ),
            configuration,
        )
        assertEquals(
            DikcizFrecencyMath.burstScoreUncapped(
                mapOf(today to 1.0), now,
            ),
            light.burstScore, 0.0,
        )
        assertFalse(light.burstCapped)
        // No signals: zero burst, not capped.
        val none = breakdown("None", "com.none", null, configuration)
        assertEquals(0.0, none.burstScore, 0.0)
        assertFalse(none.burstCapped)
    }
}
