package org.fossify.home.dikciz

import org.fossify.home.dikciz.home.applyFrequentInk
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.Calendar
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import org.fossify.home.R
import org.fossify.home.dikciz.home.TaskbarGeometry

/**
 * Taskbar coordinator (SURF-T, amendment §11.5): builds the
 * pure ranker's inputs off the main thread, runs §4.3 for
 * `dockMode: "recents"`, and decides adoption/cooldown
 * under §8. It reuses the shipped dock pipeline —
 * `refreshDock`, `dockRefreshDecision`, `pendingDockRefresh`,
 * `dikcizScanLanding` in the activity — and builds no second
 * pipeline. The other three dock modes keep their code paths
 * byte for byte; they are the rollback (G-1).
 *
 * Existing keys only: no config or MCP schema change. Reason
 * labels show by default with no switch until SURF-CFG (§9);
 * another dock mode is the way out.
 */
internal object DikcizSurfaceCoordinator {

    /** Usage-session lookback cap for last-used (§4.2). */
    const val USAGE_LOOKBACK_MS = 24L * 60 * 60 * 1000

    /** Foreground sessions shorter than this do not count (§4.2). */
    const val MINIMUM_SESSION_MS = 5_000L

    /** One rendered taskbar slot, in bar order. */
    internal data class PlanEntry(
        val packageName: String,
        val place: WhyPlace,
        val reason: DikcizDockReason,
        /** 1dp hairline before the smart section (§4.1). */
        val dividerBefore: Boolean = false,
    )

    internal data class Plan(
        val entries: List<PlanEntry>,
        /** State to adopt only when this plan is applied. */
        val state: DikcizSurfaceStateStore.State,
        val protectedApps: List<String>,
        val visibleSlots: Int,
        /**
         * Fresh watermark to record only when this plan is
         * adopted (held/dropped plans never consume fresh).
         */
        val freshCommit: DikcizSurfaceFreshCommit? = null,
        /**
         * Dynamic Frequent commit of the same return
         * (SURF-F), null while the dark constant is off or
         * no dynamic widget is placed. Its state is
         * already merged into [state].
         */
        val frequent: DikcizDynamicFrequent.Plan? = null,
        /** Filled managed taskbar slots (dedupe set, §5.3). */
        val managedVisible: Set<String> = emptySet(),
        /**
         * State a CT-2 split adoption may take: the new
         * taskbar state with the previous Frequent state
         * carried, never the Frequent commit in [state].
         * The split renders the taskbar only, so adopting
         * Frequent state there would spend its change
         * budget invisibly and move its baseline past
         * what is shown.
         */
        val taskbarOnlyState:
            DikcizSurfaceStateStore.State? = null,
        /** Frequent columns to record on full adoption. */
        val frequentColumns: Map<String, Int> = emptyMap(),
    )

    /**
     * Everything one commit needs, already eligibility-
     * filtered by [eligiblePackages]: hidden packages never
     * enter any field (§3.4).
     */
    // detekt: one flat commit-input record; splitting it would scatter the §4.3 inputs
    @Suppress("LongParameterList")
    internal data class Input(
        val visibleSlots: Int,
        val dockCount: Int,
        val pins: List<String>,
        val eligible: Set<String>,
        val labels: Map<String, String>,
        val lastUsedMs: Map<String, Long>,
        val components: Map<String, DikcizSurfaceComponents>,
        /** Stable frecency order for the scrolled overflow (G-4). */
        val overflowOrder: List<String>,
        val previousState: DikcizSurfaceStateStore.State,
        val fresh: Boolean,
        val usageAccess: Boolean,
        val anchorPackage: String?,
        val nowMs: Long,
        /** Dynamic Frequent widgets to commit (SURF-F). */
        val frequentWidgets:
            List<DikcizDynamicFrequent.WidgetSpec> = emptyList(),
        /** Every Suggestions widget id in the configuration. */
        val frequentWidgetIds: Set<String> = emptySet(),
        /** §5.4 candidates, pre-filtered by the scan. */
        val newInstalls: List<NewInstall> = emptyList(),
        /**
         * AG-W2 graph follow for this commit, or null
         * while graphSurfacesEnabled is off. Non-null
         * replaces today's follow signal for every app
         * in the whole calculation (GS-2: never mixed).
         */
        val graphFollow: SurfaceGraphFollow? = null,
    )

    /**
     * §3.4 eligibility, personal profile only: launchable
     * personal packages minus the shipped dock scan's blocked
     * set (hidden incl. archived, excluded, the launcher
     * itself), minus `dontLearn` unless pinned. Frozen-by-
     * archive and Android-archived apps are not launchable /
     * are in the hidden set, so the shipped filter covers
     * them; this calls that filter's result, it does not copy
     * a second one.
     */
    fun eligiblePackages(
        personalPackages: Collection<String>,
        blocked: Set<String>,
        dontLearn: Set<String>,
        pins: List<String>,
    ): Set<String> {
        val pinned = pins.toSet()
        return personalPackages
            .filter { it !in blocked }
            .filter { it !in dontLearn || it in pinned }
            .toSet()
    }

    /**
     * Pin packages in anchor order: permanent pins in config
     * order, then unexpired temporary pins in config order
     * (§3.4), distinct. Pins are stored as components or
     * packages; the taskbar is package-keyed.
     */
    fun pinPackages(
        configuration: DikcizFrecencyConfiguration,
        nowMs: Long,
    ): List<String> {
        val permanent = configuration.pins.map {
            it.substringBefore('/')
        }
        val temporary = configuration.activeTempPins(nowMs).map {
            it.pin.substringBefore('/')
        }
        return (permanent + temporary)
            .filter { DikcizFrecencyCodec.isValidPackage(it) }
            .distinct()
    }

    /**
     * V (§2.2 G-3): slots fully visible without scrolling,
     * from the dock view's real cell width, capped by
     * `dockCount`. At least 1 so a narrow window still
     * commits a managed bar.
     */
    fun visibleSlots(
        viewportWidthDp: Int,
        dockHeightDp: Int,
        dockCount: Int,
    ): Int {
        val cell = DikcizDockView.buttonWidthDp(dockHeightDp)
        val fits = if (cell > 0) viewportWidthDp / cell else 0
        return fits.coerceIn(1, dockCount.coerceAtLeast(1))
    }

