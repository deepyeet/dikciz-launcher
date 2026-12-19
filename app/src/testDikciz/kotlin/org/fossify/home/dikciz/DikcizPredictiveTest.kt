package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.55.0 tranche A: next-app suggestions (transitions,
 * why-labels, exploration, confidence gate), drawer/group
 * ordering, dock anchors + variable slot mis-tap guard, and
 * share pair ranking. Pure ranking only; surfaces hide when
 * the gate is closed and nothing auto-launches/forwards.
 */
class DikcizPredictiveTest {
    private val day = DikcizFrecencyScoring.DAY_MILLISECONDS
    private val now = 400L * day

    private fun event(
        packageName: String,
        previous: String?,
        daysAgo: Long = 0,
        source: DikcizLaunchSource = DikcizLaunchSource.Drawer,
    ) = DikcizLaunchEvent(
        packageName = packageName,
        timestampMilliseconds = now - daysAgo * day,
        source = source,
        previousPackage = previous,
    )

    @Test
    fun transitionSuggestionsCarryWhyAndGateOnEvidence() {
        val labels = mapOf(
            "com.chrome" to "Chrome",
            "com.mail" to "Mail",
            "com.maps" to "Maps",
        )
        val scores = mapOf(
            "com.mail" to 2.0, "com.maps" to 1.5,
            "com.chrome" to 3.0,
        )
        // Two observations: below the evidence floor, and the
        // frecency fallback needs 20 events, so gate stays shut.
        val thin = listOf(
            event("com.mail", "com.chrome"),
            event("com.mail", "com.chrome"),
        )
        assertTrue(
            DikcizSuggestions.rank(
                thin, scores, labels, "com.chrome",
                emptySet(), now,
            ).isEmpty(),
        )
        val learned = (1..6).map {
            event("com.mail", "com.chrome", daysAgo = it.toLong())
        } + (1..4).map {
            event("com.maps", "com.chrome", daysAgo = it.toLong())
        }
        val suggestions = DikcizSuggestions.rank(
            learned, scores, labels, "com.chrome",
            emptySet(), now,
        )
        assertEquals(
            listOf("com.mail", "com.maps"),
            suggestions.map { it.packageName },
        )
        assertEquals("After Chrome", suggestions[0].why)
        assertEquals(
            DikcizSuggestionKind.Transition, suggestions[0].kind,
        )
        assertTrue(suggestions[0].confidence > 0.5)
        // Previous app itself is never suggested.
        assertFalse(
            suggestions.any { it.packageName == "com.chrome" },
        )
    }

    @Test
    fun blockedPackagesNeverSuggestedOrTrainedFrom() {
        val events = (1..8).map {
            event("com.secret", "com.chrome", daysAgo = it.toLong())
        }
        val suggestions = DikcizSuggestions.rank(
            events,
            mapOf("com.secret" to 5.0, "com.mail" to 2.0),
            mapOf("com.chrome" to "Chrome"),
            "com.chrome",
            blocked = setOf("com.secret"),
            nowMilliseconds = now,
        )
        assertFalse(
            suggestions.any { it.packageName == "com.secret" },
        )
        // Blocked previous package: no transition surface.
        assertTrue(
            DikcizSuggestions.rank(
                events, mapOf("com.mail" to 2.0), emptyMap(),
                "com.secret", setOf("com.secret"), now,
            ).isEmpty(),
        )
    }

    @Test
    fun explorationTakesLastSlotDeterministically() {
        val events = (1..25).map {
            event("com.mail", "com.chrome", daysAgo = it.toLong())
        }
        val scores = mapOf(
            "com.mail" to 2.0, "com.maps" to 1.5,
            "com.rare" to 0.2, "com.rare2" to 0.1,
        )
        val first = DikcizSuggestions.rank(
            events, scores, mapOf("com.chrome" to "Chrome"),
            "com.chrome", emptySet(), now,
            explorationCandidates = listOf("com.rare", "com.rare2"),
        )
        val again = DikcizSuggestions.rank(
            events, scores, mapOf("com.chrome" to "Chrome"),
            "com.chrome", emptySet(), now,
            explorationCandidates = listOf("com.rare2", "com.rare"),
        )
        assertEquals(first, again)
        val exploration = first.last()
        assertEquals(
            DikcizSuggestionKind.Exploration, exploration.kind,
        )
        assertEquals("Rarely used", exploration.why)
        assertTrue(first.size <= DikcizSuggestions.MAXIMUM_SUGGESTIONS)
        // Exploration alone never opens the gate.
        assertTrue(
            DikcizSuggestions.rank(
                emptyList(), scores, emptyMap(), null,
                emptySet(), now,
                explorationCandidates = listOf("com.rare"),
            ).isEmpty(),
        )
        // Daily rotation is stable within the day.
        assertEquals(
            DikcizSuggestions.explorationPick(
                listOf("com.b", "com.a"), now,
            ),
            DikcizSuggestions.explorationPick(
                listOf("com.a", "com.b"), now + 3_600_000,
            ),
        )
    }

