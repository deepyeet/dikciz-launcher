package org.fossify.home.dikciz

/**
 * AG-W1 launch policy (E6 adjudication §3.12, §12):
 * which starts teach the app graph, and how much.
 * Pure Kotlin, exhaustive `when`, no `else`: a new
 * [DikcizLaunchSource] breaks compilation here until
 * its graph weight is ruled on.
 */

/** Who started the app: the owner, or automation. */
internal enum class LaunchOrigin { OWNER, AUTOMATION }

internal object DikcizGraphLaunchPolicy {

    /**
     * Graph weight for one start, or null to not record
     * and end the session. Automation (MCP, Tasker,
     * schedules, any non-owner actor) is never learned:
     * what an agent opens is not a habit of the owner,
     * and ending the session stops the graph linking
     * the app before it with the app after it.
     */
    fun weight(
        source: DikcizLaunchSource,
        origin: LaunchOrigin,
    ): Double? {
        if (origin == LaunchOrigin.AUTOMATION) return null
        return when (source) {
            // Predicted surfaces: feedback-loop guard.
            DikcizLaunchSource.Dock -> 0.5
            DikcizLaunchSource.Suggestion -> 0.5
            // Deliberate picks.
            DikcizLaunchSource.Search -> 1.0
            DikcizLaunchSource.Drawer -> 1.0
            DikcizLaunchSource.Home -> 1.0
            // The app summoned the owner / a deep link.
            DikcizLaunchSource.Notification -> 0.5
            DikcizLaunchSource.Shortcut -> 0.5
            DikcizLaunchSource.External -> 0.5
        }
    }
}

/**
 * Who a launcher-UI start/pick belongs to (review A-2).
 * An actor context alone is not enough: an accessibility
 * click dispatched by the system into the launcher's own
 * drawer arrives with no actor context, so "no actor"
 * cannot simply mean owner. The automation surfaces arm
 * [DikcizAutomationUiSuppression] before acting on the
 * launcher's own UI; while armed, starts and picks are
 * automation. The owner's own TalkBack is not armed —
 * only Frecency's automation service arms it — so owner
 * accessibility use still counts as the owner. A real
 * owner tap inside the short click window is
 * conservatively not learned and ends the session.
 */
internal object DikcizLaunchOriginClassifier {
    fun launchOrigin(
        actorKind: DikcizActorKind?,
        clickSuppressed: Boolean,
    ): LaunchOrigin =
        if (isOwnerActor(actorKind) && !clickSuppressed) {
            LaunchOrigin.OWNER
        } else {
            LaunchOrigin.AUTOMATION
        }

    fun searchPickOrigin(
        actorKind: DikcizActorKind?,
        clickSuppressed: Boolean,
        automationTypedQuery: Boolean,
    ): LaunchOrigin =
        if (isOwnerActor(actorKind) && !clickSuppressed &&
            !automationTypedQuery
        ) {
            LaunchOrigin.OWNER
        } else {
            LaunchOrigin.AUTOMATION
        }

    private fun isOwnerActor(kind: DikcizActorKind?): Boolean =
        kind == null ||
            kind == DikcizActorKind.OwnerUi ||
            kind == DikcizActorKind.Gesture
}

/**
 * Drawer snapshot lifetime vs the two search switches
 * (review R-2). The snapshot is one object holding a
 * graph half and a query half; turning either switch
 * off must drop the whole drawer copy at once (the
 * query half's hasher is a defensive key copy, so
 * zeroing the wiring key does not disable it), and a
 * late prepare callback built under a switch that has
 * since gone off must not install its stale half.
 * The next drawer open re-prepares what remains on.
 */
internal object DikcizDrawerPriorPolicy {
    /** Either switch transitioned on -> off. */
    fun clearOnSync(
        previousGraphSearch: Boolean,
        previousQueryPrior: Boolean,
        graphSearch: Boolean,
        queryPrior: Boolean,
    ): Boolean =
        (previousGraphSearch && !graphSearch) ||
            (previousQueryPrior && !queryPrior)

    /**
     * Accept a prepared snapshot only if every switch
     * it was built under is still on. A switch turned
     * on during the calculation is absent from the
     * snapshot, not stale, so it does not block.
     */
    fun acceptPrepared(
        builtGraphSearch: Boolean,
        builtQueryPrior: Boolean,
        graphSearch: Boolean,
        queryPrior: Boolean,
    ): Boolean =
        (!builtGraphSearch || graphSearch) &&
            (!builtQueryPrior || queryPrior)

    /**
     * R-3: a drawer pick teaches query memory and the
     * search-selection signal only for the owner and
     * only outside a travel/project freeze ("no
     * learning, no decay" includes query memory).
     */
    fun shouldLearnPick(
        origin: LaunchOrigin,
        frozen: Boolean,
    ): Boolean = origin == LaunchOrigin.OWNER && !frozen
}

/**
 * Armed by automation acting on the launcher's own UI:
 * a short click window (accessibility click/gesture,
 * whose performClick arrives actor-less) and a
 * typed-query flag (automation set the drawer search
 * text; the query stays in the field after any window,
 * so the flag lasts until the drawer closes). Times are
 * elapsed-realtime milliseconds supplied by callers.
 */
internal object DikcizAutomationUiSuppression {
    const val CLICK_WINDOW_MS = 5_000L

    @Volatile
    private var clickSuppressedUntilMs = Long.MIN_VALUE

    @Volatile
    private var typedQuery = false

    fun armClick(nowElapsedMs: Long) {
        clickSuppressedUntilMs = nowElapsedMs + CLICK_WINDOW_MS
    }

    fun armTypedQuery() {
        typedQuery = true
    }

    fun clearTypedQuery() {
        typedQuery = false
    }

    fun clickSuppressed(nowElapsedMs: Long): Boolean =
        nowElapsedMs <= clickSuppressedUntilMs

    fun typedQueryActive(): Boolean = typedQuery

    fun resetForTests() {
        clickSuppressedUntilMs = Long.MIN_VALUE
        typedQuery = false
    }
}