    /**
     * §4.2 last-used: the later of the last launcher launch
     * and the end of the last qualifying usage session.
     * Usage sessions arrive pre-capped to the 24 h lookback;
     * launcher launches keep their age (reason labels speak
     * in days). Only eligible packages appear.
     */
    fun lastUsedMs(
        eligible: Set<String>,
        launchEvents: List<DikcizLaunchEvent>,
        usageSessionEndsMs: Map<String, Long>,
        nowMs: Long,
    ): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        for (event in launchEvents) {
            val pkg = event.packageName
            if (pkg !in eligible) continue
            val at = event.timestampMilliseconds
            if (at in 1..nowMs && at > (result[pkg] ?: 0L)) {
                result[pkg] = at
            }
        }
        for ((pkg, end) in usageSessionEndsMs) {
            if (pkg !in eligible) continue
            if (end in (nowMs - USAGE_LOOKBACK_MS)..nowMs &&
                end > (result[pkg] ?: 0L)
            ) {
                result[pkg] = end
            }
        }
        return result
    }

    /** One raw usage event for the pure session extractor. */
    internal data class UsageEventSample(
        val packageName: String,
        val eventType: Int,
        val timestampMs: Long,
    )

    /**
     * §4.2 sessions from a chronological event stream: a
     * resumed activity paired with its next paused/stopped
     * event for the same package; sessions of at least 5 s
     * contribute their end time. Brief chains (notification
     * hops under 5 s, rep-16) never move last-used. An
     * unclosed session contributes nothing — no invented
     * times (rep-21).
     */
    fun usageSessionEndsMs(
        events: List<UsageEventSample>,
        nowMs: Long,
    ): Map<String, Long> {
        val openSince = mutableMapOf<String, Long>()
        val ends = mutableMapOf<String, Long>()
        for (event in events) {
            if (event.timestampMs > nowMs) continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED ->
                    openSince[event.packageName] = event.timestampMs
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED,
                -> {
                    val start = openSince.remove(event.packageName)
                        ?: continue
                    if (event.timestampMs - start >=
                        MINIMUM_SESSION_MS &&
                        event.timestampMs >
                        (ends[event.packageName] ?: 0L)
                    ) {
                        ends[event.packageName] = event.timestampMs
                    }
                }
            }
        }
        return ends.filterValues {
            it >= nowMs - USAGE_LOOKBACK_MS
        }
    }

    /**
     * Read the last 24 h of usage events off the main
     * thread. Empty without usage access or on any platform
     * failure; the taskbar then runs on launcher launches
     * only (K6).
     */
    // detekt: platform probe - any UsageStats runtime failure degrades to no usage sessions, never crashes the dock scan
    @Suppress("TooGenericExceptionCaught")
    fun readUsageSessionEndsMs(
        context: Context,
        nowMs: Long,
    ): Map<String, Long> {
        if (DikcizDeviceAccess.state(
                context,
                DikcizDeviceAccessRequirement.UsageAccess,
            ) != DikcizDeviceAccessState.Granted
        ) {
            return emptyMap()
        }
        val manager = context.getSystemService(
            UsageStatsManager::class.java,
        ) ?: return emptyMap()
        return try {
            val samples = mutableListOf<UsageEventSample>()
            val stream = manager.queryEvents(
                nowMs - USAGE_LOOKBACK_MS, nowMs,
            )
            val event = UsageEvents.Event()
            var processed = 0
            while (stream.hasNextEvent() &&
                processed < MAXIMUM_USAGE_EVENTS
            ) {
                stream.getNextEvent(event)
                processed += 1
                val type = event.eventType
                if (type != UsageEvents.Event.ACTIVITY_RESUMED &&
                    type != UsageEvents.Event.ACTIVITY_PAUSED &&
                    type != UsageEvents.Event.ACTIVITY_STOPPED
                ) {
                    continue
                }
                val pkg = event.packageName ?: continue
                samples += UsageEventSample(pkg, type, event.timeStamp)
            }
            usageSessionEndsMs(samples, nowMs)
        // detekt: usage probe failures degrade to launcher-only
        } catch (_: SecurityException) {
            emptyMap()
        // detekt: usage probe failures degrade to launcher-only
        } catch (_: RuntimeException) {
            emptyMap()
        // detekt: usage probe failures degrade to launcher-only
        } catch (_: OutOfMemoryError) {
            emptyMap()
        }
    }

    private const val MAXIMUM_USAGE_EVENTS = 200_000

    /**
     * Usage-session ends for one scan, gated on the
     * detailed query's availability — the same flag the
     * reason labels carry as `usageAccess`. Unavailable
     * detailed usage means no session-derived ages, so
     * "opened from here" copy stays true (§6.1/§6.2).
     */
    fun usageSessionEndsForScan(
        detailedAvailable: Boolean,
        read: () -> Map<String, Long>,
    ): Map<String, Long> =
        if (detailedAvailable) read() else emptyMap()

    /**
     * Signals without usage access (RP1 gap 2): day counts
     * from the launcher's own launch log, so smart slots
     * still rank instead of reading an empty breakdown.
     * With usage access the caller passes the detailed usage
     * signals instead, exactly as the breakdown path does.
     */
    fun launcherLaunchSignals(
        launchEvents: List<DikcizLaunchEvent>,
        windowDays: Int,
        nowMs: Long,
    ): Map<String, DikcizAppSignals> {
        val begin = nowMs - windowDays.coerceIn(1, 90) *
            DikcizFrecencyScoring.DAY_MILLISECONDS
        val byPackage = mutableMapOf<String, MutableMap<Long, Int>>()
        for (event in launchEvents) {
            val at = event.timestampMilliseconds
            if (at < begin || at > nowMs) continue
            val day = at / DikcizFrecencyScoring.DAY_MILLISECONDS
            val days = byPackage.getOrPut(event.packageName) {
                mutableMapOf()
            }
            days[day] = (days[day] ?: 0) + 1
        }
        return byPackage.mapValues { (pkg, days) ->
            DikcizAppSignals(pkg, launchesByDay = days)
        }
    }

    /** Anchor (§3.2): last used eligible app, never dontLearn. */
    fun anchorPackage(
        lastUsedMs: Map<String, Long>,
        dontLearn: Set<String>,
    ): String? = lastUsedMs.entries
        .filter { it.key !in dontLearn }
        .maxWithOrNull(
            compareBy<Map.Entry<String, Long>> { it.value }
                .thenBy { it.key },
        )?.key

    /**
     * One §4.3 commit plus rendering order and reasons.
     * Managed sections live in slots `0..V-1`; empty slots
     * are absent from the entry list, not placeholders
     * (§4.1). Slots `V..dockCount-1` are the scrolled
     * overflow: pins that did not fit, then stable frecency
     * order (G-4), carrying no guarantee.
     */
    fun plan(input: Input): Plan {
        val (signals, frecencyRank) = signalsAndRank(input)
        val weights = SurfaceWeights.TASKBAR
        val utility = input.eligible.associateWith { pkg ->
            DikcizSurfaceSignals.utility(
                signals.getValue(pkg), weights,
                input.components[pkg]?.demotion ?: 1.0,
            )
        }
        // Hidden/excluded/dontLearn/uninstalled packages
        // never persist (§3.4): sanitize carried state
        // before the ranker and the committed state after
        // it, capping homes at the decoder bound.
        val previous = input.previousState.sanitized(
            input.eligible, input.lastUsedMs,
        )
        val commit = DikcizTaskbarRanker.commit(
            prev = previous.taskbarFor(input.visibleSlots),
            input = TaskbarInput(
                visibleSlots = input.visibleSlots,
                pins = input.pins,
                eligible = input.eligible,
                lastUsedMs = input.lastUsedMs,
                utility = utility,
                frecencyRank = frecencyRank,
                fresh = input.fresh,
            ),
        )
        val anchors = commit.anchors
        val managed = mutableListOf<Pair<String, WhyPlace>>()
        anchors.forEach { managed += it to WhyPlace.ANCHOR }
        commit.state.recency.filterNotNull().forEach {
            managed += it to WhyPlace.RECENCY
        }
        val smartStart = managed.size
        commit.state.smart.filterNotNull().forEach {
            managed += it to WhyPlace.SMART
        }
        // Overflow (G-4): pins that did not fit, then stable
        // frecency order, capped at the scrolled slots
        // dockCount - V. A sparse managed bar does not pull
        // extra overflow into the visible slots.
        val onBar = managed.map { it.first }.toSet()
        val overflowPins = input.pins
            .filter { it in input.eligible && it !in onBar }
        val overflow = (overflowPins +
            input.overflowOrder.filter {
                it in input.eligible && it !in onBar &&
                    it !in overflowPins
            })
            .distinct()
            .take(
                (input.dockCount - input.visibleSlots)
                    .coerceAtLeast(0),
            )
        val placed = managed + overflow.map { pkg ->
            pkg to if (pkg in overflowPins) {
                WhyPlace.ANCHOR
            } else {
                WhyPlace.SMART
            }
        }
        // Dynamic Frequent (SURF-F): same commit, deduped
        // against the managed taskbar slots. Only widgets
        // opted in with ranking "dynamic" reach this list
        // (SURF-CFG); with none, no commit runs, no state
        // changes, and the label cut below is exactly
        // SURF-T's.
        val managedVisible = onBar
        val frequentPlan = if (
            input.frequentWidgets.isNotEmpty()
        ) {
            commitFrequent(
                input, signals, frecencyRank,
                anchors = anchors.toSet(),
                taskbarVisible = managedVisible,
                shownOnTaskbarSurface =
                    placed.map { it.first }.toSet(),
                previous = previous,
            )
        } else {
            null
        }
        // Removal-test cut (§6.1 rule 4): highest utility
        // among eligible apps shown on neither surface —
        // off this bar and off every dynamic Frequent
        // widget when one committed.
        val shown = placed.map { it.first }.toSet() +
            (frequentPlan?.widgets?.values
                ?.flatMap { plan ->
                    plan.cells.mapNotNull { it.packageName }
                }?.toSet() ?: emptySet())
        val cut = input.eligible
            .filter { it !in shown }
            .maxOfOrNull { utility[it] ?: 0.0 } ?: 0.0
        val anchorLabel = input.anchorPackage
            ?.takeIf { it in input.eligible }
            ?.let { input.labels[it] }
        val entries = placed.mapIndexed { index, (pkg, place) ->
            val ageMs = input.lastUsedMs[pkg]
                ?.let { (input.nowMs - it).coerceAtLeast(0L) }
            val reason = DikcizWhyLabels.reason(
                WhyInput(
                    place = place,
                    ageMs = ageMs,
                    utility = utility[pkg] ?: 0.0,
                    signal = signals[pkg]
                        ?: SurfaceSignal(0.0, 0.0, 0.0, 0.0),
                    weights = weights,
                    demotion = input.components[pkg]?.demotion
                        ?: 1.0,
                    bestOffSurface = cut,
                    frecencyRank = frecencyRank[pkg],
                    anchorNameable = anchorLabel != null,
                    followLabelAllowed =
                        input.graphFollow?.let { follow ->
                            DikcizGraphFollow.mayNameAnchor(
                                follow.evidenceByPackage[pkg]
                                    ?: 0.0,
                            )
                        } ?: true,
                ),
            )
            PlanEntry(
                packageName = pkg,
                place = place,
                reason = DikcizDockReason(
                    reason = reason,
                    lastUsedMs = input.lastUsedMs[pkg],
                    anchorLabel = anchorLabel,
                    usageAccess = input.usageAccess,
                ),
                dividerBefore = index == smartStart &&
                    smartStart > 0 &&
                    commit.state.smart.any { it != null },
            )
        }
        val withTaskbar = previous.withTaskbar(
            input.visibleSlots, commit.state, input.nowMs,
        )
        val withFrequent = if (frequentPlan != null) {
            withTaskbar.withFrequent(
                frequentPlan.frequentState,
                input.frequentWidgetIds,
                input.nowMs,
            )
        } else {
            withTaskbar
        }
        // Split-adoption state: new taskbar, previous
        // Frequent (removed widgets still drop, §8).
        // While dark this is exactly the full state.
        val taskbarOnly = if (frequentPlan != null) {
            withTaskbar.copy(
                frequent = previous.frequent.filterKeys {
                    it in input.frequentWidgetIds
                },
            )
        } else {
            withTaskbar
        }
        return Plan(
            entries = entries,
            state = withFrequent
                .sanitized(input.eligible, input.lastUsedMs),
            protectedApps = commit.protectedApps,
            visibleSlots = input.visibleSlots,
            frequent = frequentPlan,
            managedVisible = managedVisible,
            taskbarOnlyState = taskbarOnly
                .sanitized(input.eligible, input.lastUsedMs),
            frequentColumns =
                frequentPlan?.columnsByWidget ?: emptyMap(),
        )
    }

    /**
     * One dynamic Frequent commit from a built [Input]
     * (SURF-F §6.3 caller duties): Frequent-weight utility
     * with demotion, pins after the anchors, dedupe set =
     * filled managed slots, monotonic per-widget clock,
     * previous columns for the §5.5 home-cell rule.
     */
    internal fun commitFrequent(
        input: Input,
        signals: Map<String, SurfaceSignal>,
        frecencyRank: Map<String, Int>,
        anchors: Set<String>,
        taskbarVisible: Set<String>,
        shownOnTaskbarSurface: Set<String>,
        previous: DikcizSurfaceStateStore.State,
    ): DikcizDynamicFrequent.Plan {
        val utility = input.eligible.associateWith { pkg ->
            DikcizSurfaceSignals.utility(
                signals[pkg] ?: SurfaceSignal(0.0, 0.0, 0.0, 0.0),
                SurfaceWeights.FREQUENT,
                input.components[pkg]?.demotion ?: 1.0,
            )
        }
        val anchorLabel = input.anchorPackage
            ?.takeIf { it in input.eligible }
            ?.let { input.labels[it] }
        // Columns are not recorded here: planning is not
        // adoption. They ride the plan and are recorded
        // only when it is adopted in full (N2).
        return DikcizDynamicFrequent.commitWidgets(
            DikcizDynamicFrequent.CommitInput(
                widgets = input.frequentWidgets,
                eligible = input.eligible,
                pins = input.pins,
                anchors = anchors,
                taskbarVisible = taskbarVisible,
                shownOnTaskbarSurface = shownOnTaskbarSurface,
                signals = signals,
                utility = utility,
                demotion = input.eligible.associateWith { pkg ->
                    input.components[pkg]?.demotion ?: 1.0
                },
                frecencyRank = frecencyRank,
                lastUsedMs = input.lastUsedMs,
                newInstalls = input.newInstalls,
                previous = previous.frequent,
                previousColumns =
                    DikcizDynamicFrequentRuntime.previousColumns(),
                nowMsByWidget = input.frequentWidgets.associate {
                    it.widgetId to DikcizDynamicFrequentRuntime
                        .clock.next(it.widgetId, input.nowMs)
                },
                fresh = input.fresh,
                usageAccess = input.usageAccess,
                anchorLabel = anchorLabel,
                // B1/GS-2: total over eligible when the
                // graph calculation is in force; a package
                // absent from the evidence map is denied,
                // never defaulted to allowed.
                followLabelAllowedByPackage =
                    input.graphFollow?.let { follow ->
                        input.eligible.associateWith { pkg ->
                            DikcizGraphFollow.mayNameAnchor(
                                follow.evidenceByPackage[pkg]
                                    ?: 0.0,
                            )
                        }
                    } ?: emptyMap(),
            ),
        )
    }

    /** Signals + frecency rank shared by both surfaces. */
    internal fun signalsAndRank(
        input: Input,
    ): Pair<Map<String, SurfaceSignal>, Map<String, Int>> {
        val caps = DikcizSurfaceSignalAccessor.surfaceComponentCaps
        val frecencySignal = DikcizSurfaceSignals.normalizeFrecency(
            input.components.mapValues { it.value.baseFrecency },
        )
        val signals = input.eligible.associateWith { pkg ->
            val component = input.components[pkg]
            SurfaceSignal(
                frecency = frecencySignal[pkg] ?: 0.0,
                // AG-W2/GS-2: graph signal replaces
                // today's follow lift whole, or not at
                // all. A package absent from a non-null
                // graph map gets 0.0, never today's lift
                // mixed into the graph calculation (B1).
                follow = input.graphFollow?.let { follow ->
                    follow.signalByPackage[pkg] ?: 0.0
                } ?: DikcizSurfaceSignals.normalizeLift(
                    component?.followLift ?: 0.0,
                    caps.followLift,
                ),
                time = DikcizSurfaceSignals.normalizeLift(
                    component?.hourLift ?: 0.0, caps.hourLift,
                ),
                burst = DikcizSurfaceSignals.normalizeLift(
                    component?.burst ?: 0.0, caps.burst,
                ),
            )
        }
        val frecencyRank = input.eligible
            .sortedWith(
                compareByDescending<String> {
                    input.components[it]?.baseFrecency ?: 0.0
                }.thenBy { it },
            )
            .mapIndexed { index, pkg -> pkg to index }
            .toMap()
        return signals to frecencyRank
    }

    /**
     * Build the full input from shipped-path data. Runs on
     * the dock executor (L-4: no catalogue, usage or
     * launch-log read on the main thread). [breakdowns] and
     * [detailed] come from the same `frecencyBreakdowns`
     * scan the other modes use.
     */
    // detekt: one flat scan-input record, same rationale as Input
    @Suppress("LongParameterList")
    internal data class ScanData(
        val personalPackages: List<String>,
        val labels: Map<String, String>,
        val blocked: Set<String>,
        val configuration: DikcizFrecencyConfiguration,
        val detailed: DikcizDetailedUsage,
        val overflowOrder: List<String>,
        val visibleSlots: Int,
        val dockCount: Int,
        val previousState: DikcizSurfaceStateStore.State,
        val fresh: Boolean,
        val nowMs: Long,
        val frequentWidgets:
            List<DikcizDynamicFrequent.WidgetSpec> = emptyList(),
        val frequentWidgetIds: Set<String> = emptySet(),
        val newInstallFacts:
            List<DikcizNewInstallTracker.Fact> = emptyList(),
        /**
         * AG-W2 graph follow provider, called on the
         * dock executor during the scan when
         * graphSurfacesEnabled is on: (anchor package,
         * anchor age ms, eligible, now ms). Null result
         * keeps today's signal.
         */
        val graphFollowProvider:
            ((String?, Long, Set<String>, Long) ->
                SurfaceGraphFollow?)? = null,
    )

    fun inputFromScan(
        context: Context,
        scan: ScanData,
    ): Input {
        val pins = pinPackages(scan.configuration, scan.nowMs)
        val eligible = eligiblePackages(
            scan.personalPackages, scan.blocked,
            scan.configuration.dontLearnPackages, pins,
        )
        val events = runCatching {
            DikcizLaunchEventLog.read(context)
        }.getOrElse { emptyList() }
        // Session ends gate on the same availability the
        // labels report (§6.1): if the detailed query
        // failed, ages are launcher-only and copy says
        // "opened from here", never usage-derived "used".
        val usageEnds = usageSessionEndsForScan(
            scan.detailed.available,
        ) { readUsageSessionEndsMs(context, scan.nowMs) }
        val lastUsed = lastUsedMs(
            eligible, events, usageEnds, scan.nowMs,
        )
        val anchor = anchorPackage(
            lastUsed, scan.configuration.dontLearnPackages,
        )
        val signals = if (scan.detailed.available) {
            scan.detailed.current
        } else {
            launcherLaunchSignals(
                events, scan.configuration.windowDays, scan.nowMs,
            )
        }
        val calendar = Calendar.getInstance()
        val components = DikcizSurfaceSignalAccessor
            .surfaceComponents(
                packages = eligible,
                anchorPackage = anchor,
                nowMs = DikcizFreeze.effectiveNow(
                    scan.configuration, scan.nowMs,
                ),
                signalsByPackage = signals,
                configuration = scan.configuration,
                events = events,
                hourOfDay = calendar.get(Calendar.HOUR_OF_DAY),
                hourOf = { at ->
                    Calendar.getInstance().apply {
                        timeInMillis = at
                    }.get(Calendar.HOUR_OF_DAY)
                },
            )
        // §5.4 candidates: eligible, personal (facts are
        // personal-only), installed after the launcher's
        // first run (the fact builder's guard), never
        // hidden/demoted/dontLearn. Launch counts are
        // recounted from the log at commit time — the
        // snapshot's count ages between catalogue events.
        // The SURF-CFG newInstallBoostEnabled switch off
        // removes the new-install cell entirely.
        val newInstallFacts = if (
            scan.configuration.newInstallBoostEnabled
        ) {
            scan.newInstallFacts
        } else {
            emptyList()
        }
        val newInstalls = newInstallFacts.mapNotNull { fact ->
            val pkg = fact.packageName
            if (pkg !in eligible ||
                pkg in scan.configuration.dontLearnPackages ||
                (components[pkg]?.demotion ?: 1.0) < 1.0
            ) {
                null
            } else {
                NewInstall(
                    packageName = pkg,
                    installedAtMs = fact.firstInstallMs,
                    launches = DikcizNewInstallTracker
                        .launchesSinceInstall(
                            events, pkg, fact.firstInstallMs,
                        ),
                )
            }
        }
        return Input(
            visibleSlots = scan.visibleSlots,
            dockCount = scan.dockCount,
            pins = pins,
            eligible = eligible,
            labels = scan.labels,
            lastUsedMs = lastUsed,
            components = components,
            overflowOrder = scan.overflowOrder,
            previousState = scan.previousState,
            fresh = scan.fresh,
            usageAccess = scan.detailed.available,
            anchorPackage = anchor,
            nowMs = scan.nowMs,
            frequentWidgets = scan.frequentWidgets,
            frequentWidgetIds = scan.frequentWidgetIds,
            newInstalls = newInstalls,
            graphFollow = if (
                scan.configuration.graphSurfacesEnabled
            ) {
                scan.graphFollowProvider?.invoke(
                    anchor,
                    anchor?.let {
                        (scan.nowMs - (lastUsed[it] ?: scan.nowMs))
                            .coerceAtLeast(0L)
                    } ?: Long.MAX_VALUE,
                    eligible,
                    scan.nowMs,
                )
            } else {
                null
            },
        )
    }

    /**
     * [plan] with `fresh` decided by [tracker] from the
     * built input (the activity passes `fresh = false` as a
     * placeholder). Planning does not consume `fresh`: the
     * watermark record rides the plan and is recorded only
     * on adoption, so a held, dropped or superseded plan
     * leaves the one allowed smart swap for the next
     * adopted commit (§4.3 step 7).
     */
    fun planWithFresh(
        input: Input,
        maxInstallMs: Long,
        tracker: DikcizSurfaceFreshTracker,
    ): Plan {
        val maxLastUsed = input.lastUsedMs.values.maxOrNull() ?: 0L
        val fresh = tracker.isFresh(
            maxLastUsed, maxInstallMs, input.eligible,
            input.previousState.savedAtMs,
        )
        return plan(input.copy(fresh = fresh)).copy(
            freshCommit = DikcizSurfaceFreshCommit(
                maxLastUsedMs = maxLastUsed,
                maxInstallMs = maxInstallMs,
                eligible = input.eligible,
                nowMs = input.nowMs,
            ),
        )
    }

    /** How one dock result lands (§8 CT-2/L-2). */
    enum class Landing {
        /** Adopt everything now. */
        ApplyNow,

        /**
         * Adopt the taskbar entries/state now; hold the
         * score/suggestion/category side effects in
         * `pendingDockRefresh` for the next return/idle
         * boundary, so Frequent still commits once per
         * return while the bar itself updates on landing.
         */
        ApplyTaskbarOnly,

        /** Hold the whole result pending. */
        HoldPending,
    }

    /**
     * §8 L-2 landing for a changed taskbar result while
     * Home is visible: after an ACTION_DOWN since onStart
     * the whole result holds; untouched, the taskbar
     * applies now — split from its score/suggestion side
     * effects when those changed (the default
     * configuration, where decayed scores differ on
     * essentially every scan), whole when they did not.
     */
    fun landingDecision(
        touchDownSinceStart: Boolean,
        sideEffectsChanged: Boolean,
    ): Landing = when {
        touchDownSinceStart -> Landing.HoldPending
        sideEffectsChanged -> Landing.ApplyTaskbarOnly
        else -> Landing.ApplyNow
    }

    /**
     * Whether the dynamic Frequent cells changed, per
     * widget: the same apps under a different widget, or
     * a spacer moving, is a change the owner would see.
     * Keys are component keys, "" for a spacer cell.
     */
    fun frequentKeysChanged(
        displayed: Map<String, List<String>>,
        candidate: Map<String, List<String>>,
    ): Boolean = displayed != candidate

    /**
     * Side effects a CT-2 split holds pending: scores,
     * suggestion entries and the Frequent cells. A
     * Frequent-only change is still a side effect — the
     * landing may change the taskbar only (§8 CT-2), so
     * it must split (or hold), never apply in full while
     * Home is visible.
     */
    fun sideEffectsChanged(
        scoresChanged: Boolean,
        suggestionsChanged: Boolean,
        frequentChanged: Boolean,
    ): Boolean =
        scoresChanged || suggestionsChanged || frequentChanged

    /**
     * A changed Frequent grid must not render from a
     * landing while Home is visible — idle included:
     * Frequent commits once per return (CT-0/CT-1), and
     * a scan that lands after the idle window is still
     * the same return. It holds pending for the
     * return/idle adoption boundary instead. First fill
     * (nothing displayed yet), off-screen (CT-0) and
     * owner-initiated (CT-3) landings may render it.
     * In recents mode a changed taskbar splits first
     * ([landingDecision]); this guard is what stops the
     * non-recents idle ApplyNow, and the recents
     * unchanged-taskbar fall-through, from rendering it.
     */
    fun frequentChangeMustHold(
        homeVisible: Boolean,
        userInitiated: Boolean,
        displayedFrequentEmpty: Boolean,
        frequentChanged: Boolean,
    ): Boolean =
        homeVisible && !userInitiated &&
            !displayedFrequentEmpty && frequentChanged

    /**
     * The dock row Frequent dedupes against in a
     * non-taskbar mode. Static has no dock row, and §5
     * dedupes against the taskbar only (§5.3 step 3,
     * §5.5): the chrome shortcut row is not the taskbar
     * and is present in every mode, so static dedupes
     * against nothing and pins lead (§5.2) exactly as
     * the spec says. Frecency/predictive dedupe against
     * the visible dock row.
     */
    fun frequentDockVisible(
        dockMode: DikcizDockMode,
        dockPackages: List<String>,
    ): List<String> = if (dockMode == DikcizDockMode.Static) {
        emptyList()
    } else {
        dockPackages
    }

    /** What one adoption of a dock result may take. */
    internal data class Adoption(
        val state: DikcizSurfaceStateStore.State?,
        /** Fresh record to consume, full adoption only. */
        val freshCommit: DikcizSurfaceFreshCommit?,
        /** Frequent columns to record, full only. */
        val frequentColumns: Map<String, Int>,
    )

    /**
     * Split (CT-2) adoption takes the taskbar-only state
     * and nothing else: not the Frequent commit, not the
     * fresh watermark, not the Frequent columns. All
     * three belong to the held full result and are taken
     * only when it is adopted in full, so a held or
     * dropped Frequent commit spends no budget, consumes
     * no fresh and moves no baseline.
     */
    fun adoptionFor(
        fullState: DikcizSurfaceStateStore.State?,
        taskbarOnlyState: DikcizSurfaceStateStore.State?,
        freshCommit: DikcizSurfaceFreshCommit?,
        frequentColumns: Map<String, Int>,
        fullAdoption: Boolean,
    ): Adoption = if (fullAdoption) {
        Adoption(fullState, freshCommit, frequentColumns)
    } else {
        Adoption(taskbarOnlyState, null, emptyMap())
    }

    /**
     * §8 L-2 landing for a taskbar result: while Home is
     * visible, a CT-2 result applies only if no ACTION_DOWN
     * happened since onStart; otherwise it is held through
     * `pendingDockRefresh` for the next return. Off-screen
     * (CT-0) and user-initiated (CT-3) results apply.
     */
    fun landingAppliesNow(
        homeVisible: Boolean,
        touchDownSinceStart: Boolean,
        userInitiated: Boolean,
        entriesChanged: Boolean,
    ): Boolean =
        !entriesChanged || !homeVisible || userInitiated ||
            !touchDownSinceStart

    /**
     * §4.5/L-3 cooldown slots: indices whose app changes
     * while Home is visible. A slot that was empty or held
     * another app counts; identical slots do not.
     */
    fun changedSlots(
        displayedPackages: List<String>,
        candidatePackages: List<String>,
    ): Set<Int> = candidatePackages.indices.filter { index ->
        displayedPackages.getOrNull(index) !=
            candidatePackages[index]
    }.toSet()

    /** 700 ms mis-tap cooldown, reusing the shipped guard. */
    fun tapAccepted(changedAtMs: Long, nowMs: Long): Boolean =
        DikcizDockVariableSlot.variableTapAccepted(
            changedAtMs, nowMs,
        )
}