    @Test
    fun frecencyFallbackNeedsHistoryAndScoreFloor() {
        val events = (1..25).map {
            event("com.mail", null, daysAgo = it.toLong())
        }
        val suggestions = DikcizSuggestions.rank(
            events,
            mapOf("com.mail" to 2.0, "com.maps" to 1.0),
            emptyMap(), null, emptySet(), now,
        )
        assertEquals(
            listOf("com.mail", "com.maps"),
            suggestions.map { it.packageName },
        )
        assertTrue(
            suggestions.all {
                it.kind == DikcizSuggestionKind.Frequent &&
                    it.why == "Often used"
            },
        )
        // Below score floor: nothing.
        assertTrue(
            DikcizSuggestions.rank(
                events, mapOf("com.mail" to 0.1), emptyMap(),
                null, emptySet(), now,
            ).isEmpty(),
        )
    }

    @Test
    fun groupMembersOrderByPinThenFrecency() {
        val members = listOf("com.b", "com.a", "com.pin", "com.c")
        val ordered = DikcizGroupOrdering.orderMembers(
            members,
            packageName = { it },
            label = { it },
            scores = mapOf(
                "com.a" to 1.0, "com.b" to 3.0,
                "com.c" to 3.0, "com.pin" to 0.0,
            ),
            pinIndexByPackage = mapOf("com.pin" to 0),
        )
        assertEquals(
            listOf("com.pin", "com.b", "com.c", "com.a"), ordered,
        )
        val groups = DikcizGroupOrdering.rankGroups(
            listOf(
                "Work" to listOf("com.a", "com.b"),
                "Play" to listOf("com.c"),
            ),
            mapOf("com.a" to 1.0, "com.b" to 2.0, "com.c" to 5.0),
        )
        assertEquals("Play", groups[0].title)
        assertEquals("com.c", groups[0].topPackage)
        assertEquals(2, groups[1].memberCount)
        assertTrue(groups[0].aggregateScore > groups[1].aggregateScore)
    }

    @Test
    fun groupAutoSortPinsPredictionAndHysteresis() {
        val members = listOf("com.a", "com.b", "com.pin", "com.c")
        val scores = mapOf(
            "com.a" to 3.0, "com.b" to 2.9,
            "com.c" to 0.1, "com.pin" to 0.0,
        )
        // Pin first; prediction rank 0 lifts com.b (near peer)
        // over com.a; com.c stays last despite no prediction.
        val ordered = DikcizGroupOrdering.orderMembersAuto(
            members,
            key = { it },
            packageName = { it },
            label = { it },
            scores = scores,
            pinIndexByPackage = mapOf("com.pin" to 0),
            predictionRankByPackage = mapOf("com.b" to 0),
        )
        assertEquals(
            listOf("com.pin", "com.b", "com.a", "com.c"), ordered,
        )
        // Prediction alone never lifts a rarely-used app over
        // a heavily-used one: boost caps at half the best.
        val capped = DikcizGroupOrdering.orderMembersAuto(
            members,
            key = { it },
            packageName = { it },
            label = { it },
            scores = scores,
            predictionRankByPackage = mapOf("com.c" to 0),
        )
        assertEquals("com.a", capped.first())
        // Hysteresis: com.b barely ahead on raw score does
        // not swap past the previously shown com.a within
        // the margin.
        val held = DikcizGroupOrdering.orderMembersAuto(
            listOf("com.a", "com.b"),
            key = { it },
            packageName = { it },
            label = { it },
            scores = mapOf("com.a" to 3.0, "com.b" to 3.05),
            previousOrder = listOf("com.a", "com.b"),
            margin = 0.15,
        )
        assertEquals(listOf("com.a", "com.b"), held)
        // Clear win past the margin does swap.
        val swapped = DikcizGroupOrdering.orderMembersAuto(
            listOf("com.a", "com.b"),
            key = { it },
            packageName = { it },
            label = { it },
            scores = mapOf("com.a" to 3.0, "com.b" to 3.5),
            previousOrder = listOf("com.a", "com.b"),
            margin = 0.15,
        )
        assertEquals(listOf("com.b", "com.a"), swapped)
    }

