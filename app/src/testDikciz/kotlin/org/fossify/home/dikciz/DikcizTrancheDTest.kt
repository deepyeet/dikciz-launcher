package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.58.0 tranche D (backlog 13-16 feasible subset): context
 * boosts, unlock hysteresis, negative signals, cold-start,
 * freeze, seasonal, transliteration/pinyin/typo matcher,
 * tags/notes/smart groups/saved searches, provider conditional
 * ranking, simulate diff, codec defaults/downgrade omission.
 */
class DikcizTrancheDTest {
    private val day = DikcizFrecencyScoring.DAY_MILLISECONDS
    private val now = 400L * day

    private fun event(
        pkg: String,
        at: Long,
        source: DikcizLaunchSource = DikcizLaunchSource.Drawer,
        rank: Int = -1,
        charging: Boolean? = null,
        bt: String? = null,
    ) = DikcizLaunchEvent(
        pkg, at, source, rankShown = rank,
        charging = charging, bluetoothBucket = bt,
    )

    @Test
    fun chargingAndBluetoothContextBoost() {
        val events = (0 until 8).map {
            event(
                "com.example.maps", now - it * day,
                charging = true, bt = "bt:car",
            )
        } + (0 until 8).map {
            event("com.example.mail", now - it * day, charging = false)
        }
        val context = DikcizSearchContext(
            hourOfDay = 9, charging = true,
            bluetoothBucket = "bt:car",
            useCharging = true, useBluetooth = true,
        )
        val boosted = DikcizContextBoost.multiplier(
            "com.example.maps", events, context,
        ) { 9 }
        assertTrue(boosted > 1.2)
        assertTrue(
            boosted <= DikcizFrecencyMath.MAXIMUM_CONTEXT_MULTIPLIER,
        )
        // Opt-in off: no charging/BT lift.
        val off = DikcizContextBoost.multiplier(
            "com.example.maps", events,
            context.copy(useCharging = false, useBluetooth = false),
        ) { 9 }
        assertTrue(off < boosted)
    }

    @Test
    fun eventLogRoundTripsContextFields() {
        val events = listOf(
            event("com.example.a", now, charging = true, bt = "bt:x"),
            event("com.example.b", now + 1),
        )
        val decoded = DikcizLaunchEventLog.decode(
            DikcizLaunchEventLog.encode(events),
        )
        assertEquals(true, decoded[0].charging)
        assertEquals("bt:x", decoded[0].bluetoothBucket)
        assertNull(decoded[1].charging)
        assertNull(decoded[1].bluetoothBucket)
    }

    @Test
    fun unlockPageHysteresisAndCooldown() {
        val rules = listOf(
            DikcizUnlockPageRule("home", 0, 23, priority = 1),
            DikcizUnlockPageRule("work", 8, 18, priority = 5),
            DikcizUnlockPageRule(
                "night", 22, 6, charging = true, priority = 9,
            ),
        )
        val decide = DikcizUnlockPage.decide(
            "home", rules, hourOfDay = 10, charging = false,
            lastAutoSwitchMilliseconds = 0, nowMilliseconds = now,
        )
        assertTrue(decide.switched)
        assertEquals("work", decide.pageId)
        // Cooldown blocks an immediate second switch.
        val cooled = DikcizUnlockPage.decide(
            "work", rules, hourOfDay = 23, charging = true,
            lastAutoSwitchMilliseconds = now,
            nowMilliseconds = now + 60_000,
        )
        assertFalse(cooled.switched)
        assertEquals("cooldown", cooled.reason)
        // Wrap-around window + charging gate.
        assertEquals(
            "night",
            DikcizUnlockPage.matchingRule(rules, 23, true)?.pageId,
        )
        assertEquals(
            "home",
            DikcizUnlockPage.matchingRule(rules, 23, false)?.pageId,
        )
        // Margin: equal priority does not displace.
        val equal = DikcizUnlockPage.decide(
            "home",
            listOf(
                DikcizUnlockPageRule("home", 0, 23, priority = 3),
                DikcizUnlockPageRule("other", 0, 23, priority = 3),
            ),
            hourOfDay = 10, charging = false,
            lastAutoSwitchMilliseconds = 0, nowMilliseconds = now,
        )
        assertFalse(equal.switched)
    }