/**
 * Fresh-use tracking for §4.3 `fresh`: a new use (last-used
 * past the watermark) or a new install (install time past
 * the watermark, or an eligible package gained since the
 * last commit) since the last commit. The watermark starts
 * at the persisted state's save time, so a process restart
 * does not manufacture freshness. Without fresh, the smart
 * section cannot swap (TB-I5).
 */
/**
 * One plan's fresh-watermark record, carried on the plan
 * and the dock result like the surface state and recorded
 * only when that result is adopted.
 */
internal data class DikcizSurfaceFreshCommit(
    val maxLastUsedMs: Long,
    val maxInstallMs: Long,
    val eligible: Set<String>,
    val nowMs: Long,
) {
    /** CT-4: a removed package leaves the eligible set too. */
    fun withoutPackage(
        packageName: String,
    ): DikcizSurfaceFreshCommit =
        copy(eligible = eligible - packageName)
}

internal class DikcizSurfaceFreshTracker {
    private var watermarkMs: Long = Long.MIN_VALUE
    private var previousEligible: Set<String>? = null

    @Synchronized
    fun isFresh(
        maxLastUsedMs: Long,
        maxInstallMs: Long,
        eligible: Set<String>,
        persistedSavedAtMs: Long,
    ): Boolean {
        if (watermarkMs == Long.MIN_VALUE) {
            watermarkMs = persistedSavedAtMs
        }
        val gained = previousEligible?.let { previous ->
            eligible.any { it !in previous }
        } ?: false
        return gained ||
            maxLastUsedMs > watermarkMs ||
            maxInstallMs > watermarkMs
    }