    @Test
    fun dockAnchorsFixedAndOneVariableSlot() {
        val ranked = listOf(
            "com.pin", "com.a", "com.b", "com.c", "com.next",
        )
        val scores = mapOf(
            "com.pin" to 0.0, "com.a" to 3.0, "com.b" to 2.0,
            "com.c" to 1.0, "com.next" to 0.8,
        )
        val plan = DikcizDockVariableSlot.plan(
            rankedStable = ranked,
            anchors = listOf("com.pin"),
            dockCount = 4,
            variableCandidate = "com.next",
            incumbentVariable = null,
            scores = scores,
            margin = 0.15,
        )
        // Anchor first, stable middle, variable last: the
        // prediction never displaces an anchor/stable slot.
        assertEquals(
            listOf("com.pin", "com.a", "com.b", "com.next"),
            plan.order,
        )
        assertEquals("com.next", plan.variablePackage)
        // Incumbent holds against a challenger inside margin.
        val held = DikcizDockVariableSlot.plan(
            rankedStable = ranked,
            anchors = listOf("com.pin"),
            dockCount = 4,
            variableCandidate = "com.c",
            incumbentVariable = "com.next",
            scores = scores,
            margin = 0.5,
        )
        assertEquals("com.next", held.variablePackage)
        // Challenger past margin replaces.
        val replaced = DikcizDockVariableSlot.plan(
            rankedStable = ranked,
            anchors = listOf("com.pin"),
            dockCount = 4,
            variableCandidate = "com.c",
            incumbentVariable = "com.next",
            scores = scores,
            margin = 0.1,
        )
        assertEquals("com.c", replaced.variablePackage)
        // Disabled / single slot / anchors fill: no variable.
        assertNull(
            DikcizDockVariableSlot.plan(
                ranked, listOf("com.pin"), 4, "com.next", null,
                scores, 0.15, variableEnabled = false,
            ).variablePackage,
        )
        assertNull(
            DikcizDockVariableSlot.plan(
                ranked, listOf("com.pin"), 1, "com.next", null,
                scores, 0.15,
            ).variablePackage,
        )
        val anchorsFill = DikcizDockVariableSlot.plan(
            ranked,
            anchors = listOf("com.pin", "com.a", "com.b", "com.c"),
            dockCount = 4,
            variableCandidate = "com.next",
            incumbentVariable = null,
            scores = scores,
            margin = 0.15,
        )
        assertNull(anchorsFill.variablePackage)
        assertEquals(
            listOf("com.pin", "com.a", "com.b", "com.c"),
            anchorsFill.order,
        )
    }

    @Test
    fun variableSlotMisTapGuardCooldown() {
        assertFalse(
            DikcizDockVariableSlot.variableTapAccepted(
                changedAtMilliseconds = now,
                nowMilliseconds = now + 100,
            ),
        )
        assertTrue(
            DikcizDockVariableSlot.variableTapAccepted(
                changedAtMilliseconds = now,
                nowMilliseconds = now +
                    DikcizDockVariableSlot
                        .MIS_TAP_COOLDOWN_MILLISECONDS,
            ),
        )
        // Never changed: taps always accepted.
        assertTrue(
            DikcizDockVariableSlot.variableTapAccepted(0, now),
        )
    }

    @Test
    fun shareContentClassesAreCoarse() {
        assertEquals(
            "url",
            DikcizShareRanking.contentClass(
                "text/plain", "https://example.com/x", false,
            ),
        )
        assertEquals(
            "text",
            DikcizShareRanking.contentClass(
                "text/plain", "see https://example.com", false,
            ),
        )
        assertEquals(
            "image",
            DikcizShareRanking.contentClass(
                "image/png", null, true,
            ),
        )
        assertEquals(
            "pdf",
            DikcizShareRanking.contentClass(
                "application/pdf", null, true,
            ),
        )
        assertEquals(
            "file",
            DikcizShareRanking.contentClass(
                "application/zip", null, true,
            ),
        )
    }