    @Test
    fun negativeSignalsPenalizeCorrections() {
        val events = mutableListOf<DikcizLaunchEvent>()
        for (index in 0 until 6) {
            events += event(
                "com.example.bad", now - index * day,
            )
            events += event(
                "com.example.good", now - index * day + 30_000,
            )
        }
        val adjustment = DikcizSignalAdjustments.adjustment(
            "com.example.bad", events, now,
            coldStartEnabled = false, seasonalEnabled = false,
        )
        assertTrue(adjustment.multiplier < 1.0)
        assertTrue(adjustment.labels.isNotEmpty())
        val disabled = DikcizSignalAdjustments.adjustment(
            "com.example.bad", events, now,
            negativeSignalsEnabled = false,
            coldStartEnabled = false, seasonalEnabled = false,
        )
        assertEquals(1.0, disabled.multiplier, 0.0)
    }

    @Test
    fun coldStartGraceAndExplorationSlot() {
        val events = listOf(event("com.example.new", now - day))
        val adjustment = DikcizSignalAdjustments.adjustment(
            "com.example.new", events, now,
            negativeSignalsEnabled = false, seasonalEnabled = false,
        )
        assertTrue(adjustment.multiplier > 1.1)
        val ranked = (0 until 12).map { "com.example.app$it" } +
            "com.example.new"
        val slotted = DikcizSignalAdjustments.explorationSlot(
            ranked, setOf("com.example.new"),
        )
        assertTrue(slotted.take(8).contains("com.example.new"))
        // Pins protected: slot never lands inside the prefix.
        val protected = DikcizSignalAdjustments.explorationSlot(
            ranked, setOf("com.example.new"), protectedPrefix = 8,
        )
        assertEquals(ranked, protected)
    }

    @Test
    fun freezeStopsLearningAndDecay() {
        val configuration = DikcizFrecencyConfiguration(
            freezeStartedAtEpochMilliseconds = now - 7 * day,
            freezeUntilEpochMilliseconds = now + 7 * day,
            freezeLabel = "travel",
        )
        assertTrue(DikcizFreeze.isFrozen(configuration, now))
        assertFalse(DikcizFreeze.shouldLearn(configuration, now))
        assertEquals(
            now - 7 * day,
            DikcizFreeze.effectiveNow(configuration, now),
        )
        val after = now + 8 * day
        assertFalse(DikcizFreeze.isFrozen(configuration, after))
        assertEquals(after, DikcizFreeze.effectiveNow(configuration, after))
    }

    @Test
    fun seasonalReactivationBoostsInSeason() {
        val months = mapOf(11 to 20, 0 to 2, 6 to 1)
        val inSeason = DikcizSignalAdjustments.adjustment(
            "com.example.ski", emptyList(), now,
            monthCounts = months, currentMonth = 11,
            negativeSignalsEnabled = false, coldStartEnabled = false,
        )
        assertTrue(inSeason.multiplier > 1.0)
        val offSeason = DikcizSignalAdjustments.adjustment(
            "com.example.ski", emptyList(), now,
            monthCounts = months, currentMonth = 6,
            negativeSignalsEnabled = false, coldStartEnabled = false,
        )
        assertEquals(1.0, offSeason.multiplier, 0.0)
        val roundTrip = DikcizSeasonalMemory.decode(
            DikcizSeasonalMemory.encode(
                mapOf("com.example.ski" to months),
            ),
        )
        assertEquals(months, roundTrip["com.example.ski"])
    }

