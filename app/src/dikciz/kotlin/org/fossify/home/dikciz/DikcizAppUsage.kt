package org.fossify.home.dikciz

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

internal data class DikcizAppUsage(
    val available: Boolean,
    val reason: String?,
    val foregroundMilliseconds: Map<String, Long>,
) {
    companion object {
        const val WINDOW_DAYS = 7
        private const val DAY_MILLISECONDS = 24L * 60 * 60 * 1000

        // detekt: platform probe - any UsageStats runtime failure degrades to usage_query_failed, never crashes the caller
        @Suppress("TooGenericExceptionCaught")
        fun read(context: Context, windowDays: Int = WINDOW_DAYS): DikcizAppUsage {
            if (DikcizDeviceAccess.state(context, DikcizDeviceAccessRequirement.UsageAccess) !=
                DikcizDeviceAccessState.Granted
            ) {
                return DikcizAppUsage(false, "usage_access_required", emptyMap())
            }
            val manager = context.getSystemService(UsageStatsManager::class.java)
                ?: return DikcizAppUsage(false, "usage_service_unavailable", emptyMap())
            val now = System.currentTimeMillis()
            return try {
                val usage = manager.queryAndAggregateUsageStats(now - windowDays * DAY_MILLISECONDS, now)
                DikcizAppUsage(true, null, usage.mapValues { it.value.totalTimeInForeground.coerceAtLeast(0) })
            } catch (_: SecurityException) {
                DikcizAppUsage(false, "usage_access_required", emptyMap())
            } catch (_: RuntimeException) {
                // UsageStats binder failures (dead object, clock skew)
                // degrade to unavailable; they must not crash the dock
                // or catalogue render that asked.
                DikcizAppUsage(false, "usage_query_failed", emptyMap())
            } catch (_: OutOfMemoryError) {
                DikcizAppUsage(false, "usage_query_failed", emptyMap())
            }
        }

        /**
         * Per-package resume samples for the native dock row. This is
         * first-party UI data only: it is never exposed to HTML widgets or
         * custom apps, which the command registry denies usage reads.
         * Activity-resumed events give true last-foreground order; the
         * aggregate supplies foreground time for the frecency score and a
         * last-used fallback for packages whose events aged out.
         */
        // detekt: platform probe - any UsageStats runtime failure hides the dock row (available=false)
        @Suppress("TooGenericExceptionCaught")
        fun dockSamples(
            context: Context,
            windowDays: Int = DOCK_WINDOW_DAYS,
        ): DikcizDockUsage {
            if (DikcizDeviceAccess.state(context, DikcizDeviceAccessRequirement.UsageAccess) !=
                DikcizDeviceAccessState.Granted
            ) {
                return DikcizDockUsage(available = false, samples = emptyList())
            }
            val manager = context.getSystemService(UsageStatsManager::class.java)
                ?: return DikcizDockUsage(available = false, samples = emptyList())
            val now = System.currentTimeMillis()
            return try {
                // queryEvents is chronological and the cap exists to
                // bound the scan, so stopping at the cap kept the OLDEST
                // events and dropped the newest recents exactly on busy
                // devices. Instead shrink the window and rescan until
                // the cap holds: recents stay newest-first, and only
                // frecency counts narrow with the window.
                var windowMilliseconds = windowDays * DAY_MILLISECONDS
                var lastResumed: Map<String, Long> = emptyMap()
                var resumeCounts: Map<String, Int> = emptyMap()
                var begin = now - windowMilliseconds
                while (true) {
                    begin = now - windowMilliseconds
                    val resumed = mutableMapOf<String, Long>()
                    val counts = mutableMapOf<String, Int>()
                    val events = manager.queryEvents(begin, now)
                    val event = UsageEvents.Event()
                    var processed = 0
                    var capped = false
                    while (events.hasNextEvent()) {
                        if (processed >= MAXIMUM_DOCK_EVENTS) {
                            capped = true
                            break
                        }
                        events.getNextEvent(event)
                        processed += 1
                        // ACTIVITY_RESUMED shares the legacy
                        // MOVE_TO_FOREGROUND value, so this also matches
                        // pre-API-29 event streams.
                        if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) {
                            continue
                        }
                        val packageName = event.packageName ?: continue
                        if (event.timeStamp > (resumed[packageName] ?: 0L)) {
                            resumed[packageName] = event.timeStamp
                        }
                        counts[packageName] = (counts[packageName] ?: 0) + 1
                    }
                    lastResumed = resumed
                    resumeCounts = counts
                    if (!capped || windowMilliseconds <= MINIMUM_DOCK_WINDOW_MILLISECONDS) {
                        break
                    }
                    windowMilliseconds = maxOf(
                        windowMilliseconds / 2,
                        MINIMUM_DOCK_WINDOW_MILLISECONDS,
                    )
                }
                val aggregate = manager.queryAndAggregateUsageStats(begin, now)
                val packages = lastResumed.keys + aggregate.keys
                val samples = packages.mapNotNull { packageName ->
                    val stats = aggregate[packageName]
                    val last = maxOf(
                        lastResumed[packageName] ?: 0L,
                        stats?.lastTimeUsed ?: 0L,
                    )
                    if (last <= 0L) {
                        null
                    } else {
                        DikcizDockUsageSample(
                            packageName = packageName,
                            lastResumedMilliseconds = last,
                            resumeCount = resumeCounts[packageName] ?: 0,
                            foregroundMilliseconds =
                                stats?.totalTimeInForeground?.coerceAtLeast(0) ?: 0L,
                        )
                    }
                }
                DikcizDockUsage(available = true, samples = samples)
            } catch (_: SecurityException) {
                DikcizDockUsage(available = false, samples = emptyList())
            } catch (_: RuntimeException) {
                // See read(): a failed usage scan hides the dock row,
                // it never takes the launcher down with it.
                DikcizDockUsage(available = false, samples = emptyList())
            } catch (_: OutOfMemoryError) {
                DikcizDockUsage(available = false, samples = emptyList())
            }
        }

        const val DOCK_WINDOW_DAYS = 14
        private const val MAXIMUM_DOCK_EVENTS = 200_000
        private const val MINIMUM_DOCK_WINDOW_MILLISECONDS = DAY_MILLISECONDS

        /**
         * Detailed per-package aggregates for the frecency model and
         * usage analytics (T3): launch counts bucketed by epoch day
         * (derived from ACTIVITY_RESUMED events — Android has no launch
         * count API), foreground milliseconds and last-used, for the
         * current window and the equal previous window (trend). Only
         * aggregates leave this function; raw event times never do.
         * The event scan is bounded like the dock scan: if the cap is
         * hit the window shrinks and rescans, and [truncated] reports
         * that launch counts cover a shorter span than requested
         * (foreground aggregates still cover the full window).
         */
        // detekt: platform probe - any UsageStats runtime failure degrades to usage_query_failed unavailable
        @Suppress("TooGenericExceptionCaught")
        fun detailed(
            context: Context,
            windowDays: Int,
            includePrevious: Boolean,
            previousWindowDays: Int = windowDays,
            // Last-used lookback for unusedSince: at least
            // max(windowDays, unusedSinceDays), so an app used just
            // outside the analytics window is not reported never-used.
            lookbackDays: Int = windowDays,
        ): DikcizDetailedUsage {
            if (DikcizDeviceAccess.state(context, DikcizDeviceAccessRequirement.UsageAccess) !=
                DikcizDeviceAccessState.Granted
            ) {
                return DikcizDetailedUsage(false, "usage_access_required", emptyMap(), emptyMap(), false)
            }
            val manager = context.getSystemService(UsageStatsManager::class.java)
                ?: return DikcizDetailedUsage(false, "usage_service_unavailable", emptyMap(), emptyMap(), false)
            val now = System.currentTimeMillis()
            val windowMilliseconds = windowDays.coerceIn(1, 90) * DAY_MILLISECONDS
            val begin = now - windowMilliseconds
            val previousBegin = begin - previousWindowDays.coerceIn(1, 90) * DAY_MILLISECONDS
            val lookbackBegin = now -
                lookbackDays.coerceIn(
                    1, DikcizUsageAnalytics.MAXIMUM_UNUSED_SINCE_DAYS,
                ) * DAY_MILLISECONDS
            return try {
                val scanBegin = minOf(
                    if (includePrevious) previousBegin else begin,
                    lookbackBegin,
                )
                var effectiveBegin = scanBegin
                var resumeEvents: List<Pair<String, Long>> = emptyList()
                var lastResumed: Map<String, Long> = emptyMap()
                var truncated = false
                while (true) {
                    val scanned = mutableListOf<Pair<String, Long>>()
                    val resumed = mutableMapOf<String, Long>()
                    val events = manager.queryEvents(effectiveBegin, now)
                    val event = UsageEvents.Event()
                    var processed = 0
                    var capped = false
                    while (events.hasNextEvent()) {
                        if (processed >= MAXIMUM_DETAILED_EVENTS) {
                            capped = true
                            break
                        }
                        events.getNextEvent(event)
                        processed += 1
                        if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
                        val packageName = event.packageName ?: continue
                        scanned += packageName to event.timeStamp
                        if (event.timeStamp > (resumed[packageName] ?: 0L)) {
                            resumed[packageName] = event.timeStamp
                        }
                    }
                    resumeEvents = scanned
                    lastResumed = resumed
                    truncated = capped
                    if (!capped || now - effectiveBegin <= DAY_MILLISECONDS) break
                    // Shrink toward now so the newest launches survive
                    // the cap; the previous window loses coverage first.
                    effectiveBegin = now - maxOf((now - effectiveBegin) / 2, DAY_MILLISECONDS)
                }
                val currentAggregate = manager.queryAndAggregateUsageStats(begin, now)
                val previousAggregate = if (includePrevious) {
                    manager.queryAndAggregateUsageStats(previousBegin, begin)
                } else {
                    emptyMap()
                }
                fun signals(
                    aggregate: Map<String, android.app.usage.UsageStats>,
                    from: Long,
                    until: Long,
                ): Map<String, DikcizAppSignals> {
                    // Boundary-day attribution by event time: the
                    // day bucket containing `from` starts before the
                    // window, so bucket-start filtering dropped this
                    // window's boundary-day launches into the
                    // previous window (and vice versa).
                    val byDay = DikcizUsageAnalytics.launchesByDay(
                        resumeEvents, from, until,
                    )
                    val packages = aggregate.keys + byDay.keys
                    return packages.associateWith { packageName ->
                        val days = byDay[packageName].orEmpty()
                        val stats = aggregate[packageName]
                        DikcizAppSignals(
                            packageName = packageName,
                            launchesByDay = days,
                            foregroundMilliseconds =
                                stats?.totalTimeInForeground?.coerceAtLeast(0) ?: 0L,
                            lastUsedMilliseconds = maxOf(
                                lastResumed[packageName]?.takeIf { it in from until until } ?: 0L,
                                stats?.lastTimeUsed?.takeIf { it in from until until } ?: 0L,
                            ),
                        )
                    }
                }
                DikcizDetailedUsage(
                    available = true,
                    reason = null,
                    current = signals(currentAggregate, begin, now + 1),
                    previous = if (includePrevious) {
                        signals(previousAggregate, previousBegin, begin)
                    } else {
                        emptyMap()
                    },
                    truncated = truncated,
                    lastUsedByPackage = lastResumed.filterValues {
                        it >= lookbackBegin
                    },
                )
            } catch (_: SecurityException) {
                DikcizDetailedUsage(false, "usage_access_required", emptyMap(), emptyMap(), false)
            } catch (_: RuntimeException) {
                DikcizDetailedUsage(false, "usage_query_failed", emptyMap(), emptyMap(), false)
            } catch (_: OutOfMemoryError) {
                DikcizDetailedUsage(false, "usage_query_failed", emptyMap(), emptyMap(), false)
            }
        }

        private const val MAXIMUM_DETAILED_EVENTS = 400_000
    }
}

internal data class DikcizDockUsage(
    val available: Boolean,
    val samples: List<DikcizDockUsageSample>,
)

internal data class DikcizDetailedUsage(
    val available: Boolean,
    val reason: String?,
    val current: Map<String, DikcizAppSignals>,
    val previous: Map<String, DikcizAppSignals>,
    /** Launch counts cover a shorter span than requested (event cap). */
    val truncated: Boolean,
    /**
     * Most recent resume per package within the requested lookback
     * (may extend beyond the current window; unusedSince only).
     */
    val lastUsedByPackage: Map<String, Long> = emptyMap(),
)