    @Test
    fun sharePairRankingSpecificBeatsGeneral() {
        val pairs = listOf(
            DikcizShareRanking.Pair(
                "com.chrome", "url", "note", 6, now,
            ),
            DikcizShareRanking.Pair(
                "com.chrome", "url", "muse", 1, now,
            ),
            // General muse habit must not beat the specific
            // chrome+url -> note pair.
            DikcizShareRanking.Pair(
                "share", "text", "muse", 20, now,
            ),
        )
        val ranked = DikcizShareRanking.rankDestinations(
            destinationIds = listOf("muse", "chooser", "note"),
            pairs = pairs,
            source = "com.chrome",
            contentClass = "url",
            nowMilliseconds = now,
        )
        assertEquals("note", ranked[0].targetId)
        assertEquals(
            "Usually sent here for links", ranked[0].why,
        )
        // No evidence: configured order, no why-label.
        val cold = DikcizShareRanking.rankDestinations(
            listOf("muse", "chooser", "note"), emptyList(),
            "com.chrome", "url", now,
        )
        assertEquals(
            listOf("muse", "chooser", "note"),
            cold.map { it.targetId },
        )
        assertTrue(cold.all { it.why == null })
        // Old evidence decays below the why floor.
        val stale = DikcizShareRanking.rankDestinations(
            listOf("note"), pairs, "com.chrome", "url",
            now + 365 * day,
        )
        assertNull(stale[0].why)
    }

    @Test
    fun sharePairStoreCodecBoundsAndValidation() {
        val pairs = listOf(
            DikcizShareRanking.Pair(
                "com.chrome", "url", "note", 3, now,
            ),
            DikcizShareRanking.Pair(
                "bad source!", "url", "note", 3, now,
            ),
            DikcizShareRanking.Pair(
                "com.chrome", "bogus", "note", 3, now,
            ),
        )
        val decoded = DikcizSharePairStore.decode(
            DikcizSharePairStore.encode(pairs),
        )
        assertEquals(1, decoded.size)
        assertEquals("com.chrome", decoded[0].source)
        assertTrue(DikcizSharePairStore.decode("junk").isEmpty())
        assertTrue(DikcizSharePairStore.isValidSource("share"))
        assertFalse(DikcizSharePairStore.isValidSource(""))
    }