    @Test
    fun transliterationPinyinAndTypoMatcher() {
        assertEquals("cafe", DikcizTextMatcher.fold("café"))
        assertEquals("Strasse", DikcizTextMatcher.fold("Straße"))
        assertNotNull(DikcizFuzzySearch.score("cafe", "Café"))
        assertEquals("weixin", DikcizTextMatcher.pinyin("微信"))
        assertEquals("wx", DikcizTextMatcher.pinyinInitials("微信"))
        assertNotNull(DikcizFuzzySearch.score("weixin", "微信"))
        assertNotNull(DikcizFuzzySearch.score("wx", "微信"))
        assertNotNull(DikcizFuzzySearch.score("zhifubao", "支付宝"))
        // Typo: transposition and one substitution.
        assertNotNull(DikcizFuzzySearch.score("calender", "Calendar"))
        assertNotNull(DikcizFuzzySearch.score("setings", "Settings"))
        // Short queries get no typo tolerance.
        assertNull(DikcizFuzzySearch.score("xyz", "Calendar"))
        // Direct match outranks typo match.
        val direct = DikcizFuzzySearch.score("calendar", "Calendar")!!
        val typo = DikcizFuzzySearch.score("calender", "Calendar")!!
        assertTrue(direct > typo)
    }

    @Test
    fun matcherExactScoresAndShortTermTypoSkip() {
        // Exact pins for the fallback path (precompiled
        // regexes, hoisted folded terms, ASCII fold fast
        // path): transliteration scores are the direct score
        // on the extra target minus the handicap, typo-only
        // matches score TYPO_SCORE.
        assertEquals(88, DikcizFuzzySearch.score("cafe", "Café"))
        assertEquals(128, DikcizFuzzySearch.score("weixin", "微信"))
        assertEquals(48, DikcizFuzzySearch.score("wx", "微信"))
        assertEquals(
            DikcizTextMatcher.TYPO_SCORE,
            DikcizFuzzySearch.score("calender", "Calendar"),
        )
        assertEquals("Calendar", DikcizTextMatcher.fold("Calendar"))
        // A term under 4 characters allows no edits and fails
        // the all-terms typo check, so short and mixed queries
        // never typo-match (the label fold/split is skipped);
        // transliteration above still applies to short queries.
        assertFalse(DikcizTextMatcher.typoMatches("ab cd", "ac bd"))
        assertFalse(
            DikcizTextMatcher.typoMatches(
                "calender xyz", "calendar",
            ),
        )
        assertTrue(
            DikcizTextMatcher.typoMatches("calender", "calendar"),
        )
        assertNull(DikcizFuzzySearch.score("ab", "Calendar"))
        assertNull(
            DikcizFuzzySearch.score("calender xyz", "Calendar"),
        )
    }

    @Test
    fun providerConditionalRankingClasses() {
        assertEquals(
            DikcizProviderRanking.QueryClass.PhoneNumber,
            DikcizProviderRanking.classify("+1 425 555 0132"),
        )
        assertEquals(
            DikcizProviderRanking.QueryClass.FileName,
            DikcizProviderRanking.classify("report.pdf"),
        )
        assertEquals(
            DikcizProviderRanking.QueryClass.DateLike,
            DikcizProviderRanking.classify("dentist tomorrow"),
        )
        assertTrue(
            DikcizProviderRanking.orderOffset(
                DikcizProviderRanking.QueryClass.DateLike,
                DikcizSearchProviderKind.Calendar,
            ) < 0,
        )
        assertEquals(
            0,
            DikcizProviderRanking.orderOffset(
                DikcizProviderRanking.QueryClass.General,
                DikcizSearchProviderKind.Calendar,
            ),
        )
    }

    @Test
    fun smartGroupsAndSavedSearches() {
        val apps = listOf(
            DikcizSearchProviders.AppCandidate(
                "Maps", "com.example.maps/.Main", "com.example.maps",
            ),
            DikcizSearchProviders.AppCandidate(
                "Mail", "com.example.mail/.Main", "com.example.mail",
            ),
        )
        val tags = mapOf("com.example.maps" to listOf("travel"))
        assertEquals(
            listOf("com.example.maps"),
            DikcizSmartGroups.members(
                DikcizSmartGroup("Travel", "tag:travel"), apps, tags,
            ),
        )
        assertEquals(
            listOf("com.example.mail"),
            DikcizSmartGroups.members(
                DikcizSmartGroup("Not travel", "-maps"), apps, tags,
            ),
        )
        val saved = listOf(DikcizSavedSearch("Morning", "a: mail"))
        assertEquals(
            1, DikcizSmartGroups.savedSearchMatches(saved, "morn").size,
        )
    }