    @Synchronized
    fun recordCommit(
        maxLastUsedMs: Long,
        maxInstallMs: Long,
        eligible: Set<String>,
        nowMs: Long,
    ) {
        watermarkMs = maxOf(
            watermarkMs, maxLastUsedMs, maxInstallMs, nowMs,
        )
        previousEligible = eligible
    }

    /** Record an adopted plan's fresh commit. */
    fun recordAdopted(commit: DikcizSurfaceFreshCommit) {
        recordCommit(
            commit.maxLastUsedMs, commit.maxInstallMs,
            commit.eligible, commit.nowMs,
        )
    }

    /** Forget watermark/eligible (reset learned, B1). */
    @Synchronized
    fun clear() {
        watermarkMs = Long.MIN_VALUE
        previousEligible = null
    }
}

/**
 * Adopted surface state for the process: loaded once off
 * the main thread, replaced only when a plan is applied
 * (a held pending result never becomes the baseline, the
 * shipped stability-state rule), pruned synchronously with
 * Unit A's package prune (CT-4), and written debounced
 * 2 s after the last change (§8).
 */
/**
 * CT-4 prunes that arrive before the first state load:
 * remembered and applied to the loaded state once, so a
 * removal before the first scan cannot resurrect the
 * package from the state file. Cleared on application —
 * a later reinstall in the same process is legitimate.
 */
