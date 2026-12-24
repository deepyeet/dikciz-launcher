package org.fossify.home.dikciz

/**
 * Dynamic Frequent wiring (SURF-F, amendment §5 + §11.6,
 * NEXT-QUEUE-V3 §6): the native Suggestions widget on Home
 * pages ranked by [DikcizFrequentRanker] (FB1) instead of
 * the shipped transition/frecency list. The HTML
 * `frecency-apps` widget is untouched (G-6), and every
 * other host of the Suggestions model — the drawer strip —
 * keeps its ranking (G-5): hosts are told apart at bind
 * time by widget id, so the shared cached entry list is
 * not a shared model.
 *
 * Opt-in per widget (SURF-CFG): only a Suggestions
 * widget whose saved `ranking` is "dynamic" is committed
 * here. A widget without it keeps the shipped list byte
 * for byte and no Frequent state is written for it.
 */
internal object DikcizDynamicFrequent {

    /** One placed Suggestions widget to commit for. */
    internal data class WidgetSpec(
        val widgetId: String,
        /** Effective cell count N, 1–8 (§5.1). */
        val cells: Int,
        /** Grid columns, for the §5.5 home-cell rule. */
        val columns: Int,
    )

    /**
     * One committed cell. [packageName] null is an empty
     * cell, rendered as a spacer so later cells keep their
     * places (FQ-I1 is about places, not list positions).
     * [reason] is null exactly for empty cells.
     */
    internal data class Cell(
        val packageName: String?,
        val place: WhyPlace?,
        val reason: DikcizDockReason?,
    )

    internal data class WidgetPlan(
        val cells: List<Cell>,
        val countedChanges: Int,
        val changedCells: Set<Int>,
    )

    internal data class Plan(
        val widgets: Map<String, WidgetPlan>,
        /** Committed state per widget, to persist (§8). */
        val frequentState: Map<String, FrequentState>,
        /**
         * Column count per committed widget. Recorded as
         * the previous-columns baseline only when this
         * plan is adopted in full — a held, split or
         * dropped plan must not move the §5.5 baseline
         * past the state that is actually shown.
         */
        val columnsByWidget: Map<String, Int> = emptyMap(),
    )

    /**
     * Everything one return-home commit of every dynamic
     * widget needs. The caller duties of NEXT-QUEUE-V3
     * §6.3 / FB1-REVIEW §6 live here or in the coordinator
     * that builds this:
     * - [nowMsByWidget] strictly grows per widget across
     *   commits ([DikcizFrequentCommitClock]);
     * - [pins] are eligible pins, [anchors] the taskbar
     *   anchors among them — leading Frequent cells take
     *   the pins that are not anchors (§5.2);
     * - [taskbarVisible] is every filled managed taskbar
     *   slot (anchors + recency + smart), for dedupe;
     * - [shownOnTaskbarSurface] additionally counts the
     *   scrolled overflow, for the §6.1 removal-test cut
     *   ("shown on neither surface");
     * - [utility] uses the Frequent weights with demotion
     *   applied (§3.3);
     * - a column change at the same N passes the previous
     *   columns in [previousColumns] and this planner
     *   empties `homeCell` (§5.5);
     * - a smaller grid is redrawn completely by the
     *   renderer; [WidgetPlan.changedCells] covers only
     *   the new cells;
     * - saved state is validated by [validatedState]
     *   before it reaches the ranker (§8).
     */
    // detekt: one flat commit-input record, same rationale as coordinator Input
    @Suppress("LongParameterList")
    internal data class CommitInput(
        val widgets: List<WidgetSpec>,
        val eligible: Set<String>,
        val pins: List<String>,
        val anchors: Set<String>,
        val taskbarVisible: Set<String>,
        val shownOnTaskbarSurface: Set<String>,
        val signals: Map<String, SurfaceSignal>,
        val utility: Map<String, Double>,
        val demotion: Map<String, Double>,
        val frecencyRank: Map<String, Int>,
        val lastUsedMs: Map<String, Long>,
        /** Pre-filtered §5.4 candidates (see coordinator). */
        val newInstalls: List<NewInstall>,
        val previous: Map<String, FrequentState>,
        val previousColumns: Map<String, Int>,
        val nowMsByWidget: Map<String, Long>,
        val fresh: Boolean,
        val usageAccess: Boolean,
        val anchorLabel: String?,
        /**
         * AG-W2 label gate per package. Empty map = graph
         * off, allowed; coordinator passes a total map
         * when the graph calculation is in force, so an
         * absent package there is denied by construction.
         */
        val followLabelAllowedByPackage:
            Map<String, Boolean> = emptyMap(),
    )

