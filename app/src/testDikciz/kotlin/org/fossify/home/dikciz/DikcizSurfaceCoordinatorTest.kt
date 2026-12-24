package org.fossify.home.dikciz

import android.app.usage.UsageEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SURF-T coordinator (§11.5): eligibility, last-used,
 * commit plan with pins/overflow/reasons, fresh tracking,
 * §8 landing/cooldown decisions, and the recorded-plan
 * rollback check for the other dock modes. CT-0..CT-4 and
 * rep-18/19/21 are exercised at the pure decision layer;
 * the activity pipeline itself is device-owed.
 */
class DikcizSurfaceCoordinatorTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    private fun components(
        base: Double,
        follow: Double = 0.0,
        hour: Double = 0.0,
        demotion: Double = 1.0,
    ) = DikcizSurfaceComponents(base, follow, hour, 0.0, demotion)

    private fun input(
        visibleSlots: Int = 8,
        dockCount: Int = 8,
        pins: List<String> = emptyList(),
        eligible: Set<String> = (1..12).map { "com.p$it" }.toSet(),
        lastUsedMs: Map<String, Long> = emptyMap(),
        components: Map<String, DikcizSurfaceComponents> =
            eligible.associateWith { components(1.0) },
        overflowOrder: List<String> = eligible.sorted(),
        previousState: DikcizSurfaceStateStore.State =
            DikcizSurfaceStateStore.State(),
        fresh: Boolean = true,
        usageAccess: Boolean = true,
        anchorPackage: String? = null,
        graphFollow: SurfaceGraphFollow? = null,
        frequentWidgets:
            List<DikcizDynamicFrequent.WidgetSpec> = emptyList(),
    ) = DikcizSurfaceCoordinator.Input(
        visibleSlots = visibleSlots,
        dockCount = dockCount,
        pins = pins,
        eligible = eligible,
        labels = eligible.associateWith { "App $it" },
        lastUsedMs = lastUsedMs,
        components = components,
        overflowOrder = overflowOrder,
        previousState = previousState,
        fresh = fresh,
        usageAccess = usageAccess,
        anchorPackage = anchorPackage,
        nowMs = now,
        frequentWidgets = frequentWidgets,
        graphFollow = graphFollow,
    )

    @Test
    fun eligibilityExcludesBlockedAndDontLearnUnlessPinned() {
        val eligible = DikcizSurfaceCoordinator.eligiblePackages(
            personalPackages = listOf(
                "com.a", "com.hidden", "com.excluded",
                "com.quiet", "com.quietpinned", "com.self",
            ),
            blocked = setOf("com.hidden", "com.excluded", "com.self"),
            dontLearn = setOf("com.quiet", "com.quietpinned"),
            pins = listOf("com.quietpinned"),
        )
        assertEquals(setOf("com.a", "com.quietpinned"), eligible)
    }

    @Test
    fun pinPackagesPermanentThenActiveTemporary() {
        val configuration = DikcizFrecencyConfiguration(
            pins = listOf("com.a/.Main", "com.b"),
            tempPins = listOf(
                DikcizTempPin("com.c/.Main", now + minute),
                DikcizTempPin("com.expired", now - minute),
                DikcizTempPin("com.a", now + minute),
            ),
        )
        assertEquals(
            listOf("com.a", "com.b", "com.c"),
            DikcizSurfaceCoordinator.pinPackages(configuration, now),
        )
    }

    @Test
    fun visibleSlotsFromCellWidthCappedByDockCount() {
        // 64dp row -> 56dp cells: 396dp fits 7, capped at 8.
        assertEquals(
            7,
            DikcizSurfaceCoordinator.visibleSlots(396, 64, 8),
        )
        assertEquals(
            8,
            DikcizSurfaceCoordinator.visibleSlots(480, 64, 8),
        )
        assertEquals(
            4,
            DikcizSurfaceCoordinator.visibleSlots(480, 64, 4),
        )
        assertEquals(
            1,
            DikcizSurfaceCoordinator.visibleSlots(40, 64, 8),
        )
    }

    @Test
    fun lastUsedLaterOfLauncherAndUsageWithinLookback() {
        val events = listOf(
            DikcizLaunchEvent(
                "com.a", now - 3 * 24 * 60 * minute,
                DikcizLaunchSource.Dock,
            ),
            DikcizLaunchEvent(
                "com.b", now - 10 * minute,
                DikcizLaunchSource.Dock,
            ),
            DikcizLaunchEvent(
                "com.hidden", now - minute,
                DikcizLaunchSource.Dock,
            ),
        )
        val lastUsed = DikcizSurfaceCoordinator.lastUsedMs(
            eligible = setOf("com.a", "com.b"),
            launchEvents = events,
            usageSessionEndsMs = mapOf(
                "com.a" to now - 30 * minute,
                // Outside the 24 h usage lookback: ignored.
                "com.b" to now - 25 * 60 * minute,
            ),
            nowMs = now,
        )
        assertEquals(now - 30 * minute, lastUsed["com.a"])
        assertEquals(now - 10 * minute, lastUsed["com.b"])
        assertFalse("com.hidden" in lastUsed)
    }

    @Test
    fun usageSessionsNeedFiveSecondsRep16() {
        fun sample(pkg: String, type: Int, at: Long) =
            DikcizSurfaceCoordinator.UsageEventSample(pkg, type, at)
        val resumed = UsageEvents.Event.ACTIVITY_RESUMED
        val paused = UsageEvents.Event.ACTIVITY_PAUSED
        val ends = DikcizSurfaceCoordinator.usageSessionEndsMs(
            listOf(
                // Brief notification hop: 3 s, ignored.
                sample("com.brief", resumed, now - 10 * minute),
                sample("com.brief", paused, now - 10 * minute + 3_000),
                // Real session: 2 minutes.
                sample("com.real", resumed, now - 5 * minute),
                sample("com.real", paused, now - 3 * minute),
                // Unclosed session: nothing invented.
                sample("com.open", resumed, now - minute),
            ),
            now,
        )
        assertEquals(mapOf("com.real" to now - 3 * minute), ends)
    }

    @Test
    fun planAnchorsRecencySmartOverflowAndDivider() {
        val eligible = (1..12).map { "com.p$it" }.toSet()
        val lastUsed = (1..6).associate {
            "com.p$it" to now - it * minute
        }
        val plan = DikcizSurfaceCoordinator.plan(
            input(
                pins = listOf("com.p12", "com.p11", "com.p10"),
                eligible = eligible,
                lastUsedMs = lastUsed,
                components = eligible.associateWith {
                    components(if (it == "com.p9") 10.0 else 1.0)
                },
                overflowOrder = listOf("com.p8", "com.p7"),
            ),
        )
        // V=8, 3 pins -> anchors capped at V-5=3, M=5,
        // P=1 smart, R=4 recency; total capped at dockCount.
        assertEquals(8, plan.entries.size)
        assertEquals(
            listOf("com.p12", "com.p11", "com.p10"),
            plan.entries.take(3).map { it.packageName },
        )
        assertTrue(
            plan.entries.take(3).all { it.place == WhyPlace.ANCHOR },
        )
        // Protected set (R-2=2 most recent) is on the bar.
        assertTrue(
            plan.protectedApps.all { protected ->
                plan.entries.any { it.packageName == protected }
            },
        )
        // Exactly one divider, before the smart section.
        assertEquals(1, plan.entries.count { it.dividerBefore })
        val dividerIndex = plan.entries.indexOfFirst {
            it.dividerBefore
        }
        assertEquals(
            WhyPlace.SMART, plan.entries[dividerIndex].place,
        )
        // No duplicates, all eligible.
        val shown = plan.entries.map { it.packageName }
        assertEquals(shown.size, shown.distinct().size)
        assertTrue(shown.all { it in eligible })
        // State adopted for this V, frequent preserved.
        assertTrue(plan.state.taskbar.containsKey(8))
    }

    @Test
    fun planOverflowPinsLeadThenFrecency() {
        val eligible = (1..12).map { "com.p$it" }.toSet()
        val plan = DikcizSurfaceCoordinator.plan(
            input(
                visibleSlots = 7,
                dockCount = 8,
                pins = listOf("com.p12", "com.p11", "com.p10"),
                eligible = eligible,
                lastUsedMs = (1..5).associate {
                    "com.p$it" to now - it * minute
                },
                // The overflow pin has no utility, so it
                // cannot take the smart slot instead.
                components = eligible.associateWith {
                    components(if (it == "com.p10") 0.0 else 1.0)
                },
                overflowOrder = listOf("com.p8", "com.p7"),
            ),
        )
        // V=7: anchors min(3, 2)=2; overflow slot is the
        // pin that did not fit, ahead of frecency order.
        assertEquals(8, plan.entries.size)
        assertEquals("com.p10", plan.entries.last().packageName)
        assertEquals(WhyPlace.ANCHOR, plan.entries.last().place)
    }

    @Test
    fun planReasonsAreTruthfulByPlace() {
        val eligible = setOf("com.recent", "com.pin", "com.smart")
        val plan = DikcizSurfaceCoordinator.plan(
            input(
                visibleSlots = 8,
                dockCount = 8,
                pins = listOf("com.pin"),
                eligible = eligible,
                lastUsedMs = mapOf("com.recent" to now - 5 * minute),
                components = mapOf(
                    "com.recent" to components(1.0),
                    "com.pin" to components(0.0),
                    "com.smart" to components(5.0),
                ),
            ),
        )
        val byPackage = plan.entries.associateBy { it.packageName }
        assertEquals(
            WhyReason.RECENT,
            byPackage.getValue("com.recent").reason.reason,
        )
        assertEquals(
            WhyReason.PINNED,
            byPackage.getValue("com.pin").reason.reason,
        )
        // Smart pick with top base frecency: Often, not Next.
        assertEquals(
            WhyReason.FREQUENT,
            byPackage.getValue("com.smart").reason.reason,
        )
    }

    @Test
    fun planNoUsageStillRanksFromLauncherSignalsRep21() {
        val events = (1..6).map {
            DikcizLaunchEvent(
                "com.p$it", now - it * minute,
                DikcizLaunchSource.Dock,
            )
        }
        val signals = DikcizSurfaceCoordinator
            .launcherLaunchSignals(events, 30, now)
        assertEquals(6, signals.size)
        assertTrue(signals.values.all { it.launches == 1 })
        val lastUsed = DikcizSurfaceCoordinator.lastUsedMs(
            eligible = (1..6).map { "com.p$it" }.toSet(),
            launchEvents = events,
            usageSessionEndsMs = emptyMap(),
            nowMs = now,
        )
        assertEquals(now - minute, lastUsed["com.p1"])
    }

    @Test
    fun freshTrackerWatermarkAndGainedPackage() {
        val tracker = DikcizSurfaceFreshTracker()
        val eligible = setOf("com.a", "com.b")
        // First commit after restart: nothing past the
        // persisted save time is not fresh.
        assertFalse(
            tracker.isFresh(now - minute, 0L, eligible, now),
        )
        tracker.recordCommit(now - minute, 0L, eligible, now)
        assertFalse(
            tracker.isFresh(now - minute, 0L, eligible, now),
        )
        // New use past the watermark.
        assertTrue(
            tracker.isFresh(now + minute, 0L, eligible, now),
        )
        // New install past the watermark.
        assertTrue(
            tracker.isFresh(0L, now + minute, eligible, now),
        )
        // Gained eligible package.
        assertTrue(
            tracker.isFresh(
                0L, 0L, eligible + "com.new", now,
            ),
        )
    }

    @Test
    fun landingDecisionRep18() {
        val coordinator = DikcizSurfaceCoordinator
        // CT-0 off-screen: applies.
        assertTrue(
            coordinator.landingAppliesNow(
                homeVisible = false,
                touchDownSinceStart = true,
                userInitiated = false,
                entriesChanged = true,
            ),
        )
        // CT-2 visible, no touch yet: applies.
        assertTrue(
            coordinator.landingAppliesNow(
                homeVisible = true,
                touchDownSinceStart = false,
                userInitiated = false,
                entriesChanged = true,
            ),
        )
        // CT-2 visible after ACTION_DOWN: held (L-2).
        assertFalse(
            coordinator.landingAppliesNow(
                homeVisible = true,
                touchDownSinceStart = true,
                userInitiated = false,
                entriesChanged = true,
            ),
        )
        // CT-3 user-initiated edit: applies.
        assertTrue(
            coordinator.landingAppliesNow(
                homeVisible = true,
                touchDownSinceStart = true,
                userInitiated = true,
                entriesChanged = true,
            ),
        )
        // Unchanged entries always apply (ages only).
        assertTrue(
            coordinator.landingAppliesNow(
                homeVisible = true,
                touchDownSinceStart = true,
                userInitiated = false,
                entriesChanged = false,
            ),
        )
    }

    @Test
    fun cooldownChangedSlotsAndTapGuard() {
        assertEquals(
            setOf(1, 3),
            DikcizSurfaceCoordinator.changedSlots(
                listOf("com.a", "com.b", "com.c"),
                listOf("com.a", "com.x", "com.c", "com.d"),
            ),
        )
        assertTrue(
            DikcizSurfaceCoordinator.changedSlots(
                listOf("com.a"), listOf("com.a"),
            ).isEmpty(),
        )
        // 700 ms guard, reusing the shipped variable-slot rule.
        assertFalse(
            DikcizSurfaceCoordinator.tapAccepted(now, now + 699),
        )
        assertTrue(
            DikcizSurfaceCoordinator.tapAccepted(now, now + 700),
        )
        assertTrue(DikcizSurfaceCoordinator.tapAccepted(0L, now))
    }

    @Test
    fun anchorIsLastUsedNeverDontLearn() {
        val lastUsed = mapOf(
            "com.quiet" to now - minute,
            "com.a" to now - 5 * minute,
        )
        assertEquals(
            "com.a",
            DikcizSurfaceCoordinator.anchorPackage(
                lastUsed, setOf("com.quiet"),
            ),
        )
    }


    @Test
    fun landingDefaultConfigurationSplitsAdoption() {
        // Default settings (suggestions on): decayed scores
        // differ on essentially every scan, so side effects
        // changed is the common CT-2 landing. Untouched, the
        // taskbar still applies now (split adoption); the
        // score/suggestion side effects hold pending.
        assertEquals(
            DikcizSurfaceCoordinator.Landing.ApplyTaskbarOnly,
            DikcizSurfaceCoordinator.landingDecision(
                touchDownSinceStart = false,
                sideEffectsChanged = true,
            ),
        )
        // No side-effect change: whole result applies.
        assertEquals(
            DikcizSurfaceCoordinator.Landing.ApplyNow,
            DikcizSurfaceCoordinator.landingDecision(
                touchDownSinceStart = false,
                sideEffectsChanged = false,
            ),
        )
        // After ACTION_DOWN the whole result holds (L-2),
        // split or not.
        assertEquals(
            DikcizSurfaceCoordinator.Landing.HoldPending,
            DikcizSurfaceCoordinator.landingDecision(
                touchDownSinceStart = true,
                sideEffectsChanged = true,
            ),
        )
        assertEquals(
            DikcizSurfaceCoordinator.Landing.HoldPending,
            DikcizSurfaceCoordinator.landingDecision(
                touchDownSinceStart = true,
                sideEffectsChanged = false,
            ),
        )
    }

    @Test
    fun planHideThenPersistDropsHiddenEverywhere() {
        val eligible = setOf("com.a", "com.b", "com.c")
        val previous = DikcizSurfaceStateStore.State(
            savedAtMs = now - minute,
            taskbar = mapOf(
                8 to TaskbarState(
                    recency = listOf("com.hidden", "com.a"),
                    smart = listOf("com.hidden2"),
                    slotHome = mapOf(
                        "com.hidden" to 0, "com.a" to 1,
                    ),
                ),
                7 to TaskbarState(
                    recency = listOf("com.hidden"),
                    smart = emptyList(),
                    slotHome = mapOf("com.hidden" to 0),
                ),
            ),
            frequent = mapOf(
                "widget-1" to FrequentState(
                    cells = listOf("com.hidden", "com.b"),
                    homeCell = mapOf("com.hidden" to 0),
                    tenure = mapOf("com.hidden" to 3),
                    enteredAtMs = mapOf(
                        "com.hidden" to now - minute,
                    ),
                ),
            ),
        )
        val plan = DikcizSurfaceCoordinator.plan(
            input(
                eligible = eligible,
                lastUsedMs = mapOf("com.a" to now - minute),
                previousState = previous,
            ),
        )
        val encoded = DikcizSurfaceStateStore.encode(plan.state)
        assertFalse(encoded.contains("com.hidden"))
        assertTrue(
            plan.state.taskbar.values.all { state ->
                state.slotHome.keys.all { it in eligible }
            },
        )
    }

    @Test
    fun freshNotConsumedUntilAdoption() {
        val tracker = DikcizSurfaceFreshTracker()
        val eligible = setOf("com.a", "com.b")
        val planInput = input(
            eligible = eligible,
            lastUsedMs = mapOf("com.a" to now - minute),
            previousState = DikcizSurfaceStateStore.State(
                savedAtMs = now - 2 * minute,
            ),
        )
        // Plan computed, then held/dropped: fresh survives
        // for the next adopted commit.
        val held = DikcizSurfaceCoordinator.planWithFresh(
            planInput, 0L, tracker,
        )
        assertTrue(held.freshCommit != null)
        assertTrue(
            tracker.isFresh(
                now - minute, 0L, eligible, now - 2 * minute,
            ),
        )
        val adopted = DikcizSurfaceCoordinator.planWithFresh(
            planInput, 0L, tracker,
        )
        tracker.recordAdopted(adopted.freshCommit!!)
        // Adoption consumes it: same inputs no longer fresh.
        assertFalse(
            tracker.isFresh(
                now - minute, 0L, eligible, now - 2 * minute,
            ),
        )
    }

    @Test
    fun planSparseBarOverflowCappedAtScrolledSlots() {
        // V=7, dockCount=8: one scrolled slot. Few used
        // apps leave the managed bar sparse; overflow must
        // not fill the visible slots up to dockCount.
        val eligible = (1..12).map { "com.p$it" }.toSet()
        val plan = DikcizSurfaceCoordinator.plan(
            input(
                visibleSlots = 7,
                dockCount = 8,
                eligible = eligible,
                lastUsedMs = mapOf(
                    "com.p1" to now - minute,
                    "com.p2" to now - 2 * minute,
                ),
            ),
        )
        // Managed: 2 recency + 2 smart; overflow capped
        // at dockCount - V = 1, total 5 (not 8).
        assertEquals(5, plan.entries.size)
        val shown = plan.entries.map { it.packageName }
        assertEquals(shown.size, shown.distinct().size)
    }

    @Test
    fun pendingPruneReachesSurfaceStateAndFresh() {
        fun dockEntry(pkg: String) = DikcizDockView.Entry(
            key = "$pkg/.Main",
            label = pkg,
            icon = null,
            semanticID = "dock-0",
            onSelected = {},
            onLongPressed = {},
        )
        val pending = DikcizHomeActivity.DockRefreshResult(
            entries = listOf(
                dockEntry("com.gone"), dockEntry("com.a"),
            ),
            usageAvailable = true,
            suggestionEntries = listOf(
                DikcizSuggestionStripView.Entry(
                    key = "com.gone/.Main",
                    label = "Gone",
                    why = "Often",
                    icon = null,
                    semanticID = "suggestion-0",
                    onSelected = {},
                    onLongPressed = {},
                ),
            ),
            variablePackage = null,
            scores = mapOf("com.gone" to 1.0, "com.a" to 0.5),
            pins = mapOf("com.gone" to 0),
            dockMode = DikcizDockMode.Recents,
            surfaceState = DikcizSurfaceStateStore.State(
                savedAtMs = now,
                taskbar = mapOf(
                    8 to TaskbarState(
                        recency = listOf("com.gone", "com.a"),
                        smart = listOf("com.gone2"),
                        slotHome = mapOf("com.gone" to 0),
                    ),
                ),
                frequent = mapOf(
                    "widget-1" to FrequentState(
                        cells = listOf("com.gone"),
                        homeCell = mapOf("com.gone" to 0),
                        tenure = mapOf("com.gone" to 1),
                        enteredAtMs = mapOf("com.gone" to now),
                    ),
                ),
            ),
            surfaceFreshCommit = DikcizSurfaceFreshCommit(
                maxLastUsedMs = now,
                maxInstallMs = 0L,
                eligible = setOf("com.gone", "com.a"),
                nowMs = now,
            ),
            learnedEpoch = DikcizLearnedEpoch.current(),
        )
        val pruned = pending.withoutPackage("com.gone")
        assertEquals(
            listOf("com.a"),
            pruned.entries.map {
                it.key.substringBefore('/')
            },
        )
        assertTrue(pruned.suggestionEntries.isEmpty())
        assertFalse("com.gone" in pruned.scores)
        assertTrue(pruned.pins.isEmpty())
        assertFalse(
            DikcizSurfaceStateStore.encode(pruned.surfaceState!!)
                .contains("\"com.gone\""),
        )
        assertEquals(
            setOf("com.a"),
            pruned.surfaceFreshCommit!!.eligible,
        )
    }

    @Test
    fun pruneBeforeFirstLoadAppliesToLoadedStateOnce() {
        val prunes = DikcizSurfacePendingPrunes()
        prunes.record("com.gone")
        val loaded = DikcizSurfaceStateStore.State(
            savedAtMs = now,
            taskbar = mapOf(
                8 to TaskbarState(
                    recency = listOf("com.gone", "com.a"),
                    smart = emptyList(),
                    slotHome = mapOf("com.gone" to 0),
                ),
            ),
        )
        val applied = prunes.applyTo(loaded)
        assertEquals(
            listOf(null, "com.a"),
            applied.taskbar.getValue(8).recency,
        )
        assertTrue(
            applied.taskbar.getValue(8).slotHome.isEmpty(),
        )
        // Cleared: a later reinstall is not pruned again.
        assertEquals(loaded, prunes.applyTo(loaded))
    }

    @Test
    fun renderIdentityIncludesSpokenDescription() {
        fun entry(anchor: String, usageAccess: Boolean) =
            DikcizDockView.Entry(
                key = "com.a/.Main",
                label = "A",
                icon = null,
                semanticID = "dock-0",
                onSelected = {},
                onLongPressed = {},
                reason = DikcizDockReason(
                    reason = WhyReason.AFTER_APP,
                    lastUsedMs = now - minute,
                    anchorLabel = anchor,
                    usageAccess = usageAccess,
                ),
            )
        // Same visible copy ("Next"), different anchor:
        // identities must differ or TalkBack goes stale.
        val first = dikcizDockRenderIdentity(
            entry("Mail", true), "Next",
            "A, often opened after Mail", null,
        )
        val second = dikcizDockRenderIdentity(
            entry("Chat", true), "Next",
            "A, often opened after Chat", null,
        )
        assertFalse(first == second)
        // Usage-access flip under identical visible copy.
        val third = dikcizDockRenderIdentity(
            entry("Mail", false), "Next",
            "A, opened from here after Mail", null,
        )
        assertFalse(first == third)
        assertEquals(
            first,
            dikcizDockRenderIdentity(
                entry("Mail", true), "Next",
                "A, often opened after Mail", null,
            ),
        )
    }

    @Test
    fun usageSessionEndsGateOnDetailedAvailability() {
        var read = false
        val gated = DikcizSurfaceCoordinator
            .usageSessionEndsForScan(detailedAvailable = false) {
                read = true
                mapOf("com.a" to now - minute)
            }
        // Detailed query failed: no session-derived ages,
        // so "opened from here" copy stays true, and the
        // session reader is not even consulted.
        assertTrue(gated.isEmpty())
        assertFalse(read)
        val available = DikcizSurfaceCoordinator
            .usageSessionEndsForScan(detailedAvailable = true) {
                mapOf("com.a" to now - minute)
            }
        assertEquals(mapOf("com.a" to now - minute), available)
    }

    /**
     * Rollback modes on recorded inputs (§11.5 work 5):
     * static, frecency and predictive plans are the shipped
     * pure functions, unchanged by SURF-T. These expected
     * orders are recorded from the pre-SURF-T code paths.
     */
    @Test
    fun otherDockModesRecordedPlansUnchanged() {
        val samples = listOf(
            DikcizDockUsageSample("com.a", now - minute, 3, 600_000),
            DikcizDockUsageSample("com.b", now - 60 * minute, 20, 3_600_000),
            DikcizDockUsageSample("com.c", now - 2 * minute, 1, 60_000),
        )
        // Static: no row.
        assertTrue(
            DikcizDockRanking.rank(
                samples, DikcizDockMode.Static, 8, now, emptySet(),
            ).isEmpty(),
        )
        // Frecency dock ranking over usage samples.
        assertEquals(
            listOf("com.b", "com.a", "com.c"),
            DikcizDockRanking.rank(
                samples, DikcizDockMode.Frecency, 8, now, emptySet(),
            ).map { it.packageName },
        )
        // Predictive: reserved recent, suggestions, frecency.
        assertEquals(
            listOf("com.a", "com.s", "com.b", "com.c"),
            DikcizDockRanking.predictiveOrder(
                suggestionPackages = listOf("com.s"),
                frecencyPackages = listOf("com.b", "com.c"),
                count = 4,
                excludedPackages = emptySet(),
                recentSamples = samples,
                nowMilliseconds = now,
            ),
        )
        // Frecency variable-slot plan with anchors.
        val plan = DikcizDockVariableSlot.plan(
            rankedStable = listOf(
                "com.pin", "com.a", "com.b", "com.c",
            ),
            anchors = listOf("com.pin"),
            dockCount = 3,
            variableCandidate = "com.c",
            incumbentVariable = null,
            scores = mapOf(
                "com.pin" to 1.0, "com.a" to 0.9,
                "com.b" to 0.8, "com.c" to 0.7,
            ),
            margin = 0.15,
        )
        assertEquals(listOf("com.pin", "com.a", "com.c"), plan.order)
        assertEquals("com.c", plan.variablePackage)
    }

    @Test
    fun graphFollowPartialMapIsTotalNotMixed() {
        // B1/GS-2: a package absent from a non-null graph
        // map gets 0.0 follow, never today's lift; absent
        // evidence denies the Frequent "After" label.
        val eligible = setOf("com.anchor", "com.p1", "com.p2")
        val follow = SurfaceGraphFollow(
            signalByPackage = mapOf("com.p1" to 1.0),
            evidenceByPackage = emptyMap(),
        )
        val input = input(
            eligible = eligible,
            components = eligible.associateWith {
                components(1.0, follow = 10.0)
            },
            anchorPackage = "com.anchor",
            graphFollow = follow,
            frequentWidgets = listOf(
                DikcizDynamicFrequent.WidgetSpec("w1", 4, 4),
            ),
        )
        val (signals, rank) =
            DikcizSurfaceCoordinator.signalsAndRank(input)
        assertEquals(1.0, signals.getValue("com.p1").follow, 0.0)
        assertEquals(0.0, signals.getValue("com.p2").follow, 0.0)
        assertEquals(0.0, signals.getValue("com.anchor").follow, 0.0)
        val plan = DikcizSurfaceCoordinator.commitFrequent(
            input = input,
            signals = signals,
            frecencyRank = rank,
            anchors = emptySet(),
            taskbarVisible = emptySet(),
            shownOnTaskbarSurface = emptySet(),
            previous = DikcizSurfaceStateStore.State(),
        )
        val reasons = plan.widgets.values
            .flatMap { it.cells }
            .mapNotNull { it.reason?.reason }
        assertFalse(WhyReason.AFTER_APP in reasons)
    }
}