    @Test
    fun predictiveConfigTogglesCodecAndDowngradeOmission() {
        val defaults = DikcizFrecencyConfiguration()
        val encoded = with(DikcizFrecencyCodec) {
            defaults.toJson()
        }
        // Defaults omitted: older builds still load the config.
        assertFalse(encoded.has("suggestionsEnabled"))
        assertFalse(encoded.has("dockVariableSlotEnabled"))
        val patched = DikcizFrecencyCodec.applyPatch(
            defaults,
            JSONObject()
                .put("suggestionsEnabled", false)
                .put("dockVariableSlotEnabled", false),
            "patch",
        )
        assertFalse(patched.suggestionsEnabled)
        assertFalse(patched.dockVariableSlotEnabled)
        val roundTrip = DikcizFrecencyCodec.parse(
            with(DikcizFrecencyCodec) { patched.toJson() },
            "frecency",
        )
        assertEquals(patched, roundTrip)
        // Non-boolean rejects, never silently coerces.
        var rejected = false
        try {
            DikcizFrecencyCodec.applyPatch(
                defaults,
                JSONObject().put("suggestionsEnabled", "yes"),
                "patch",
            )
        } catch (exception: HomeConfigException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun suggestionLaunchSourceTrainsAtDockWeight() {
        assertEquals(
            0.5, DikcizLaunchSource.Suggestion.trainingWeight, 0.0,
        )
        assertEquals(
            DikcizLaunchSource.Suggestion,
            DikcizLaunchSource.fromPersistedValue("suggestion"),
        )
    }
}

class DikcizSuggestionWidgetCapacityTest {
    @Test
    fun capacityIsSpanAwareAndCapped() {
        // Full-width 1-row widget on the 8-column grid: 4.
        assertEquals(4, dikcizSuggestionWidgetCapacity(8, 1))
        // Taller: second row doubles, capped at 8.
        assertEquals(8, dikcizSuggestionWidgetCapacity(8, 2))
        assertEquals(8, dikcizSuggestionWidgetCapacity(8, 6))
        // Narrow widgets shrink instead of scrolling.
        assertEquals(2, dikcizSuggestionWidgetCapacity(4, 1))
        assertEquals(1, dikcizSuggestionWidgetCapacity(2, 1))
        assertEquals(1, dikcizSuggestionWidgetCapacity(1, 1))
        assertEquals(4, dikcizSuggestionWidgetColumns(8))
        assertEquals(1, dikcizSuggestionWidgetColumns(1))
    }

    @Test
    fun effectiveCountClampsCapToCapacity() {
        // Auto: span capacity decides.
        assertEquals(
            4, dikcizSuggestionWidgetEffectiveCount(4, null),
        )
        // Explicit cap below capacity wins.
        assertEquals(
            2, dikcizSuggestionWidgetEffectiveCount(4, 2),
        )
        // Cap above a shrunken span never overflows it.
        assertEquals(
            2, dikcizSuggestionWidgetEffectiveCount(2, 8),
        )
        assertEquals(
            1, dikcizSuggestionWidgetEffectiveCount(8, 1),
        )
    }

    @Test
    fun whyLabelVisibilityFollowsToggle() {
        assertTrue(
            dikcizSuggestionWhyLabelVisible(true, "After Chrome"),
        )
        assertFalse(
            dikcizSuggestionWhyLabelVisible(false, "After Chrome"),
        )
        assertFalse(dikcizSuggestionWhyLabelVisible(true, ""))
        assertFalse(dikcizSuggestionWhyLabelVisible(true, "  "))
    }

    @Test
    fun suggestionsWidgetOptionsDefaultAndRoundTrip() {
        // Pre-0.69.0 record: no fields, defaults apply.
        val legacy = JSONObject()
        assertTrue(
            DikcizSuggestionsWidgetCodec
                .parseShowWhyLabels(legacy, "widget"),
        )
        assertNull(
            DikcizSuggestionsWidgetCodec
                .parseMaxCount(legacy, "widget"),
        )
        // Explicit null maxCount is Auto too.
        assertNull(
            DikcizSuggestionsWidgetCodec.parseMaxCount(
                JSONObject().put(
                    DikcizSuggestionsWidgetCodec.MAX_COUNT_KEY,
                    JSONObject.NULL,
                ),
                "widget",
            ),
        )
        // Explicit values round-trip through write/parse.
        val widget = SuggestionsHomeWidget(
            id = "suggested",
            title = "Suggested next apps",
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 8, 1),
            showWhyLabels = false,
            maxCount = 3,
        )
        val written = JSONObject()
        DikcizSuggestionsWidgetCodec.write(written, widget)
        assertFalse(
            DikcizSuggestionsWidgetCodec
                .parseShowWhyLabels(written, "widget"),
        )
        assertEquals(
            3,
            DikcizSuggestionsWidgetCodec
                .parseMaxCount(written, "widget"),
        )
        // Defaults write why-labels on and omit Auto count.
        val defaults = JSONObject()
        DikcizSuggestionsWidgetCodec.write(
            defaults, widget.copy(showWhyLabels = true, maxCount = null),
        )
        assertTrue(
            DikcizSuggestionsWidgetCodec
                .parseShowWhyLabels(defaults, "widget"),
        )
        assertFalse(
            defaults.has(DikcizSuggestionsWidgetCodec.MAX_COUNT_KEY),
        )
    }

    @Test
    fun suggestionsWidgetOptionsRejectInvalidValues() {
        listOf(
            JSONObject().put("showWhyLabels", "yes"),
            JSONObject().put("maxCount", 0),
            JSONObject().put("maxCount", 9),
            JSONObject().put("maxCount", 2.5),
            JSONObject().put("maxCount", "3"),
        ).forEach { invalid ->
            var rejected = false
            try {
                DikcizSuggestionsWidgetCodec
                    .parseShowWhyLabels(invalid, "widget")
                DikcizSuggestionsWidgetCodec
                    .parseMaxCount(invalid, "widget")
            } catch (exception: HomeConfigException) {
                rejected = true
            }
            assertTrue("expected rejection: $invalid", rejected)
        }
    }
}