    /**
     * §8 saved-state check for one widget entry: an app in
     * two cells, a home outside the stored grid, an empty
     * grid, or a grid wider than the widget cap discards
     * the entry whole (the first commit then starts
     * fresh). A committed grid always has the widget's
     * cell count, so an empty one is a wrong-length entry
     * (§8), homes or not. Homes for apps off the grid are
     * legitimate (§5.3 step 6) as long as the index is
     * inside the grid.
     */
    fun validatedState(
        state: FrequentState?,
        cells: Int,
    ): FrequentState? {
        if (state == null) return null
        if (state.cells.isEmpty()) return null
        if (state.cells.size > DikcizSuggestions
                .MAXIMUM_GRID_WIDGET_SUGGESTIONS
        ) {
            return null
        }
        val shown = state.cells.filterNotNull()
        if (shown.size != shown.distinct().size) return null
        val grid = state.cells.size
        if (state.homeCell.values.any { it !in 0 until grid }) {
            return null
        }
        if (cells <= 0) return null
        return state
    }

    /**
     * Commit every widget once (one commit per return
     * home, §8). Widgets dedupe against the taskbar only,
     * never against each other (§5.5): the same app may
     * appear in two widgets. Labels are computed after all
     * widgets commit, so the removal-test cut counts apps
     * shown on any Frequent widget as shown (§6.1).
     */
    fun commitWidgets(input: CommitInput): Plan {
        val pinsAfterAnchors = input.pins
            .filter { it in input.eligible && it !in input.anchors }
            .distinct()
        val installs = input.newInstalls.filter {
            it.packageName in input.eligible &&
                it.packageName !in pinsAfterAnchors
        }
        val commits = LinkedHashMap<String, FrequentCommit>()
        val specs = LinkedHashMap<String, WidgetSpec>()
        for (spec in input.widgets) {
            if (spec.cells <= 0 || spec.widgetId in specs) continue
            specs[spec.widgetId] = spec
            val nowMs = input.nowMsByWidget[spec.widgetId] ?: 0L
            var previous = validatedState(
                input.previous[spec.widgetId], spec.cells,
            )
            // §5.5: new column count, same N — home cells
            // belong to the old geometry and are forgotten.
            // A change of N is the ranker's own packing rule.
            val previousColumns =
                input.previousColumns[spec.widgetId]
            if (previous != null && previousColumns != null &&
                previousColumns != spec.columns &&
                previous.cells.size == spec.cells
            ) {
                previous = previous.copy(homeCell = emptyMap())
            }
            val newInstall = DikcizFrequentRanker.pickNewInstall(
                installs, nowMs, input.taskbarVisible,
            )
            commits[spec.widgetId] = DikcizFrequentRanker.commit(
                prev = previous,
                input = FrequentInput(
                    cells = spec.cells,
                    pins = pinsAfterAnchors,
                    eligible = input.eligible,
                    taskbarVisible = input.taskbarVisible,
                    utility = input.utility,
                    frecencyRank = input.frecencyRank,
                    lastUsedMs = input.lastUsedMs,
                    newInstall = newInstall,
                    nowMs = nowMs,
                    fresh = input.fresh,
                ),
            )
        }
        val shownOnFrequent = commits.values
            .flatMap { it.state.cells.filterNotNull() }
            .toSet()
        val cut = input.eligible
            .filter {
                it !in input.shownOnTaskbarSurface &&
                    it !in shownOnFrequent
            }
            .maxOfOrNull { input.utility[it] ?: 0.0 } ?: 0.0
        val installByPackage = installs
            .associateBy { it.packageName }
        val widgets = commits.mapValues { (widgetId, commit) ->
            val spec = specs.getValue(widgetId)
            val nowMs = input.nowMsByWidget[widgetId] ?: 0L
            // §5.2: leading cells are pins after the
            // anchors, at most N−3 of them.
            val pinCells = minOf(
                pinsAfterAnchors.size,
                maxOf(0, spec.cells - 3),
            )
            val newInstall = DikcizFrequentRanker.pickNewInstall(
                installs, nowMs, input.taskbarVisible,
            )
            // §5.2/§6.1: NEW belongs to the new-install
            // cell only — the last cell, and only when at
            // least 5 cells are unpinned (the ranker's
            // effective-new-install rule). The same app
            // shown anywhere else (already on the grid,
            // refilled into an empty cell, a small widget)
            // is an ordinary Frequent cell.
            val newInstallCell = if (
                newInstall != null &&
                spec.cells - pinCells >=
                DikcizFrequentRanker.MIN_CELLS_FOR_INSTALL
            ) {
                spec.cells - 1
            } else {
                -1
            }
            WidgetPlan(
                cells = commit.state.cells.mapIndexed { index, pkg ->
                    cellFor(
                        input, pkg, index, pinCells,
                        pinsAfterAnchors,
                        isNewInstallCell =
                            index == newInstallCell &&
                            pkg == newInstall,
                        installByPackage, cut, nowMs,
                    )
                },
                countedChanges = commit.countedChanges,
                changedCells = commit.changedCells,
            )
        }
        return Plan(
            widgets = widgets,
            frequentState = commits.mapValues { it.value.state },
            columnsByWidget = specs.mapValues { it.value.columns },
        )
    }

