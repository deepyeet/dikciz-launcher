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
            val begin = now - windowDays * DAY_MILLISECONDS
            return try {
                val lastResumed = mutableMapOf<String, Long>()
                val resumeCounts = mutableMapOf<String, Int>()
                val events = manager.queryEvents(begin, now)
                val event = UsageEvents.Event()
                var processed = 0
                while (events.hasNextEvent() && processed < MAXIMUM_DOCK_EVENTS) {
                    events.getNextEvent(event)
                    processed += 1
                    // ACTIVITY_RESUMED shares the legacy MOVE_TO_FOREGROUND
                    // value, so this also matches pre-API-29 event streams.
                    if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) {
                        continue
                    }
                    val packageName = event.packageName ?: continue
                    if (event.timeStamp > (lastResumed[packageName] ?: 0L)) {
                        lastResumed[packageName] = event.timeStamp
                    }
                    resumeCounts[packageName] = (resumeCounts[packageName] ?: 0) + 1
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
            }
        }

        const val DOCK_WINDOW_DAYS = 14
        private const val MAXIMUM_DOCK_EVENTS = 200_000
    }
}

internal data class DikcizDockUsage(
    val available: Boolean,
    val samples: List<DikcizDockUsageSample>,
)