internal class DikcizSurfacePendingPrunes {
    private val packages = mutableSetOf<String>()

    @Synchronized
    fun record(packageName: String) {
        packages += packageName
    }

    @Synchronized
    fun applyTo(
        state: DikcizSurfaceStateStore.State,
    ): DikcizSurfaceStateStore.State {
        var result = state
        for (packageName in packages) {
            result = result.withoutPackage(packageName)
        }
        packages.clear()
        return result
    }

    @Synchronized
    fun clear() {
        packages.clear()
    }
}

internal object DikcizSurfaceStateHolder {
    @Volatile
    private var adopted: DikcizSurfaceStateStore.State? = null

    private val pendingPrunes = DikcizSurfacePendingPrunes()

    // Lazy: adoptInMemory/clearForReset must not need a
    // Looper (unit tests, reset before first adopt).
    private val mainHandler by lazy {
        Handler(Looper.getMainLooper())
    }
    private var debouncer: DikcizSurfaceWriteDebouncer? = null

    /** The latest adopter's: the debouncer outlives the screen whose executor built it. */
    @Volatile
    private var writeExecutor: Executor? = null

    val freshTracker = DikcizSurfaceFreshTracker()

    /**
     * Load once; call off the main thread (dock executor).
     * The epoch is captured before the read (P3a re-review
     * B1): a load that started before a reset must not
     * assign the pre-reset file it read after the reset
     * nulled [adopted], and its caller plans from fresh
     * state instead. A load starting after the reset reads
     * the deleted file, so it is fresh either way.
     */
    fun state(context: Context, nowMs: Long):
        DikcizSurfaceStateStore.State {
        adopted?.let { return it }
        val capturedEpoch = DikcizLearnedEpoch.current()
        val loaded = DikcizSurfaceStateStore.read(context, nowMs)
        return adoptLoaded(loaded, capturedEpoch)
    }

    /**
     * Assign a loaded state unless a reset intervened or
     * another load/adopt won. Returns the adopted state,
     * or fresh state when the load is stale (never the
     * stale load itself).
     */
    internal fun adoptLoaded(
        loaded: DikcizSurfaceStateStore.State,
        capturedEpoch: Long,
    ): DikcizSurfaceStateStore.State =
        DikcizLearnedEpoch.withLock {
            if (adopted == null &&
                DikcizLearnedEpoch.isCurrent(capturedEpoch)
            ) {
                adopted = pendingPrunes.applyTo(loaded)
            }
            adopted ?: DikcizSurfaceStateStore.State()
        }

    /** Currently adopted state, or null before load/reset. */
    fun adoptedState(): DikcizSurfaceStateStore.State? = adopted

    /** Seed adopted state in memory only (tests). */
    fun adoptInMemory(state: DikcizSurfaceStateStore.State) {
        DikcizLearnedEpoch.withLock { adopted = state }
    }

    /**
     * Reset learned history (P3a review B1 + re-review):
     * forget the adopted state, cancel the pending
     * debounced write, and clear the fresh tracker /
     * pending prunes. Runs under the epoch lock (the
     * caller, [LearnedReset.clearAll], already holds it
     * and bumped the epoch); the debouncer is dropped so
     * the next adopt rebuilds it, and any write already
     * handed to the executor drops on its epoch check.
     * The next [state] load re-reads from disk (file
     * deleted by the reset).
     */
    fun clearForReset() {
        val writer = DikcizLearnedEpoch.withLock {
            adopted = null
            debouncer.also { debouncer = null }
        }
        writer?.cancel()
        pendingPrunes.clear()
        freshTracker.clear()
    }

    /**
     * Adopt an applied plan's state and schedule its
     * write, unless [capturedEpoch] predates a reset —
     * a pre-reset plan applying afterwards must not
     * re-adopt or rewrite its state. Returns whether the
     * state was adopted.
     */
    fun adopt(
        context: Context,
        state: DikcizSurfaceStateStore.State,
        executor: Executor,
        capturedEpoch: Long,
    ): Boolean {
        val appContext = context.applicationContext
        return adoptWith(
            state = state,
            capturedEpoch = capturedEpoch,
            schedule = { delayMs, action ->
                // One Runnable instance for post and
                // remove: SAM conversion of the lambda
                // would create a different instance each
                // time and the cancel would miss (lint
                // ImplicitSamInstance, found at B3 gate).
                val runnable = Runnable { action() }
                mainHandler.postDelayed(runnable, delayMs)
                val cancel: () -> Unit = {
                    mainHandler.removeCallbacks(runnable)
                }
                cancel
            },
            executor = executor,
            sink = { toWrite ->
                DikcizSurfaceStateStore.write(appContext, toWrite)
            },
        )
    }

    /**
     * [adopt] with injected scheduler/executor/sink so the
     * write path is unit-testable without a Looper or
     * Context. The debouncer is built once (first adopt,
     * or first after a reset dropped it) and captures
     * that adopt's scheduler and sink; writes go to the
     * latest adopt's executor, because Home can be
     * recreated and shuts its executor down.
     * The executor write re-checks the epoch under the
     * epoch lock at execution time: a write queued before
     * a reset and landing after the delete drops instead
     * of recreating the pre-reset file.
     */
    internal fun adoptWith(
        state: DikcizSurfaceStateStore.State,
        capturedEpoch: Long,
        schedule: (delayMs: Long, action: () -> Unit) -> () -> Unit,
        executor: Executor,
        sink: (DikcizSurfaceStateStore.State) -> Unit,
    ): Boolean {
        val writer = DikcizLearnedEpoch.withLock {
            if (!DikcizLearnedEpoch.isCurrent(capturedEpoch)) {
                return@withLock null
            }
            adopted = state
            writeExecutor = executor
            debouncer ?: DikcizSurfaceWriteDebouncer(
                schedule = schedule,
                write = { toWrite, writeEpoch ->
                    val task = Runnable {
                        DikcizLearnedEpoch.withLock {
                            if (DikcizLearnedEpoch
                                    .isCurrent(writeEpoch)
                            ) {
                                sink(toWrite)
                            }
                        }
                    }
                    // detekt: rejected means that screen is gone and no new one has adopted; write here.
                    try {
                        (writeExecutor ?: executor).execute(task)
                    } catch (ignored: RejectedExecutionException) {
                        task.run()
                    }
                },
            ).also { debouncer = it }
        } ?: return false
        writer.offer(state, capturedEpoch)
        return true
    }

    /**
     * CT-4: drop a removed package from adopted state at
     * once, together with Unit A's displayed prune. The
     * refill commit is the guarded rerun that follows.
     */
    fun prunePackage(
        context: Context,
        packageName: String,
        executor: Executor,
    ) {
        val capturedEpoch = DikcizLearnedEpoch.current()
        // Atomic against the first load's assignment: a
        // prune before it is remembered for the loaded
        // state, never dropped.
        val current = DikcizLearnedEpoch.withLock {
            adopted.also {
                if (it == null) pendingPrunes.record(packageName)
            }
        } ?: return
        val pruned = current.withoutPackage(packageName)
        if (pruned != current) {
            adopt(context, pruned, executor, capturedEpoch)
        }
    }
}


/**
 * Adopt an applied result's surface state and arm the
 * 700 ms cooldown on taskbar slots whose app changed
 * while Home is visible (§4.5/L-3). Called from
 * `applyDockRefreshResult` before the entries render, so
 * the displayed row is still the previous one. Extracted
 * here for the activity line ceiling (§11.5).
 *
 * [fullAdoption] false is the CT-2 split: only the
 * taskbar-only state is adopted — the Frequent commit,
 * the fresh watermark and the Frequent columns stay
 * with the held full result until it adopts in full.
 */
