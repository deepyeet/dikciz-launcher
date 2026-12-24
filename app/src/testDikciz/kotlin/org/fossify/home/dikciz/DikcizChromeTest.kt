package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DikcizChromeTest {
    @Test
    fun absentChromeNamespaceUsesDefaults() {
        val configuration = DikcizChromeCodec.parseOptional(JSONObject(), "launcher")
        assertEquals(DikcizDockMode.Recents, configuration.dockMode)
        assertEquals(DikcizChromeConfiguration.DEFAULT_DOCK_COUNT, configuration.dockCount)
        assertEquals(DikcizPageIndicatorMode.AutoHide, configuration.pageIndicatorMode)
        // 0.95.0: page search left the defaults (owner
        // direction); the action itself remains available.
        assertEquals(
            listOf(
                DikcizChromeAction.AppDrawer,
                DikcizChromeAction.Assistant,
                DikcizChromeAction.LauncherControl,
                null,
                null,
            ),
            configuration.chromeShortcuts.map { it.action },
        )
        // 0.93.0: both bridge switches are in the default row.
        assertEquals(
            listOf(
                DikcizDockToggle.Shizuku,
                DikcizDockToggle.Termux,
            ),
            configuration.chromeShortcuts.mapNotNull { it.toggle },
        )
    }

    @Test
    fun chromeRoundTripsThroughJson() {
        val configuration = DikcizChromeConfiguration(
            dockMode = DikcizDockMode.Frecency,
            dockCount = 4,
            pageIndicatorMode = DikcizPageIndicatorMode.Overlay,
            chromeShortcuts = listOf(
                DikcizChromeShortcut.app("com.example.app/.MainActivity", "Example"),
                DikcizChromeShortcut.action(DikcizChromeAction.LauncherControl),
            ),
        )
        val launcher = JSONObject().put(
            DikcizChromeCodec.CHROME_KEY,
            with(DikcizChromeCodec) { configuration.toJson() },
        )
        assertEquals(configuration, DikcizChromeCodec.parseOptional(launcher, "launcher"))
    }

    @Test
    fun strictCodecRejectsUnknownKeysValuesAndBounds() {
        assertChromeRejected("""{"chrome":{"dockMode":"sometimes"}}""")
        assertChromeRejected("""{"chrome":{"pageIndicatorMode":"tiny"}}""")
        assertChromeRejected("""{"chrome":{"dockCount":0}}""")
        assertChromeRejected("""{"chrome":{"dockCount":17}}""")
        assertChromeRejected("""{"chrome":{"dockCount":2.5}}""")
        assertChromeRejected("""{"chrome":{"surprise":true}}""")
        assertChromeRejected("""{"chrome":{"chromeShortcuts":[{"kind":"app"}]}}""")
        assertChromeRejected(
            """{"chrome":{"chromeShortcuts":[{"kind":"app","component":"not a component"}]}}""",
        )
        assertChromeRejected(
            """{"chrome":{"chromeShortcuts":[{"kind":"action","action":"explode"}]}}""",
        )
        assertChromeRejected(
            """{"chrome":{"chromeShortcuts":[{"kind":"action","action":"assistant","component":"a.b/.C"}]}}""",
        )
        val tooMany = JSONArray()
        repeat(DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS + 1) {
            tooMany.put(JSONObject().put("kind", "action").put("action", "assistant"))
        }
        assertChromeRejected(
            JSONObject().put("chrome", JSONObject().put("chromeShortcuts", tooMany)).toString(),
        )
    }

    @Test
    fun emptyShortcutsAreAllowed() {
        val launcher = JSONObject("""{"chrome":{"chromeShortcuts":[]}}""")
        assertTrue(
            DikcizChromeCodec.parseOptional(launcher, "launcher").chromeShortcuts.isEmpty(),
        )
    }

    @Test
    fun emptyShortcutsWithHiddenIndicatorsRenderMinimalAffordance() {
        val lockout = DikcizChromeConfiguration(
            pageIndicatorMode = DikcizPageIndicatorMode.Hidden,
            chromeShortcuts = emptyList(),
        )
        assertEquals(
            listOf(DikcizChromeAction.LauncherControl),
            lockout.effectiveShortcuts().map { it.action },
        )
        // Persisted configuration is untouched by the render guard.
        assertTrue(lockout.chromeShortcuts.isEmpty())
        // Either half alone renders exactly as configured.
        val emptyOnly = lockout.copy(
            pageIndicatorMode = DikcizPageIndicatorMode.Compact,
        )
        assertTrue(emptyOnly.effectiveShortcuts().isEmpty())
        val hiddenOnly = lockout.copy(
            chromeShortcuts = listOf(
                DikcizChromeShortcut.action(DikcizChromeAction.AppDrawer),
            ),
        )
        assertEquals(hiddenOnly.chromeShortcuts, hiddenOnly.effectiveShortcuts())
        // The combination still parses, so a config written before the
        // guard loads instead of failing the whole document.
        val parsed = DikcizChromeCodec.parseOptional(
            JSONObject(
                "{\"chrome\":{\"pageIndicatorMode\":\"hidden\"," +
                    "\"chromeShortcuts\":[]}}",
            ),
            "launcher",
        )
        assertEquals(
            listOf(DikcizChromeAction.LauncherControl),
            parsed.effectiveShortcuts().map { it.action },
        )
    }

    @Test
    fun chromeDisplayLabelsFollowDockShowLabelsForEveryKind() {
        // Toggles always label; action/page/app label exactly when
        // dockShowLabels is on (app slots were bare in 0.65.0).
        assertEquals(
            "Torch",
            dikcizChromeDisplayLabel(
                DikcizChromeShortcutKind.Toggle, "Torch", dockShowLabels = false,
            ),
        )
        for (kind in listOf(
            DikcizChromeShortcutKind.Action,
            DikcizChromeShortcutKind.Page,
            DikcizChromeShortcutKind.App,
        )) {
            assertEquals(
                "Apps",
                dikcizChromeDisplayLabel(kind, "Apps", dockShowLabels = true),
            )
            assertNull(
                dikcizChromeDisplayLabel(kind, "Apps", dockShowLabels = false),
            )
        }
    }

    @Test
    fun chromeEntriesGoStaleWhenOnlyDockShowLabelsFlips() {
        val shortcuts = listOf(
            DikcizChromeShortcut.action(DikcizChromeAction.AppDrawer, "Apps"),
            DikcizChromeShortcut.toggle(DikcizDockToggle.Flashlight, "Torch"),
        )
        // 0.65.0 regression: partial chromeSet flipped
        // dockShowLabels with the shortcut list unchanged, and the
        // cache keyed only on shortcuts kept action labels null.
        assertTrue(
            dikcizChromeEntriesStale(
                renderedShortcuts = shortcuts,
                shortcuts = shortcuts,
                renderedShowLabels = false,
                dockShowLabels = true,
                renderedButtonCount = shortcuts.size,
            ),
        )
        assertTrue(
            dikcizChromeEntriesStale(
                renderedShortcuts = shortcuts,
                shortcuts = shortcuts,
                renderedShowLabels = true,
                dockShowLabels = false,
                renderedButtonCount = shortcuts.size,
            ),
        )
        assertFalse(
            dikcizChromeEntriesStale(
                renderedShortcuts = shortcuts,
                shortcuts = shortcuts,
                renderedShowLabels = true,
                dockShowLabels = true,
                renderedButtonCount = shortcuts.size,
            ),
        )
        assertTrue(
            dikcizChromeEntriesStale(
                renderedShortcuts = null,
                shortcuts = shortcuts,
                renderedShowLabels = null,
                dockShowLabels = true,
                renderedButtonCount = 0,
            ),
        )
    }

    @Test
    fun dockSemanticIdsAreOpaqueSlotIndices() {
        assertEquals("launcher:dock:0", dikcizDockSemanticID(0))
        assertEquals("launcher:dock:7", dikcizDockSemanticID(7))
        // No package or label can appear: the ID is a pure function of
        // the slot index.
        assertTrue(dikcizDockSemanticID(3).none { it == '/' || it == '.' })
    }

    @Test
    fun recentsRankingIsLastForegroundFirstAndExcludesLauncher() {
        val now = 1_000_000L
        val samples = listOf(
            sample("com.example.old", now - 60_000, resumeCount = 50),
            sample("com.example.new", now - 1_000, resumeCount = 1),
            sample("eu.psyb0t.dikciz.launcher", now, resumeCount = 99),
            sample("com.example.future", now + 1_000, resumeCount = 1),
        )
        val ranked = DikcizDockRanking.rank(
            samples,
            DikcizDockMode.Recents,
            count = 6,
            nowMilliseconds = now,
            excludedPackages = setOf("eu.psyb0t.dikciz.launcher"),
        )
        assertEquals(
            listOf("com.example.new", "com.example.old"),
            ranked.map { it.packageName },
        )
    }

    @Test
    fun frecencyPrefersFrequentRecentOverOneOffAndDecays() {
        val now = 100L * 24 * 60 * 60 * 1000
        val hour = 60L * 60 * 1000
        val daily = sample(
            "com.example.daily",
            now - 2 * hour,
            resumeCount = 40,
            foregroundMilliseconds = 300 * 60_000L,
        )
        val oneOff = sample("com.example.oneoff", now - hour, resumeCount = 1)
        val staleFrequent = sample(
            "com.example.stale",
            now - 14 * 24 * hour,
            resumeCount = 40,
            foregroundMilliseconds = 300 * 60_000L,
        )
        val ranked = DikcizDockRanking.rank(
            listOf(oneOff, staleFrequent, daily),
            DikcizDockMode.Frecency,
            count = 6,
            nowMilliseconds = now,
            excludedPackages = emptySet(),
        )
        assertEquals("com.example.daily", ranked.first().packageName)
        assertTrue(
            DikcizDockRanking.frecencyScore(daily, now) >
                DikcizDockRanking.frecencyScore(staleFrequent, now),
        )
        assertEquals(
            emptyList<DikcizDockUsageSample>(),
            DikcizDockRanking.rank(
                listOf(daily),
                DikcizDockMode.Static,
                count = 6,
                nowMilliseconds = now,
                excludedPackages = emptySet(),
            ),
        )
    }

    @Test
    fun predictiveDockModeRoundTripsAndParses() {
        assertEquals(
            DikcizDockMode.Predictive,
            DikcizDockMode.fromPersistedValue("predictive"),
        )
        val configuration = DikcizChromeConfiguration(
            dockMode = DikcizDockMode.Predictive,
            dockCount = 7,
        )
        val launcher = JSONObject().put(
            DikcizChromeCodec.CHROME_KEY,
            with(DikcizChromeCodec) { configuration.toJson() },
        )
        assertEquals(
            configuration,
            DikcizChromeCodec.parseOptional(launcher, "launcher"),
        )
        val parsed = DikcizChromeCodec.parseOptional(
            JSONObject("""{"chrome":{"dockMode":"predictive","dockCount":6}}"""),
            "launcher",
        )
        assertEquals(DikcizDockMode.Predictive, parsed.dockMode)
        assertEquals(6, parsed.dockCount)
    }

    @Test
    fun predictiveOrderPutsSuggestionsFirstAndFillsFromFrecency() {
        val ordered = DikcizDockRanking.predictiveOrder(
            suggestionPackages = listOf(
                "com.example.maps", "com.example.mail",
            ),
            frecencyPackages = listOf(
                "com.example.mail", "com.example.chat",
                "com.example.maps", "com.example.bank",
                "com.example.news", "com.example.music",
                "com.example.photos",
            ),
            count = 7,
            excludedPackages = emptySet(),
        )
        // Suggestions keep their engine order and their slot
        // when the fill repeats them; frecency fills the rest
        // in ranking order up to the slot count.
        assertEquals(
            listOf(
                "com.example.maps", "com.example.mail",
                "com.example.chat", "com.example.bank",
                "com.example.news", "com.example.music",
                "com.example.photos",
            ),
            ordered,
        )
    }

    @Test
    fun predictiveOrderExcludesBlockedFromBothSources() {
        val ordered = DikcizDockRanking.predictiveOrder(
            suggestionPackages = listOf(
                "com.example.hidden", "com.example.maps",
            ),
            frecencyPackages = listOf(
                "com.example.dontlearn", "com.example.excluded",
                "com.example.chat", "com.example.maps",
            ),
            count = 7,
            excludedPackages = setOf(
                "com.example.hidden", "com.example.dontlearn",
                "com.example.excluded", "eu.psyb0t.dikciz.launcher",
            ),
        )
        assertEquals(
            listOf("com.example.maps", "com.example.chat"),
            ordered,
        )
    }

    @Test
    fun predictiveOrderHandlesEmptySuggestionsAndBounds() {
        // Confidence gate closed: no suggestions, pure fill.
        assertEquals(
            listOf("a.one", "b.two"),
            DikcizDockRanking.predictiveOrder(
                emptyList(), listOf("a.one", "b.two", "c.three"),
                count = 2, excludedPackages = emptySet(),
            ),
        )
        // More suggestions than slots: truncated in order.
        assertEquals(
            listOf("a.one", "b.two"),
            DikcizDockRanking.predictiveOrder(
                listOf("a.one", "b.two", "c.three"),
                listOf("d.four"),
                count = 2, excludedPackages = emptySet(),
            ),
        )
        assertEquals(
            emptyList<String>(),
            DikcizDockRanking.predictiveOrder(
                listOf("a.one"), listOf("b.two"),
                count = 0, excludedPackages = emptySet(),
            ),
        )
        // Blank/duplicate candidates never occupy a slot.
        assertEquals(
            listOf("a.one"),
            DikcizDockRanking.predictiveOrder(
                listOf("", "a.one", "a.one"), listOf("a.one"),
                count = 7, excludedPackages = emptySet(),
            ),
        )
    }

    @Test
    fun predictiveOrderReservesExactlyOneRecencySlot() {
        val now = 10_000_000L
        val minute = 60_000L
        val ordered = DikcizDockRanking.predictiveOrder(
            suggestionPackages = listOf("com.example.maps"),
            frecencyPackages = listOf(
                "com.example.chat", "com.example.bank",
                "com.example.news",
            ),
            count = 6,
            excludedPackages = emptySet(),
            recentSamples = listOf(
                sample("com.example.prev", now - minute, 5),
                // Runner-up an hour back: no second slot, and
                // it does not enter through recency at all.
                sample("com.example.older", now - 60 * minute, 9),
                sample("com.example.oldest", now - 90 * minute, 9),
            ),
            nowMilliseconds = now,
        )
        assertEquals(
            listOf(
                "com.example.prev", "com.example.maps",
                "com.example.chat", "com.example.bank",
                "com.example.news",
            ),
            ordered,
        )
    }

    @Test
    fun predictiveSecondRecencySlotNeedsExtremelyStrongAlternation() {
        val now = 10_000_000L
        val minute = 60_000L
        fun order(runnerUp: DikcizDockUsageSample) =
            DikcizDockRanking.predictiveOrder(
                suggestionPackages = listOf("com.example.maps"),
                frecencyPackages = listOf("com.example.chat"),
                count = 6,
                excludedPackages = emptySet(),
                recentSamples = listOf(
                    sample("com.example.prev", now - minute, 5),
                    runnerUp,
                ),
                nowMilliseconds = now,
            )
        // Just alternated, with real use behind it: reserved.
        assertEquals(
            listOf(
                "com.example.prev", "com.example.partner",
                "com.example.maps", "com.example.chat",
            ),
            order(
                sample(
                    "com.example.partner", now - 3 * minute,
                    resumeCount = 4,
                ),
            ),
        )
        // Same timing, no use behind it: not reserved.
        assertEquals(
            listOf(
                "com.example.prev", "com.example.maps",
                "com.example.chat",
            ),
            order(
                sample(
                    "com.example.partner", now - 3 * minute,
                    resumeCount = 1,
                ),
            ),
        )
        // Strong use but stale: not reserved.
        assertEquals(
            listOf(
                "com.example.prev", "com.example.maps",
                "com.example.chat",
            ),
            order(
                sample(
                    "com.example.partner", now - 45 * minute,
                    resumeCount = 20,
                    foregroundMilliseconds = 60 * minute,
                ),
            ),
        )
    }

    @Test
    fun predictiveRecencySlotHonoursExclusions() {
        val now = 10_000_000L
        val ordered = DikcizDockRanking.predictiveOrder(
            suggestionPackages = emptyList(),
            frecencyPackages = listOf("com.example.chat"),
            count = 6,
            excludedPackages = setOf(
                "com.example.dontlearn",
                "eu.psyb0t.dikciz.launcher",
            ),
            recentSamples = listOf(
                sample(
                    "eu.psyb0t.dikciz.launcher", now - 1_000, 99,
                ),
                sample("com.example.dontlearn", now - 2_000, 99),
                sample("com.example.prev", now - 3_000, 2),
            ),
            nowMilliseconds = now,
        )
        assertEquals(
            listOf("com.example.prev", "com.example.chat"),
            ordered,
        )
    }

    @Test
    fun dockRowStatePublishesOnlyPredictivePackages() {
        try {
            DikcizDockRowState.publish(
                DikcizDockMode.Predictive,
                listOf("com.example.maps", "", "com.example.chat"),
                DikcizLearnedEpoch.current(),
            )
            assertEquals(
                setOf("com.example.maps", "com.example.chat"),
                DikcizDockRowState.predictivePackages,
            )
            DikcizDockRowState.publish(
                DikcizDockMode.Recents,
                listOf("com.example.maps"),
                DikcizLearnedEpoch.current(),
            )
            assertEquals(
                emptySet<String>(),
                DikcizDockRowState.predictivePackages,
            )
        } finally {
            DikcizDockRowState.clear()
        }
    }

    @Test
    fun dockRowDisplayedKeysRoundTripForRecreateSeed() {
        try {
            DikcizDockRowState.publishDisplayed(
                DikcizDockMode.Predictive,
                listOf(
                    "com.example.maps/.Main",
                    "com.example.chat/.Main",
                    "com.example.maps/.Main",
                ),
                DikcizLearnedEpoch.current(),
            )
            assertEquals(
                DikcizDockMode.Predictive,
                DikcizDockRowState.displayedMode,
            )
            assertEquals(
                listOf(
                    "com.example.maps/.Main",
                    "com.example.chat/.Main",
                ),
                DikcizDockRowState.displayedKeys,
            )
            val decoded = DikcizDockRowState.decodeDisplayed(
                DikcizDockRowState.encodeDisplayed(),
            )
            assertEquals(DikcizDockMode.Predictive, decoded?.first)
            assertEquals(
                DikcizDockRowState.displayedKeys,
                decoded?.second,
            )
            // Static/empty clears the seed; corrupt text is null.
            DikcizDockRowState.publishDisplayed(
                DikcizDockMode.Static,
                listOf("com.example.maps/.Main"),
                DikcizLearnedEpoch.current(),
            )
            assertEquals(
                emptyList<String>(),
                DikcizDockRowState.displayedKeys,
            )
            assertEquals(
                null,
                DikcizDockRowState.decodeDisplayed("not json"),
            )
        } finally {
            DikcizDockRowState.clear()
        }
    }

    @Test
    fun predictiveModeNeedsSuggestionsWithoutWidget() {
        assertTrue(
            dikcizDockNeedsSuggestionEntries(
                DikcizDockMode.Predictive, hasSuggestionsWidget = false,
            ),
        )
        assertTrue(
            dikcizDockNeedsSuggestionEntries(
                DikcizDockMode.Frecency, hasSuggestionsWidget = true,
            ),
        )
        assertFalse(
            dikcizDockNeedsSuggestionEntries(
                DikcizDockMode.Frecency, hasSuggestionsWidget = false,
            ),
        )
        assertFalse(
            dikcizDockNeedsSuggestionEntries(
                DikcizDockMode.Recents, hasSuggestionsWidget = false,
            ),
        )
        assertFalse(
            dikcizDockNeedsSuggestionEntries(
                DikcizDockMode.Static, hasSuggestionsWidget = false,
            ),
        )
    }

    @Test
    fun predictiveRankingFallsBackToFrecencyOrder() {
        val now = 100L * 24 * 60 * 60 * 1000
        val hour = 60L * 60 * 1000
        val daily = sample(
            "com.example.daily", now - 2 * hour,
            resumeCount = 40, foregroundMilliseconds = 300 * 60_000L,
        )
        val oneOff = sample("com.example.oneoff", now - hour, resumeCount = 1)
        val ranked = DikcizDockRanking.rank(
            listOf(oneOff, daily),
            DikcizDockMode.Predictive,
            count = 7,
            nowMilliseconds = now,
            excludedPackages = emptySet(),
        )
        assertEquals(
            listOf("com.example.daily", "com.example.oneoff"),
            ranked.map { it.packageName },
        )
    }

    @Test
    fun widgetOriginsAreStableIsolatedAndUnresolvable() {
        val widget = DikcizWidgetOrigin.host(DikcizWidgetOriginKind.Widget, "clock")
        assertEquals(widget, DikcizWidgetOrigin.host(DikcizWidgetOriginKind.Widget, "clock"))
        assertNotEquals(widget, DikcizWidgetOrigin.host(DikcizWidgetOriginKind.Widget, "weather"))
        assertNotEquals(widget, DikcizWidgetOrigin.host(DikcizWidgetOriginKind.Preview, "clock"))
        assertTrue(widget.endsWith(".invalid"))
        assertTrue(
            DikcizWidgetOrigin.origin(DikcizWidgetOriginKind.Widget, "clock")
                .startsWith("https://"),
        )
    }

    @Test
    fun rememberLastPageAndGroupAutoSortDefaultOnPersistOnlyOff() {
        val defaults = DikcizChromeCodec.parseOptional(
            JSONObject(), "launcher",
        )
        assertTrue(defaults.rememberLastPage)
        assertTrue(defaults.groupAutoSort)
        val defaultJson = with(DikcizChromeCodec) { defaults.toJson() }
        assertFalse(defaultJson.has("rememberLastPage"))
        assertFalse(defaultJson.has("groupAutoSort"))
        val off = defaults.copy(
            rememberLastPage = false, groupAutoSort = false,
        )
        val offJson = with(DikcizChromeCodec) { off.toJson() }
        assertEquals(false, offJson.getBoolean("rememberLastPage"))
        assertEquals(false, offJson.getBoolean("groupAutoSort"))
        val parsed = DikcizChromeCodec.parseOptional(
            JSONObject().put("chrome", offJson), "launcher",
        )
        assertFalse(parsed.rememberLastPage)
        assertFalse(parsed.groupAutoSort)
        assertChromeRejected(
            "{\"chrome\":{\"rememberLastPage\":\"yes\"}}",
        )
    }

    private fun sample(
        packageName: String,
        lastResumed: Long,
        resumeCount: Int,
        foregroundMilliseconds: Long = 0,
    ): DikcizDockUsageSample = DikcizDockUsageSample(
        packageName = packageName,
        lastResumedMilliseconds = lastResumed,
        resumeCount = resumeCount,
        foregroundMilliseconds = foregroundMilliseconds,
    )

    private fun assertChromeRejected(launcherJson: String) {
        try {
            DikcizChromeCodec.parseOptional(JSONObject(launcherJson), "launcher")
            fail("expected rejection: $launcherJson")
        } catch (expected: HomeConfigException) {
            // Strict boundary held.
        }
    }
}