    @Test
    fun calendarScopeParses() {
        val parsed = DikcizSearchGrammar.parse("e: dentist")
        assertEquals(DikcizSearchScope.Calendar, parsed.scope)
        assertEquals(
            setOf(DikcizSearchProviderKind.Calendar),
            parsed.allowedKinds(),
        )
        assertEquals("dentist", parsed.text)
    }

    @Test
    fun calendarChipLabel() {
        val event = DikcizCalendarChip.NextEvent(
            7, "Dentist", now + 2 * 60 * 60_000, false,
        )
        assertEquals(
            "Dentist · in 2h", DikcizCalendarChip.label(event, now),
        )
    }

    @Test
    fun simulateDiffNamesChangedFields() {
        val current = DikcizFrecencyConfiguration()
        val proposed = current.copy(
            chargingContext = true,
            tags = mapOf("com.example.maps" to listOf("travel")),
        )
        val diff = DikcizFrecencySimulate.diff(current, proposed)
        val changed = diff.getJSONArray("changedFields").toString()
        assertTrue(changed.contains("chargingContext"))
        assertTrue(changed.contains("tags"))
        assertTrue(diff.getString("proposalId").isNotEmpty())
        val movement = DikcizFrecencySimulate.rankMovement(
            listOf("a", "b"), listOf("b", "a"),
        )
        assertEquals(2, movement.length())
    }

    @Test
    fun codecDefaultsOmittedAndRoundTrip() {
        val defaults = DikcizFrecencyConfiguration()
        val json = with(DikcizFrecencyCodec) { defaults.toJson() }
        // Downgrade rule: no tranche D keys at defaults.
        for (key in listOf(
            "chargingContext", "bluetoothContext", "calendarChip",
            "unlockPageAutoSelect", "unlockPageRules", "tags",
            "notes", "smartGroups", "savedSearches",
            "negativeSignals", "coldStartGrace",
            "seasonalReactivation", "providerConditionalRanking",
        )) {
            assertFalse(key, json.has(key))
        }
        val configured = defaults.copy(
            chargingContext = true,
            calendarChip = true,
            unlockPageAutoSelect = true,
            unlockPageRules = listOf(
                DikcizUnlockPageRule("work", 8, 18, true, 5),
            ),
            freezeStartedAtEpochMilliseconds = now,
            freezeUntilEpochMilliseconds = now + day,
            freezeLabel = "travel",
            tags = mapOf("com.example.maps" to listOf("travel")),
            notes = mapOf("com.example.maps" to "offline maps"),
            smartGroups = listOf(DikcizSmartGroup("Travel", "tag:travel")),
            savedSearches = listOf(DikcizSavedSearch("Morning", "a: mail")),
            negativeSignals = false,
        )
        val parsed = DikcizFrecencyCodec.parse(
            with(DikcizFrecencyCodec) { configured.toJson() }, "test",
        )
        assertEquals(configured, parsed)
    }

    @Test
    fun codecPatchAndValidation() {
        val patched = DikcizFrecencyCodec.applyPatch(
            DikcizFrecencyConfiguration(),
            JSONObject(
                """{"chargingContext":true,"tags":{"com.example.a":["x"]}}""",
            ),
            "patch",
        )
        assertTrue(patched.chargingContext)
        assertEquals(listOf("x"), patched.tags["com.example.a"])
        // Freeze needs both bounds.
        var rejected = false
        try {
            DikcizFrecencyCodec.applyPatch(
                DikcizFrecencyConfiguration(),
                JSONObject("""{"freezeUntilEpochMilliseconds":123}"""),
                "patch",
            )
        } catch (expected: HomeConfigException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun calendarProviderNotInDefaults() {
        // Older builds reject unknown kinds; calendar is opt-in.
        assertTrue(
            DikcizSearchProvidersConfiguration.DEFAULT_PROVIDERS
                .none { it.kind == DikcizSearchProviderKind.Calendar },
        )
        assertEquals(
            "localOnlySensitive",
            DikcizSearchProviderKind.Calendar.privacyClass,
        )
    }
}