internal fun DikcizHomeActivity.adoptSurfaceResult(
    result: DikcizHomeActivity.DockRefreshResult,
    fullAdoption: Boolean = true,
) {
    // A result planned before a learned reset adopts
    // nothing after it (P3a re-review B1): not the
    // surface state, fresh watermark, Frequent columns
    // or cooldown. The holder adopt below re-checks the
    // epoch under its lock for the write path.
    if (!DikcizLearnedEpoch.isCurrent(result.learnedEpoch)) {
        return
    }
    val adoption = DikcizSurfaceCoordinator.adoptionFor(
        fullState = result.surfaceState,
        taskbarOnlyState = result.surfaceTaskbarOnlyState,
        freshCommit = result.surfaceFreshCommit,
        frequentColumns = result.frequentColumns,
        fullAdoption = fullAdoption,
    )
    adoption.state?.let { state ->
        DikcizSurfaceStateHolder.adopt(
            applicationContext, state, dockExecutor,
            result.learnedEpoch,
        )
    }
    // Fresh is consumed at full adoption, never at plan
    // time and never by a CT-2 split.
    adoption.freshCommit?.let { commit ->
        DikcizSurfaceStateHolder.freshTracker
            .recordAdopted(commit)
    }
    if (adoption.frequentColumns.isNotEmpty()) {
        DikcizDynamicFrequentRuntime
            .recordColumns(adoption.frequentColumns)
    }
    if (!isActivityStarted ||
        result.dockMode != DikcizDockMode.Recents
    ) {
        return
    }
    val changedAt = System.currentTimeMillis()
    DikcizSurfaceCoordinator.changedSlots(
        dockView.entries.map { it.key.substringBefore('/') },
        result.entries.map { it.key.substringBefore('/') },
    ).forEach { taskbarSlotChangedAt[it] = changedAt }
}

/**
 * Taskbar landing (§8 L-2), or null to fall through to the
 * shipped order-stability decision: a CT-2 result's
 * taskbar applies while visible only with no ACTION_DOWN
 * since onStart; when its score/suggestion side effects
 * changed (the default configuration) adoption splits —
 * taskbar now, side effects held pending so Frequent
 * commits once per return. After a touch the whole
 * result holds. User-initiated (CT-3) and off-screen
 * (CT-0) results keep the shipped decision.
 */
internal fun DikcizHomeActivity.taskbarLandingDecision(
    result: DikcizHomeActivity.DockRefreshResult,
    userInitiated: Boolean,
): DikcizSurfaceCoordinator.Landing? {
    if (result.dockMode != DikcizDockMode.Recents ||
        !isActivityStarted || userInitiated ||
        dockView.entries.map { it.key } ==
        result.entries.map { it.key }
    ) {
        return null
    }
    return DikcizSurfaceCoordinator.landingDecision(
        touchDownSinceStart = touchDownSinceStart,
        sideEffectsChanged =
            DikcizSurfaceCoordinator.sideEffectsChanged(
                scoresChanged =
                    result.scores != lastFrecencyScores,
                suggestionsChanged =
                    result.suggestionEntries.map { it.key } !=
                        lastSuggestionEntries.map { it.key },
                frequentChanged =
                    DikcizSurfaceCoordinator.frequentKeysChanged(
                        lastFrequentEntries.mapValues { (_, e) ->
                            e.map { it.key }
                        },
                        result.frequentEntries
                            .mapValues { (_, e) ->
                                e.map { it.key }
                            },
                    ),
            ),
    )
}

/**
 * Split CT-2 adoption: render and adopt only the taskbar
 * (entries, taskbar-only surface state, cooldown, dock
 * row seed). The Frequent commit, its columns and the
 * fresh watermark are not adopted or consumed here;
 * scores/pins, suggestions, Frequent, categories and
 * group previews stay on the previous commit. The caller
 * holds the full result pending for the next return/idle
 * boundary, where applying it again is idempotent for
 * the taskbar (same entries, no cooldown re-arm).
 */
internal fun DikcizHomeActivity.applyTaskbarOnlyResult(
    result: DikcizHomeActivity.DockRefreshResult,
) {
    // Same decorative-dock boundary as the full apply:
    // a render failure keeps the row and the held result.
    runCatching { applyTaskbarOnlyResultOrThrow(result) }
}

private fun DikcizHomeActivity.applyTaskbarOnlyResultOrThrow(
    result: DikcizHomeActivity.DockRefreshResult,
) {
    // Planned before a learned reset: drop whole, as in
    // the full apply (P3a re-review B1).
    if (!DikcizLearnedEpoch.isCurrent(result.learnedEpoch)) {
        return
    }
    adoptSurfaceResult(result, fullAdoption = false)
    result.dockMode?.let { mode ->
        DikcizDockRowState.publish(
            mode,
            result.entries.map { it.key.substringBefore('/') },
            result.learnedEpoch,
        )
        DikcizDockRowState.publishDisplayed(
            mode, result.entries.map { it.key },
            result.learnedEpoch,
        )
        runCatching {
            dockExecutor.execute {
                DikcizDockRowState.persist(
                    applicationContext, result.learnedEpoch,
                )
            }
        }
    }
    dockView.setEntries(result.entries)
    registerDockAutomationViews()
    publishAutomationUIRendered()
}

/**
 * CT-4 prune of a held pending result: entries,
 * suggestions, scores and pins, and — so a later pending
 * apply cannot resurrect it — its surface state and
 * fresh-commit eligible set.
 */
internal fun DikcizHomeActivity.DockRefreshResult
    .withoutPackage(
        packageName: String,
    ): DikcizHomeActivity.DockRefreshResult = copy(
    entries = entries.withoutPackage(packageName) {
        dikcizComponentKeyPackage(it.key)
    },
    suggestionEntries = suggestionEntries
        .withoutPackage(packageName) {
            dikcizComponentKeyPackage(it.key)
        },
    frequentEntries = frequentEntries.mapValues { (_, entries) ->
        entries.map { entry ->
            if (dikcizComponentKeyPackage(entry.key) ==
                packageName
            ) {
                // A pruned dynamic cell becomes a spacer:
                // the apps after it keep their places until
                // the refill commit (CT-4).
                entry.copy(
                    key = "", label = "", why = "",
                    icon = null, reason = null,
                    placeholder = true,
                )
            } else {
                entry
            }
        }
    },
    scores = scores - packageName,
    pins = pins - packageName,
    surfaceState = surfaceState?.withoutPackage(packageName),
    surfaceTaskbarOnlyState = surfaceTaskbarOnlyState
        ?.withoutPackage(packageName),
    surfaceFreshCommit = surfaceFreshCommit
        ?.withoutPackage(packageName),
)


/** Rotation-stable narrow display side in dp for PL-5.5 taskbar slot count. */
internal fun DikcizHomeActivity.dockViewportWidthDp(): Int {
    val dm = resources.displayMetrics
    val density = dm.density.takeIf { it > 0f } ?: 1f
    val widthDp = (dm.widthPixels / density).toInt()
    val heightDp = (dm.heightPixels / density).toInt()
    return TaskbarGeometry.narrowSideDp(widthDp, heightDp)
}

/**
 * Build and commit the taskbar plan for one dock scan
 * (dock executor). Personal profile only; overflow order
 * is the shipped frecency dock order; install freshness
 * rides AN-W1a's snapshot facts.
 */
internal fun DikcizHomeActivity.taskbarPlan(
    chrome: DikcizChromeConfiguration,
    frecency: DikcizFrecencyConfiguration,
    applications: List<DikcizLaunchableApp>,
    blocked: Set<String>,
    breakdowns: List<DikcizFrecencyBreakdown>,
    detailed: DikcizDetailedUsage?,
    usageAvailable: Boolean,
    dockViewportDp: Int,
): DikcizSurfaceCoordinator.Plan {
    val nowMs = System.currentTimeMillis()
    val personal = applications.filter {
        it.userSerialNumber ==
            AppTargetKey.PERSONAL_USER_SERIAL
    }
    val maxInstallMs = searchWiring.snapshot.newInstallFacts
        .maxOfOrNull { it.firstInstallMs } ?: 0L
    val frequentSpecs = dynamicFrequentSpecs()
    val input = DikcizSurfaceCoordinator.inputFromScan(
        applicationContext,
        DikcizSurfaceCoordinator.ScanData(
            personalPackages = personal.map { it.packageName },
            labels = personal.associate {
                it.packageName to it.label
            },
            blocked = blocked,
            configuration = frecency,
            detailed = detailed ?: DikcizDetailedUsage(
                false, "usage_access_required",
                emptyMap(), emptyMap(), false,
            ),
            overflowOrder = DikcizFrecencyScoring.dockPackages(
                breakdowns, usageAvailable,
            ),
            visibleSlots = TaskbarGeometry.visibleSlots(
                dockViewportDp,
                chrome.dockCount,
            ),
            dockCount = TaskbarGeometry.effectiveSlotCount(
                dockViewportDp,
                chrome.dockCount,
            ),
            previousState = DikcizSurfaceStateHolder.state(
                applicationContext, nowMs,
            ),
            fresh = false,
            nowMs = nowMs,
            frequentWidgets = frequentSpecs,
            frequentWidgetIds = suggestionsWidgetIds(),
            newInstallFacts = if (frequentSpecs.isNotEmpty()) {
                searchWiring.snapshot.newInstallFacts
            } else {
                emptyList()
            },
            graphFollowProvider = { anchor, ageMs, eligible, atMs ->
                // AG-W2, on the dock executor: sync the
                // switches, then read the graph on its
                // own executor. Personal profile only,
                // like the surfaces themselves.
                syncGraphWiring()
                val keyByPackage = personal
                    .filter { it.packageName in eligible }
                    .associate {
                        it.packageName to
                            it.targetKey().serializedKey()
                    }
                graphWiring.surfaceFollow(
                    anchorKey = anchor?.let {
                        keyByPackage[it]
                    },
                    anchorAgeMs = ageMs,
                    keyByPackage = keyByPackage,
                    nowMs = atMs,
                )
            },
        ),
    )
    return DikcizSurfaceCoordinator.planWithFresh(
        input, maxInstallMs,
        DikcizSurfaceStateHolder.freshTracker,
    )
}