    // detekt: one cell's place/reason derivation, flat by design
    @Suppress("LongParameterList")
    private fun cellFor(
        input: CommitInput,
        packageName: String?,
        index: Int,
        pinCells: Int,
        pinsAfterAnchors: List<String>,
        isNewInstallCell: Boolean,
        installByPackage: Map<String, NewInstall>,
        cut: Double,
        nowMs: Long,
    ): Cell {
        if (packageName == null) return Cell(null, null, null)
        val place = when {
            index < pinCells &&
                pinsAfterAnchors.getOrNull(index) == packageName ->
                WhyPlace.FREQUENT_PIN
            isNewInstallCell -> WhyPlace.FREQUENT_NEW
            else -> WhyPlace.FREQUENT
        }
        val ageMs = if (place == WhyPlace.FREQUENT_NEW) {
            installByPackage[packageName]?.let {
                (nowMs - it.installedAtMs).coerceAtLeast(0L)
            }
        } else {
            input.lastUsedMs[packageName]?.let {
                (nowMs - it).coerceAtLeast(0L)
            }
        }
        val reason = DikcizWhyLabels.reason(
            WhyInput(
                place = place,
                ageMs = ageMs,
                utility = input.utility[packageName] ?: 0.0,
                signal = input.signals[packageName]
                    ?: SurfaceSignal(0.0, 0.0, 0.0, 0.0),
                weights = SurfaceWeights.FREQUENT,
                demotion = input.demotion[packageName] ?: 1.0,
                bestOffSurface = cut,
                frecencyRank = input.frecencyRank[packageName],
                anchorNameable = input.anchorLabel != null,
                followLabelAllowed =
                    input.followLabelAllowedByPackage[
                        packageName
                    ] ?: true,
            ),
        )
        return Cell(
            packageName = packageName,
            place = place,
            reason = DikcizDockReason(
                reason = reason,
                // Age base for §6.2 copy: last use, except
                // the new-install cell, whose sheet copy
                // ages from the install instant.
                lastUsedMs = if (place == WhyPlace.FREQUENT_NEW) {
                    installByPackage[packageName]?.installedAtMs
                } else {
                    input.lastUsedMs[packageName]
                },
                anchorLabel = input.anchorLabel,
                usageAccess = input.usageAccess,
            ),
        )
    }
}

/**
 * Per-widget commit clock (FB1-REVIEW §6): swap immunity
 * for cells filled in a commit is `enteredAtMs == nowMs`,
 * so a repeat commit at the identical timestamp would
 * also immunize the previous commit's arrivals. Every
 * planned commit — adopted, held or dropped — takes a
 * strictly larger `nowMs` than the last planned one for
 * that widget.
 */
internal class DikcizFrequentCommitClock {
    private val lastByWidget = mutableMapOf<String, Long>()

    @Synchronized
    fun next(widgetId: String, nowMs: Long): Long {
        val next = maxOf(nowMs, (lastByWidget[widgetId] ?: 0L) + 1L)
        lastByWidget[widgetId] = next
        return next
    }
}

/**
 * Process state for dynamic Frequent that is not in the
 * §8 state file: the commit clock and each widget's last
 * adopted column count (the §5.5 home-cell rule).
 * Columns are recorded on full adoption only, never at
 * plan time: a held or dropped plan's geometry is not
 * the baseline the shown state was committed under. A
 * cold start knows no previous columns, so homes survive
 * the restart; a column change made while the process was
 * dead is the one case this cannot see, and it costs only
 * the home-cell bonus, never a place.
 */
internal object DikcizDynamicFrequentRuntime {
    val clock = DikcizFrequentCommitClock()
    private val columnsByWidget = mutableMapOf<String, Int>()

    @Synchronized
    fun previousColumns(): Map<String, Int> =
        columnsByWidget.toMap()

    /** Record adopted columns (full adoption only). */
    @Synchronized
    fun recordColumns(columnsByWidget: Map<String, Int>) {
        this.columnsByWidget.putAll(columnsByWidget)
    }
}