/**
 * Mis-tap guard for one dock tap: the shipped variable
 * slot (frecency mode) and any taskbar slot whose app
 * changed while visible (§4.5) share the 700 ms cooldown.
 * Owner finger only; automation taps are not the finger
 * this protects.
 */
internal fun DikcizHomeActivity.dockTapAccepted(
    entry: DikcizDockView.Entry,
    index: Int,
    ownerFinger: Boolean,
): Boolean {
    if (!ownerFinger) return true
    val nowMs = System.currentTimeMillis()
    if (entry.isVariable &&
        !DikcizDockVariableSlot.variableTapAccepted(
            dockVariableChangedAtMilliseconds, nowMs,
        )
    ) {
        return false
    }
    return entry.reason == null ||
        DikcizSurfaceCoordinator.tapAccepted(
            taskbarSlotChangedAt[index] ?: 0L, nowMs,
        )
}


/**
 * Dock icon edge: reason entries reserve the line (§4.5)
 * only while chrome dockShowReasons is on (SURF-CFG);
 * off, the icon keeps the full unlabeled size.
 */
internal fun dockEntryIconDp(
    dockHeightDp: Int,
    planEntry: DikcizSurfaceCoordinator.PlanEntry?,
    showReasons: Boolean = true,
): Int = if (planEntry == null || !showReasons) {
    DikcizDockView.iconSizeDp(dockHeightDp)
} else {
    DikcizWhyLabelFormatter.iconSizeDpWithReason(dockHeightDp)
        ?: DikcizDockView.iconSizeDp(dockHeightDp)
}

/**
 * Dynamic Frequent widget specs from the configuration
 * (SURF-F + SURF-CFG): enabled Suggestions widgets on
 * Home pages whose ranking is "dynamic", while
 * suggestions are enabled and Home is not in safe mode.
 * A widget without the key is never committed here and
 * keeps the shipped ranking. The drawer strip is not a
 * widget and never appears here (G-5).
 */
internal fun DikcizHomeActivity.dynamicFrequentSpecs():
    List<DikcizDynamicFrequent.WidgetSpec> {
    if (isSafeMode) {
        return emptyList()
    }
    val configuration = homeConfiguration ?: return emptyList()
    if (!configuration.frecency.suggestionsEnabled) {
        return emptyList()
    }
    return configuration.pages.flatMap { it.widgets }
        .filterIsInstance<SuggestionsHomeWidget>()
        .filter {
            it.enabled &&
                it.ranking == DikcizSuggestionsRanking.Dynamic
        }
        .map { widget ->
            val spanCells = dikcizSuggestionWidgetEffectiveCount(
                dikcizSuggestionWidgetCapacity(
                    widget.cell.columnSpan,
                    widget.cell.rowSpan,
                    widget.columns,
                    widget.layoutMode,
                ),
                widget.maxCount,
            )
            DikcizDynamicFrequent.WidgetSpec(
                widgetId = widget.id,
                // NS-1: height-true capacity. The placed
                // widget reports how many whole cells fit its
                // real height at the current font scale; the
                // commit never exceeds that (so FREQUENT_NEW
                // stays visible at cell N-1), and never
                // exceeds the span/owner cap either. Before
                // first layout the span count stands; the
                // capacity callback then asks for a re-commit
                // at the fitted count, which holds pending
                // while Home is visible if the grid changed
                // (adjudicated at the callback, NS-1 review).
                cells = measuredFrequentCapacity[widget.id]
                    ?.let { measured ->
                        minOf(spanCells, measured)
                    }?.coerceAtLeast(1) ?: spanCells,
                columns = dikcizSuggestionWidgetColumns(
                    widget.cell.columnSpan, widget.columns,
                ),
            )
        }
}

/** Every Suggestions widget id in the configuration (§8 prune). */
internal fun DikcizHomeActivity.suggestionsWidgetIds(): Set<String> =
    homeConfiguration?.pages?.flatMap { it.widgets }
        ?.filterIsInstance<SuggestionsHomeWidget>()
        ?.map { it.id }?.toSet() ?: emptySet()

/** Frequent-only adoption payload for non-recents dock modes. */
internal data class DikcizFrequentOnlyResult(
    val entries: Map<String, List<DikcizSuggestionStripView.Entry>>,
    val state: DikcizSurfaceStateStore.State,
    val freshCommit: DikcizSurfaceFreshCommit,
    /** Columns to record only on full adoption. */
    val columnsByWidget: Map<String, Int> = emptyMap(),
)

/**
 * Dynamic Frequent commit when the dock is not the
 * taskbar (static/frecency/predictive): §5 has no
 * dock-mode condition, so the widget still commits once
 * per return, deduped against the apps visible on the
 * dock row and leading with pins that are not on it.
 * Null with no dynamic widget or with suggestions
 * off — the shipped ranking then stands.
 * Runs on the dock executor (L-4).
 */
// detekt: mirrors taskbarPlan's scan inputs
@Suppress("LongParameterList")
internal fun DikcizHomeActivity.frequentOnlyPlan(
    chrome: DikcizChromeConfiguration,
    frecency: DikcizFrecencyConfiguration,
    applications: List<DikcizLaunchableApp>,
    blocked: Set<String>,
    detailed: DikcizDetailedUsage?,
    dockVisible: List<String>,
): DikcizFrequentOnlyResult? {
    val specs = dynamicFrequentSpecs()
    if (specs.isEmpty()) return null
    val nowMs = System.currentTimeMillis()
    val personal = applications.filter {
        it.userSerialNumber ==
            AppTargetKey.PERSONAL_USER_SERIAL
    }
    val previousState = DikcizSurfaceStateHolder.state(
        applicationContext, nowMs,
    )
    val built = DikcizSurfaceCoordinator.inputFromScan(
        applicationContext,
        DikcizSurfaceCoordinator.ScanData(
            personalPackages = personal.map { it.packageName },
            labels = personal.associate {
                it.packageName to it.label
            },
            blocked = blocked,
            configuration = frecency,
            detailed = detailed ?: DikcizDetailedUsage(
                false, "usage_access_required",
                emptyMap(), emptyMap(), false,
            ),
            overflowOrder = emptyList(),
            visibleSlots = chrome.dockCount,
            dockCount = chrome.dockCount,
            previousState = previousState,
            fresh = false,
            nowMs = nowMs,
            frequentWidgets = specs,
            frequentWidgetIds = suggestionsWidgetIds(),
            newInstallFacts =
                searchWiring.snapshot.newInstallFacts,
            graphFollowProvider = { anchor, ageMs, eligible, atMs ->
                // AG-W2, on the dock executor: sync the
                // switches, then read the graph on its
                // own executor. Personal profile only,
                // like the surfaces themselves.
                syncGraphWiring()
                val keyByPackage = personal
                    .filter { it.packageName in eligible }
                    .associate {
                        it.packageName to
                            it.targetKey().serializedKey()
                    }
                graphWiring.surfaceFollow(
                    anchorKey = anchor?.let {
                        keyByPackage[it]
                    },
                    anchorAgeMs = ageMs,
                    keyByPackage = keyByPackage,
                    nowMs = atMs,
                )
            },
        ),
    )
    val maxLastUsed = built.lastUsedMs.values.maxOrNull() ?: 0L
    val maxInstallMs = searchWiring.snapshot.newInstallFacts
        .maxOfOrNull { it.firstInstallMs } ?: 0L
    val fresh = DikcizSurfaceStateHolder.freshTracker.isFresh(
        maxLastUsed, maxInstallMs, built.eligible,
        previousState.savedAtMs,
    )
    val input = built.copy(fresh = fresh)
    val (signals, frecencyRank) =
        DikcizSurfaceCoordinator.signalsAndRank(input)
    val previous = previousState.sanitized(
        input.eligible, input.lastUsedMs,
    )
    val dockVisibleSet = dockVisible.toSet()
    val plan = DikcizSurfaceCoordinator.commitFrequent(
        input, signals, frecencyRank,
        anchors = input.pins.filter { it in dockVisibleSet }
            .toSet(),
        taskbarVisible = dockVisibleSet,
        shownOnTaskbarSurface = dockVisibleSet,
        previous = previous,
    )
    return DikcizFrequentOnlyResult(
        entries = frequentEntriesFor(plan),
        state = previous.withFrequent(
            plan.frequentState, input.frequentWidgetIds, nowMs,
        ).sanitized(input.eligible, input.lastUsedMs),
        freshCommit = DikcizSurfaceFreshCommit(
            maxLastUsedMs = maxLastUsed,
            maxInstallMs = maxInstallMs,
            eligible = input.eligible,
            nowMs = nowMs,
        ),
        columnsByWidget = plan.columnsByWidget,
    )
}

/**
 * Render entries for a dynamic Frequent plan (dock
 * executor): one entry per cell, spacers for empty cells
 * and for a cell whose component lookup fails, so places
 * never compress. Why copy rides [Entry.reason] and is
 * formatted at the cell's real width tier; the preformatted
 * regular-tier text is the fallback/identity.
 */
internal fun DikcizHomeActivity.frequentEntriesFor(
    plan: DikcizDynamicFrequent.Plan?,
): Map<String, List<DikcizSuggestionStripView.Entry>> {
    if (plan == null) return emptyMap()
    val nowMs = System.currentTimeMillis()
    return plan.widgets.mapValues { (widgetId, widgetPlan) ->
        widgetPlan.cells.mapIndexed { index, cell ->
            val pkg = cell.packageName
            val component = pkg?.let {
                DikcizAppCatalogue.launchComponent(
                    packageManager, packageName, it,
                )
            }
            if (pkg == null || component == null) {
                DikcizSuggestionStripView.Entry(
                    key = "",
                    label = "",
                    why = "",
                    icon = null,
                    semanticID = dikcizSuggestionSemanticID(
                        widgetId, index,
                    ),
                    onSelected = {},
                    onLongPressed = {},
                    placeholder = true,
                )
            } else {
                val label = activityLabel(component)
                    ?: applicationLabel(pkg) ?: pkg
                val application = DikcizLaunchableApp(
                    label = label, component = component,
                )
                DikcizSuggestionStripView.Entry(
                    key = component.flattenToString(),
                    label = label,
                    why = cell.reason?.let { reason ->
                        DikcizWhyLabelFormatter.format(
                            applicationContext, reason,
                            WhyTier.REGULAR, nowMs,
                        )
                    } ?: "",
                    icon = appIconCache.icon(
                        component,
                        densityPixels(
                            DikcizHomeActivity
                                .SUGGESTION_ICON_SIZE_DP,
                        ),
                    ) ?: appIconCache.packageIcon(
                        pkg,
                        densityPixels(
                            DikcizHomeActivity
                                .SUGGESTION_ICON_SIZE_DP,
                        ),
                    ),
                    semanticID = dikcizSuggestionSemanticID(
                        widgetId, index,
                    ),
                    onSelected = {
                        launchExplicitComponent(
                            component,
                            DikcizLaunchSource.Suggestion,
                            rankShown = index,
                        )
                    },
                    onLongPressed = { cellView ->
                        showAppMenu(
                            application,
                            AppSurface.SUGGESTIONS_OR_FREQUENT,
                            anchorView = cellView,
                            fingerDown = true,
                        )
                    },
                    reason = cell.reason,
                    application = application,
                )
            }
        }
    }
}

/**
 * Bind cached entries into every live suggestions widget.
 * Extracted from the activity for its line ceiling; the
 * dynamic Frequent entries (SURF-F) bind per widget id,
 * every other host keeps the shipped list.
 */
internal fun DikcizHomeActivity.bindSuggestionsWidgetsImpl() {
    pruneSuggestionsWidgetViewsImpl()
    val configuration = homeConfiguration ?: return
    val widgets = configuration.pages.flatMap { it.widgets }
        .filterIsInstance<SuggestionsHomeWidget>()
    widgets.forEach { widget ->
        val view = suggestionsWidgetViews[widget.id]
            ?: return@forEach
        view.showWhyLabels = widget.showWhyLabels
        view.showLabels = widget.showLabels
        view.iconSizeDp = widget.iconSizeDp
        view.gridLayout =
            widget.layoutMode == DikcizSuggestionsLayoutMode.Grid
        applyFrequentInk(view, widget)
        view.setEntries(
            suggestionsEntriesForWidget(widget, view),
            dikcizSuggestionWidgetColumns(
                widget.cell.columnSpan, widget.columns,
            ),
            suggestionsEmptyTextImpl(),
        )
    }
    registerSuggestionAutomationViews()
}

internal fun DikcizHomeActivity.pruneSuggestionsWidgetViewsImpl() {
    if (!pageCanvasHostInitialized) {
        suggestionsWidgetViews.clear()
        // No live view owns a measured capacity either.
        measuredFrequentCapacity.clear()
        return
    }
    val liveIDs = homeConfiguration?.pages
        ?.flatMap { it.widgets }
        ?.filterIsInstance<SuggestionsHomeWidget>()
        ?.map { it.id }?.toSet()
    val iterator = suggestionsWidgetViews.entries.iterator()
    while (iterator.hasNext()) {
        val (widgetID, view) = iterator.next()
        var ancestor: View? = view
        var attached = false
        while (ancestor != null) {
            if (ancestor === pageCanvasHost) {
                attached = true
                break
            }
            ancestor = ancestor.parent as? View
        }
        if (!attached ||
            (liveIDs != null && widgetID !in liveIDs)
        ) {
            iterator.remove()
            // NS-1 review: a deleted (or detached) widget's
            // measured capacity dies with its view, so a
            // later widget reusing the id — or a spec built
            // before the next layout — never inherits it.
            measuredFrequentCapacity.remove(widgetID)
        }
    }
    // Capacities whose view was already gone (deleted
    // between prunes) are pruned by live id as well.
    if (liveIDs != null) {
        measuredFrequentCapacity.keys.retainAll(liveIDs)
    }
}

internal fun DikcizHomeActivity.suggestionsEmptyTextImpl(): String =
    when {
        isSafeMode -> getString(
            R.string.dikciz_suggestions_empty_safe_mode,
        )
        homeConfiguration?.frecency?.suggestionsEnabled == false ->
            getString(R.string.dikciz_suggestions_empty_off)
        else -> getString(R.string.dikciz_suggestions_empty)
    }

/**
 * Entries for one widget at bind time. Cached entries may
 * predate a suggestions-off toggle or a hide/exclude/
 * dont-learn correction; re-filter at bind time so stale
 * cache never resurrects blocked apps. A blocked dynamic
 * cell becomes a spacer instead of vanishing, so the
 * apps after it keep their places.
 */
internal fun DikcizHomeActivity.suggestionsEntriesForWidget(
    widget: SuggestionsHomeWidget,
    anchor: View,
): List<DikcizSuggestionStripView.Entry> {
    val frecency = homeConfiguration?.frecency
    if (!widget.enabled || isSafeMode ||
        frecency?.suggestionsEnabled == false
    ) {
        return emptyList()
    }
    val blocked = (frecency?.hiddenPackages ?: emptySet()) +
        (frecency?.excludedPackages ?: emptySet()) +
        (frecency?.dontLearnPackages ?: emptySet()) +
        packageName
    val dynamic = if (
        widget.ranking == DikcizSuggestionsRanking.Dynamic
    ) {
        lastFrequentEntries[widget.id]
    } else {
        null
    }
    if (dynamic != null) {
        return dynamic.mapIndexed { index, entry ->
            if (entry.placeholder ||
                entry.key.substringBefore('/') in blocked
            ) {
                entry.copy(
                    key = "", label = "", why = "",
                    icon = null, reason = null,
                    placeholder = true,
                    semanticID = dikcizSuggestionSemanticID(
                        widget.id, index,
                    ),
                )
            } else {
                suggestionsWidgetEntryImpl(
                    entry, widget, index, anchor,
                )
            }
        }
    }
    val capacity = dikcizSuggestionWidgetEffectiveCount(
        dikcizSuggestionWidgetCapacity(
            widget.cell.columnSpan, widget.cell.rowSpan,
            widget.columns, widget.layoutMode,
        ),
        widget.maxCount,
    )
    val ranked = lastSuggestionEntries
        .filter { entry ->
            entry.key.substringBefore('/') !in blocked
        }
        .take(capacity)
        .mapIndexed { index, entry ->
            suggestionsWidgetEntryImpl(entry, widget, index, anchor)
        }
    if (ranked.isNotEmpty() ||
        widget.layoutMode != DikcizSuggestionsLayoutMode.Grid
    ) {
        return ranked
    }
    // First day (P4-T3, section 9.2): before any history
    // the grid shows everyday installed apps labelled
    // Suggested. Display only: never saved as pins, never
    // in config, backup or learning data. The taskbar
    // gets no such fillers.
    return firstDaySuggestionEntries(widget, capacity, blocked)
        .mapIndexed { index, entry ->
            suggestionsWidgetEntryImpl(entry, widget, index, anchor)
        }
}

/**
 * Per-widget copy of a cached suggestion entry: cells are
 * shared across widgets/drawer, so the long-press is
 * rebound here to carry this widget's Edit entry. The
 * cached entry itself is never mutated.
 */
internal fun DikcizHomeActivity.suggestionsWidgetEntryImpl(
    entry: DikcizSuggestionStripView.Entry,
    widget: SuggestionsHomeWidget,
    index: Int,
    anchor: View,
): DikcizSuggestionStripView.Entry {
    val component = ComponentName.unflattenFromString(entry.key)
        ?: return entry.copy(
            semanticID = dikcizSuggestionSemanticID(widget.id, index),
        )
    val application = DikcizLaunchableApp(
        label = entry.label,
        component = component,
    )
    return entry.copy(
        semanticID = dikcizSuggestionSemanticID(widget.id, index),
        onLongPressed = { cell ->
            showAppMenu(
                application,
                AppSurface.SUGGESTIONS_OR_FREQUENT,
                anchorView = cell,
                fingerDown = true,
                widgetId = widget.id,
                isWidgetLocked = selectedPageOrWidgetIsLocked(widget.id),
                onEdit = { showWidgetEditActions(widget, anchor) },
            )
        },
    )
}
